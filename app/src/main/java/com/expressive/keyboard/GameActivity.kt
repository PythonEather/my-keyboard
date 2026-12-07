package com.expressive.keyboard

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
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
 * The Activity lives in the same process as the keyboard, so it draws the objects that already exist (the Lua runtime, meshes,
 * textures): it gets no copy of them, only the turn of the screen in its Intent.
 */
internal object GameHost {
    private const val EXTRA_TURN = "turn"
    private const val EXTRA_ORIENT = "orient"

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

    /** 12.1.0 beta 30: which Activity class the last launch used (it carries the screen direction in its manifest entry), and what the last close cost, for the report. */
    @Volatile var kind = "plain"
    @Volatile var closeTimes: String? = null
    private var finishMs = -1L
    private var finishAt = 0L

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

    private fun classFor(kind: String): Class<out Activity> = when (kind) {
        "landscape" -> GameActivityLandscape::class.java
        "reverse landscape" -> GameActivityReverseLandscape::class.java
        "portrait" -> GameActivityPortrait::class.java
        "locked" -> GameActivityLocked::class.java
        else -> GameActivity::class.java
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
    fun line(): String? = status?.let { "Game screen: $it" + (canvas?.let { c -> ", canvas $c" } ?: "") + (openTimes?.let { t -> ", open: $t" } ?: "") + (closeTimes?.let { t -> ", close: $t" } ?: "") }

    /** Asks Android to start the game Activity. Returns false when the call itself failed (a start that Android drops without saying is caught by the 1.5 s check). */
    fun launch(ctx: Context, turn: Int, orient: String? = null): Int {
        attached = false
        layerReady = false
        launchAt = SystemClock.elapsedRealtime()
        expected = runCatching {
            val (w, h) = displayPx(ctx)
            expectedDp(w, h, turn, KeyboardGeometry.density?.density ?: ctx.resources.displayMetrics.density, orient)
        }.getOrNull()
        launchId++
        val id = launchId
        val chosen = runCatching {
            val (w, h) = displayPx(ctx)
            kindFor(orientationFor(turn, orient, w > h))
        }.getOrElse { kindFor(orientationFor(turn, orient, false)) }
        kind = chosen
        closeTimes = null
        finishMs = -1L
        finishAt = 0L
        val ok = runCatching {
            ctx.startActivity(
                Intent(ctx, classFor(chosen))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
                    .putExtra(EXTRA_TURN, turn)
                    .putExtra(EXTRA_ORIENT, orient ?: "")
            )
        }.isSuccess
        if (!ok) status = "keyboard window (Android refused to start the game screen)"
        return if (ok) id else -1
    }

    fun launchIsCurrent(id: Int): Boolean = id == launchId

    fun turnOf(i: Intent?): Int = i?.getIntExtra(EXTRA_TURN, 0) ?: 0

    fun orientOf(i: Intent?): String? = i?.getStringExtra(EXTRA_ORIENT)?.takeIf { it.isNotEmpty() }

    fun attach(a: Activity) {
        current = a
        attached = true
        status = "own Activity"
    }

    /** The plugin (or the back button, or the ✕) closed the screen: the Activity goes. */
    fun finish() {
        val a = current
        current = null
        attached = false
        if (a != null) {
            val t0 = SystemClock.elapsedRealtime()
            runCatching { a.finish() }
            finishAt = t0
            finishMs = SystemClock.elapsedRealtime() - t0
        }
    }

    /** 12.1.0 beta 30: after the game Activity is gone, how long the main thread went between frames, for the report (looks for the stall at close). */
    private fun watchClose(t0: Long) {
        val ch = runCatching { android.view.Choreographer.getInstance() }.getOrNull() ?: return
        var last = t0
        var worst = 0L
        var frames = 0
        val finished = finishMs
        val afterFinish = if (finishAt > 0L) t0 - finishAt else -1L
        ch.postFrameCallback(object : android.view.Choreographer.FrameCallback {
            override fun doFrame(frameTimeNanos: Long) {
                val now = SystemClock.elapsedRealtime()
                worst = maxOf(worst, now - last)
                last = now
                frames++
                if (frames < 15 && now - t0 < 2500L) ch.postFrameCallback(this)
                else closeTimes = "finish() took ${if (finished >= 0) "$finished ms" else "no time (the plugin did not ask)"}, Activity gone ${if (afterFinish >= 0) "$afterFinish ms" else "-"} after it, longest gap between $frames frames after that $worst ms"
            }
        })
    }

    /**
     * The Activity is gone. If Android closed it, not the plugin, the plugin's screen is closed too. The window hide that the Activity's start
     * caused was not acted on while the game ran, so it is done now when the keyboard window is still hidden.
     */
    fun ended(a: Activity) {
        watchClose(SystemClock.elapsedRealtime())
        if (current === a) current = null
        attached = false
        layerReady = false
        expected = null
        if (ScriptHost.screenInActivity) ScriptHost.closeScreen()
        if (!keyboardWindowShown) {
            Diag.windowHidden()
            ScriptHost.emit("hide")
            ScriptHost.setVisible(false)
        }
    }
}

/**
 * 12.1.0 beta 24: a full-screen plugin screen in an Activity of its own, in the keyboard's process (switch in Diagnostics -> Performance).
 * It draws the same plugin layers the keyboard window draws for a full-screen screen (the layer under the keys, the 3D and GLSL layers, the
 * overlay with its touches, the panel, the ✕), on a normal window, so a SurfaceView layers correctly and Android sees a game in the foreground
 * instead of a keyboard window that gets hidden. No keys: a screen that asked for keys stays in the keyboard window.
 */
open class GameActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // the plugin closed the screen before the Activity got going
        if (ScriptHost.screenMode == null || !ScriptHost.screenInActivity) {
            finish()
            return
        }
        val tStart = SystemClock.elapsedRealtime()
        KeyboardPrefs.ensureInit(this)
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
                            if (KeyboardGeometry.layer === gameLayer) {
                                KeyboardGeometry.layer = prevLayer
                                KeyboardGeometry.density = prevDensity
                            }
                        }
                    }
                    SideEffect { if (KeyboardGeometry.layer === gameLayer) KeyboardGeometry.density = gameDensity }
                    Box(
                        Modifier.fillMaxSize().background(Color.Black).onGloballyPositioned {
                            gameLayer.coords = it
                            GameHost.layerReady = true
                            GameHost.canvas = "${(it.size.width / gameDensity.density).roundToInt()} x ${(it.size.height / gameDensity.density).roundToInt()} dp"
                        }
                    ) {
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
            }
        }
        GameHost.attach(this)
        val now = SystemClock.elapsedRealtime()
        GameHost.openTimes = "start to onCreate ${tStart - GameHost.launchAt} ms, onCreate ${now - tStart} ms, screen direction from the Activity class (${GameHost.kind})"
        // the slow-frame log and the stall sampler follow the game window now, not the keyboard window
        window.decorView.post { Diag.gameWindowShown(applicationContext, window) }
    }

    override fun onStop() {
        super.onStop()
        // Home, another app or the screen turning off ends the game, as hiding the keyboard window did before
        if (!isChangingConfigurations && !isFinishing) {
            ScriptHost.closeScreen()
            if (!isFinishing) finish()
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        GameHost.ended(this)
    }
}

/** 12.1.0 beta 30: the same game screen with its direction set in the manifest (landscape, the other landscape, portrait, locked as held). See GameHost.kindFor. */
class GameActivityLandscape : GameActivity()
class GameActivityReverseLandscape : GameActivity()
class GameActivityPortrait : GameActivity()
class GameActivityLocked : GameActivity()
