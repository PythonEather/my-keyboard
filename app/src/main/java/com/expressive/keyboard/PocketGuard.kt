package com.expressive.keyboard

import org.json.JSONObject
import java.io.File
import java.security.MessageDigest

/* 12.2.1 beta 46: AI workspaces and Pocket Guard. An AI edits a copy of a project; only the person merges it. No Android classes. */

private fun safeDir(root: File, id: String): File {
    val name = id.replace(Regex("[^A-Za-z0-9._-]"), "_")
    return File(root, if (name.isBlank() || name == "." || name == "..") "plugin" else name)
}

/** Written beside the file and renamed over it, so a kill in the middle leaves the old file whole. */
private fun putSafe(file: File, text: String) {
    file.parentFile?.mkdirs()
    val part = File(file.parentFile, file.name + ".part")
    part.writeText(text)
    if (!part.renameTo(file)) {
        file.delete()
        check(part.renameTo(file)) { "Could not save ${file.name}" }
    }
}

private fun fingerprint(text: String): String =
    MessageDigest.getInstance("SHA-256").digest(text.removePrefix("\uFEFF").trim().toByteArray(Charsets.UTF_8))
        .joinToString("") { "%02x".format(it) }

/**
 * At most [KEEP] older versions of each project. The newest version the person marked with "This works" is never the one removed.
 * No MCP tool reads this.
 */
class PocketGuard(private val root: File) {
    class Copy(val file: File, val at: Long, val works: Boolean)

    private fun dir(id: String) = safeDir(root, id)

    /** Newest first. */
    fun copies(id: String): List<Copy> =
        dir(id).listFiles().orEmpty().mapNotNull { f ->
            if (!f.name.endsWith(".txt")) return@mapNotNull null
            val works = f.name.endsWith(".works.txt")
            val at = f.name.removeSuffix(".txt").removeSuffix(".works").toLongOrNull() ?: return@mapNotNull null
            Copy(f, at, works)
        }.sortedByDescending { it.at }

    fun markWorks(id: String, current: String) = putSafe(File(dir(id), "works.mark"), fingerprint(current))

    fun isMarked(id: String, current: String): Boolean =
        File(dir(id), "works.mark").let { it.exists() && it.readText() == fingerprint(current) }

    /** Call before [current] is replaced. */
    fun keep(id: String, current: String) {
        if (current.isBlank()) return
        val works = isMarked(id, current)
        val newest = copies(id).firstOrNull()
        if (newest != null && sameText(newest.file, current)) {
            if (works && !newest.works) newest.file.renameTo(File(dir(id), "%013d.works.txt".format(newest.at)))
            return
        }
        val at = maxOf(System.currentTimeMillis(), (newest?.at ?: 0L) + 1L)
        putSafe(File(dir(id), (if (works) "%013d.works.txt" else "%013d.txt").format(at)), current)
        trim(id)
    }

    private fun trim(id: String) {
        var list = copies(id)
        while (list.size > KEEP) {
            val good = list.firstOrNull { it.works }
            val gone = list.last { it.file != good?.file }
            if (!gone.file.delete()) return
            list = copies(id)
        }
    }

    /** Remembers that [installed] came from a merge and has not started yet. */
    fun setUnproven(id: String, installed: String) = putSafe(File(dir(id), "unproven.mark"), fingerprint(installed))

    fun isUnproven(id: String, installed: String): Boolean =
        File(dir(id), "unproven.mark").let { it.exists() && it.readText() == fingerprint(installed) }

    fun hasUnproven(id: String): Boolean = File(dir(id), "unproven.mark").exists()

    fun clearUnproven(id: String) {
        File(dir(id), "unproven.mark").delete()
    }

    companion object {
        const val KEEP = 2
    }
}

/** One workspace for each project, shared by the person and the AI, plus helper scripts and waiting requests. */
class Workspaces(private val root: File) {
    private fun dir(id: String) = safeDir(root, id)
    private fun work(id: String) = File(dir(id), "work.txt")
    private fun base(id: String) = File(dir(id), "base.txt")
    private val history = PluginSnapshots(File(root, ".history"), 10)

    fun has(id: String): Boolean = work(id).exists()

    /** Bytes of the workspace copy, 0 when there is none. */
    fun size(id: String): Long = work(id).length()

    /** When the workspace copy was last written, 0 when there is none. */
    fun stamp(id: String): Long = work(id).lastModified()

    fun text(id: String): String? = work(id).let { if (it.exists()) it.readText() else null }

    fun open(id: String, current: String) {
        if (has(id)) return
        putSafe(base(id), current)
        putSafe(work(id), current)
    }

    fun save(id: String, next: String) {
        history.saveFile(id, work(id))
        putSafe(work(id), next)
    }

    fun undo(id: String): Boolean {
        val last = history.list(id).firstOrNull() ?: return false
        putSafe(work(id), last.file.readText())
        last.file.delete()
        return true
    }

    /** True when the project changed after the workspace was made, so a merge would overwrite that change. */
    fun changedSince(id: String, current: String): Boolean =
        base(id).let { it.exists() && fingerprint(it.readText()) != fingerprint(current) }

    /** Removes the copy of the project. Helper scripts stay. */
    fun discard(id: String) {
        work(id).delete()
        base(id).delete()
        history.clear(id)
        answered(id, MERGE)
    }

    fun tools(id: String): List<String> =
        File(dir(id), "tools").listFiles().orEmpty().filter { it.isFile && !it.name.endsWith(".part") }.map { it.name }.sorted()

    fun tool(id: String, name: String): String? =
        if (name in tools(id)) File(File(dir(id), "tools"), name).readText() else null

    /** Null when saved, else why not. */
    fun saveTool(id: String, name: String, text: String): String? {
        if (!TOOL_NAME.matches(name) || name.endsWith(".part")) return "A name is 1 to 60 letters, digits, _ . or - and does not start with a dot."
        if (text.length > 200_000) return "A helper script is at most 200000 characters."
        if (name !in tools(id) && tools(id).size >= 30) return "A workspace holds at most 30 helper scripts."
        putSafe(File(File(dir(id), "tools"), name), text)
        return null
    }

    private fun request(id: String, kind: String) = File(dir(id), "$kind.request")

    /** False when one of this kind is already waiting. */
    fun ask(id: String, kind: String, why: String, agent: String): Boolean {
        if (request(id, kind).exists()) return false
        putSafe(request(id, kind), JSONObject().put("why", why.take(500)).put("agent", agent.take(40)).toString())
        return true
    }

    fun pending(id: String, kind: String): JSONObject? =
        request(id, kind).let { f -> if (f.exists()) runCatching { JSONObject(f.readText()) }.getOrNull() else null }

    fun answered(id: String, kind: String) {
        request(id, kind).delete()
    }

    companion object {
        const val MERGE = "merge"
        const val RESTORE = "restore"
        private val TOOL_NAME = Regex("[A-Za-z0-9_-][A-Za-z0-9_.-]{0,59}")
    }
}

/** One change at a time, a short log of the changes, and the AI connections that were cut. */
object McpGate {
    class Job(val tool: String, val agent: String, val started: Long) {
        var state = "running"
        var ended = 0L
    }

    private val jobs = ArrayList<Job>()
    private var running: Job? = null
    private val blocked = LinkedHashMap<String, String>()

    @Synchronized fun begin(tool: String, agent: String): Job? {
        if (running != null) return null
        val job = Job(tool, agent, System.currentTimeMillis())
        running = job
        jobs.add(job)
        while (jobs.size > 10) jobs.removeAt(0)
        return job
    }

    @Synchronized fun end(job: Job, worked: Boolean) {
        job.state = if (worked) "done" else "failed"
        job.ended = System.currentTimeMillis()
        if (running === job) running = null
    }

    @Synchronized fun summary(now: Long = System.currentTimeMillis()): String =
        if (jobs.isEmpty()) "No change was made since the app started."
        else jobs.asReversed().joinToString("\n") { j ->
            j.tool + " by " + j.agent + ": " + j.state + ", " + ((if (j.ended > 0L) j.ended else now) - j.started) / 1000L + " s, started " + (now - j.started) / 1000L + " s ago"
        }

    @Synchronized fun block(agent: String, why: String) {
        blocked[agent] = why
    }

    @Synchronized fun blockedReason(agent: String): String? = blocked[agent]
    @Synchronized fun blockedList(): List<Pair<String, String>> = blocked.map { it.key to it.value }
    @Synchronized fun release(agent: String) {
        blocked.remove(agent)
        crashes.remove(agent)
        failed.removeAll { it.startsWith(agent + "\n") }
    }

    private val crashes = HashMap<String, Int>()
    private val failed = HashSet<String>()

    fun callKey(agent: String, tool: String, args: String): String = agent + "\n" + tool + "\n" + args.length + "\n" + args.hashCode()

    @Synchronized fun crashedBefore(key: String): Boolean = key in failed

    /** Records an out of memory crash. True when it is the second one and the connection is now cut. */
    @Synchronized fun crashed(agent: String, key: String, tool: String): Boolean {
        failed.add(key)
        val n = (crashes[agent] ?: 0) + 1
        crashes[agent] = n
        if (n < 2) return false
        blocked[agent] = "$tool ran out of memory (second time)"
        return true
    }

    /** A first guess, not measured: a save holds about this many times the project in memory. */
    const val SAVE_COPIES = 6L

    fun fits(projectBytes: Long, freeBytes: Long): Boolean = projectBytes * SAVE_COPIES <= freeBytes

    /** A rough guess: a change holds several copies of its text in memory at once. */
    fun tooBig(chars: Int, freeBytes: Long): Boolean = chars > 500_000 && chars * 12L > freeBytes

    fun freeMemory(): Long = Runtime.getRuntime().let { it.maxMemory() - (it.totalMemory() - it.freeMemory()) }

    /** The most triangles one imported model may have on this phone. */
    fun triangleLimit(): Long = (Runtime.getRuntime().maxMemory() / 1024L).coerceIn(150_000L, 1_000_000L)
}

/** A second project made from a workspace so the person can play it before a merge. An AI does not see it. */
object TestCopy {
    private const val SUFFIX = ".testcopy"

    fun isOne(id: String): Boolean = id.endsWith(SUFFIX)

    fun idOf(id: String): String = id.take(64 - SUFFIX.length) + SUFFIX

    /** The project a test copy was made from; any other id as it is. */
    fun realOf(id: String): String = id.removeSuffix(SUFFIX)

    fun of(stored: String, id: String): String {
        val o = JSONObject(stored.removePrefix("\uFEFF").trim())
        return o.put("id", idOf(id)).put("name", o.optString("name", id) + " (test)").toString()
    }
}

/** What an AI reads and writes: the workspace when there is one, the installed project when there is none. */
internal class WorkspaceWriter(private val real: StudioWriter, private val spaces: Workspaces) : StudioWriter {
    override val desk: Workspaces get() = spaces
    override fun allowed() = real.allowed()
    override fun current(project: String): String? = if (TestCopy.isOne(project)) null else real.stored(project)
    override fun exists(project: String): Boolean = !TestCopy.isOne(project) && real.exists(project)
    override fun size(project: String): Long = if (TestCopy.isOne(project)) 0L else spaces.size(project).takeIf { it > 0L } ?: real.size(project)
    // The installed project is loaded only when there is no workspace copy.
    override fun stored(project: String): String? = if (!exists(project)) null else spaces.text(project) ?: real.stored(project)
    override fun validate(stored: String) = real.validate(stored)
    override fun save(project: String, old: String, new: String) {
        if (!spaces.has(project)) spaces.open(project, real.stored(project) ?: old)
        spaces.save(project, new)
    }
    override fun undo(project: String): Boolean = spaces.undo(project)
    override fun setEnabled(project: String, on: Boolean) = real.setEnabled(project, on)
    override fun exportApk(project: String, name: String?, appId: String?, version: String?): String = real.exportApk(project, name, appId, version)
    override fun notice(project: String, text: String) = real.notice(project, text)
}

internal class WorkspaceCommands(private val real: StudioCommands, private val spaces: Workspaces) : StudioCommands by real {
    override fun projects(): List<StudioCommands.Project> = real.projects().filterNot { TestCopy.isOne(it.id) }

    override fun files(project: String): List<StudioCommands.FileEntry>? {
        if (TestCopy.isOne(project)) return null
        val installed = real.files(project) ?: return null
        val copy = spaces.text(project) ?: return installed
        return PluginPackage.list(copy).map {
            val kind = when (it.kind) {
                PluginPackage.Kind.MANIFEST -> "manifest"
                PluginPackage.Kind.MAIN -> "main"
                PluginPackage.Kind.TEXT -> "text"
                PluginPackage.Kind.BINARY -> "binary"
            }
            StudioCommands.FileEntry(it.path, kind, it.bytes)
        }
    }

    override fun readText(project: String, path: String): String? {
        if (TestCopy.isOne(project)) return null
        val copy = spaces.text(project) ?: return real.readText(project, path)
        return PluginPackage.read(copy, path)
    }
}
