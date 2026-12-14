package com.expressive.keyboard

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 12.1.0 beta 70, PocketLight MCP: the JSON-RPC side and the read-only tools. */
class McpDispatcherTest {
    private val host = FakeCommands()
    private val console = McpConsole()
    private val toolbox = McpToolbox(host, console)
    private val d = McpDispatcher(toolbox, console) { "12.1.0beta70" }

    private fun rpc(method: String, params: String = "{}", id: Int = 1) = d.handle("""{"jsonrpc":"2.0","id":$id,"method":"$method","params":$params}""")
    private fun call(tool: String, args: String = "{}"): Pair<Boolean, String> {
        val r = JSONObject(rpc("tools/call", """{"name":"$tool","arguments":$args}""").body!!).getJSONObject("result")
        return r.getBoolean("isError") to r.getJSONArray("content").getJSONObject(0).getString("text")
    }

    @Test fun initializeAnswersWithTheClientsVersionWhenKnown() {
        val r = JSONObject(rpc("initialize", """{"protocolVersion":"2025-03-26","clientInfo":{"name":"curl","version":"1"}}""").body!!).getJSONObject("result")
        assertEquals("2025-03-26", r.getString("protocolVersion"))
        assertEquals("pocketlight", r.getJSONObject("serverInfo").getString("name"))
        assertTrue(r.getJSONObject("capabilities").has("tools"))
        assertTrue(r.getString("instructions").contains("read-only"))
    }

    @Test fun initializeFallsBackToTheNewestVersion() {
        val r = JSONObject(rpc("initialize", """{"protocolVersion":"1999-01-01"}""").body!!).getJSONObject("result")
        assertEquals(McpDispatcher.SUPPORTED[0], r.getString("protocolVersion"))
    }

    @Test fun aNotificationGetsNoBody() {
        val r = d.handle("""{"jsonrpc":"2.0","method":"notifications/initialized"}""")
        assertEquals(202, r.status)
        assertNull(r.body)
    }

    @Test fun pingAnswersAnEmptyResult() {
        val r = JSONObject(rpc("ping").body!!)
        assertEquals(1, r.getInt("id"))
        assertEquals(0, r.getJSONObject("result").length())
    }

    @Test fun theIdComesBackAsItWasSent() {
        val r = JSONObject(d.handle("""{"jsonrpc":"2.0","id":"abc-1","method":"ping"}""").body!!)
        assertEquals("abc-1", r.getString("id"))
    }

    @Test fun toolsListHasEveryToolWithASchemaAndTheReadOnlyHint() {
        val tools = JSONObject(rpc("tools/list").body!!).getJSONObject("result").getJSONArray("tools")
        assertEquals(toolbox.tools.size, tools.length())
        for (i in 0 until tools.length()) {
            val t = tools.getJSONObject(i)
            assertEquals("object", t.getJSONObject("inputSchema").getString("type"))
            assertTrue(t.getString("description").length > 30)
            assertTrue(t.getJSONObject("annotations").getBoolean("readOnlyHint"))
        }
    }

    @Test fun unknownMethodAndUnknownToolAreProtocolErrors() {
        assertEquals(-32601, JSONObject(rpc("nope").body!!).getJSONObject("error").getInt("code"))
        assertEquals(-32602, JSONObject(rpc("tools/call", """{"name":"nope"}""").body!!).getJSONObject("error").getInt("code"))
    }

    @Test fun badJsonIsAParseErrorWithStatus400() {
        val r = d.handle("{not json")
        assertEquals(400, r.status)
        assertEquals(-32700, JSONObject(r.body!!).getJSONObject("error").getInt("code"))
        assertEquals(400, d.handle("").status)
    }

    @Test fun aRequestWithoutJsonrpcOrMethodIsInvalid() {
        assertEquals(-32600, JSONObject(d.handle("""{"id":1,"method":"ping"}""").body!!).getJSONObject("error").getInt("code"))
        assertEquals(-32600, JSONObject(d.handle("""{"jsonrpc":"2.0","id":1}""").body!!).getJSONObject("error").getInt("code"))
    }

    @Test fun aBatchGetsABatchBackAndNotificationsAreLeftOut() {
        val r = d.handle("""[{"jsonrpc":"2.0","id":1,"method":"ping"},{"jsonrpc":"2.0","method":"notifications/initialized"},{"jsonrpc":"2.0","id":2,"method":"ping"}]""")
        assertEquals(200, r.status)
        assertEquals(2, JSONArray(r.body!!).length())
        assertEquals(202, d.handle("""[{"jsonrpc":"2.0","method":"notifications/initialized"}]""").status)
        assertEquals(400, d.handle("[]").status)
    }

    // ---------------------------------------------------------------- tools

    @Test fun statusSaysReadOnly() {
        val (err, text) = call("pocketlight_status")
        assertFalse(err)
        val j = JSONObject(text)
        assertEquals("12.1.0beta70", j.getString("app"))
        assertEquals(PocketLightContract.ENGINE, j.getInt("engine"))
        assertFalse(j.getBoolean("writeTools"))
        assertEquals(toolbox.tools.size, j.getInt("tools"))
    }

    @Test fun listProjectsLeavesBuiltInOutUnlessAsked() {
        val j = JSONObject(call("list_projects").second)
        assertEquals(2, j.getInt("count"))
        assertEquals("my.game", j.getJSONArray("projects").getJSONObject(0).getString("id"))
        assertEquals(3, JSONObject(call("list_projects", """{"include_built_in":true}""").second).getInt("count"))
    }

    @Test fun listFilesCanFilterByPrefix() {
        val j = JSONObject(call("list_files", """{"project":"my.game","prefix":"scenes/"}""").second)
        assertEquals(1, j.getInt("count"))
        assertEquals("scenes/house.json", j.getJSONArray("files").getJSONObject(0).getString("path"))
    }

    @Test fun aWrongProjectIdSuggestsNearOnes() {
        val (err, text) = call("list_files", """{"project":"my.gam"}""")
        assertTrue(err)
        assertTrue(text, text.startsWith("E_NOT_FOUND"))
        assertTrue(text, text.contains("my.game"))
    }

    @Test fun readFileGivesAHeaderAndPages() {
        val (err, text) = call("read_file", """{"project":"my.game","path":"main.lua","from_line":3,"max_lines":2}""")
        assertFalse(err)
        assertEquals("# main.lua lines 3-4 of 10 version ${McpFileLocks.version(FakeCommands().mainText)}\nline 3\nline 4", text)
        assertTrue(call("read_file", """{"project":"my.game","path":"main.lua"}""").second.startsWith("# main.lua lines 1-10 of 10"))
    }

    @Test fun readFileRefusesBinaryMissingAndBadArguments() {
        assertTrue(call("read_file", """{"project":"my.game","path":"models/tree.glb"}""").second.startsWith("E_BINARY"))
        assertTrue(call("read_file", """{"project":"my.game","path":"nope.lua"}""").second.startsWith("E_NOT_FOUND"))
        assertTrue(call("read_file", """{"project":"my.game"}""").second.startsWith("E_ARGS"))
        assertTrue(call("read_file", """{"project":"my.game","path":"main.lua","from_line":99}""").second.startsWith("E_ARGS"))
        assertTrue(call("read_file", """{"project":"my.game","path":"main.lua","max_lines":5000}""").second.startsWith("E_ARGS"))
        assertTrue(call("read_file", """{"project":"my.game","path":"main.lua","max_lines":"ten"}""").second.startsWith("E_ARGS"))
        assertTrue(call("read_file", """{"project":5,"path":"main.lua"}""").second.startsWith("E_ARGS"))
    }

    @Test fun everyFailureCarriesAHint() {
        val (err, text) = call("read_file", """{"project":"my.game","path":"nope.lua"}""")
        assertTrue(err)
        assertTrue(text, text.contains("Hint: "))
    }

    @Test fun sceneObjectsListsObjectsWithTheirPlace() {
        val j = JSONObject(call("scene_objects", """{"project":"my.game"}""").second)
        assertEquals("scenes/house.json", j.getString("scene"))
        assertEquals(2, j.getInt("total"))
        assertEquals(1, j.getInt("lights"))
        val o = j.getJSONArray("objects")
        assertEquals("b1", o.getJSONObject(0).getString("id"))
        assertEquals(2.0, o.getJSONObject(0).getJSONArray("pos").getDouble(2), 0.0001)
        assertFalse(o.getJSONObject(1).getBoolean("visible"))
        assertEquals(60.0, j.getJSONObject("camera").getDouble("fov"), 0.0001)
        assertEquals(0, j.getJSONArray("problems").length())
    }

    @Test fun sceneObjectsPages() {
        val j = JSONObject(call("scene_objects", """{"project":"my.game","offset":1,"max_objects":1}""").second)
        assertEquals(2, j.getInt("total"))
        assertEquals(1, j.getJSONArray("objects").length())
        assertEquals("b2", j.getJSONArray("objects").getJSONObject(0).getString("id"))
    }

    @Test fun sceneObjectsExplainsAProjectWithoutScenesAndAFileThatIsNotAScene() {
        assertTrue(call("scene_objects", """{"project":"other"}""").second.startsWith("E_NOT_FOUND"))
        val (err, text) = call("scene_objects", """{"project":"my.game","path":"plugin.json"}""")
        assertTrue(err)
        assertTrue(text, text.startsWith("E_ARGS"))
    }

    @Test fun readLogFiltersByLevelAndTakesTheNewest() {
        val all = call("read_log", """{"project":"my.game"}""").second
        assertTrue(all, all.startsWith("# my.game: 4 of 4 log lines"))
        val errs = call("read_log", """{"project":"my.game","level":"E"}""").second
        assertTrue(errs, errs.contains("attempt to index a nil value"))
        assertFalse(errs, errs.contains("slow frame"))
        val last = call("read_log", """{"project":"my.game","max_lines":1}""").second
        assertTrue(last, last.endsWith("stopped"))
        assertTrue(call("read_log", """{"project":"my.game","level":"X"}""").second.startsWith("E_ARGS"))
        assertTrue(call("read_log", """{"project":"other"}""").second.contains("no log lines"))
    }

    @Test fun checkSyntaxReportsTheLineAndItsText() {
        assertTrue(call("check_syntax", """{"project":"my.game"}""").second.startsWith("OK: main.lua compiles (Lua)"))
        host.syntaxProblem = "line 1: unexpected symbol near ';'"
        val (err, text) = call("check_syntax", """{"project":"other"}""")
        assertFalse(err)
        assertTrue(text, text.contains("line 1: unexpected symbol"))
        assertTrue(text, text.contains("1 | var x = ;"))
        host.syntaxUnavailable = true
        assertTrue(call("check_syntax", """{"project":"my.game"}""").second.startsWith("E_UNAVAILABLE"))
        assertTrue(call("check_syntax", """{"project":"my.game","path":"models/tree.glb"}""").second.startsWith("E_BINARY"))
    }

    @Test fun readConsoleShowsEarlierCallsAndCanShowOnlyErrors() {
        call("pocketlight_status")
        call("read_file", """{"project":"my.game","path":"nope.lua"}""")
        val all = call("read_console").second
        assertTrue(all, all.contains("pocketlight_status"))
        assertTrue(all, all.contains("E_NOT_FOUND"))
        val errs = call("read_console", """{"only_errors":true}""").second
        assertFalse(errs, errs.contains("ok  call pocketlight_status"))
        assertTrue(errs, errs.contains("E_NOT_FOUND"))
    }

    @Test fun aToolThatThrowsAnswersE_FAILEDAndTheNextCallStillWorks() {
        host.failOn = "files"
        val (err, text) = call("list_files", """{"project":"my.game"}""")
        assertTrue(err)
        assertTrue(text, text.startsWith("E_FAILED"))
        host.failOn = null
        assertFalse(call("list_files", """{"project":"my.game"}""").first)
        assertTrue(console.errors().any { it.code == "E_FAILED" && it.what == "list_files" })
    }

    @Test fun everyCallIsOneConsoleLineWithTimeInputAndResult() {
        call("list_projects")
        val line = console.snapshot().last { it.kind == "call" }
        assertEquals("list_projects", line.what)
        assertTrue(line.ok)
        assertTrue(line.ms >= 0)
        assertTrue(line.output.isNotEmpty())
    }

    @Test fun everyToolHasADocAndAValidSchemaAndUniqueName() {
        assertEquals(toolbox.tools.size, toolbox.tools.map { it.name }.toSet().size)
        for (t in toolbox.tools) {
            assertTrue("${t.name} needs doc text", t.doc.length > 40)
            assertNotNull(JSONObject(t.schema))
            assertTrue(t.name, t.name.matches(Regex("[a-z_]{3,40}")))
        }
    }
}
