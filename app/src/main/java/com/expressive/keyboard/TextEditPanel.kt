package com.expressive.keyboard

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Advanced text editing (12.0.0 beta 6): a panel with four tabs.
 * Move: a drag pad for the cursor and the arrow, line and word buttons. Select: word, line, all, and select-to buttons.
 * Edit: copy, cut, paste, undo, redo, delete by word or line, duplicate and move a line. Case: UPPER, lower, Title, Sentence,
 * swap, trim, one line, clear. Every button goes through KeyboardActions.editKey; the work is done in KeyboardService.
 */
private class TeTileDef(val label: String, val id: String, val sub: String? = null, val repeat: Boolean = false)

@Composable
internal fun TextEditPanel(state: KeyboardState, actions: KeyboardActions, palette: KeyPalette, font: FontFamily) {
    var tab by remember { mutableIntStateOf(0) }
    val names = remember { listOf(tr("Move"), tr("Select"), tr("Edit"), tr("Case")) }
    val move = remember {
        listOf(
            listOf(TeTileDef("\u21E4", "home", tr("Line start")), TeTileDef("\u2191", "up", null, true), TeTileDef("\u21E5", "end", tr("Line end"))),
            listOf(TeTileDef("\u2190", "left", null, true), TeTileDef("\u21E7", "select", tr("Select")), TeTileDef("\u2192", "right", null, true)),
            listOf(TeTileDef("\u00AB", "w_left", tr("Word"), true), TeTileDef("\u2193", "down", null, true), TeTileDef("\u00BB", "w_right", tr("Word"), true))
        )
    }
    val select = remember {
        listOf(
            listOf(TeTileDef(tr("Word"), "sel_word"), TeTileDef(tr("Line"), "sel_line"), TeTileDef(tr("All"), "sel_all"), TeTileDef(tr("None"), "sel_none")),
            listOf(
                TeTileDef(tr("Line start"), "sel_home", tr("select to")), TeTileDef(tr("Line end"), "sel_end", tr("select to")),
                TeTileDef(tr("Top"), "sel_doc_start", tr("select to")), TeTileDef(tr("Bottom"), "sel_doc_end", tr("select to"))
            )
        )
    }
    val edit = remember {
        listOf(
            listOf(TeTileDef(tr("Copy"), "copy"), TeTileDef(tr("Cut"), "cut"), TeTileDef(tr("Paste"), "paste"), TeTileDef(tr("To end"), "del_to_end", "\u232B")),
            listOf(TeTileDef(tr("Undo"), "undo", null, true), TeTileDef(tr("Redo"), "redo", null, true), TeTileDef(tr("Word"), "del_word_back", "\u232B", true), TeTileDef(tr("Word"), "del_word_fwd", "\u2326", true)),
            listOf(TeTileDef(tr("Line"), "del_line", "\u232B"), TeTileDef(tr("Duplicate"), "dup_line"), TeTileDef(tr("Line") + " \u2191", "line_up", null, true), TeTileDef(tr("Line") + " \u2193", "line_down", null, true))
        )
    }
    val case = remember {
        listOf(
            listOf(TeTileDef("ABC", "case_upper", tr("Upper")), TeTileDef("abc", "case_lower", tr("Lower")), TeTileDef("Abc", "case_title", tr("Title")), TeTileDef("Abc.", "case_sentence", tr("Sentence"))),
            listOf(TeTileDef("aBC", "case_swap", tr("Swap")), TeTileDef(tr("Trim"), "trim", tr("spaces")), TeTileDef(tr("One line"), "one_line"), TeTileDef(tr("Clear"), "clear_all", tr("all text")))
        )
    }
    Column(
        modifier = Modifier.fillMaxSize().panelSurface(palette).padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(Modifier.fillMaxWidth().height(34.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            names.forEachIndexed { i, name ->
                val on = tab == i
                Box(
                    Modifier.weight(1f).fillMaxHeight().clip(CircleShape).glassFill(if (on) palette.accent else palette.func, CircleShape).clickable { tab = i },
                    contentAlignment = Alignment.Center
                ) {
                    Text(name, color = if (on) palette.onAccent else palette.onFunc, fontFamily = font, fontWeight = FontWeight.Bold, fontSize = 13.sp, maxLines = 1)
                }
            }
        }
        val body = Modifier.weight(1f).fillMaxWidth()
        when (tab) {
            0 -> Row(body, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                TeTrackpad(actions, palette, font, Modifier.weight(1.6f).fillMaxHeight())
                TeGrid(move, state, actions, palette, font, Modifier.weight(2.4f).fillMaxHeight())
            }
            1 -> TeGrid(select, state, actions, palette, font, body)
            2 -> TeGrid(edit, state, actions, palette, font, body)
            else -> TeGrid(case, state, actions, palette, font, body)
        }
    }
}

@Composable
private fun TeGrid(rows: List<List<TeTileDef>>, state: KeyboardState, actions: KeyboardActions, palette: KeyPalette, font: FontFamily, modifier: Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        for (row in rows) {
            Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for (t in row) {
                    TeTile(t, t.id == "select" && state.selectMode, palette, font, Modifier.weight(1f).fillMaxHeight()) { actions.editKey(t.id) }
                }
            }
        }
    }
}

/** One button. Buttons that move or delete repeat while they are held. */
@Composable
private fun TeTile(def: TeTileDef, selected: Boolean, palette: KeyPalette, font: FontFamily, modifier: Modifier, onClick: () -> Unit) {
    val bg = if (selected) palette.accent else palette.func
    val fg = if (selected) palette.onAccent else palette.onFunc
    val click by rememberUpdatedState(onClick)
    val scope = rememberCoroutineScope()
    val gesture = if (def.repeat) {
        Modifier.pointerInput(Unit) {
            detectTapGestures(onPress = {
                click()
                val job = scope.launch {
                    delay(380)
                    while (true) {
                        click()
                        delay(60)
                    }
                }
                tryAwaitRelease()
                job.cancel()
            })
        }
    } else Modifier.clickable { click() }
    Box(modifier.clip(RoundedCornerShape(14.dp)).glassFill(bg, RoundedCornerShape(14.dp)).then(gesture), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                def.label, color = fg, fontFamily = font, fontWeight = FontWeight.Bold, fontSize = 15.sp,
                maxLines = 2, textAlign = TextAlign.Center, overflow = TextOverflow.Ellipsis
            )
            if (def.sub != null) {
                Text(def.sub, color = fg.copy(alpha = 0.7f), fontFamily = font, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/** Drag a finger to move the cursor: sideways one character per step, up and down one line per step. */
@Composable
private fun TeTrackpad(actions: KeyboardActions, palette: KeyPalette, font: FontFamily, modifier: Modifier) {
    val density = LocalDensity.current
    val stepX = with(density) { 12.dp.toPx() }
    val stepY = with(density) { 26.dp.toPx() }
    val acc = remember { FloatArray(2) }
    Box(
        modifier.clip(RoundedCornerShape(18.dp)).glassFill(palette.func, RoundedCornerShape(18.dp)).pointerInput(Unit) {
            detectDragGestures(onDragStart = { acc[0] = 0f; acc[1] = 0f }) { change, drag ->
                change.consume()
                acc[0] += drag.x
                acc[1] += drag.y
                var guard = 0
                while (acc[0] >= stepX && guard++ < 12) { actions.editKey("right"); acc[0] -= stepX }
                while (acc[0] <= -stepX && guard++ < 24) { actions.editKey("left"); acc[0] += stepX }
                while (acc[1] >= stepY && guard++ < 30) { actions.editKey("down"); acc[1] -= stepY }
                while (acc[1] <= -stepY && guard++ < 36) { actions.editKey("up"); acc[1] += stepY }
            }
        },
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(8.dp)) {
            Text("\u2725", color = palette.onFunc, fontSize = 30.sp)
            Text(tr("Drag to move the cursor"), color = palette.muted, fontFamily = font, fontSize = 11.sp, textAlign = TextAlign.Center, maxLines = 3)
        }
    }
}
