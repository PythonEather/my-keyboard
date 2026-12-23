package com.expressive.keyboard

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.layoutId
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp

// 12.2.0 beta 110: the building blocks of the redesigned Animations page and of "Your engine".

/** Full width inside a settings section, so the tile grid does not squeeze it. */
@Composable
internal fun AnimStack(content: @Composable ColumnScope.() -> Unit) =
    Column(Modifier.layoutId(WIDE_TILE_ID).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp), content = content)

/** A connected group: big corners outside, small ones between the rows. */
@Composable
internal fun AnimGroup(content: @Composable ColumnScope.() -> Unit) =
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)), verticalArrangement = Arrangement.spacedBy(2.dp), content = content)

@Composable
internal fun AnimRow(
    title: String, note: String?, onClick: (() -> Unit)? = null, trailing: (@Composable () -> Unit)? = null
) {
    val cs = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(4.dp)).background(cs.surfaceContainerHigh)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .heightIn(min = 70.dp).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Column(Modifier.weight(1f)) {
            Text(tr(title), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = cs.onSurface)
            if (note != null) Text(tr(note), style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
        }
        trailing?.invoke()
    }
}

@Composable
internal fun AnimSwitchRow(title: String, note: String, checked: Boolean, onChange: (Boolean) -> Unit) =
    AnimRow(title, note, onClick = { onChange(!checked) }) { Switch(checked, onChange) }

/** Thick slider with its value; the value is saved when the finger lifts. */
@Composable
internal fun AnimValueRow(
    title: String, value: Float, range: ClosedFloatingPointRange<Float>, format: (Float) -> String, onCommit: (Float) -> Unit
) {
    val cs = MaterialTheme.colorScheme
    var v by remember(value) { mutableStateOf(value) }
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(4.dp)).background(cs.surfaceContainerHigh).padding(horizontal = 16.dp, vertical = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(tr(title), Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            Text(format(v), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.ExtraBold, color = cs.primary)
        }
        SettingsSlider(value = v, onValueChange = { v = it }, valueRange = range, onValueChangeFinished = { onCommit(v) })
    }
}

/** Option tiles: the chosen one morphs round and fills with the accent. */
@Composable
internal fun MorphTiles(options: List<TileOption>, selected: String, columns: Int = 3, onSelect: (String) -> Unit) {
    val cs = MaterialTheme.colorScheme
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        options.chunked(columns).forEach { row ->
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Max), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { o ->
                    val on = o.id == selected
                    val corner by animateDpAsState(if (on) 44.dp else 16.dp, spring(dampingRatio = 0.6f, stiffness = 500f), label = "corner")
                    val fill by animateColorAsState(if (on) cs.primary else cs.surfaceContainerHigh, label = "fill")
                    val ink = if (on) cs.onPrimary else cs.onSurface
                    Column(
                        Modifier.weight(1f).fillMaxHeight().heightIn(min = 92.dp)
                            .clip(RoundedCornerShape(corner.coerceAtLeast(0.dp))).background(fill)
                            .selectable(selected = on, role = Role.RadioButton) { onSelect(o.id) }.padding(8.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically)
                    ) {
                        val w = if (o.glyph == TileGlyph.SMALL) 24.dp else 34.dp
                        Box(
                            Modifier.padding(top = if (o.glyph == TileGlyph.LOW) 8.dp else 0.dp).size(w, 16.dp)
                                .border(2.dp, ink.copy(alpha = if (o.glyph == TileGlyph.LIGHT) 0.4f else if (o.glyph == TileGlyph.DASHED) 0.25f else 1f), RoundedCornerShape(6.dp))
                        )
                        Text(tr(o.label), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, color = ink, textAlign = TextAlign.Center)
                    }
                }
                repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}
