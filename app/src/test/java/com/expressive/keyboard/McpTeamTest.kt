package com.expressive.keyboard

import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** 12.2.0 beta 25, PocketLight MCP: the AI team. Slots, permissions, the board and the dispatcher for a slot, with a fake clock and fake tokens. */
class McpTeamTest {
    private var n = 0
    private var now = 1_000_000L
    private val console = McpConsole()
    private val toolbox = McpToolbox(FakeCommands(), console, object : StudioWriter {
        override fun allowed() = false
        override fun stored(project: String): String? = null
        override fun save(project: String, old: String, new: String) {}
        override fun undo(project: String) = false
        override fun setEnabled(project: String, on: Boolean) {}
    })

    private class MemStore : TeamStore {
        var text: String? = null
        override fun read(): String? = text
        override fun write(text: String) { this.text = text }
    }

    @Before fun setUp() {
        McpTeam.reset()
        n = 0
        now = 1_000_000L
        McpTeam.tokenMaker = { n++; "token-" + n.toString().padStart(40, '0') }
        McpTeam.clock = { now }
    }

    @After fun tearDown() { McpTeam.reset() }

    private fun tool(name: String): McpTool = toolbox.find(name)!!

    private fun codeOf(block: () -> Unit): String {
        try { block() } catch (e: McpError) { return e.code }
        return "none"
    }

    private fun accepted(name: String): McpSlotInfo {
        val s = McpTeam.create(name)!!
        McpTeam.hello(s.id, "test 1.0")
        McpTeam.accept(s.id)
        return McpTeam.slot(s.id)!!
    }

    private fun args(json: String) = JSONObject(json)

    // ------------------------------------------------------------------------------------------------ slots

    @Test fun slotsAreMadeFromAToDAndNotMore() {
        val ids = listOf("Claude", "Mistral", "Gemini", "Other").map { McpTeam.create(it)!!.id }
        assertEquals(listOf("A", "B", "C", "D"), ids)
        assertNull(McpTeam.create("Fifth"))
        val tokens = McpTeam.all().map { it.token }.toSet()
        assertEquals(4, tokens.size)
        for (t in tokens) assertTrue(t.length >= 32)
        assertEquals("A Claude", McpTeam.all()[0].label)
    }

    @Test fun aNewSlotWaitsThenBecomesARequestThenIsAccepted() {
        val s = McpTeam.create("Claude")!!
        assertEquals(McpTeam.WAITING, s.state)
        McpTeam.hello("A", "claude-ai 1.0")
        assertEquals(McpTeam.PENDING, McpTeam.slot("A")!!.state)
        assertEquals("claude-ai 1.0", McpTeam.slot("A")!!.client)
        assertTrue(McpTeam.recentNotes(5).any { it.to == "boss" && it.text.contains("Slot A wants to join") })
        McpTeam.accept("A")
        assertEquals(McpTeam.ACCEPTED, McpTeam.slot("A")!!.state)
    }

    @Test fun aSlotThatIsNotAcceptedYetIsDenied() {
        McpTeam.create("Claude")
        McpTeam.hello("A", "x")
        assertEquals("E_DENIED", codeOf { McpTeam.check("A", tool("team_board"), args("{}")) })
        McpTeam.accept("A")
        assertEquals("none", codeOf { McpTeam.check("A", tool("team_board"), args("{}")) })
    }

    @Test fun aPausedSlotIsDeniedUntilItIsSwitchedBackOn() {
        accepted("Claude")
        McpTeam.setPaused("A", true)
        assertEquals("E_DENIED", codeOf { McpTeam.check("A", tool("read_file"), args("{}")) })
        McpTeam.setPaused("A", false)
        assertEquals("none", codeOf { McpTeam.check("A", tool("read_file"), args("{}")) })
    }

    @Test fun aRemovedSlotIsDenied() {
        accepted("Claude")
        McpTeam.grant("A", McpTeam.SCRIPTS, false)
        assertTrue(McpTeam.remove("A"))
        assertNull(McpTeam.holder(McpTeam.SCRIPTS))
        assertTrue(McpTeam.all().isEmpty())
        assertEquals("E_DENIED", codeOf { McpTeam.check("A", tool("read_file"), args("{}")) })
    }

    @Test fun theTokenFindsTheSlotAndANewTokenKillsTheOldOne() {
        val a = accepted("Claude")
        val b = McpTeam.create("Mistral")!!
        assertEquals("A", McpTeam.slotIdByToken(a.token))
        assertEquals("B", McpTeam.slotIdByToken(b.token))
        assertNull(McpTeam.slotIdByToken("nothing"))
        assertNull(McpTeam.slotIdByToken(""))
        val fresh = McpTeam.newToken("A")!!
        assertNotEquals(a.token, fresh)
        assertNull(McpTeam.slotIdByToken(a.token))
        assertEquals("A", McpTeam.slotIdByToken(fresh))
        assertEquals(McpTeam.WAITING, McpTeam.slot("A")!!.state)
    }

    @Test fun rejectKillsTheTokenOfTheAskingAI() {
        val s = McpTeam.create("Claude")!!
        McpTeam.hello("A", "x")
        assertTrue(McpTeam.reject("A"))
        assertNull(McpTeam.slotIdByToken(s.token))
        assertEquals(McpTeam.WAITING, McpTeam.slot("A")!!.state)
    }

    @Test fun slotsAndTheirPermissionsSurviveARestart() {
        val store = MemStore()
        McpTeam.attach(store)
        val a = accepted("Claude")
        McpTeam.grant("A", McpTeam.SCRIPTS, false)
        McpTeam.grant("A", McpTeam.PLAY, false)
        McpTeam.attach(store)
        val back = McpTeam.all()
        assertEquals(1, back.size)
        assertEquals(a.token, back[0].token)
        assertEquals(McpTeam.ACCEPTED, back[0].state)
        assertEquals(setOf(McpTeam.SCRIPTS, McpTeam.PLAY), back[0].perms)
        assertEquals("Claude", back[0].name)
    }

    // ------------------------------------------------------------------------------------------------ permissions

    @Test fun aPermissionBelongsToOneSlotAtATime() {
        McpTeam.create("Claude")
        McpTeam.create("Mistral")
        assertNull(McpTeam.grant("A", McpTeam.SCRIPTS, false))
        assertEquals("A", McpTeam.grant("B", McpTeam.SCRIPTS, false))
        assertEquals("A", McpTeam.holder(McpTeam.SCRIPTS))
        assertFalse(McpTeam.SCRIPTS in McpTeam.slot("B")!!.perms)
        assertNull(McpTeam.grant("B", McpTeam.SCRIPTS, true))
        assertEquals("B", McpTeam.holder(McpTeam.SCRIPTS))
        assertFalse(McpTeam.SCRIPTS in McpTeam.slot("A")!!.perms)
        McpTeam.revoke("B", McpTeam.SCRIPTS)
        assertNull(McpTeam.holder(McpTeam.SCRIPTS))
    }

    @Test fun theFileDecidesWhichPermissionAWriteNeeds() {
        assertEquals(McpTeam.SCRIPTS, McpTeam.pathPermission("main.lua"))
        assertEquals(McpTeam.SCRIPTS, McpTeam.pathPermission("scripts/ai.js"))
        assertEquals(McpTeam.SCRIPTS, McpTeam.pathPermission("plugin.json"))
        assertEquals(McpTeam.SCENES, McpTeam.pathPermission("scenes/town.json"))
        assertEquals(McpTeam.SCENES, McpTeam.pathPermission("maps/a.json"))
        assertEquals(McpTeam.ASSETS, McpTeam.pathPermission("shaders/water.frag"))
        assertEquals(McpTeam.ASSETS, McpTeam.pathPermission("sounds/jump.sfx.json"))
    }

    @Test fun aSlotWritesOnlyWhatItsPermissionsAllow() {
        accepted("Claude")
        McpTeam.grant("A", McpTeam.SCRIPTS, false)
        assertEquals("none", codeOf { McpTeam.check("A", tool("write_file"), args("""{"path":"main.lua"}""")) })
        assertEquals("none", codeOf { McpTeam.check("A", tool("lock_file"), args("""{"path":"main.lua"}""")) })
        assertEquals("E_DENIED", codeOf { McpTeam.check("A", tool("write_file"), args("""{"path":"scenes/town.json"}""")) })
        assertEquals("E_DENIED", codeOf { McpTeam.check("A", tool("edit_object"), args("""{"path":"scenes/town.json"}""")) })
        assertEquals("E_DENIED", codeOf { McpTeam.check("A", tool("play_project"), args("{}")) })
        McpTeam.grant("A", McpTeam.SCENES, false)
        assertEquals("none", codeOf { McpTeam.check("A", tool("write_file"), args("""{"path":"scenes/town.json"}""")) })
        assertEquals("none", codeOf { McpTeam.check("A", tool("edit_object"), args("{}")) })
    }

    @Test fun theDeniedAnswerNamesTheHolderOfThePermission() {
        accepted("Claude")
        McpTeam.create("Mistral")
        McpTeam.grant("B", McpTeam.SCENES, false)
        val e = try { McpTeam.check("A", tool("edit_object"), args("{}")); null } catch (x: McpError) { x }
        assertNotNull(e)
        assertEquals("E_DENIED", e!!.code)
        assertTrue(e.hint.contains("Slot B holds it"))
    }

    @Test fun locksAndReadingAreOpenToEverySlot() {
        accepted("Claude")
        assertEquals("none", codeOf { McpTeam.check("A", tool("file_locks"), args("{}")) })
        assertEquals("none", codeOf { McpTeam.check("A", tool("unlock_file"), args("{}")) })
        for (t in toolbox.tools) if (t.readOnly) assertEquals(t.name, McpTeam.OPEN, McpTeam.kind(t))
    }

    @Test fun everyToolThatChangesSomethingHasAPermission() {
        for (t in toolbox.tools) assertNotEquals("${t.name} has no permission rule", McpTeam.LOCKED, McpTeam.kind(t))
    }

    @Test fun aSlotSeesOnlyTheToolsItMayUse() {
        accepted("Claude")
        assertTrue(McpTeam.listed("A", tool("read_file")))
        assertTrue(McpTeam.listed("A", tool("team_board")))
        assertFalse(McpTeam.listed("A", tool("write_file")))
        assertFalse(McpTeam.listed("A", tool("play_project")))
        McpTeam.grant("A", McpTeam.ASSETS, false)
        assertTrue(McpTeam.listed("A", tool("write_file")))
        assertTrue(McpTeam.listed("A", tool("make_sfx")))
        assertFalse(McpTeam.listed("A", tool("edit_object")))
        assertFalse(McpTeam.listed("Z", tool("read_file")))
    }

    // ------------------------------------------------------------------------------------------------ the board

    @Test fun notesReachTheRightReaderOnce() {
        McpTeam.create("Claude")
        McpTeam.create("Mistral")
        McpTeam.post("A", "B", "town is done")
        assertTrue(McpTeam.readNotes("B", false, 20).contains("town is done"))
        assertEquals("No new notes for you.", McpTeam.readNotes("B", false, 20))
        assertEquals("No new notes for you.", McpTeam.readNotes("A", false, 20))
        McpTeam.post("B", "all", "hello everyone")
        assertTrue(McpTeam.readNotes("A", false, 20).contains("hello everyone"))
        assertEquals("No new notes for you.", McpTeam.readNotes("B", false, 20))
        assertTrue(McpTeam.readNotes("B", true, 20).contains("town is done"))
    }

    @Test fun aNoteNeedsARealRecipientAndSomeText() {
        McpTeam.create("Claude")
        assertEquals("E_ARGS", codeOf { McpTeam.post("A", "Z", "hi") })
        assertEquals("E_ARGS", codeOf { McpTeam.post("A", "all", "   ") })
        assertEquals("none", codeOf { McpTeam.post("A", "boss", "hi") })
        assertEquals("none", codeOf { McpTeam.post("A", "a", "to myself in small letters") })
    }

    @Test fun twoAIsClaimingTheSameJobGetOneWinner() {
        McpTeam.create("Claude")
        McpTeam.create("Mistral")
        assertTrue(McpTeam.claim("A", "town").startsWith("Yours"))
        val e = try { McpTeam.claim("B", "Town"); null } catch (x: McpError) { x }
        assertNotNull(e)
        assertEquals("E_CONFLICT", e!!.code)
        assertTrue(e.message!!.contains("A is already doing"))
        assertTrue(McpTeam.claim("A", "town").startsWith("Still yours"))
        McpTeam.setTask("A", "town", "done", "40 objects")
        assertEquals("E_CONFLICT", codeOf { McpTeam.claim("B", "town") })
        assertTrue(McpTeam.readNotes("B", false, 20).contains("finished \"town\": 40 objects"))
    }

    @Test fun aClaimWithNoUpdateForTenMinutesCanBeTakenOver() {
        McpTeam.create("Claude")
        McpTeam.create("Mistral")
        McpTeam.claim("A", "town")
        now += 300_000L
        assertEquals("E_CONFLICT", codeOf { McpTeam.claim("B", "town") })
        now += 301_000L
        assertTrue(McpTeam.claim("B", "town").startsWith("Yours now"))
        assertEquals("B", McpTeam.taskList().first { it.title == "town" }.owner)
        assertTrue(McpTeam.readNotes("A", false, 20).contains("took over"))
    }

    @Test fun onlyTheOwnerChangesATaskButTheMainLinkMay() {
        McpTeam.create("Claude")
        McpTeam.create("Mistral")
        McpTeam.claim("A", "roads")
        assertEquals("E_CONFLICT", codeOf { McpTeam.setTask("B", "roads", "done", "") })
        assertEquals("E_NOT_FOUND", codeOf { McpTeam.setTask("A", "walls", "done", "") })
        assertEquals("E_ARGS", codeOf { McpTeam.setTask("A", "roads", "finished", "") })
        assertEquals("none", codeOf { McpTeam.setTask("main", "roads", "todo", "") })
        assertEquals("", McpTeam.taskList().first { it.title == "roads" }.owner)
    }

    @Test fun aTaskGivenToASlotCannotBeClaimedByAnother() {
        McpTeam.create("Claude")
        McpTeam.create("Mistral")
        McpTeam.addTask("main", "roads", "B")
        assertEquals("E_CONFLICT", codeOf { McpTeam.claim("A", "roads") })
        assertTrue(McpTeam.claim("B", "roads").startsWith("Yours"))
        assertEquals("E_ARGS", codeOf { McpTeam.addTask("main", "walls", "Q") })
        assertEquals("E_CONFLICT", codeOf { McpTeam.addTask("main", "ROADS", "") })
    }

    @Test fun theBoardTextShowsSlotsTasksAndNewNotes() {
        accepted("Claude")
        McpTeam.grant("A", McpTeam.SCRIPTS, false)
        McpTeam.create("Mistral")
        McpTeam.claim("A", "town")
        McpTeam.post("main", "A", "start with the walls")
        val text = McpTeam.boardText("A")
        assertTrue(text.contains("You are slot A Claude."))
        assertTrue(text.contains("- A Claude: accepted, can write scripts"))
        assertTrue(text.contains("- B Mistral: no AI connected yet, read only"))
        assertTrue(text.contains("- town: doing, A"))
        assertTrue(text.contains("1 new notes for you."))
        assertTrue(McpTeam.boardText("main").contains("You are on the main link"))
    }

    // ------------------------------------------------------------------------------------------------ the dispatcher for a slot

    private fun rpc(d: McpDispatcher, method: String, params: String = "{}"): JSONObject =
        JSONObject(d.handle("""{"jsonrpc":"2.0","id":1,"method":"$method","params":$params}""").body!!)

    private fun call(d: McpDispatcher, name: String, arguments: String = "{}"): Pair<Boolean, String> {
        val res = rpc(d, "tools/call", """{"name":"$name","arguments":$arguments}""").getJSONObject("result")
        return Pair(res.getBoolean("isError"), res.getJSONArray("content").getJSONObject(0).getString("text"))
    }

    private fun names(d: McpDispatcher): Set<String> {
        val arr = rpc(d, "tools/list").getJSONObject("result").getJSONArray("tools")
        return (0 until arr.length()).map { arr.getJSONObject(it).getString("name") }.toSet()
    }

    @Test fun theFirstInitializeOnASlotBecomesARequest() {
        McpTeam.create("Claude")
        val d = McpDispatcher(toolbox, console, "A") { "test" }
        rpc(d, "initialize", """{"protocolVersion":"2025-06-18","clientInfo":{"name":"claude-ai","version":"1"}}""")
        assertEquals(McpTeam.PENDING, McpTeam.slot("A")!!.state)
        assertTrue(McpTeam.slot("A")!!.client.startsWith("claude-ai"))
    }

    @Test fun aSlotDispatcherHidesAndRefusesWhatTheSlotMayNotUse() {
        McpTeam.create("Claude")
        val d = McpDispatcher(toolbox, console, "A") { "test" }
        val shown = names(d)
        assertTrue("team_board" in shown)
        assertTrue("read_file" in shown)
        assertFalse("write_file" in shown)
        assertTrue(shown.size < toolbox.tools.size)
        val waiting = call(d, "team_board")
        assertTrue(waiting.first)
        assertTrue(waiting.second.startsWith("E_DENIED"))
        McpTeam.accept("A")
        val ok = call(d, "team_board")
        assertFalse(ok.first)
        assertTrue(ok.second.contains("You are slot A"))
        val write = call(d, "write_file", """{"project":"p","path":"main.lua","text":"x"}""")
        assertTrue(write.first)
        assertTrue(write.second.startsWith("E_DENIED"))
    }

    @Test fun theMainLinkKeepsAllToolsAndCannotPretendToBeASlot() {
        McpTeam.create("Claude")
        val d = McpDispatcher(toolbox, console) { "test" }
        assertEquals(toolbox.tools.size, names(d).size)
        assertTrue(call(d, "team_board").second.contains("main link"))
        call(d, "post_note", """{"to":"all","text":"from the main link","_slot":"A"}""")
        assertEquals("main", McpTeam.recentNotes(1)[0].from)
    }

    @Test fun aSlotsNotesCarryItsRealSlotNotAClaimedOne() {
        accepted("Claude")
        McpTeam.create("Mistral")
        val d = McpDispatcher(toolbox, console, "A") { "test" }
        call(d, "post_note", """{"to":"B","text":"hi","_slot":"B","agent":"someone else"}""")
        val note = McpTeam.recentNotes(1)[0]
        assertEquals("A", note.from)
        assertEquals("B", note.to)
        val claim = call(d, "claim_task", """{"name":"town"}""")
        assertFalse(claim.first)
        assertEquals("A", McpTeam.taskList().first { it.title == "town" }.owner)
    }

    // ------------------------------------------------------------------------------------------------ beta 26: stale time, last seen, release, reassign

    @Test fun theStaleTimeIsSetByTheUserAndSurvivesARestart() {
        val store = MemStore()
        McpTeam.attach(store)
        assertEquals(McpTeam.STALE_SECONDS, McpTeam.staleSeconds)
        McpTeam.setStale(5)
        assertEquals(McpTeam.MIN_STALE, McpTeam.staleSeconds)
        McpTeam.setStale(999_999)
        assertEquals(McpTeam.MAX_STALE, McpTeam.staleSeconds)
        McpTeam.setStale(300)
        McpTeam.attach(store)
        assertEquals(300, McpTeam.staleSeconds)
    }

    @Test fun aShorterStaleTimeLetsAnotherAITakeOverSooner() {
        McpTeam.create("Claude")
        McpTeam.create("Mistral")
        McpTeam.setStale(120)
        McpTeam.claim("A", "town")
        now += 100_000L
        assertEquals("E_CONFLICT", codeOf { McpTeam.claim("B", "town") })
        assertFalse(McpTeam.taskList().first().stale)
        now += 21_000L
        assertTrue(McpTeam.taskList().first().stale)
        assertTrue(McpTeam.claim("B", "town").startsWith("Yours now"))
        assertFalse(McpTeam.taskList().first().stale)
    }

    @Test fun theBoardTextShowsWhenASlotWasSeenAndWhichClaimIsStale() {
        accepted("Claude")
        McpTeam.claim("A", "town")
        now += 60_000L
        val fresh = McpTeam.boardText("A")
        assertTrue(fresh.contains("seen 60s ago"))
        assertFalse(fresh.contains("STALE"))
        now += 600_000L
        assertTrue(McpTeam.boardText("A").contains("STALE: claim_task takes it over"))
    }

    @Test fun theUserReleasesATaskAndTheAIThatHadItIsTold() {
        McpTeam.create("Claude")
        McpTeam.create("Mistral")
        McpTeam.claim("A", "town")
        assertTrue(McpTeam.release("Town"))
        val t = McpTeam.taskList().first()
        assertEquals("", t.owner)
        assertEquals("todo", t.status)
        assertTrue(McpTeam.readNotes("A", false, 20).contains("released"))
        assertTrue(McpTeam.claim("B", "town").startsWith("Yours"))
        assertFalse(McpTeam.release("walls"))
    }

    @Test fun theUserGivesATaskToASlotAndBothAIsAreTold() {
        McpTeam.create("Claude")
        McpTeam.create("Mistral")
        McpTeam.claim("A", "roads")
        assertTrue(McpTeam.reassign("roads", "B"))
        assertEquals("B", McpTeam.taskList().first().owner)
        assertTrue(McpTeam.readNotes("A", false, 20).contains("Stop work"))
        assertTrue(McpTeam.readNotes("B", false, 20).contains("gave you"))
        assertEquals("E_CONFLICT", codeOf { McpTeam.claim("A", "roads") })
        assertTrue(McpTeam.claim("B", "roads").startsWith("Yours"))
        assertFalse(McpTeam.reassign("roads", "Z"))
        assertFalse(McpTeam.reassign("walls", "A"))
    }
}
