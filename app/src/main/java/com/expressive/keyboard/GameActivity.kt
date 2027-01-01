package com.expressive.keyboard

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.core.view.WindowCompat
import kotlin.math.roundToInt
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat

/**
 * 12.1.0 beta 24: what the keyboard service knows about the full-screen game screen that runs in its own Activity.
 * For JavaScript games the Activity lives in the keyboard's process and draws the objects that already exist (runtime, meshes,
 * textures). 12.3.0 beta 10: full-screen Lua games use LuaGameActivity in the ":game" process instead, which loads the plugin itself
 * (GameProcess.kt); this object then exists once in each process.
 */
internal object GameHost {
    private const val EXTRA_TURN = "turn"
    private const val EXTRA_ORIENT = "orient"
    private const val EXTRA_PICTURE = "picture"
    private const val EXTRA_GLTURN = "gl_turn"

    /** The game Activity is on screen (set in its onCreate). The service waits 1.5 s for this after it asked Android to start it. */
    @Volatile var attached = false

    /** The keyboard window is on screen (set by the service). While a game Activity is up the window is hidden by Android, and that must not close the game. */
    @Volatile var keyboardWindowShown = false

    /** The game screen has laid out its canvas, so KeyboardGeometry measures it (set by the Activity, cleared when it ends). */
    @Volatile var layerReady = false

    /** The size in dp the game canvas will have, for kb.keyboardSize() in the first moments, before the Activity has laid out (width, height). */
    @Volatile var expected: FloatArray? = null

    /** What the last full-screen plugin screen ran on, for the report: null until a full-screen screen was opened. */
    @Volatile var status: String? = null

    /** The last size of the game canvas, in dp, for the report ("800 x 360 dp"). Null until the Activity has laid out. */
    @Volatile var canvas: String? = null

    /** 12.1.0 beta 27: when launch() asked Android to start the Activity (elapsedRealtime), and what the last open cost, for the report. */
    @Volatile var launchAt = 0L
    @Volatile var openTimes: String? = null

    /** 12.1.0 beta 35: when the last game Activity was destroyed (elapsedRealtime), for [phaseNote]. */
    @Volatile var endedAt = 0L

    /**
     * 12.1.0 beta 35: a few words for a slow-frame line: the game screen is starting, is open, or was closed a moment ago. The beta 34 report had
     * key grid stalls of 216 to 550 ms and could not say if they came at a game's start or its end. Empty when no game screen is near.
     */
    fun phaseNote(): String {
        val now = SystemClock.elapsedRealtime()
        if (attached) return "game screen open " + ((now - launchAt) / 100) / 10.0 + " s"
        if (launchAt > endedAt && now - launchAt < 3000) return "game screen starting " + ((now - launchAt) / 100) / 10.0 + " s ago"
        if (endedAt > 0 && now - endedAt < 15000) return "game screen closed " + ((now - endedAt) / 100) / 10.0 + " s ago"
        return ""
    }

    /** 12.1.0 beta 30: which Activity class the last launch used (it carries the screen direction in its manifest entry), and what the last close cost, for the report. */
    @Volatile var kind = "plain"
    @Volatile var closeTimes: String? = null

    /** 12.1.0 beta 31: the turn (90 or -90) the app draws itself in the game screen that is up, 0 = none (the screen direction is Android's). Set when the Activity attaches. */
    @Volatile var pictureTurn = 0

    /** 12.1.0 beta 32: the same turn (90, -90) when the layers that fill the screen are drawn upright on a SurfaceView and turned by the last GL pass, else 0. */
    @Volatile var glTurn = 0

    /** What the last launch asked for as a picture turn, for the report. */
    @Volatile private var pictureAsked = 0
    @Volatile private var glAsked = 0

    /** 12.1.0 beta 31: the stretches where the main thread stood still during the last close (names of the calls), one report line each. Null until a close was traced. */
    @Volatile var closeStalls: String? = null

    private var current: Activity? = null
    private var launchId = 0

    /** Why a full-screen screen stays in the keyboard window; null = it may go to its own Activity. Pure, so it can be tested without a phone. */
    fun whyNot(enabled: Boolean, mode: String, keys: Boolean, sdk: Int): String? = when {
        mode != "fullscreen" -> "not a full-screen screen"
        !enabled -> "switch off"
        keys -> "the plugin asked for keys under the screen"
        sdk < 26 -> "Android below 8"
        else -> null
    }

    /** The screen direction of the Activity for the turn the plugin's display asked for (90: landscape, -90: the other landscape, 0: as the phone is held now). */
    fun orientationFor(turn: Int, orient: String?, heldLandscape: Boolean): Int? = when (orient) {
        // the game follows the phone: nothing is asked of Android, so nothing is turned
        "any" -> null
        // a request for the way the phone is held already is only a lock (no turn); the other way is a real turn
        "portrait" -> if (heldLandscape) ActivityInfo.SCREEN_ORIENTATION_PORTRAIT else ActivityInfo.SCREEN_ORIENTATION_LOCKED
        "landscape" -> if (heldLandscape) ActivityInfo.SCREEN_ORIENTATION_LOCKED else ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
        else -> orientationFor(turn)
    }

    /**
     * 12.1.0 beta 30: the Activity class for a screen direction. The direction is in the manifest entry of the class, so Android turns the screen
     * while it starts the Activity and the main thread never waits for it (requestedOrientation in onCreate was a blocking call to Android that
     * took 261 ms in a beta 28 report). Pure, so it can be tested without a phone.
     */
    fun kindFor(ask: Int?): String = when (ask) {
        null -> "plain"
        ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE -> "landscape"
        ActivityInfo.SCREEN_ORIENTATION_REVERSE_LANDSCAPE -> "reverse landscape"
        ActivityInfo.SCREEN_ORIENTATION_PORTRAIT -> "portrait"
        else -> "locked"
    }

    /**
     * 12.1.0 beta 31: the turn the app draws itself (90 or -90, 0 = none) when the switch "turn the picture in the GL pass" is on: a game that
     * wants a landscape direction on a phone held upright is drawn turned inside an upright screen, so Android is never asked to turn the display.
     * A phone already held sideways needs nothing. Pure, so it can be tested without a phone.
     */
    fun pictureTurnFor(ask: Int?, heldLandscape: Boolean, on: Boolean): Int = when {
        !on || heldLandscape -> 0
        ask == ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE -> 90
        ask == ActivityInfo.SCREEN_ORIENTATION_REVERSE_LANDSCAPE -> -90
        else -> 0
    }

    /** What the report says about the Activity class and the picture turn of the last launch. */
    fun kindText(): String = kind + if (pictureAsked != 0) ", picture turned $pictureAsked degrees by the app, the screen is not turned" +
        (if (glAsked != 0) ", full-screen GL layers turned in the GL pass" else "") else ""

    /**
     * 12.1.0 beta 32: the turn for the GL pass: the picture turn of the screen when the test switch "turn the picture in the GL pass" is on and smooth
     * resolution scaling (which holds the turning pass) is on, else 0. Pure, so it can be tested without a phone.
     */
    fun glTurnFor(picture: Int, on: Boolean, smooth: Boolean): Int = if (picture != 0 && on && smooth) picture else 0

    private fun classFor(kind: String, own: Boolean): Class<out Activity> = when (kind) {
        "landscape" -> if (own) LuaGameActivityLandscape::class.java else GameActivityLandscape::class.java
        "reverse landscape" -> if (own) LuaGameActivityReverseLandscape::class.java else GameActivityReverseLandscape::class.java
        "portrait" -> if (own) LuaGameActivityPortrait::class.java else GameActivityPortrait::class.java
        "locked" -> if (own) LuaGameActivityLocked::class.java else GameActivityLocked::class.java
        else -> if (own) LuaGameActivity::class.java else GameActivity::class.java
    }

    fun orientationFor(turn: Int): Int = when {
        turn > 0 -> ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
        turn < 0 -> ActivityInfo.SCREEN_ORIENTATION_REVERSE_LANDSCAPE
        else -> ActivityInfo.SCREEN_ORIENTATION_LOCKED
    }

    /**
     * The canvas of the game screen in dp, from the display size in px: a screen that asked for a turn is landscape (long side wide), other
     * screens keep the way the phone is held. Pure, so it can be tested without a phone.
     */
    fun expectedDp(widthPx: Int, heightPx: Int, turn: Int, density: Float, orient: String? = null): FloatArray {
        val d = if (density > 0f) density else 1f
        val long = maxOf(widthPx, heightPx).toFloat()
        val short = minOf(widthPx, heightPx).toFloat()
        // true: landscape canvas, false: portrait canvas, null: as the phone is held now
        val landscape: Boolean? = when (orient) {
            "landscape" -> true
            "portrait" -> false
            "any" -> null
            else -> if (turn != 0) true else null
        }
        return when (landscape) {
            true -> floatArrayOf(long / d, short / d)
            false -> floatArrayOf(short / d, long / d)
            null -> floatArrayOf(widthPx / d, heightPx / d)
        }
    }

    private fun displayPx(ctx: Context): Pair<Int, Int> {
        val wm = ctx.getSystemService(Context.WINDOW_SERVICE) as android.view.WindowManager
        return if (Build.VERSION.SDK_INT >= 30) {
            val b = wm.maximumWindowMetrics.bounds
            b.width() to b.height()
        } else {
            val dm = android.util.DisplayMetrics()
            @Suppress("DEPRECATION")
            wm.defaultDisplay.getRealMetrics(dm)
            dm.widthPixels to dm.heightPixels
        }
    }

    /** The report line, or null when no full-screen screen was opened. */
    fun line(): String? = status?.let { "Game screen: $it" + (canvas?.let { c -> ", canvas $c" } ?: "") + (openTimes?.let { t -> ", open: $t" } ?: "") + (closeTimes?.let { t -> ", close: $t" } ?: "") + (closeStalls?.let { t -> "\n$t" } ?: "") }

    /** Asks Android to start the game Activity. Returns false when the call itself failed (a start that Android drops without saying is caught by the 1.5 s check). */
    fun launch(ctx: Context, turn: Int, orient: String? = null, ownProcess: Boolean = false, extras: (Intent) -> Unit = {}): Int {
        attached = false
        layerReady = false
        launchAt = SystemClock.elapsedRealtime()
        expected = runCatching {
            val (w, h) = displayPx(ctx)
            expectedDp(w, h, turn, KeyboardGeometry.density?.density ?: ctx.resources.displayMetrics.density, orient)
        }.getOrNull()
        launchId++
        val id = launchId
        val held = runCatching {
            val (w, h) = displayPx(ctx)
            w > h
        }.getOrDefault(false)
        // beta 36: a player build turns the real screen for a landscape game, never only the picture
        val sideways = BuildConfig.PLAYER && orient != "portrait" && orient != "any" && (turn != 0 || orient == "landscape")
        val ask = if (sideways) ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE else orientationFor(turn, orient, held)
        // beta 32: with the GL-pass switch on, a landscape game on an upright phone opens in the upright "locked" class and draws itself turned
        // beta 33: the switch is on by default and is the only way to turn the picture; the beta 31 way (TextureView for every layer) is gone.
        // Without smooth scaling (which holds the turning pass) nothing is turned by the app and Android turns the screen as before.
        val glOn = !BuildConfig.PLAYER && BetaPrefs.gameTurnGl && BetaPrefs.glSmoothScale
        val picture = pictureTurnFor(ask, held, glOn)
        val glTurn = glTurnFor(picture, glOn, BetaPrefs.glSmoothScale)
        val chosen = if (picture != 0) "locked" else kindFor(ask)
        kind = chosen
        pictureAsked = picture
        glAsked = glTurn
        closeTimes = null
        closeStalls = null
        val ok = runCatching {
            val intent = Intent(ctx, classFor(chosen, ownProcess))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
                .putExtra(EXTRA_TURN, turn)
                .putExtra(EXTRA_ORIENT, orient ?: "")
                .putExtra(EXTRA_PICTURE, picture)
                .putExtra(EXTRA_GLTURN, glTurn)
            extras(intent)
            ctx.startActivity(intent)
        }.isSuccess
        if (!ok) status = "keyboard window (Android refused to start the game screen)"
        return if (ok) id else -1
    }

    fun launchIsCurrent(id: Int): Boolean = id == launchId

    fun turnOf(i: Intent?): Int = i?.getIntExtra(EXTRA_TURN, 0) ?: 0

    fun orientOf(i: Intent?): String? = i?.getStringExtra(EXTRA_ORIENT)?.takeIf { it.isNotEmpty() }

    /** 12.1.0 beta 31: the picture turn this Activity was started with (90, -90 or 0). */
    fun pictureOf(i: Intent?): Int = i?.getIntExtra(EXTRA_PICTURE, 0) ?: 0

    /** 12.1.0 beta 32: the turn this Activity's full-screen GL layers get in the GL pass (90, -90 or 0). */
    fun glTurnOf(i: Intent?): Int = i?.getIntExtra(EXTRA_GLTURN, 0) ?: 0

    fun attach(a: Activity) {
        current = a
        attached = true
        pictureTurn = pictureOf(a.intent)
        glTurn = glTurnOf(a.intent)
        status = "own Activity"
    }

    /** The plugin (or the back button, or the ✕) closed the screen: the Activity goes. */
    fun finish() {
        val a = current
        current = null
        attached = false
        if (a != null) CloseTrace.timed("finish()") { runCatching { a.finish() } }
    }

    /**
     * The Activity is gone. If Android closed it, not the plugin, the plugin's screen is closed too. The window hide that the Activity's start
     * caused was not acted on while the game ran, so it is done now when the keyboard window is still hidden.
     */
    fun ended(a: Activity) {
        endedAt = SystemClock.elapsedRealtime()
        CloseTrace.mark("Activity destroyed")
        if (current == null || current === a) {
            pictureTurn = 0
            glTurn = 0
        }
        if (current === a) current = null
        attached = false
        layerReady = false
        expected = null
        CloseTrace.timed("work after the Activity") {
            if (ScriptHost.screenInActivity) ScriptHost.closeScreen()
            if (!keyboardWindowShown) {
                Diag.windowHidden()
                ScriptHost.emit("hide")
                ScriptHost.setVisible(false)
            }
        }
    }
}

/**
 * 12.1.0 beta 31: where the time goes when a game screen closes. The beta 30 report showed the Activity gone 446 ms after finish() and a close frame of
 * 366 ms with a 220 ms system call in it, and the old timer started too late to see either. This starts when the plugin's screen is closed and
 * watches 2.5 s: marks for the steps of the close (with how long the slow ones took), the longest gap between frames, and a look at the main
 * thread's stack every 20 ms, so a stretch where it stood still in one place is named with the calls above it. Only runs while a close is traced.
 */
internal object CloseTrace {
    private const val WINDOW_MS = 2500L
    private const val LOOK_MS = 20L
    private val lock = Any()
    @Volatile private var startedAt = 0L
    private val marks = ArrayList<String>()
    private var frames = 0
    private var worstGap = 0L
    private var worstAt = 0L

    /** Called by ScriptHost.closeScreen() for a screen that runs in the Activity. */
    fun begin() {
        val t0 = SystemClock.elapsedRealtime()
        synchronized(lock) {
            marks.clear()
            frames = 0
            worstGap = 0L
            worstAt = 0L
            startedAt = t0
        }
        GameHost.closeTimes = null
        GameHost.closeStalls = null
        runCatching { Handler(Looper.getMainLooper()).post { watchFrames(t0) } }
        runCatching { lookAtMain(t0) }
    }

    fun mark(what: String) {
        val t0 = startedAt
        if (t0 == 0L) return
        val at = SystemClock.elapsedRealtime() - t0
        synchronized(lock) { if (startedAt == t0 && marks.size < 24) marks += "$what at +$at ms" }
    }

    /** Runs [block]; a step that took 5 ms or more is marked with its length and the time it ended. */
    fun <T> timed(what: String, block: () -> T): T {
        val t0 = startedAt
        if (t0 == 0L) return block()
        val s = SystemClock.elapsedRealtime()
        try {
            return block()
        } finally {
            val e = SystemClock.elapsedRealtime()
            if (e - s >= 5L) synchronized(lock) { if (startedAt == t0 && marks.size < 24) marks += "$what took ${e - s} ms (ends +${e - t0} ms)" }
        }
    }

    private fun watchFrames(t0: Long) {
        val ch = runCatching { android.view.Choreographer.getInstance() }.getOrNull() ?: return
        var last = t0
        ch.postFrameCallback(object : android.view.Choreographer.FrameCallback {
            override fun doFrame(frameTimeNanos: Long) {
                val now = SystemClock.elapsedRealtime()
                synchronized(lock) {
                    if (startedAt != t0) return
                    val gap = now - last
                    if (gap > worstGap) { worstGap = gap; worstAt = now - t0 }
                    frames++
                }
                last = now
                if (now - t0 < WINDOW_MS) ch.postFrameCallback(this)
            }
        })
    }

    /** The top frames of the main thread, framework frames included, or null while it waits for the next message. */
    private fun stackKey(st: Array<StackTraceElement>): String? {
        if (st.isEmpty()) return null
        val top = st[0]
        if (top.className == "android.os.MessageQueue" && top.methodName.startsWith("nativePollOnce")) return null
        val b = StringBuilder()
        for ((n, e) in st.withIndex()) {
            if (n >= 9) break
            if (n > 0) b.append(" < ")
            b.append(e.className.substringAfterLast('.')).append('.').append(e.methodName)
            if (e.lineNumber > 0) b.append(':').append(e.lineNumber)
        }
        return b.toString()
    }

    private fun lookAtMain(t0: Long) {
        val main = Looper.getMainLooper().thread
        Thread({
            val stalls = ArrayList<String>()
            var prev: String? = null
            var since = 0L
            var lastSeen = 0L
            var n = 0
            fun flush() {
                val p = prev
                if (p != null && n >= 3 && stalls.size < 5) stalls += "  Close stall: main thread stood in one place about ${lastSeen - since + LOOK_MS} ms from +${since - t0} ms: $p"
            }
            while (true) {
                val now = SystemClock.elapsedRealtime()
                if (now - t0 > WINDOW_MS || startedAt != t0) break
                val key = stackKey(main.stackTrace)
                if (key != prev) { flush(); prev = key; since = now; n = 0 }
                if (key != null) { n++; lastSeen = now }
                try { Thread.sleep(LOOK_MS) } catch (_: InterruptedException) { break }
            }
            flush()
            finish(t0, stalls)
        }, "game-close-trace").also { it.isDaemon = true; it.priority = Thread.MIN_PRIORITY; it.start() }
    }

    private fun finish(t0: Long, stalls: List<String>) {
        val text = synchronized(lock) {
            if (startedAt != t0) return
            val b = StringBuilder(marks.joinToString(", ").ifEmpty { "no step took 5 ms or more" })
            b.append("; $frames frames drawn in ${WINDOW_MS / 1000.0} s, longest gap between them $worstGap ms, ending +$worstAt ms")
            startedAt = 0L
            b.toString()
        }
        GameHost.closeTimes = "from the plugin closing its screen: $text"
        GameHost.closeStalls = if (stalls.isEmpty()) null else stalls.joinToString("\n")
    }
}

/**
 * 12.1.0 beta 24: a full-screen plugin screen in an Activity of its own, in the keyboard's process (switch in Diagnostics -> Performance).
 * It draws the same plugin layers the keyboard window draws for a full-screen screen (the layer under the keys, the 3D and GLSL layers, the
 * overlay with its touches, the panel, the ✕), on a normal window, so a SurfaceView layers correctly and Android sees a game in the foreground
 * instead of a keyboard window that gets hidden. No keys: a screen that asked for keys stays in the keyboard window.
 */
open class GameActivity : ComponentActivity() {
    /** True when there is no screen to show. The game process has none yet at this point: it loads its plugin after the first frame. */
    protected open fun screenGone(saved: Bundle?): Boolean = ScriptHost.screenMode == null || !ScriptHost.screenInActivity

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // the plugin closed the screen before the Activity got going
        if (screenGone(savedInstanceState)) {
            finish()
            return
        }
        val tStart = SystemClock.elapsedRealtime()
        KeyboardPrefs.ensureInit(this)
        // 12.1.0 beta 31: 90 or -90 when the app draws the landscape picture turned inside this upright screen (test switch), else 0
        val picture = GameHost.pictureOf(intent)
        // beta 32: set now, so the first composition already knows which layers the upright SurfaceView host draws
        val glTurn = GameHost.glTurnOf(intent)
        GameHost.glTurn = glTurn
        // 12.1.0 beta 30: the screen direction is in the manifest entry of this class (see GameHost.kindFor); nothing is asked of Android here
        window.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(android.graphics.Color.BLACK))
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        if (Build.VERSION.SDK_INT >= 28) {
            window.attributes = window.attributes.apply {
                layoutInDisplayCutoutMode = if (Build.VERSION.SDK_INT >= 30) WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                else WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
        WindowInsetsControllerCompat(window, window.decorView).apply {
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            hide(WindowInsetsCompat.Type.systemBars())
        }
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                ScriptHost.closeScreen()
                // closeScreen() ends the Activity through GameHost; this is for a screen that was already closed
                if (!isFinishing) finish()
            }
        })
        setContent {
            val prefs by KeyboardPrefs.observe()
            val raw = remember(prefs, PowerState.saver) { prefs.forPower(PowerState.saver) }
            // the same density the keyboard uses, so a plugin's dp mean the same here as in the keyboard window
            val systemDensity = LocalDensity.current
            val density = if (raw.customDpi > 0) Density(raw.customDpi / 160f, systemDensity.fontScale) else systemDensity
            CompositionLocalProvider(LocalDensity provides density) {
                ExpressiveTheme(raw) {
                    val palette = rememberKeyPalette(raw)
                    val font = LocalKeyFont.current
                    // beta 25: kb.keyboardSize() of the plugin measures this canvas while the game runs (it measured the hidden keyboard window, so a
                    // plugin that sizes its screen from it, like Jade Peaks, laid out its controls and projection for the wrong shape)
                    val gameLayer = remember { CoordsHolder() }
                    val gameDensity = LocalDensity.current
                    DisposableEffect(gameLayer) {
                        val prevLayer = KeyboardGeometry.layer
                        val prevDensity = KeyboardGeometry.density
                        KeyboardGeometry.layer = gameLayer
                        KeyboardGeometry.density = gameDensity
                        onDispose {
                            CloseTrace.mark("game layers disposed")
                            if (KeyboardGeometry.layer === gameLayer) {
                                KeyboardGeometry.layer = prevLayer
                                KeyboardGeometry.density = prevDensity
                            }
                        }
                    }
                    SideEffect { if (KeyboardGeometry.layer === gameLayer) KeyboardGeometry.density = gameDensity }
                    val canvas: @Composable () -> Unit = {
                        Box(
                            // beta 32: with the GL turn the SurfaceView is under the canvas, so the canvas must not paint black over it
                            Modifier.fillMaxSize().background(if (glTurn != 0) Color.Transparent else Color.Black).onGloballyPositioned {
                                gameLayer.coords = it
                                GameHost.layerReady = true
                                GameHost.canvas = "${(it.size.width / gameDensity.density).roundToInt()} x ${(it.size.height / gameDensity.density).roundToInt()} dp"
                            }
                        ) {
                            if (ScriptHost.screenMode == null && GameProc.isGame) {
                                androidx.compose.material3.Text(
                                    gameText("Loading…", "Загрузка…"), Modifier.align(androidx.compose.ui.Alignment.Center), color = Color.White
                                )
                            }
                            if (ScriptHost.screenMode != null) {
                                ScriptBackgroundLayer()
                                ScriptOverlayLayer()
                                ScreenPanelLayer(0, palette, font)
                                ScreenExitButton()
                                ScriptFrameTicker()
                                ModFxTicker()
                            }
                        }
                    }
                    // beta 31: the same turned canvas the keyboard window uses for a landscape screen (touches are mapped back through the layer)
                    if (picture != 0 && glTurn != 0) {
                        Box(Modifier.fillMaxSize()) {
                            TurnedGlLayers(glTurn)
                            ScreenTurn(picture, canvas)
                        }
                    } else if (picture != 0) ScreenTurn(picture, canvas) else canvas()
                }
            }
        }
        GameHost.attach(this)
        val now = SystemClock.elapsedRealtime()
        GameHost.openTimes = "start to onCreate ${tStart - GameHost.launchAt} ms, onCreate ${now - tStart} ms, screen direction from the Activity class (${GameHost.kindText()})"
        // the slow-frame log and the stall sampler follow the game window now, not the keyboard window
        window.decorView.post { Diag.gameWindowShown(applicationContext, window) }
    }

    override fun onPause() {
        CloseTrace.mark("onPause")
        super.onPause()
    }

    override fun onStop() {
        CloseTrace.mark("onStop")
        super.onStop()
        // Home, another app or the screen turning off ends the game, as hiding the keyboard window did before
        if (!isChangingConfigurations && !isFinishing) {
            ScriptHost.closeScreen()
            if (!isFinishing) finish()
        }
    }

    override fun onDestroy() {
        CloseTrace.mark("onDestroy")
        super.onDestroy()
        GameHost.ended(this)
    }
}

/** 12.1.0 beta 30: the same game screen with its direction set in the manifest (landscape, the other landscape, portrait, locked as held). See GameHost.kindFor. */
class GameActivityLandscape : GameActivity()
class GameActivityReverseLandscape : GameActivity()
class GameActivityPortrait : GameActivity()
class GameActivityLocked : GameActivity()
