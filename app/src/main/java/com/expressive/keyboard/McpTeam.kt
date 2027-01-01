package com.expressive.keyboard

import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest
import java.security.SecureRandom

/*
 * 12.2.0 beta 25, PocketLight MCP: an AI team.
 *
 * The user makes up to four slots (A to D) on the MCP page. A slot has its own link and token, so the phone knows which AI is calling: a
 * name an AI gives itself is not trusted, a token is. The first call on a new slot is a request, and the user taps Accept or Reject.
 * What a slot may do is set by permissions, one per job: scripts, scenes, assets and play. Reading is open to everyone. A permission
 * belongs to one slot at a time. The main link (the one from before) is not a slot and keeps full access.
 *
 * The AIs do not talk to each other: each talks to the phone. So the phone keeps a small board: notes (post_note, read_notes) and tasks
 * (add_task, claim_task, set_task). Calls are handled one at a time, so when two AIs claim the same job the second one is told who has it.
 *
 * Slots (with their permissions) are saved in the device-only "pocketlight_mcp" preferences, like the token. Notes and tasks are kept in
 * memory only. No Android classes here, so it is unit-tested on a plain JVM.
 */
interface TeamStore {
    fun read(): String?
    fun write(text: String)
}

/** A copy of one slot, safe to hand to the screen. */
class McpSlotInfo(
    val id: String,
    val name: String,
    val token: String,
    val perms: Set<String>,
    val paused: Boolean,
    val state: String,
    val client: String,
    val lastSeen: Long
) {
    val label: String get() = if (name.isEmpty()) id else "$id $name"
}

class McpNote(val id: Int, val from: String, val to: String, val text: String, val at: Long)

class McpTaskInfo(val title: String, val owner: String, val status: String, val at: Long, val note: String, val stale: Boolean = false)

object McpTeam {
    const val MAX_SLOTS = 4
    const val STALE_SECONDS = 600
    const val MIN_STALE = 60
    const val MAX_STALE = 3600

    const val SCRIPTS = "scripts"
    const val SCENES = "scenes"
    const val ASSETS = "assets"
    const val PLAY = "play"
    val PERMISSIONS = listOf(SCRIPTS, SCENES, ASSETS, PLAY)

    const val WAITING = "waiting"
    const val PENDING = "pending"
    const val ACCEPTED = "accepted"

    const val OPEN = "open"
    const val PATH = "path"
    const val LOCKED = "locked"

    private const val MAX_NOTES = 100
    private const val MAX_TASKS = 50
    private const val NOTE_CHARS = 500
    private const val ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789"
    private val IDS = listOf("A", "B", "C", "D")

    /** Tools that every slot may call. */
    private val OPEN_NAMES = setOf("save_progress", "file_locks", "unlock_file", "team_board", "post_note", "read_notes", "add_task", "claim_task", "set_task", "workspace_tool_save", "request_merge", "request_restore")

    /** Tools that write a file: the permission depends on the path (see [pathPermission]). */
    private val PATH_NAMES = setOf("write_file", "replace_in_file", "lock_file", "move_file", "delete_file")
    private val SCRIPT_NAMES = setOf("set_controls", "write_mod", "edit_mod")
    private val SCENE_NAMES = setOf("scene2d_edit", "edit_object", "add_object", "move_objects", "remove_objects", "set_object_texture", "set_object_shader", "set_material_slot", "make_terrain", "import_heightmap", "edit_terrain", "reset_dug_terrain", "set_material_maps", "nav_setup", "nav_draw", "nav_bake")
    private val ASSET_NAMES = setOf("atlas_draw", "atlas_make", "atlas_pack", "atlas_prerender", "import_model", "mesh_edit", "make_texture", "generate_texture", "stamp_texture", "write_shader_graph", "write_starter_shader", "make_sfx", "edit_sound", "remix_sound", "import_sound", "voice_line", "voice_feedback", "voice_clear", "import_texture", "fetch_texture", "write_theme", "edit_theme", "apply_theme")
    private val PLAY_NAMES = setOf("set_enabled", "undo", "play_project", "stop_project", "run_mod", "restore_mod", "export_apk")

    private class Slot(val id: String, var name: String, var token: String) {
        val perms = LinkedHashSet<String>()
        var paused = false
        var state = WAITING
        var client = ""
        var lastSeen = 0L
        val label: String get() = if (name.isEmpty()) id else "$id $name"
    }

    private class Task(val title: String, var owner: String, var status: String, var at: Long, var note: String)

    private val list = ArrayList<Slot>()
    private val notes = ArrayList<McpNote>()
    private val tasks = LinkedHashMap<String, Task>()
    private val cursors = HashMap<String, Int>()
    private var noteCounter = 0
    private var store: TeamStore? = null

    /**
     * How long a claim may stay without an update before another AI can take it over and the page shows it as stale (beta 26). The user sets
     * it on the MCP page; it is saved with the slots.
     */
    @Volatile var staleSeconds: Int = STALE_SECONDS

    /** Replaced in tests. */
    @Volatile var clock: () -> Long = { System.currentTimeMillis() }

    /** Replaced in tests. */
    @Volatile var tokenMaker: () -> String = { makeToken() }

    private fun makeToken(): String {
        val r = SecureRandom()
        return buildString { repeat(40) { append(ALPHABET[r.nextInt(ALPHABET.length)]) } }
    }

    // ------------------------------------------------------------------------------------------------ slots

    /** Loads the saved slots from [s] (the notes and tasks stay as they are). */
    @Synchronized
    fun attach(s: TeamStore?) {
        store = s
        list.clear()
        staleSeconds = STALE_SECONDS
        val text = s?.read() ?: return
        runCatching { load(JSONObject(text)) }
    }

    /** Forgets everything. For tests. */
    @Synchronized
    fun reset() {
        list.clear(); notes.clear(); tasks.clear(); cursors.clear()
        noteCounter = 0
        staleSeconds = STALE_SECONDS
        store = null
        clock = { System.currentTimeMillis() }
        tokenMaker = { makeToken() }
    }

    private fun load(root: JSONObject) {
        root.optInt("stale", STALE_SECONDS).let { if (it in MIN_STALE..MAX_STALE) staleSeconds = it }
        val arr = root.optJSONArray("slots") ?: return
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val id = o.optString("id")
            val token = o.optString("token")
            if (id !in IDS || token.length < 32 || list.any { it.id == id }) continue
            val s = Slot(id, o.optString("name").take(24), token)
            val p = o.optJSONArray("perms")
            if (p != null) for (j in 0 until p.length()) {
                val x = p.optString(j)
                if (x in PERMISSIONS && holder(x) == null) s.perms.add(x)
            }
            s.paused = o.optBoolean("paused", false)
            val state = o.optString("state")
            s.state = if (state == PENDING || state == ACCEPTED) state else WAITING
            s.client = o.optString("client").take(60)
            list.add(s)
        }
        list.sortBy { it.id }
    }

    private fun save() {
        val arr = JSONArray()
        for (s in list) {
            val perms = JSONArray()
            for (p in s.perms) perms.put(p)
            arr.put(
                JSONObject().put("id", s.id).put("name", s.name).put("token", s.token).put("perms", perms)
                    .put("paused", s.paused).put("state", s.state).put("client", s.client)
            )
        }
        val s = store ?: return
        runCatching { s.write(JSONObject().put("slots", arr).put("stale", staleSeconds).toString()) }
    }

    private fun find(id: String): Slot? = list.firstOrNull { it.id == id }

    private fun info(s: Slot) = McpSlotInfo(s.id, s.name, s.token, s.perms.toSet(), s.paused, s.state, s.client, s.lastSeen)

    private fun cleanName(n: String) = n.trim().replace(Regex("\\s+"), " ").take(24)

    @Synchronized
    fun all(): List<McpSlotInfo> = list.map { info(it) }

    @Synchronized
    fun slot(id: String): McpSlotInfo? = find(id)?.let { info(it) }

    /** The letter of the slot that holds [perm], or null. */
    @Synchronized
    fun holder(perm: String): String? = list.firstOrNull { perm in it.perms }?.id

    /** Makes the next free slot (A to D). Null when all four exist. */
    @Synchronized
    fun create(name: String): McpSlotInfo? {
        val id = IDS.firstOrNull { x -> list.none { it.id == x } } ?: return null
        val s = Slot(id, cleanName(name), tokenMaker())
        list.add(s)
        list.sortBy { it.id }
        save()
        return info(s)
    }

    @Synchronized
    fun remove(id: String): Boolean {
        val s = find(id) ?: return false
        list.remove(s)
        cursors.remove(id)
        for (t in tasks.values) if (t.owner == id) { t.owner = ""; if (t.status == "doing") t.status = "todo" }
        save()
        return true
    }

    /** A new token for the slot: the old link stops working at once and the slot must be accepted again. */
    @Synchronized
    fun newToken(id: String): String? {
        val s = find(id) ?: return null
        s.token = tokenMaker()
        s.state = WAITING
        s.client = ""
        s.lastSeen = 0L
        save()
        return s.token
    }

    @Synchronized
    fun accept(id: String): Boolean {
        val s = find(id) ?: return false
        s.state = ACCEPTED
        save()
        return true
    }

    /** Reject kills the token, so the AI that asked is out. */
    @Synchronized
    fun reject(id: String): Boolean = newToken(id) != null

    @Synchronized
    fun setPaused(id: String, on: Boolean) {
        val s = find(id) ?: return
        s.paused = on
        save()
    }

    @Synchronized
    fun rename(id: String, name: String) {
        val s = find(id) ?: return
        s.name = cleanName(name)
        save()
    }

    /**
     * Gives [perm] to slot [id]. When another slot holds it, nothing changes and that slot's letter is returned, unless [take] is true:
     * then the other slot loses it. Returns null when the permission was given.
     */
    @Synchronized
    fun grant(id: String, perm: String, take: Boolean): String? {
        val s = find(id) ?: return null
        if (perm !in PERMISSIONS) return null
        val other = list.firstOrNull { it.id != id && perm in it.perms }
        if (other != null) {
            if (!take) return other.id
            other.perms.remove(perm)
        }
        s.perms.add(perm)
        save()
        return null
    }

    @Synchronized
    fun revoke(id: String, perm: String) {
        val s = find(id) ?: return
        if (s.perms.remove(perm)) save()
    }

    /** The letter of the slot whose token is [given], or null. Every slot is compared, in constant time. */
    @Synchronized
    fun slotIdByToken(given: String): String? {
        val g = given.toByteArray(Charsets.UTF_8)
        var found: String? = null
        for (s in list) if (MessageDigest.isEqual(g, s.token.toByteArray(Charsets.UTF_8))) found = s.id
        return found
    }

    /** The name an AI on this slot is known by in locks, for example "B mistral". */
    @Synchronized
    fun agentName(id: String): String = find(id)?.label?.take(40) ?: id

    /** The first call of an AI on a slot that was not used yet: it becomes a request for the user. */
    @Synchronized
    fun hello(id: String, client: String) {
        val s = find(id) ?: return
        s.lastSeen = clock()
        if (s.state == WAITING) {
            s.state = PENDING
            s.client = client.trim().take(60)
            save()
            addNote("system", "boss", "Slot ${s.id} wants to join${if (s.client.isEmpty()) "" else " (${s.client})"}. Accept or reject it on the MCP page.")
        }
    }

    // ------------------------------------------------------------------------------------------------ permissions

    /** Where [tool] stands: [OPEN], [PATH] (the file decides), [LOCKED] (not for slots) or the permission it needs. */
    fun kind(tool: McpTool): String = when {
        tool.name in OPEN_NAMES -> OPEN
        tool.name in PATH_NAMES -> PATH
        tool.name in SCRIPT_NAMES -> SCRIPTS
        tool.name in SCENE_NAMES -> SCENES
        tool.name in ASSET_NAMES -> ASSETS
        tool.name in PLAY_NAMES -> PLAY
        tool.readOnly -> OPEN
        else -> LOCKED
    }

    /**
     * The permission a text file needs: scripts for .lua, .js and plugin.json; assets for shader and mesh and sound-recipe files;
     * scenes for everything else (scene, map, entity, material and other .json or text files).
     */
    fun pathPermission(path: String): String {
        val name = path.replace('\\', '/').substringAfterLast('/').lowercase()
        return when {
            name == "plugin.json" || name.endsWith(".lua") || name.endsWith(".js") -> SCRIPTS
            name.endsWith(".sfx.json") || name.endsWith(".mesh.json") || name.endsWith(".frag") || name.endsWith(".vert") || name.endsWith(".glsl") -> ASSETS
            else -> SCENES
        }
    }

    private val MEDIA_ENDINGS = setOf("wav", "ogg", "mp3", "m4a", "png", "jpg", "jpeg", "webp", "glb", "bin")

    /** 12.2.0 beta 27: for move_file and delete_file, which also take sounds, pictures and models: those are assets, the rest follows [pathPermission]. */
    fun filePermission(path: String): String =
        if (path.substringAfterLast('.', "").lowercase() in MEDIA_ENDINGS) ASSETS else pathPermission(path)

    /** The permission this call needs, null when it needs none. [LOCKED] when slots may not call the tool at all. */
    fun need(tool: McpTool, args: JSONObject): String? = when (val k = kind(tool)) {
        OPEN -> null
        PATH -> if (tool.name == "move_file" || tool.name == "delete_file") filePermission(args.optString("path")) else pathPermission(args.optString("path"))
        else -> k
    }

    /** 12.2.0 beta 85: generate_texture with a slot also writes a scene file, so it needs the scenes permission as well as assets. */
    fun extraNeed(tool: McpTool, args: JSONObject): String? =
        if (tool.name == "generate_texture" && args.optString("slot").isNotBlank()) SCENES else null

    private fun denied(message: String, hint: String) = McpError("E_DENIED", message, hint)

    /** Throws E_DENIED when the slot may not make this call. */
    @Synchronized
    fun check(id: String, tool: McpTool, args: JSONObject) {
        val s = find(id) ?: throw denied("This slot link was removed.", "Ask the user for a new link from the MCP page.")
        s.lastSeen = clock()
        if (s.paused) throw denied("Slot ${s.id} is paused by the user.", "Wait. The user switches it back on in the MCP page.")
        if (s.state != ACCEPTED) {
            throw denied("Slot ${s.id} is waiting for the user to accept it.", "Ask the user to tap Accept for slot ${s.id} on the MCP page, then call again.")
        }
        val perm = need(tool, args) ?: return
        if (perm == LOCKED) throw denied("The tool ${tool.name} is not open to team slots.", "Ask the user, or use the main link.")
        val extra = extraNeed(tool, args)
        if (extra != null && extra !in s.perms) {
            throw denied(
                "Slot ${s.id} does not hold the \"$extra\" permission that ${tool.name} also needs when it puts a picture on a material slot.",
                "Leave slot out of the call, or ask the user to give slot ${s.id} the \"$extra\" permission on the MCP page."
            )
        }
        if (perm !in s.perms) {
            val h = holder(perm)
            throw denied(
                "Slot ${s.id} does not hold the \"$perm\" permission that ${tool.name} needs for this call.",
                if (h != null) "Slot $h holds it. Send a note to $h with post_note, or ask the user to change it on the MCP page."
                else "Ask the user to give slot ${s.id} the \"$perm\" permission on the MCP page."
            )
        }
    }

    /** Whether the slot sees [tool] in tools/list. A tool the slot may not use is hidden, and it is refused anyway. */
    @Synchronized
    fun listed(id: String, tool: McpTool): Boolean {
        val s = find(id) ?: return false
        return when (val k = kind(tool)) {
            OPEN -> true
            PATH -> s.perms.any { it == SCRIPTS || it == SCENES || it == ASSETS }
            LOCKED -> false
            else -> k in s.perms
        }
    }

    // ------------------------------------------------------------------------------------------------ the board: notes

    private fun argError(message: String, hint: String) = McpError("E_ARGS", message, hint)
    private fun conflict(message: String, hint: String): Nothing = throw McpError("E_CONFLICT", message, hint)

    private fun ago(at: Long, now: Long): String {
        val s = ((now - at) / 1000).coerceAtLeast(0)
        return if (s < 120) "${s}s ago" else "${s / 60} min ago"
    }

    private fun addNote(from: String, to: String, text: String): McpNote {
        val n = McpNote(++noteCounter, from, to, text, clock())
        notes.add(n)
        while (notes.size > MAX_NOTES) notes.removeAt(0)
        return n
    }

    /** [to] is a slot letter, "all", "boss" (the user) or "main" (an AI on the main link). */
    @Synchronized
    fun post(from: String, to: String, text: String): String {
        val t = text.trim().take(NOTE_CHARS)
        if (t.isEmpty()) throw argError("Missing \"text\".", "Send the note as text.")
        val dest = to.trim().ifEmpty { "all" }
        val slot = list.firstOrNull { it.id.equals(dest, true) }
        val target = slot?.id ?: dest.lowercase()
        if (slot == null && target != "all" && target != "boss" && target != "main") {
            throw argError("There is no recipient \"$dest\".", "Send to \"all\", \"boss\", \"main\" or a slot letter. Call team_board to see the slots.")
        }
        val n = addNote(from, target, t)
        return "Note ${n.id} sent to $target."
    }

    /** The notes for [reader] (a slot letter or "main"). New ones by default, all of them with [all]; the oldest unread come first. */
    @Synchronized
    fun readNotes(reader: String, all: Boolean, limit: Int): String {
        val now = clock()
        val cursor = cursors[reader] ?: 0
        val mine = notes.filter { n -> (all || n.id > cursor) && (n.to == reader || (n.to == "all" && n.from != reader)) }
        if (mine.isEmpty()) return if (all) "No notes for you." else "No new notes for you."
        val max = limit.coerceIn(1, 50)
        val shown = if (all) mine.takeLast(max) else mine.take(max)
        if (!all) cursors[reader] = shown.last().id
        val sb = StringBuilder()
        for (n in shown) sb.append("#").append(n.id).append(" ").append(n.from).append(" to ").append(n.to).append(" (").append(ago(n.at, now)).append("): ").append(n.text).append("\n")
        if (!all && mine.size > shown.size) sb.append("${mine.size - shown.size} more notes are waiting. Call read_notes again.\n")
        return sb.toString().trimEnd()
    }

    /** The newest notes first, for the screen. */
    @Synchronized
    fun recentNotes(max: Int): List<McpNote> = notes.takeLast(max).reversed()

    // ------------------------------------------------------------------------------------------------ the board: tasks

    private fun key(title: String) = title.trim().lowercase().replace(Regex("\\s+"), " ").take(60)

    private fun slotOrName(who: String): String {
        val w = who.trim()
        if (w.isEmpty()) return ""
        val slot = list.firstOrNull { it.id.equals(w, true) }
        if (slot != null) return slot.id
        if (w.equals("main", true)) return "main"
        throw argError("There is no slot \"$w\".", "Send a slot letter, \"main\" or leave it out. Call team_board to see the slots.")
    }

    private fun makeRoom() {
        if (tasks.size < MAX_TASKS) return
        val done = tasks.entries.firstOrNull { it.value.status == "done" }?.key
        if (done != null) { tasks.remove(done); return }
        conflict("The board holds $MAX_TASKS tasks and none is done.", "Finish or remove a task first (set_task done).")
    }

    @Synchronized
    fun addTask(by: String, title: String, forWho: String): String {
        val k = key(title)
        if (k.isEmpty()) throw argError("Missing \"name\".", "Send the name of the job, for example \"town\".")
        tasks[k]?.let { conflict("There is already a task \"${it.title}\".", "Use claim_task or set_task on it.") }
        val owner = slotOrName(forWho)
        makeRoom()
        tasks[k] = Task(title.trim().take(80), owner, "todo", clock(), "")
        return "Added task \"${title.trim().take(80)}\"" + (if (owner.isEmpty()) ". Anyone can claim it with claim_task." else " for $owner.")
    }

    /** A job is taken by the first call that reaches the phone. A claim with no update for [staleSeconds] seconds can be taken over. */
    @Synchronized
    fun claim(who: String, title: String): String {
        val k = key(title)
        if (k.isEmpty()) throw argError("Missing \"name\".", "Send the name of the job, for example \"town\".")
        val now = clock()
        val shown = title.trim().take(80)
        val t = tasks[k]
        if (t == null) {
            makeRoom()
            tasks[k] = Task(shown, who, "doing", now, "")
            return "Yours: \"$shown\". Nobody else can claim it until you call set_task with done, or until ${staleText()} pass with no update from you."
        }
        if (t.owner == who) {
            if (t.status == "done") return "You already finished \"${t.title}\"."
            val fresh = t.status == "todo"
            t.status = "doing"
            t.at = now
            return if (fresh) "Yours: \"${t.title}\". It was given to you." else "Still yours: \"${t.title}\"."
        }
        if (t.status == "done") conflict("\"${t.title}\" is already done by ${t.owner}.", "Pick another job. Call team_board to see the tasks.")
        if (t.owner.isEmpty()) {
            t.owner = who; t.status = "doing"; t.at = now
            return "Yours: \"${t.title}\"."
        }
        if (t.status == "todo") conflict("\"${t.title}\" is assigned to ${t.owner}.", "Pick another job, or send a note to ${t.owner} with post_note.")
        if (now - t.at > staleSeconds * 1000L) {
            val before = t.owner
            t.owner = who; t.at = now
            addNote("system", before, "$who took over \"${t.title}\" because it had no update for ${staleText()}.")
            return "Yours now: \"${t.title}\". $before had it but sent no update for ${staleText()}."
        }
        conflict("${t.owner} is already doing \"${t.title}\" (last update ${ago(t.at, now)}).", "Pick another job, or send a note to ${t.owner} with post_note.")
    }

    /** The owner of a task (or an AI on the main link, which acts for the user) changes its state. */
    @Synchronized
    fun setTask(who: String, title: String, status: String, note: String): String {
        val k = key(title)
        val t = tasks[k] ?: throw McpError("E_NOT_FOUND", "There is no task \"${title.trim()}\".", "Call team_board for the task names, or claim_task to start one.")
        if (status != "todo" && status != "doing" && status != "done") throw argError("status must be todo, doing or done.", "Send one of those three words.")
        if (t.owner.isNotEmpty() && t.owner != who && who != "main") conflict("\"${t.title}\" belongs to ${t.owner}.", "Only ${t.owner} changes it. Send a note to ${t.owner} with post_note.")
        t.status = status
        if (status == "todo") t.owner = "" else if (t.owner.isEmpty()) t.owner = who
        t.at = clock()
        if (note.isNotBlank()) t.note = note.trim().take(200)
        if (status == "done") addNote(who, "all", "finished \"${t.title}\"" + (if (t.note.isEmpty()) "" else ": ${t.note}"))
        return "Task \"${t.title}\" is now $status."
    }

    @Synchronized
    fun taskList(): List<McpTaskInfo> {
        val now = clock()
        return tasks.values.map { McpTaskInfo(it.title, it.owner, it.status, it.at, it.note, isStale(it, now)) }
    }

    /** A claim that is being worked on and has had no update for [staleSeconds] seconds. */
    private fun isStale(t: Task, now: Long) = t.status == "doing" && t.owner.isNotEmpty() && now - t.at > staleSeconds * 1000L

    private fun staleText(): String = if (staleSeconds % 60 == 0) "${staleSeconds / 60} minutes" else "$staleSeconds seconds"

    /** The user sets the stale time (the page offers 5, 10, 20 and 30 minutes). It is kept between 1 and 60 minutes. */
    @Synchronized
    fun setStale(seconds: Int) {
        staleSeconds = seconds.coerceIn(MIN_STALE, MAX_STALE)
        save()
    }

    /** The user frees a task (the page's Release button): no owner, back to todo. The AI that had it is told by a note. False when there is no such task. */
    @Synchronized
    fun release(title: String): Boolean {
        val t = tasks[key(title)] ?: return false
        val before = t.owner
        t.owner = ""
        t.status = "todo"
        t.at = clock()
        if (before.isNotEmpty() && before != "main") addNote("boss", before, "The user released \"${t.title}\". It is free again, stop work on it.")
        return true
    }

    /** The user gives a task to a slot (the page's Reassign button). False when there is no such task or slot. */
    @Synchronized
    fun reassign(title: String, to: String): Boolean {
        val t = tasks[key(title)] ?: return false
        val slot = find(to) ?: return false
        val before = t.owner
        t.owner = slot.id
        t.status = "todo"
        t.at = clock()
        if (before.isNotEmpty() && before != slot.id && before != "main") addNote("boss", before, "The user gave \"${t.title}\" to ${slot.id}. Stop work on it.")
        addNote("boss", slot.id, "The user gave you \"${t.title}\". Call claim_task to start it.")
        return true
    }

    @Synchronized
    fun clearBoard() {
        notes.clear(); tasks.clear(); cursors.clear()
    }

    /** The answer of team_board for [me] (a slot letter, or "main" for the main link). */
    @Synchronized
    fun boardText(me: String): String {
        val now = clock()
        val sb = StringBuilder()
        val mine = find(me)
        sb.append(if (mine != null) "You are slot ${mine.label}." else "You are on the main link (full access).").append("\n")
        if (list.isEmpty()) sb.append("No team slots yet. The user makes them on the MCP page.\n") else {
            sb.append("Slots:\n")
            for (s in list) {
                val state = when {
                    s.paused -> "paused"
                    s.state == ACCEPTED -> "accepted"
                    s.state == PENDING -> "waiting for the user to accept"
                    else -> "no AI connected yet"
                }
                sb.append("- ").append(s.label).append(": ").append(state).append(", ")
                    .append(if (s.perms.isEmpty()) "read only" else "can write " + s.perms.joinToString(", "))
                    .append(if (s.lastSeen > 0L) ", seen " + ago(s.lastSeen, now) else "").append("\n")
            }
        }
        if (tasks.isEmpty()) sb.append("No tasks.\n") else {
            sb.append("Tasks:\n")
            for (t in tasks.values) {
                sb.append("- ").append(t.title).append(": ").append(t.status)
                if (t.owner.isNotEmpty()) sb.append(", ").append(t.owner)
                sb.append(", ").append(ago(t.at, now))
                if (isStale(t, now)) sb.append(", STALE: claim_task takes it over")
                if (t.note.isNotEmpty()) sb.append(", ").append(t.note)
                sb.append("\n")
            }
        }
        val cursor = cursors[me] ?: 0
        val fresh = notes.count { n -> n.id > cursor && (n.to == me || (n.to == "all" && n.from != me)) }
        sb.append(if (fresh == 0) "No new notes for you." else "$fresh new notes for you. Call read_notes.")
        return sb.toString()
    }
}
