package com.expressive.keyboard

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/** Pages that share one screen keep the same key, so moving between them does not slide a new screen in. */
internal fun hubKey(page: SettingsPage): String = hubFamilyOf(page)?.pages?.first()?.name ?: page.name

/** Strong accent pairs for the menu icons. */
@Composable
internal fun vividColors(index: Int): Pair<Color, Color> {
    val cs = MaterialTheme.colorScheme
    return when (index.mod(3)) {
        0 -> cs.primary to cs.onPrimary
        1 -> cs.tertiary to cs.onTertiary
        else -> cs.secondary to cs.onSecondary
    }
}

/** The colour banner at the top of a merged page. */
@Composable
internal fun SettingsHero(page: SettingsPage) {
    val family = hubFamilyOf(page) ?: return
    val cs = MaterialTheme.colorScheme
    val blob = rememberBlobSpec(page.ordinal, true)
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(topStart = 40.dp, topEnd = 16.dp, bottomStart = 16.dp, bottomEnd = 40.dp))
            .background(Brush.linearGradient(listOf(cs.primary, lerp(cs.primary, cs.tertiary, 0.85f))))
            .padding(20.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Column(Modifier.weight(1f)) {
            Text(family.tabs[family.pages.indexOf(page)].text, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.ExtraBold, color = cs.onPrimary)
            Text(family.hint.text, style = MaterialTheme.typography.bodyMedium, color = cs.onPrimary)
        }
        Box(Modifier.size(72.dp).wavyBackground(blob, cs.onPrimary), contentAlignment = Alignment.Center) {
            MotionIcon(page.icon, cs.primary, page.motion(), Modifier.size(34.dp), continuous = true)
        }
    }
}
