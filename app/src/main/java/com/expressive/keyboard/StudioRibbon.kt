package com.expressive.keyboard

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// 12.3.0 beta 26: the ribbon of the Studio, and the All tools / Compact switch of the tool pages.

internal val RibbonBack = Color(0xFF353535)
internal val RibbonLine = Color(0xFF1E1E1E)

/** All tools (every setting) or the compact pages. One choice for the whole Studio, remembered. */
internal object StudioTools {
    private var state: MutableState<Boolean>? = null
    private fun prefs(c: Context) = c.getSharedPreferences("pocketlight_editor", Context.MODE_PRIVATE)
    fun full(c: Context): Boolean =
        (state ?: mutableStateOf(prefs(c).getBoolean("full_tools", true)).also { state = it }).value
    fun choose(c: Context, on: Boolean) {
        full(c)
        state?.value = on
        prefs(c).edit().putBoolean("full_tools", on).apply()
    }
}

internal class RibbonItem(val label: String, val icon: ImageVector, val selected: Boolean = false, val onClick: () -> Unit)

/** Groups of big buttons with the group name under them. It scrolls sideways, so nothing is put behind a menu. */
@Composable
internal fun StudioRibbon(groups: List<Pair<String, List<RibbonItem>>>) {
    Row(Modifier.fillMaxWidth().height(62.dp).background(RibbonBack).horizontalScroll(rememberScrollState())) {
        groups.forEach { (name, items) ->
            Column(Modifier.fillMaxHeight().padding(horizontal = 4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Row {
                    items.forEach { item ->
                        Column(
                            Modifier.widthIn(min = 54.dp).height(48.dp).clip(RoundedCornerShape(3.dp))
                                .background(if (item.selected) Color(0xFF0B5394) else Color.Transparent)
                                .clickable(onClick = item.onClick).padding(horizontal = 6.dp),
                            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center
                        ) {
                            Icon(item.icon, null, Modifier.size(22.dp), tint = Color(0xFF6CC8FF))
                            Text(item.label, color = Color.White, fontSize = 11.sp, maxLines = 1, softWrap = false)
                        }
                    }
                }
                Text(name, color = Color(0xFFB4B4B4), fontSize = 9.sp, maxLines = 1)
            }
            Box(Modifier.width(1.dp).fillMaxHeight().background(RibbonLine))
        }
    }
}

/** The frame of a full screen tool page: the All tools / Compact tabs on top, the page under them. */
@Composable
internal fun StudioToolsFrame(content: @Composable () -> Unit) {
    val context = LocalContext.current
    val full = StudioTools.full(context)
    Column(Modifier.fillMaxSize().background(RibbonBack).systemBarsPadding()) {
        Row(Modifier.fillMaxWidth().height(34.dp)) {
            listOf(true to uiL("All tools", "Все инструменты"), false to uiL("Compact", "Компактно")).forEach { (on, label) ->
                Column(Modifier.fillMaxHeight().clickable { StudioTools.choose(context, on) }.padding(horizontal = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                        Text(label, color = Color.White, fontSize = 13.sp, fontWeight = if (full == on) FontWeight.Bold else FontWeight.Normal)
                    }
                    Box(Modifier.width(48.dp).height(3.dp).background(if (full == on) Color(0xFF00A2FF) else Color.Transparent))
                }
            }
        }
        Box(Modifier.weight(1f).fillMaxWidth()) { content() }
    }
}
