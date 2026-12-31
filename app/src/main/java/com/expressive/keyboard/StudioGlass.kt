package com.expressive.keyboard

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// 12.3.0 beta 25: one look for every Studio page: floating dark buttons, a dock at the bottom, one green main button.
internal val GlassDark = Color(0xFF1E2027)
internal val GlassChip = Color(0xFF2B2E37)
internal val GlassOn = Color(0xFF3B3F4A)
internal val GlassBlue = Color(0xFF306FD6)
internal val GlassGreen = Color(0xFF217A46)
internal val GlassRed = Color(0xFFA8323A)
internal val GlassYellow = Color(0xFFF2C14E)

/** True inside a dock, where buttons are an icon with its name under it. */
internal val LocalInDock = compositionLocalOf { false }

/** What the top bar of the simple editor shares with the 3D view. */
internal object SimpleHud {
    var cameraMenu by mutableStateOf(false)
    var flicker by mutableStateOf<String?>(null)
    var flickerOpen by mutableStateOf(false)
}

@Composable
internal fun GlassPill(text: String, modifier: Modifier = Modifier, color: Color = GlassDark, ink: Color = Color.White, enabled: Boolean = true, onClick: () -> Unit) {
    Box(
        modifier.height(46.dp).clip(RoundedCornerShape(12.dp)).background(color).clickable(enabled = enabled, onClick = onClick).padding(horizontal = 16.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(text, color = if (enabled) ink else ink.copy(alpha = 0.4f), fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
    }
}

/** The top of a page: Back on the left, the name, and the main actions on the right. */
@Composable
internal fun GlassTop(title: String, onBack: () -> Unit, right: @Composable RowScope.() -> Unit = {}) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        GlassPill("Back", onClick = onBack)
        Text(title, Modifier.weight(1f), color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        right()
    }
}

/** A full page of big tiles. It takes all touches while it is open. */
@Composable
internal fun GlassMenu(title: String, tiles: List<Pair<String, () -> Unit>>, onClose: () -> Unit) {
    Column(
        Modifier.fillMaxSize().background(Color(0xF515171C)).pointerInput(Unit) {}.systemBarsPadding().verticalScroll(rememberScrollState()).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        GlassTop(title, onClose)
        tiles.chunked(4).forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { (name, go) -> GlassPill(name, Modifier.weight(1f), GlassChip) { onClose(); go() } }
                repeat(4 - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}
