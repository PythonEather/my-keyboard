package com.expressive.keyboard

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Text styles (12.2.0 beta 69): the panel behind the right-hand button when it is set to "Text styles".
 * Selection: a tap writes the selected text (or the word at the cursor) in the style. Typing: a tap turns the style on for the letters
 * typed from now on, a second tap turns it off. "Normal" takes the styles off the text (Selection) or goes back to plain typing (Typing).
 * All work goes through KeyboardActions.editKey ("style:<id>", "styletype:<id>"); KeyboardService does it.
 */
@Composable
internal fun TextStylePanel(state: KeyboardState, actions: KeyboardActions, palette: KeyPalette, font: FontFamily) {
    var tab by remember { mutableIntStateOf(if (state.textStyle != null) 1 else 0) }
    val names = remember { listOf(tr("Selection"), tr("Typing")) }
    val active = state.textStyle
    Column(
        modifier = Modifier.fillMaxSize().panelSurface(palette).padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(Modifier.fillMaxWidth().height(34.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            names.forEachIndexed { i, name ->
                val on = tab == i
                val bg by animateColorAsState(if (on) palette.accent else palette.func, spring(dampingRatio = 0.8f, stiffness = 500f), label = "styleTab")
                Box(
                    Modifier.weight(1f).fillMaxHeight().clip(CircleShape).glassFill(bg, CircleShape).clickable { tab = i },
                    contentAlignment = Alignment.Center
                ) {
                    Text(name, color = if (on) palette.onAccent else palette.onFunc, fontFamily = font, fontWeight = FontWeight.Bold, fontSize = 13.sp, maxLines = 1)
                }
            }
            Box(
                Modifier.weight(0.9f).fillMaxHeight().clip(CircleShape).glassFill(palette.func, CircleShape)
                    .clickable { actions.editKey(if (tab == 0) "style:plain" else "styletype:off") },
                contentAlignment = Alignment.Center
            ) {
                Text(tr("Normal"), color = palette.onFunc, fontFamily = font, fontWeight = FontWeight.Bold, fontSize = 13.sp, maxLines = 1)
            }
        }
        LazyVerticalGrid(
            columns = GridCells.Fixed(3),
            modifier = Modifier.weight(1f).fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            items(TextStyles.ALL, key = { it.id }) { st ->
                val on = tab == 1 && active == st.id
                val bg by animateColorAsState(if (on) palette.accent else palette.func, spring(dampingRatio = 0.8f, stiffness = 500f), label = "styleTile")
                Box(
                    Modifier.fillMaxWidth().height(44.dp).clip(RoundedCornerShape(14.dp)).glassFill(bg, RoundedCornerShape(14.dp)).clickable {
                        when {
                            tab == 0 || !st.typing -> actions.editKey("style:" + st.id)
                            on -> actions.editKey("styletype:off")
                            else -> actions.editKey("styletype:" + st.id)
                        }
                    },
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        TextStyles.apply(st.id, st.name),
                        color = if (on) palette.onAccent else palette.onFunc, fontFamily = font, fontSize = 15.sp,
                        maxLines = 1, softWrap = false, textAlign = TextAlign.Center, overflow = TextOverflow.Clip,
                        modifier = Modifier.padding(horizontal = 6.dp)
                    )
                }
            }
        }
    }
}
