package com.expressive.keyboard

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.widget.Toast
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * 12.1.0 beta 5, the decision part of the part guard (pure logic, see PartGuardTest). One failing part (the GL layers, physics, the
 * plugin microphone, the word predictor, one plugin) is handled on its own and never takes the keyboard or its settings down with it:
 *  - 1st failure: the part is reloaded;
 *  - 2nd failure: it is reloaded in a lighter mode;
 *  - 3rd failure, or more than [BURST_MAX] failures within [BURST_MS]: it is switched off until the person turns it back on.
 * A part that runs without a failure for [FORGIVE_MS] starts again from zero.
 */
internal object PartGuardLogic {
    const val FORGIVE_MS = 24L * 60L * 60L * 1000L
    const val BURST_MS = 60_000L
    const val BURST_MAX = 3
    const val OFF_AT = 3

    enum class Action { RELOAD, RELOAD_LIGHT, SWITCH_OFF }

    data class State(val strikes: Int = 0, val lastAt: Long = 0L, val recent: List<Long> = emptyList()) {
        fun encode(): String = strikes.toString() + "," + lastAt + "," + recent.joinToString(";")

        companion object {
            fun decode(text: String?): State {
                if (text.isNullOrBlank()) return State()
                val parts = text.split(",")
                val strikes = parts.getOrNull(0)?.toIntOrNull() ?: return State()
                val last = parts.getOrNull(1)?.toLongOrNull() ?: 0L
                val recent = parts.getOrNull(2).orEmpty().split(";").mapNotNull { it.toLongOrNull() }
                return State(strikes.coerceAtLeast(0), last, recent)
            }
        }
    }

    data class Outcome(val action: Action, val state: State)

    /** The state with old failures forgiven: no failure for [FORGIVE_MS] means a clean start. */
    fun settled(state: State, now: Long): State =
        if (state.strikes > 0 && now - state.lastAt >= FORGIVE_MS) State() else state

    /** A failure happened at [now]: what to do, and the new state to keep. */
    fun fail(prev: State, now: Long): Outcome {
        val base = settled(prev, now)
        val recent = (base.recent + now).filter { now - it in 0..BURST_MS }
        val strikes = base.strikes + 1
        val action = when {
            recent.size > BURST_MAX -> Action.SWITCH_OFF
            strikes >= OFF_AT -> Action.SWITCH_OFF
            strikes == 2 -> Action.RELOAD_LIGHT
            else -> Action.RELOAD
        }
        return Outcome(action, State(strikes, now, recent))
    }

    /** Is the part on its lighter mode now (it failed twice and has not yet been forgiven). */
    fun light(state: State, now: Long): Boolean = settled(state, now).strikes >= 2
}

/** One row of the Diagnostics list of parts. */
internal data class PartInfo(val part: String, val label: String, val off: Boolean, val strikes: Int, val reason: String)

/**
 * 12.1.0 beta 5: keeps the failures of each part on disk, decides what happens next and tells the person when a part is switched off.
 * Parts: [GL], [PHYSICS], [AUDIO], [PREDICTOR] and one per plugin ([plugin]). Nothing here touches the keyboard settings.
 */
internal object PartGuard {
    private const val TAG = "PartGuard"
    private const val FILE = "v12_part_guard"
    private const val OFF = "off"
    private const val STATE_PREFIX = "s_"
    private const val WHY_PREFIX = "why_"

    const val GL = "gl"
    const val PHYSICS = "physics"
    const val AUDIO = "audio"
    const val PREDICTOR = "predictor"
    private const val PLUGIN = "plugin:"

    private val CORE = listOf(GL, PHYSICS, AUDIO, PREDICTOR)

    fun plugin(id: String): String = PLUGIN + id

    private val main = Handler(Looper.getMainLooper())
    private val lock = Any()
    @Volatile private var loaded = false
    @Volatile private var offNow: Set<String> = emptySet()

    /** The parts that are switched off, for screens (changes on the main thread). */
    var offParts by mutableStateOf<Set<String>>(emptySet())
        private set

    private fun sp(context: Context) = ProcPrefs.of(context, FILE)

    private fun ensureLoaded(context: Context) {
        if (loaded) return
        synchronized(lock) {
            if (loaded) return
            val set = runCatching { sp(context).getStringSet(OFF, emptySet())?.toSet() }.getOrNull() ?: emptySet()
            offNow = set
            loaded = true
            main.post { offParts = set }
        }
    }

    fun label(part: String): String = when {
        part == GL -> pg("3D and shader layers", "3D и шейдерные слои")
        part == PHYSICS -> pg("Physics", "Физика")
        part == AUDIO -> pg("Plugin microphone", "Микрофон для плагинов")
        part == PREDICTOR -> pg("Word predictor", "Подсказки слов")
        part.startsWith(PLUGIN) -> pg("Plugin ", "Плагин ") + part.removePrefix(PLUGIN)
        else -> part
    }

    @Volatile private var appContext: Context? = null

    /** Gives the guard the app context (the keyboard service and the plugin host do it once), so code without a context can ask [isOffNow] and call [failNow]. */
    fun attach(context: Context) {
        appContext = context.applicationContext
        ensureLoaded(context.applicationContext)
    }

    /** Like [isOff] for code that has no context: false until [attach] has been called. */
    fun isOffNow(part: String): Boolean = loaded && part in offNow

    /** Like [fail] for code that has no context: with none attached yet it just says to reload. */
    fun failNow(part: String, reason: String): PartGuardLogic.Action {
        val app = appContext ?: return PartGuardLogic.Action.RELOAD
        return fail(app, part, reason)
    }

    /** Cheap: a memory read after the first call. */
    fun isOff(context: Context, part: String): Boolean {
        ensureLoaded(context)
        return part in offNow
    }

    /** The part has failed twice and has not been forgiven yet: it should run in its lighter mode. */
    fun isLight(context: Context, part: String): Boolean {
        val state = runCatching { PartGuardLogic.State.decode(sp(context).getString(STATE_PREFIX + part, null)) }.getOrDefault(PartGuardLogic.State())
        return PartGuardLogic.light(state, System.currentTimeMillis())
    }

    /**
     * A part failed. Returns what the caller must do: reload it, reload it lighter, or leave it off (it is then already marked off and the
     * person has been told). Safe to call from any thread.
     */
    fun fail(context: Context, part: String, reason: String): PartGuardLogic.Action {
        val app = context.applicationContext
        ensureLoaded(app)
        val now = System.currentTimeMillis()
        val outcome = synchronized(lock) {
            val p = sp(app)
            val prev = PartGuardLogic.State.decode(p.getString(STATE_PREFIX + part, null))
            val out = PartGuardLogic.fail(prev, now)
            val e = p.edit().putString(STATE_PREFIX + part, out.state.encode()).putString(WHY_PREFIX + part, reason.take(200))
            if (out.action == PartGuardLogic.Action.SWITCH_OFF) {
                offNow = offNow + part
                e.putStringSet(OFF, offNow)
            }
            e.apply()
            out
        }
        Log.w(TAG, "$part failed (${outcome.state.strikes}): $reason -> ${outcome.action}")
        if (outcome.action == PartGuardLogic.Action.SWITCH_OFF) {
            val snapshot = offNow
            main.post {
                offParts = snapshot
                Toast.makeText(
                    app,
                    pg("${label(part)} was switched off after repeated failures. Turn it back on in Diagnostics.", "${label(part)} выключено после повторных сбоев. Включить снова можно в Диагностике."),
                    Toast.LENGTH_LONG
                ).show()
            }
            // a copy of everything before the part is left off, so nothing is lost if the person wants to go back
            if (!GameProc.isGame) AutoBackup.runAsync(app, "before-off")
        }
        return outcome.action
    }

    /** 12.3.0 beta 10: reads the file again after a game process may have written it. */
    fun reload(context: Context) {
        loaded = false
        ensureLoaded(context.applicationContext)
    }

    /** The person turned the part back on: it starts from a clean state. */
    fun turnBackOn(context: Context, part: String) {
        val app = context.applicationContext
        ensureLoaded(app)
        synchronized(lock) {
            offNow = offNow - part
            sp(app).edit().putStringSet(OFF, offNow).remove(STATE_PREFIX + part).remove(WHY_PREFIX + part).apply()
        }
        val snapshot = offNow
        main.post { offParts = snapshot }
    }

    /** The parts to show: the four core ones always, plus any plugin that has failed. */
    fun list(context: Context): List<PartInfo> {
        val app = context.applicationContext
        ensureLoaded(app)
        val p = sp(app)
        val now = System.currentTimeMillis()
        val known = LinkedHashSet<String>(CORE)
        for (k in p.all.keys) if (k.startsWith(STATE_PREFIX)) known += k.removePrefix(STATE_PREFIX)
        known += offNow
        return known.map { part ->
            val state = PartGuardLogic.settled(PartGuardLogic.State.decode(p.getString(STATE_PREFIX + part, null)), now)
            PartInfo(part, label(part), part in offNow, state.strikes, p.getString(WHY_PREFIX + part, "").orEmpty())
        }
    }
}

private fun pg(en: String, ru: String): String = if (I18n.lang == "ru") ru else en
