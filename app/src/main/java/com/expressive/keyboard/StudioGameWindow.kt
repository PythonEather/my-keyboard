package com.expressive.keyboard

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt

/** 12.3.0 beta 31: the running game in a small window over the Scene view (game camera and touches), while the scene stays editable. */
@Composable
internal fun BoxScope.StudioGameWindow(pluginId: String) {
    var at by remember { mutableStateOf(Offset.Zero) }
    // 12.3.0 beta 32: any size, in dp; dragged by the corner under the picture
    var w by remember { mutableFloatStateOf(280f) }
    var h by remember { mutableFloatStateOf(158f) }
    var hidden by remember { mutableStateOf(false) }
    DisposableEffect(Unit) {
        val before = ScriptHost.studio2dView
        onDispose { ScriptHost.studio2dView = before }
    }
    // no pointer input of its own, so touches beside the window still reach the scene
    BoxWithConstraints(Modifier.matchParentSize()) {
    val maxW = (maxWidth.value - 16f).coerceAtLeast(160f)
    val maxH = (maxHeight.value - 76f).coerceAtLeast(100f)
    val wide = w.coerceIn(160f, maxW).dp
    val tall = h.coerceIn(100f, maxH).dp
    Column(
        Modifier.align(Alignment.TopStart).offset { IntOffset(at.x.roundToInt(), at.y.roundToInt()) }.padding(8.dp)
            .width(if (hidden) 110.dp else wide).clip(RoundedCornerShape(10.dp)).background(Color(0xF01D2026))
    ) {
        Row(
            Modifier.fillMaxWidth().pointerInput(Unit) { detectDragGestures { change, amount -> change.consume(); at += amount } },
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(uiL("Game", "Игра"), Modifier.weight(1f).padding(horizontal = 8.dp, vertical = 6.dp), color = Color.White, fontSize = 12.sp)
            if (!hidden) Text(if (w >= 400f) "−" else "+", Modifier.clickable { if (w >= 400f) { w = 280f; h = 158f } else { w = 420f; h = 236f } }.padding(horizontal = 12.dp, vertical = 4.dp), color = Color.White, fontSize = 16.sp)
            Text(if (hidden) "▾" else "✕", Modifier.clickable { hidden = !hidden }.padding(horizontal = 10.dp, vertical = 4.dp), color = Color.White, fontSize = 14.sp)
        }
        if (!hidden) Box(Modifier.fillMaxWidth().height(tall)) { Studio2dPlay(pluginId, gameCamera = true) }
        // under the picture, not on it, so it never takes the game's own buttons
        if (!hidden) Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
            Text("◢", Modifier.pointerInput(maxW, maxH) {
                detectDragGestures { change, amount ->
                    change.consume()
                    w = (w.coerceIn(160f, maxW) + amount.x / density).coerceIn(160f, maxW)
                    h = (h.coerceIn(100f, maxH) + amount.y / density).coerceIn(100f, maxH)
                }
            }.padding(horizontal = 14.dp, vertical = 6.dp), color = Color.White, fontSize = 16.sp)
        }
    }
    }
}
