package com.expressive.keyboard

import java.util.zip.CRC32

/*
 * 12.2.0 beta 24, PocketLight MCP: two AIs on one project.
 *
 * Tool calls already run one at a time (the writer is locked), so two AIs cannot corrupt a file. What went wrong was older: both read
 * main.lua, both sent the whole file with write_file, and the second one wiped the change of the first. Two fixes live here:
 *
 * - [version]: read_file prints the version of a file. write_file and replace_in_file take it back as if_version and refuse the write
 *   when the file changed since.
 * - [lock]: one AI holds one file for a few minutes. A write by another AI is refused and names the holder.
 *
 * Both are kept in memory only, so a restart of the app clears them, and a lock ends by itself.
 *
 * No Android classes here, so it is unit-tested on a plain JVM.
 */
object McpFileLocks {
    const val DEFAULT_SECONDS = 300
    const val MAX_SECONDS = 900
    private const val MIN_SECONDS = 10
    private const val MAX_LOCKS = 64
    private const val MAX_CHANGES = 20

    private class Lock(val agent: String, val until: Long)
    private class Change(val project: String, val path: String, val agent: String, val version: String, val at: Long)

    private val locks = LinkedHashMap<String, Lock>()
    private val changes = ArrayDeque<Change>()

    /** Replaced in tests. */
    @Volatile var clock: () -> Long = { System.currentTimeMillis() }

    /** Eight hex digits that change when the text changes. */
    fun version(text: String): String {
        val c = CRC32()
        c.update(text.toByteArray(Charsets.UTF_8))
        return "%08x".format(c.value)
    }

    private fun norm(path: String) = path.replace('\\', '/').trimStart('/')
    private fun key(project: String, path: String) = project + "\u0000" + norm(path)
    private fun clean(agent: String) = agent.trim().take(40)
    private fun expire(now: Long) { locks.values.removeAll { it.until <= now } }
    private fun left(l: Lock, now: Long): Int = ((l.until - now + 999) / 1000).toInt()
    private fun ago(at: Long, now: Long): String { val s = ((now - at) / 1000).coerceAtLeast(0); return if (s < 120) "${s}s ago" else "${s / 60} min ago" }
    private fun conflict(message: String, hint: String): Nothing = throw McpError("E_CONFLICT", message, hint)

    @Synchronized
    fun lock(project: String, path: String, agent: String, seconds: Int): String {
        val now = clock()
        expire(now)
        val who = clean(agent)
        val k = key(project, path)
        val held = locks[k]
        if (held != null && held.agent != who) conflict("\"$path\" is locked by ${held.agent} for ${left(held, now)} more seconds.", "Work on another file, or ask ${held.agent} to call unlock_file. The lock ends by itself.")
        if (held == null && locks.size >= MAX_LOCKS) conflict("Too many files are locked ($MAX_LOCKS).", "Call unlock_file for files you no longer write.")
        val secs = seconds.coerceIn(MIN_SECONDS, MAX_SECONDS)
        locks[k] = Lock(who, now + secs * 1000L)
        return "$who holds \"$path\" in $project for $secs seconds. Send \"agent\": \"$who\" with every write to it. Call unlock_file when you are done."
    }

    @Synchronized
    fun unlock(project: String, path: String, agent: String): String {
        val now = clock()
        expire(now)
        val k = key(project, path)
        val held = locks[k] ?: return "\"$path\" had no lock."
        if (held.agent != clean(agent)) conflict("\"$path\" is locked by ${held.agent}, not by you.", "Only the holder unlocks it. The lock ends by itself in ${left(held, now)} seconds.")
        locks.remove(k)
        return "Unlocked \"$path\" in $project."
    }

    /**
     * Called before a text file is written. [before] is the text of the file now, or null when the file is new.
     * Refuses when another AI holds the file, or when [ifVersion] is not empty and is not the version of [before].
     */
    @Synchronized
    fun guard(project: String, path: String, agent: String, ifVersion: String, before: String?) {
        val now = clock()
        expire(now)
        val held = locks[key(project, path)]
        if (held != null && held.agent != clean(agent)) {
            conflict("Not saved: \"$path\" is locked by ${held.agent} for ${left(held, now)} more seconds.", "Work on another file, or wait. If you are ${held.agent}, send \"agent\": \"${held.agent}\" with the write.")
        }
        val want = ifVersion.trim()
        if (want.isEmpty()) return
        if (before == null) conflict("Not saved: \"$path\" does not exist now, so version $want is out of date.", "Call list_files, then read the file again.")
        val have = version(before)
        if (have == want) return
        val last = changes.firstOrNull { it.project == project && norm(it.path) == norm(path) }
        val who = last?.let { ", last written by ${it.agent.ifEmpty { "an AI with no name" }} ${ago(it.at, now)}" }.orEmpty()
        conflict("Not saved: \"$path\" changed since you read it (you have version $want, now it is $have$who).", "Read the file again with read_file, put your change into the new text and send again. replace_in_file avoids this for small edits.")
    }

    /** Called after a text file was written. */
    @Synchronized
    fun note(project: String, path: String, agent: String, version: String) {
        changes.addFirst(Change(project, path, clean(agent), version, clock()))
        while (changes.size > MAX_CHANGES) changes.removeLast()
    }

    /** The locks of a project and its last changes; [path] (may be empty) narrows both to one file. */
    @Synchronized
    fun summary(project: String, path: String): String {
        val now = clock()
        expire(now)
        val sb = StringBuilder()
        val mine = locks.entries.filter { it.key.startsWith(project + "\u0000") && (path.isEmpty() || it.key.substringAfter('\u0000') == norm(path)) }
        if (mine.isEmpty()) sb.append("No file is locked in $project.") else {
            sb.append("Locks in $project:")
            for (e in mine) sb.append("\n- ").append(e.key.substringAfter('\u0000')).append(": ").append(e.value.agent).append(", ").append(left(e.value, now)).append(" s left")
        }
        val recent = changes.filter { it.project == project && (path.isEmpty() || norm(it.path) == norm(path)) }.take(10)
        if (recent.isEmpty()) sb.append("\nNo file was written over MCP since the app started.") else {
            sb.append("\nLast changes over MCP, newest first:")
            for (c in recent) sb.append("\n- ").append(c.path).append(": version ").append(c.version).append(", ").append(c.agent.ifEmpty { "no agent name" }).append(", ").append(ago(c.at, now))
        }
        return sb.toString()
    }

    @Synchronized
    fun clear() { locks.clear(); changes.clear() }
}
