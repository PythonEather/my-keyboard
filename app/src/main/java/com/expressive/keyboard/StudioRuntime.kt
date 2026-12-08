package com.expressive.keyboard

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.concurrent.ConcurrentHashMap

// 12.1.0 beta 56, PocketLight Phase 4: what the docked Studio needs to run a plugin and to draw it with the real renderer.

/**
 * Play, pause and step of the docked Studio. The keyboard sends the plugin's `frame` events itself only while its own window is up, so
 * the Studio sends them while it is playing. Pause stops them (a plugin that moves things in `frame` stands still), step sends one.
 * Timers (setInterval) are not stopped: the engine has no pause for them.
 */
internal object StudioRuntime {
    var playing by mutableStateOf(false)
    var stepTick by mutableIntStateOf(0)

    fun reset() { playing = false; stepTick = 0 }
}

/** Sends `frame` events to the plugin while [StudioRuntime.playing] is on, about 60 a second, and one more for each step. */
@Composable
internal fun StudioFrameDriver() {
    val playing = StudioRuntime.playing
    LaunchedEffect(playing) {
        if (!playing) return@LaunchedEffect
        var last = withFrameMillis { it }
        while (true) {
            val now = withFrameMillis { it }
            val dt = now - last
            if (dt >= 15L) {
                last = now
                if (ScriptHost.wantsFrames) ScriptHost.frame(dt.coerceAtMost(250L))
            }
        }
    }
    val step = StudioRuntime.stepTick
    LaunchedEffect(step) {
        if (step > 0 && !StudioRuntime.playing && ScriptHost.wantsFrames) ScriptHost.frame(16L)
    }
}

/**
 * The camera of the Studio's scene view. The GL thread draws a layer with this camera instead of the plugin's own while the Studio
 * has set one for the layer's live key, so the orbit view moves without touching what the plugin sends. Cleared when the Studio closes.
 */
internal object StudioView {
    private val cameras = ConcurrentHashMap<String, SceneCamera>()

    fun cameraFor(key: String?): SceneCamera? = if (key == null) null else cameras[key]

    fun set(key: String, cam: SceneCamera) {
        cameras[key] = cam
        GlSupport.liveVersion++
    }

    fun clear(key: String) {
        if (cameras.remove(key) != null) GlSupport.liveVersion++
    }
}

private val NUMBER_CHARS = "0123456789-.,"

/**
 * A Unity-style number field of the Inspector: a coloured letter and the number. Tap the number to type one (the change is made
 * when the keyboard says Done or the field loses focus); drag the letter sideways to turn the number up or down.
 */
@Composable
internal fun StudioNumberField(
    axis: String, axisColor: Color, value: Float, step: Float,
    onChange: (Float) -> Unit, onFinish: (Float) -> Unit, modifier: Modifier = Modifier
) {
    val cs = MaterialTheme.colorScheme
    val focus = LocalFocusManager.current
    var focused by remember { mutableStateOf(false) }
    var text by remember { mutableStateOf(SceneSource.fmt(value)) }
    val valueNow by rememberUpdatedState(value)
    // while nobody types in the field it follows the value
    LaunchedEffect(value, focused) { if (!focused) text = SceneSource.fmt(value) }
    fun commit() {
        val v = text.trim().replace(',', '.').toFloatOrNull()
        if (v != null && v.isFinite()) { if (v != valueNow) { onChange(v); onFinish(v) } } else text = SceneSource.fmt(valueNow)
    }
    val shape = RoundedCornerShape(3.dp)
    Row(
        modifier.height(28.dp).clip(shape).background(Color(0xFF1B1B1B)).border(1.dp, if (focused) cs.primary else cs.outlineVariant, shape),
        verticalAlignment = Alignment.CenterVertically
    ) {
        var acc = 0f
        Box(
            Modifier.width(22.dp).fillMaxHeight().background(axisColor.copy(alpha = 0.28f)).pointerInput(step) {
                detectHorizontalDragGestures(
                    onDragStart = { acc = valueNow },
                    onDragEnd = { onFinish(acc) },
                    onDragCancel = { onFinish(acc) }
                ) { _, dx -> acc += dx * step; onChange(acc) }
            },
            contentAlignment = Alignment.Center
        ) { Text(axis, fontSize = 11.sp, color = axisColor) }
        BasicTextField(
            value = text,
            onValueChange = { t -> text = t.filter { it in NUMBER_CHARS }.take(12) },
            singleLine = true,
            textStyle = TextStyle(color = cs.onSurface, fontSize = 12.sp, fontFamily = FontFamily.Monospace),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { commit(); focus.clearFocus() }),
            cursorBrush = SolidColor(cs.primary),
            modifier = Modifier.weight(1f).padding(horizontal = 5.dp).onFocusChanged {
                if (it.isFocused) focused = true else if (focused) { focused = false; commit() }
            }
        )
    }
}
