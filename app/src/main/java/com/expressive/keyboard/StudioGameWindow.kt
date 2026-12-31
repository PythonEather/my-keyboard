package com.expressive.keyboard

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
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
    var big by remember { mutableStateOf(false) }
    var hidden by remember { mutableStateOf(false) }
    DisposableEffect(Unit) { onDispose { ScriptHost.studio2dView = null } }
    val wide = if (big) 420.dp else 280.dp
    val tall = if (big) 236.dp else 158.dp
    Column(
        Modifier.align(Alignment.TopStart).offset { IntOffset(at.x.roundToInt(), at.y.roundToInt()) }.padding(8.dp)
            .width(if (hidden) 110.dp else wide).clip(RoundedCornerShape(10.dp)).background(Color(0xF01D2026))
    ) {
        Row(
            Modifier.fillMaxWidth().pointerInput(Unit) { detectDragGestures { change, amount -> change.consume(); at += amount } },
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(uiL("Game", "Игра"), Modifier.weight(1f).padding(horizontal = 8.dp, vertical = 6.dp), color = Color.White, fontSize = 12.sp)
            if (!hidden) Text(if (big) "−" else "+", Modifier.clickable { big = !big }.padding(horizontal = 12.dp, vertical = 4.dp), color = Color.White, fontSize = 16.sp)
            Text(if (hidden) "▾" else "✕", Modifier.clickable { hidden = !hidden }.padding(horizontal = 10.dp, vertical = 4.dp), color = Color.White, fontSize = 14.sp)
        }
        if (!hidden) Box(Modifier.fillMaxWidth().height(tall)) { Studio2dPlay(pluginId, gameCamera = true) }
    }
}
