package com.expressive.keyboard

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// 12.3.0 beta 27: the slim top bar tabs, the tool rail on the left, and the compact scale of the Studio.

internal val RibbonBack = Color(0xFF353535)
internal val RibbonLine = Color(0xFF1E1E1E)

internal class RibbonItem(val label: String, val icon: ImageVector, val selected: Boolean = false, val onClick: () -> Unit)

/** The Studio draws smaller than the system setting, more so on a short screen. Built from the real screen density, so nesting never shrinks twice. */
internal fun studioDensity(context: Context): Density {
    val res = context.resources
    val k = (res.configuration.smallestScreenWidthDp / 470f).coerceIn(0.74f, 0.9f)
    return Density(res.displayMetrics.density * k, res.configuration.fontScale.coerceAtMost(1f))
}

@Composable
internal fun StudioCompact(content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalDensity provides studioDensity(LocalContext.current), content = content)
}

/** A page tab of the top bar: a small icon with the name beside it. */
@Composable
internal fun StudioTab(item: RibbonItem) {
    Row(
        Modifier.height(32.dp).clip(RoundedCornerShape(3.dp)).background(if (item.selected) Color(0xFF0B5394) else Color.Transparent)
            .clickable(onClick = item.onClick).padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Icon(item.icon, null, Modifier.size(16.dp), tint = Color(0xFF6CC8FF))
        Text(item.label, color = Color.White, fontSize = 12.sp, maxLines = 1, softWrap = false)
    }
}

/** The tools, down the left side. It is as wide as its longest name, and scrolls if the screen is short. */
@Composable
internal fun StudioRail(groups: List<List<RibbonItem>>) {
    Column(
        Modifier.fillMaxHeight().width(IntrinsicSize.Max).background(RibbonBack).verticalScroll(rememberScrollState()),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        groups.filter { it.isNotEmpty() }.forEach { items ->
            items.forEach { item ->
                Column(
                    Modifier.fillMaxWidth().height(38.dp).background(if (item.selected) Color(0xFF0B5394) else Color.Transparent)
                        .clickable(onClick = item.onClick).padding(horizontal = 6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center
                ) {
                    Icon(item.icon, null, Modifier.size(18.dp), tint = Color(0xFF6CC8FF))
                    Text(item.label, color = Color.White, fontSize = 9.sp, maxLines = 1, softWrap = false)
                }
            }
            Box(Modifier.fillMaxWidth().height(1.dp).background(RibbonLine))
        }
    }
}

/** The frame of a full screen tool page: compact scale, clear of the system bars. */
@Composable
internal fun StudioToolsFrame(content: @Composable () -> Unit) {
    StudioCompact {
        Box(Modifier.fillMaxSize().background(RibbonBack).systemBarsPadding()) { content() }
    }
}
