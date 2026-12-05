package com.expressive.keyboard

import android.content.Context
import android.os.SystemClock
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedQueue

/**
 * 12.1.0 beta 6: what the security chip and shield show, and what is remembered for them.
 *
 * It only reminds. It keeps permission names, counts, times and internet host names, never the text a plugin read or sent.
 * The rules are in [SecurityLogic].
 */
internal object PluginWatch {
    /** One small notice: [danger] ones are red and shake. [perm] picks the icon. */
    class Chip(val pluginId: String, val perm: String, val text: String, val danger: Boolean)

    class LedgerRow(val plugin: String, val host: String, val summary: String)

    /** Kept apart from the main settings so that saving it never makes the keyboard re-read every setting. */
    private const val SEEN_FILE = "security_seen_v1"
    private const val SEEN_KEY = "seen"

    /** The toolbar shield: 0 quiet, 1 a plugin is using something, 2 danger. */
    val shield = mutableIntStateOf(0)

    /** Goes up each time a danger reminder starts; the shield and the chip shake for two seconds when it changes. */
    val dangerEpoch = mutableIntStateOf(0)

    /** The list of plugins and what they did, opened from the chip or the shield. */
    val detailsOpen = mutableStateOf(false)

    @Volatile
    var chipsEnabled = true

    private val pending = ConcurrentLinkedQueue<Chip>()
    private val mutedUntil = ConcurrentHashMap<String, Long>()

    /** When the last danger reminder began, per plugin (main thread only). Removed when the danger ends. */
    private val dangerAt = HashMap<String, Long>()

    /** Per plugin and address: requests, bytes sent, bytes received, since the keyboard started. */
    private val ledger = ConcurrentHashMap<String, ConcurrentHashMap<String, LongArray>>()

    private var seen: LinkedHashMap<String, SecurityLogic.Seen>? = null
    private var seenLoaded = false

    private fun file(ctx: Context) = ctx.applicationContext.getSharedPreferences(SEEN_FILE, Context.MODE_PRIVATE)

    /** The saved record, or null when none was ever saved (the first run of this system). */
    @Synchronized
    private fun load(ctx: Context): LinkedHashMap<String, SecurityLogic.Seen>? {
        if (!seenLoaded) {
            val sp = file(ctx)
            seen = if (sp.contains(SEEN_KEY)) LinkedHashMap(SecurityLogic.decode(sp.getString(SEEN_KEY, "") ?: "")) else null
            seenLoaded = true
        }
        return seen
    }

    @Synchronized
    private fun store(ctx: Context, map: LinkedHashMap<String, SecurityLogic.Seen>) {
        seen = map
        seenLoaded = true
        file(ctx).edit().putString(SEEN_KEY, SecurityLogic.encode(map)).apply()
    }

    private fun enqueue(c: Chip) {
        if (pending.size < 6 && pending.none { it.text == c.text }) pending.add(c)
    }

    fun nextChip(): Chip? = pending.poll()

    fun mute(pluginId: String) {
        mutedUntil[pluginId] = SystemClock.elapsedRealtime() + SecurityLogic.MUTE_MS
    }

    /**
     * Looks at every plugin with sensitive access: decides which chips to queue, starts danger reminders, lights the shield.
     * Called every two seconds from the keyboard screen, on the main thread.
     */
    fun poll(ctx: Context, uses: List<SensitiveUse>, trusted: Set<String>, chipOn: Boolean) {
        chipsEnabled = chipOn
        val now = SystemClock.elapsedRealtime()
        val byId = PluginRepository.plugins.associateBy { it.id }
        var anyLive = false
        var anyDanger = false
        synchronized(this) {
            val loaded = load(ctx)
            val silent = loaded == null
            val map = loaded ?: LinkedHashMap()
            var changed = false
            if (silent) {
                // First run of this system: what the user already has counts as known, so an update does not start with a pile of chips.
                for (u in uses) {
                    map[u.id] = SecurityLogic.baseline(byId[u.id]?.version ?: "", u.perms.filter { it in PluginSafety.SENSITIVE }.toSet())
                }
                changed = true
            }
            val ids = HashSet<String>()
            for (u in uses) {
                ids += u.id
                val p = byId[u.id]
                val version = p?.version ?: ""
                val builtIn = p?.builtIn == true
                val prev = map[u.id]
                val isTrusted = u.id in trusted
                if (u.live.isNotEmpty()) anyLive = true
                val dangerNow = SecurityLogic.dangerous(u.perms, u.live)
                var dangerShown = false
                if (!dangerNow) {
                    dangerAt.remove(u.id)
                } else if (!isTrusted) {
                    anyDanger = true
                    if (SecurityLogic.dangerDue(true, dangerAt[u.id] ?: 0L, now, mutedUntil[u.id] ?: 0L)) {
                        dangerAt[u.id] = now
                        dangerEpoch.intValue = dangerEpoch.intValue + 1
                        dangerShown = true
                        if (chipOn) {
                            enqueue(Chip(u.id, SecurityLogic.primary(u.live), u.name + " · " + tr(SecurityLogic.dangerPhrase(u.live)), true))
                        }
                    }
                }
                if (!silent && !dangerShown && chipOn && !isTrusted) {
                    val reason = SecurityLogic.reason(prev, version, builtIn, u.live)
                    if (reason != null) {
                        val perm = SecurityLogic.primary(reason.perms)
                        val what = tr(SecurityLogic.phrase(perm))
                        val text = if (reason.kind == SecurityLogic.Kind.UPDATED) u.name + " · " + tr("updated") + ", " + what else u.name + " · " + what
                        enqueue(Chip(u.id, perm, text, false))
                    }
                }
                val next = SecurityLogic.after(map[u.id], version, builtIn, u.live)
                if (next != map[u.id]) {
                    map[u.id] = next
                    changed = true
                }
            }
            dangerAt.keys.retainAll(ids)
            if (changed) store(ctx, map)
        }
        val s = SecurityLogic.shieldState(anyLive, anyDanger)
        if (shield.intValue != s) shield.intValue = s
    }

    /**
     * A plugin is about to contact [host]. The first time, the address is remembered and a chip is queued.
     * Nothing is recorded until the first look in [poll] has set the baseline.
     */
    fun noteHost(ctx: Context, p: KeyboardPlugin, host: String) {
        if (host.isBlank()) return
        synchronized(this) {
            val map = load(ctx) ?: return
            val prev = map[p.id]
            if (!SecurityLogic.isNewHost(prev, host)) return
            map[p.id] = SecurityLogic.withHost(prev, p.version, host)
            store(ctx, map)
        }
        if (chipsEnabled) enqueue(Chip(p.id, "network", p.name + " · " + tr("new address") + " " + host, false))
    }

    /** One finished request: counts and sizes only. */
    fun traffic(pluginId: String, host: String, sent: Long, received: Long) {
        if (host.isBlank()) return
        val a = ledger.getOrPut(pluginId) { ConcurrentHashMap() }.getOrPut(host) { LongArray(3) }
        synchronized(a) {
            a[0] += 1L
            a[1] += sent
            a[2] += received
        }
    }

    /** The internet ledger for Diagnostics: addresses each plugin contacted, with amounts for this run. */
    fun ledgerRows(ctx: Context): List<LedgerRow> {
        val names = PluginRepository.plugins.associate { it.id to it.name }
        val map: Map<String, SecurityLogic.Seen> = synchronized(this) { load(ctx) } ?: emptyMap()
        val ids = LinkedHashSet<String>()
        ids += map.keys
        ids += ledger.keys
        val out = ArrayList<LedgerRow>()
        for (id in ids) {
            val hosts = LinkedHashSet<String>()
            map[id]?.hosts?.let { hosts += it }
            ledger[id]?.keys?.let { hosts += it }
            for (h in hosts) {
                val a = ledger[id]?.get(h)
                val summary = if (a == null) {
                    tr("known address, not used since the keyboard started")
                } else {
                    synchronized(a) {
                        a[0].toString() + " " + tr(if (a[0] == 1L) "request" else "requests") + " · " +
                            tr("sent") + " ~" + SecurityLogic.size(a[1]) + " · " + tr("received") + " ~" + SecurityLogic.size(a[2])
                    }
                }
                out += LedgerRow(names[id] ?: id, h, summary)
            }
        }
        return out
    }
}
