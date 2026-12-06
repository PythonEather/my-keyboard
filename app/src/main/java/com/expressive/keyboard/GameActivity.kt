package com.expressive.keyboard

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat

/**
 * 12.1.0 beta 24: what the keyboard service knows about the full-screen game screen that runs in its own Activity.
 * The Activity lives in the same process as the keyboard, so it draws the objects that already exist (the Lua runtime, meshes,
 * textures): it gets no copy of them, only the turn of the screen in its Intent.
 */
internal object GameHost {
    private const val EXTRA_TURN = "turn"

    /** The game Activity is on screen (set in its onCreate). The service waits 1.5 s for this after it asked Android to start it. */
    @Volatile var attached = false

    /** The keyboard window is on screen (set by the service). While a game Activity is up the window is hidden by Android, and that must not close the game. */
    @Volatile var keyboardWindowShown = false

    /** What the last full-screen plugin screen ran on, for the report: null until a full-screen screen was opened. */
    @Volatile var status: String? = null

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
    fun orientationFor(turn: Int): Int = when {
        turn > 0 -> ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
        turn < 0 -> ActivityInfo.SCREEN_ORIENTATION_REVERSE_LANDSCAPE
        else -> ActivityInfo.SCREEN_ORIENTATION_LOCKED
    }

    /** The report line, or null when no full-screen screen was opened. */
    fun line(): String? = status?.let { "Game screen: $it" }

    /** Asks Android to start the game Activity. Returns false when the call itself failed (a start that Android drops without saying is caught by the 1.5 s check). */
    fun launch(ctx: Context, turn: Int): Int {
        attached = false
        launchId++
        val id = launchId
        val ok = runCatching {
            ctx.startActivity(
                Intent(ctx, GameActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
                    .putExtra(EXTRA_TURN, turn)
            )
        }.isSuccess
        if (!ok) status = "keyboard window (Android refused to start the game screen)"
        return if (ok) id else -1
    }

    fun launchIsCurrent(id: Int): Boolean = id == launchId

    fun turnOf(i: Intent?): Int = i?.getIntExtra(EXTRA_TURN, 0) ?: 0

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
        if (a != null) runCatching { a.finish() }
    }

    /**
     * The Activity is gone. If Android closed it, not the plugin, the plugin's screen is closed too. The window hide that the Activity's start
     * caused was not acted on while the game ran, so it is done now when the keyboard window is still hidden.
     */
    fun ended(a: Activity) {
        if (current === a) current = null
        attached = false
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
class GameActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // the plugin closed the screen before the Activity got going
        if (ScriptHost.screenMode == null || !ScriptHost.screenInActivity) {
            finish()
            return
        }
        KeyboardPrefs.ensureInit(this)
        requestedOrientation = GameHost.orientationFor(GameHost.turnOf(intent))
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
                    Box(Modifier.fillMaxSize().background(Color.Black)) {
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
