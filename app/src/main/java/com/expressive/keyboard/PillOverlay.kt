package com.expressive.keyboard

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.PixelFormat
import android.os.Build
import android.view.Gravity
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.ViewConfiguration
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import kotlin.math.abs

/** Where the user left each plugin's pill, as a fraction of the screen. */
internal object PillPositions {
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("pill_positions", Context.MODE_PRIVATE)
    fun load(ctx: Context, key: String): Offset? {
        val p = prefs(ctx)
        if (!p.contains("$key.x")) return null
        return Offset(p.getFloat("$key.x", 0f), p.getFloat("$key.y", 0f))
    }
    fun save(ctx: Context, key: String, at: Offset) {
        prefs(ctx).edit().putFloat("$key.x", at.x).putFloat("$key.y", at.y).apply()
    }
}

/** The window of a pill shown over other apps. It has its own lifecycle, so it draws while the keyboard is closed. */
internal object PillOverlay {
    var palette: KeyPalette? = null
    var font: FontFamily = FontFamily.Default
    private var root: Root? = null
    private var owner: Owner? = null

    private class Owner : LifecycleOwner, ViewModelStoreOwner, SavedStateRegistryOwner {
        val registry = LifecycleRegistry(this)
        val saved = SavedStateRegistryController.create(this)
        override val lifecycle: Lifecycle get() = registry
        override val viewModelStore = ViewModelStore()
        override val savedStateRegistry: SavedStateRegistry get() = saved.savedStateRegistry
    }

    /** Moves the window with the finger. Handled here, above the plugin's content, so a plugin cannot block dragging or a flick. */
    @SuppressLint("ViewConstructor")
    private class Root(ctx: Context, val wm: WindowManager, val lp: WindowManager.LayoutParams) : FrameLayout(ctx) {
        private val slop = ViewConfiguration.get(ctx).scaledTouchSlop
        private var downX = 0f
        private var downY = 0f
        private var startX = 0
        private var startY = 0
        private var dragging = false
        private var velocity: VelocityTracker? = null

        private fun track(e: MotionEvent) {
            val copy = MotionEvent.obtain(e)
            copy.setLocation(e.rawX, e.rawY)
            velocity?.addMovement(copy)
            copy.recycle()
        }

        override fun onInterceptTouchEvent(e: MotionEvent): Boolean {
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = e.rawX; downY = e.rawY; startX = lp.x; startY = lp.y; dragging = false
                    velocity?.recycle()
                    velocity = VelocityTracker.obtain()
                    track(e)
                }
                MotionEvent.ACTION_MOVE -> if (abs(e.rawX - downX) > slop || abs(e.rawY - downY) > slop) dragging = true
            }
            return dragging
        }

        @SuppressLint("ClickableViewAccessibility")
        override fun onTouchEvent(e: MotionEvent): Boolean {
            track(e)
            when (e.actionMasked) {
                MotionEvent.ACTION_MOVE -> {
                    if (abs(e.rawX - downX) > slop || abs(e.rawY - downY) > slop) dragging = true
                    if (dragging) {
                        val screen = resources.displayMetrics
                        lp.x = (startX + (e.rawX - downX).toInt()).coerceIn(0, (screen.widthPixels - width).coerceAtLeast(0))
                        lp.y = (startY + (e.rawY - downY).toInt()).coerceIn(0, (screen.heightPixels - height).coerceAtLeast(0))
                        runCatching { wm.updateViewLayout(this, lp) }
                    }
                }
                MotionEvent.ACTION_UP -> if (dragging) {
                    val screen = resources.displayMetrics
                    PillPositions.save(context, "ov:" + ScriptHost.screenOwnerId, Offset(lp.x.toFloat() / screen.widthPixels, lp.y.toFloat() / screen.heightPixels))
                    velocity?.computeCurrentVelocity(1000)
                    val vx = velocity?.xVelocity ?: 0f
                    val vy = velocity?.yVelocity ?: 0f
                    if (abs(vx) > 900 * screen.density && abs(vx) > abs(vy) * 1.5f) ScriptHost.leaveScreen("dismissed")
                }
            }
            return true
        }
    }

    /** Shows (or keeps) the window. false = Android refused, the caller keeps the pill in the keyboard. */
    fun show(context: Context): Boolean {
        val look = palette ?: return false
        if (Build.VERSION.SDK_INT < 26) return false
        if (root != null) return true
        val app = context.applicationContext
        val wm = app.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT
        )
        lp.gravity = Gravity.TOP or Gravity.START
        val screen = app.resources.displayMetrics
        val saved = PillPositions.load(app, "ov:" + ScriptHost.screenOwnerId)
        val wide = ((ScriptHost.screenSize?.get(0) ?: 320f) + 24f) * screen.density
        lp.x = saved?.let { (it.x * screen.widthPixels).toInt() } ?: ((screen.widthPixels - wide) / 2).toInt().coerceAtLeast(0)
        lp.y = saved?.let { (it.y * screen.heightPixels).toInt() } ?: (screen.heightPixels * 0.45f).toInt()

        val o = Owner()
        o.saved.performRestore(null)
        o.registry.currentState = Lifecycle.State.RESUMED
        val view = Root(app, wm, lp)
        view.setViewTreeLifecycleOwner(o)
        view.setViewTreeViewModelStoreOwner(o)
        view.setViewTreeSavedStateRegistryOwner(o)
        view.addView(ComposeView(app).apply {
            setContent {
                val panel = ScriptHost.screenPanel
                if (panel != null) {
                    val w by animateDpAsState((ScriptHost.screenSize?.get(0) ?: 320f).dp, label = "overlayW")
                    val h by animateDpAsState((ScriptHost.screenSize?.get(1) ?: 64f).dp, label = "overlayH")
                    PillBody(panel, look, font, Modifier.padding(12.dp).size(w, h), Modifier)
                }
            }
        })
        return runCatching { wm.addView(view, lp) }.onSuccess { root = view; owner = o }.isSuccess
    }

    fun hide() {
        val view = root ?: return
        root = null
        runCatching { view.wm.removeViewImmediate(view) }
        owner?.registry?.currentState = Lifecycle.State.DESTROYED
        owner?.viewModelStore?.clear()
        owner = null
    }
}
