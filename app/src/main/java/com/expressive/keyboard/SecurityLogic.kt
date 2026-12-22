package com.expressive.keyboard

/**
 * 12.1.0 beta 6: the rules behind the security chip and shield, kept free of Android types so they run in a plain unit test.
 *
 * The system only REMINDS. Nothing here blocks, switches off or reads the content of anything: it works from permission names,
 * counts, times and internet host names.
 */
internal object SecurityLogic {
    /** How long "Mute 1h" silences the danger chip of one plugin. */
    const val MUTE_MS = 60L * 60_000L

    /** While a danger goes on, the red chip comes back this often (the first one is immediate). */
    const val DANGER_REPEAT_MS = 15L * 60_000L

    /** Internet addresses remembered per plugin; the oldest are forgotten first. */
    const val MAX_HOSTS = 24

    /** What was already shown to the user about one plugin. */
    data class Seen(val version: String, val perms: Set<String>, val hosts: Set<String>)

    enum class Kind { FIRST, UPDATED, NEW_PERM }

    data class Reason(val kind: Kind, val perms: Set<String>)

    /** Order in which one permission is picked to name a chip when several are in use. */
    private val ORDER = listOf("microphone", "read_text", "clipboard", "media", "notifications", "sensors", "app_info")

    fun primary(perms: Set<String>): String = ORDER.firstOrNull { it in perms } ?: perms.firstOrNull() ?: ""

    /** Why a plain chip should appear for a plugin that is using [live] now, or null when nothing is new. */
    fun reason(prev: Seen?, version: String, builtIn: Boolean, live: Set<String>): Reason? {
        if (live.isEmpty()) return null
        if (prev == null) return Reason(Kind.FIRST, live)
        // built-in plugins change with the app itself, so an update of them is not news
        if (!builtIn && prev.version != version) return Reason(Kind.UPDATED, live)
        val fresh = live - prev.perms
        return if (fresh.isNotEmpty()) Reason(Kind.NEW_PERM, fresh) else null
    }

    /**
     * What is remembered once the plugin was looked at. A new version is remembered only when the plugin uses something
     * (so the "updated" chip is not lost), except for built-in plugins, which follow the app.
     */
    fun after(prev: Seen?, version: String, builtIn: Boolean, live: Set<String>): Seen {
        if (live.isEmpty()) {
            return when {
                prev == null -> Seen(version, emptySet(), emptySet())
                builtIn && prev.version != version -> prev.copy(version = version)
                else -> prev
            }
        }
        return Seen(version, (prev?.perms ?: emptySet()) + live, prev?.hosts ?: emptySet())
    }

    /** The first look at an existing install: everything the plugin declares counts as already known, so an update does not flood the user. */
    fun baseline(version: String, declared: Set<String>): Seen = Seen(version, declared, emptySet())

    fun isNewHost(prev: Seen?, host: String): Boolean = host !in (prev?.hosts ?: emptySet())

    fun withHost(prev: Seen?, version: String, host: String): Seen {
        val hosts = LinkedHashSet(prev?.hosts ?: emptySet())
        hosts.remove(host)
        hosts.add(host)
        while (hosts.size > MAX_HOSTS) hosts.remove(hosts.first())
        return Seen(prev?.version ?: version, prev?.perms ?: emptySet(), hosts)
    }

    /** The cases that count as danger: the microphone, or text, clipboard or media together with internet access. */
    fun dangerous(perms: Set<String>, live: Set<String>): Boolean =
        "microphone" in live || ("network" in perms && live.any { it == "read_text" || it == "clipboard" || it == "media" || it == "notifications" })

    /**
     * Whether a danger reminder (red chip and a short shake) starts now.
     * [lastShownAt] is 0 when none was shown for this danger yet, [mutedUntil] 0 when not muted. Times are one clock, in ms.
     */
    fun dangerDue(dangerNow: Boolean, lastShownAt: Long, now: Long, mutedUntil: Long): Boolean =
        dangerNow && now >= mutedUntil && (lastShownAt == 0L || now - lastShownAt >= DANGER_REPEAT_MS)

    /** The shield: 0 quiet, 1 a plugin is using something, 2 danger. A trusted plugin never makes it red but still lights it. */
    fun shieldState(anyLive: Boolean, anyUntrustedDanger: Boolean): Int = if (anyUntrustedDanger) 2 else if (anyLive) 1 else 0

    // ---- words (English here; the screens pass them through tr())

    fun phrase(perm: String): String = when (perm) {
        "read_text" -> "reading text"
        "clipboard" -> "reading clipboard"
        "microphone" -> "mic live"
        "sensors" -> "reading motion"
        "media" -> "reading now playing"
        "notifications" -> "seeing notifications"
        "app_info" -> "seeing current app"
        else -> perm
    }

    /** The danger wording: "mic live", or what is read plus "and online". */
    fun dangerPhrase(live: Set<String>): String {
        if ("microphone" in live) return phrase("microphone")
        val p = ORDER.firstOrNull { it in live && it != "sensors" && it != "app_info" } ?: return phrase(primary(live))
        return phrase(p) + " + internet"
    }

    fun countVerb(perm: String): String = when (perm) {
        "read_text" -> "read typed text"
        "clipboard" -> "read the clipboard"
        "microphone" -> "used the microphone"
        "sensors" -> "read motion sensors"
        "media" -> "read now playing"
        "notifications" -> "saw a notification"
        "app_info" -> "saw the current app"
        else -> perm
    }

    /** "12 KB", "1.4 MB": amounts of data, rounded. */
    fun size(bytes: Long): String = when {
        bytes < 1024L -> "$bytes B"
        bytes < 1024L * 1024L -> "${bytes / 1024L} KB"
        else -> "${(bytes * 10L / (1024L * 1024L)) / 10.0} MB"
    }

    // ---- what is remembered between runs: one line per plugin, `id TAB version TAB perm,perm TAB host,host`

    private fun clean(s: String) = s.replace('\t', ' ').replace('\n', ' ').replace('\r', ' ')

    fun encode(map: Map<String, Seen>): String = map.entries.joinToString("\n") { (id, s) ->
        clean(id) + "\t" + clean(s.version) + "\t" + s.perms.joinToString(",") { clean(it).replace(',', ' ') } + "\t" +
            s.hosts.joinToString(",") { clean(it).replace(',', ' ') }
    }

    fun decode(text: String): Map<String, Seen> {
        val out = LinkedHashMap<String, Seen>()
        for (line in text.split('\n')) {
            if (line.isBlank()) continue
            val f = line.split('\t')
            if (f.size < 4 || f[0].isBlank()) continue
            out[f[0]] = Seen(f[1], f[2].split(',').filter { it.isNotBlank() }.toSet(), f[3].split(',').filter { it.isNotBlank() }.toSet())
        }
        return out
    }
}
