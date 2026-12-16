@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.foundation.ExperimentalFoundationApi::class
)

package com.expressive.keyboard

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Height
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layoutId
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt

// ============================================================================
// Tiles for the redesigned Size and position and Animations pages: compact slider tiles (name, big value,
// slim bar), option tiles with a small picture, round-icon cards, and the page cards (live preview, info).
// They sit inside SettingsSection and follow the same section look as every other row.
// ============================================================================

/** A full-width piece of a section that draws its own tiles: the section grid gives it the whole width and no card behind it. */
internal const val WIDE_TILE_ID = "wideTile"

/** One cell of [GridTiles]: it draws itself inside the modifier it is given (equal width, equal height in its row). */
internal typealias TileCell = @Composable (Modifier) -> Unit

/** Cells in rows of [columns]. A row with fewer cells than columns lets them share the row. */
@Composable
internal fun GridTiles(columns: Int, cells: List<TileCell>) {
    Column(Modifier.layoutId(WIDE_TILE_ID).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        cells.chunked(columns).forEach { rowCells ->
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Max), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                rowCells.forEach { cell -> cell(Modifier.weight(1f).fillMaxHeight()) }
            }
        }
    }
}

/** A slider tile as a grid cell. Written to the settings once, when the finger lifts. */
internal fun sliderCell(
    title: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    format: (Float) -> String,
    onCommit: (Float) -> Unit,
    steps: Int = 0
): TileCell = { m -> SliderTile(title, value, range, format, onCommit, m, steps) }

/** A button tile as a grid cell (the Reset tile). */
internal fun buttonCell(icon: ImageVector, label: String, onClick: () -> Unit): TileCell = { m ->
    val cs = MaterialTheme.colorScheme
    Box(
        m.clip(RoundedCornerShape(24.dp)).background(glassSurface(cs.surfaceBright)).clickable(onClick = onClick).padding(12.dp),
        contentAlignment = Alignment.Center
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(icon, null, tint = cs.onSurface, modifier = Modifier.size(20.dp))
            Text(tr(label), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = cs.onSurface, maxLines = 1)
        }
    }
}

/**
 * The slim bar of a tile: a rounded track with the filled part in the accent colour and no handle. A tap jumps to the place,
 * a drag follows the finger. [onFinished] runs when the finger lifts.
 */
@Composable
internal fun SlimSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    range: ClosedFloatingPointRange<Float>,
    modifier: Modifier = Modifier,
    steps: Int = 0,
    onFinished: () -> Unit = {}
) {
    val cs = MaterialTheme.colorScheme
    val span = range.endInclusive - range.start
    val fraction = if (span > 0f) ((value - range.start) / span).coerceIn(0f, 1f) else 0f
    var widthPx by remember { mutableFloatStateOf(1f) }
    val change by rememberUpdatedState(onValueChange)
    val finish by rememberUpdatedState(onFinished)
    fun valueAt(x: Float): Float {
        var f = (x / widthPx).coerceIn(0f, 1f)
        if (steps > 0) f = (f * (steps + 1)).roundToInt() / (steps + 1f)
        return range.start + f * span
    }
    val phase = LocalWavePhase.current
    Box(
        modifier.fillMaxWidth().height(28.dp)
            .onSizeChanged { widthPx = it.width.toFloat().coerceAtLeast(1f) }
            .pointerInput(range, steps) {
                detectTapGestures(onTap = { o ->
                    change(valueAt(o.x))
                    finish()
                })
            }
            .pointerInput(range, steps) {
                detectHorizontalDragGestures(
                    onDragStart = { o -> change(valueAt(o.x)) },
                    onDragEnd = { finish() },
                    onDragCancel = { finish() },
                    onHorizontalDrag = { c, _ ->
                        c.consume()
                        change(valueAt(c.position.x))
                    }
                )
            }
            .semantics {
                progressBarRangeInfo = ProgressBarRangeInfo(value.coerceIn(range.start, range.endInclusive), range, 0)
                setProgress { v ->
                    change(v.coerceIn(range.start, range.endInclusive))
                    finish()
                    true
                }
            },
        contentAlignment = Alignment.CenterStart
    ) {
        if (phase != null) WavyTrackLine(fraction, cs.primary, cs.secondaryContainer, Modifier.height(28.dp), handle = true)
        else {
            Box(Modifier.fillMaxWidth().height(8.dp).clip(CircleShape).background(cs.secondaryContainer))
            Box(Modifier.fillMaxWidth(fraction).height(8.dp).clip(CircleShape).background(cs.primary))
        }
    }
}

/** A compact tile: the name on top, the value big in the accent colour, the slim bar under it. */
@Composable
internal fun SliderTile(
    title: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    format: (Float) -> String,
    onCommit: (Float) -> Unit,
    modifier: Modifier = Modifier,
    steps: Int = 0
) {
    val cs = MaterialTheme.colorScheme
    var local by remember(value) { mutableFloatStateOf(value) }
    Column(
        modifier.clip(RoundedCornerShape(24.dp)).background(glassSurface(cs.surfaceBright))
            .padding(start = 14.dp, end = 14.dp, top = 12.dp, bottom = 8.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Text(tr(title), style = MaterialTheme.typography.labelLarge, color = cs.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.weight(1f))
        Text(
            format(local), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.ExtraBold,
            color = cs.primary, maxLines = 1, overflow = TextOverflow.Ellipsis
        )
        SlimSlider(local, { local = it }, range, steps = steps, onFinished = { onCommit(local) })
    }
}

/** A cookie-shaped round icon, the size of the cards on these pages. */
@Composable
internal fun BlobBadge(
    icon: ImageVector,
    size: Dp = 52.dp,
    container: Color = MaterialTheme.colorScheme.secondaryContainer,
    tint: Color = MaterialTheme.colorScheme.onSecondaryContainer
) {
    val look = LocalSubpageLook.current
    val spec = remember(look?.wavy) { if (look?.wavy == true) WavySpec.of(ExpressiveShapePreset.COOKIE_12) else WavySpec.Circle }
    Box(Modifier.size(size).wavyBackground(spec, container), contentAlignment = Alignment.Center) {
        Icon(icon, null, tint = tint, modifier = Modifier.size(size * 0.46f))
    }
}

@Composable
private fun RoundChevron() {
    val cs = MaterialTheme.colorScheme
    Box(Modifier.size(36.dp).clip(CircleShape).background(cs.surfaceContainerHighest), contentAlignment = Alignment.Center) {
        Icon(Icons.Rounded.ChevronRight, null, tint = cs.onSurfaceVariant, modifier = Modifier.size(20.dp))
    }
}

/** A row with a round icon, a bold name, a short text, and a round arrow (or [trailing]). */
@Composable
internal fun ActionCard(icon: ImageVector, title: String, subtitle: String?, onClick: () -> Unit, trailing: (@Composable () -> Unit)? = null) {
    val cs = MaterialTheme.colorScheme
    GroupItem(onClick = onClick) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            BlobBadge(icon)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(tr(title), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = cs.onSurface)
                if (subtitle != null) Text(tr(subtitle), style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant)
            }
            if (trailing != null) trailing() else RoundChevron()
        }
    }
}

/** A switch row: round icon, bold name, a text under it, the switch on the right. The whole row is the button. */
@Composable
internal fun ToggleCard(icon: ImageVector, title: String, subtitle: String?, checked: Boolean, onChange: (Boolean) -> Unit) {
    val cs = MaterialTheme.colorScheme
    GroupItem(onClick = { onChange(!checked) }) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            BlobBadge(icon)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(tr(title), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = cs.onSurface)
                if (subtitle != null) Text(tr(subtitle), style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant)
            }
            Switch(checked = checked, onCheckedChange = onChange)
        }
    }
}

/** A full-width slider row: round icon and name on the left, the value big on the right, the slim bar under them. */
@Composable
internal fun SliderCard(
    icon: ImageVector,
    title: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    format: (Float) -> String,
    onCommit: (Float) -> Unit,
    steps: Int = 0
) {
    val cs = MaterialTheme.colorScheme
    var local by remember(value) { mutableFloatStateOf(value) }
    GroupItem {
        Column(Modifier.fillMaxWidth().padding(start = 14.dp, end = 14.dp, top = 12.dp, bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                BlobBadge(icon, 44.dp)
                Text(tr(title), Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = cs.onSurface)
                Text(
                    format(local), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.ExtraBold,
                    color = cs.primary, maxLines = 1
                )
            }
            SlimSlider(local, { local = it }, range, steps = steps, onFinished = { onCommit(local) })
        }
    }
}

/** What the little picture of an option tile shows. */
internal enum class TileGlyph { PLAIN, SMALL, LIGHT, TILT, DASHED, LOW }

internal class TileOption(val id: String, val label: String, val glyph: TileGlyph)

@Composable
private fun GlyphBox(kind: TileGlyph, selected: Boolean) {
    val cs = MaterialTheme.colorScheme
    val base = if (selected) cs.primaryContainer else cs.secondaryContainer
    val ink = if (selected) cs.onPrimaryContainer else cs.onSecondaryContainer
    Canvas(Modifier.size(width = 58.dp, height = 44.dp)) {
        val w = size.width
        val h = size.height
        val scale = if (kind == TileGlyph.SMALL) 0.78f else 1f
        val bw = w * 0.86f * scale
        val bh = h * 0.86f * scale
        val left = (w - bw) / 2f
        val top = (h - bh) / 2f + (if (kind == TileGlyph.LOW) h * 0.1f else 0f)
        val alpha = if (kind == TileGlyph.LIGHT) 0.55f else 1f
        val corner = CornerRadius(12.dp.toPx(), 12.dp.toPx())
        val turn = if (kind == TileGlyph.TILT) -8f else 0f
        rotate(turn, pivot = Offset(w / 2f, h / 2f)) {
            if (kind == TileGlyph.DASHED) {
                drawRoundRect(
                    color = ink.copy(alpha = 0.8f), topLeft = Offset(left, top), size = Size(bw, bh), cornerRadius = corner,
                    style = Stroke(width = 2.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f)))
                )
            } else {
                drawRoundRect(color = base.copy(alpha = alpha), topLeft = Offset(left, top), size = Size(bw, bh), cornerRadius = corner)
            }
            val iw = bw * 0.5f
            val ih = bh * 0.3f
            drawRoundRect(
                color = ink.copy(alpha = 0.75f * alpha), topLeft = Offset(left + (bw - iw) / 2f, top + (bh - ih) / 2f),
                size = Size(iw, ih), cornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx()), style = Stroke(width = 1.6.dp.toPx())
            )
        }
    }
}

@Composable
private fun OptionTile(o: TileOption, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val fill by animateColorAsState(if (selected) cs.primary else cs.surfaceContainer, spring(dampingRatio = 1f, stiffness = 1600f), label = "optFill")
    val corner by animateDpAsState(if (selected) 28.dp else 22.dp, spring(dampingRatio = 0.6f, stiffness = 800f), label = "optCorner")
    val ink = if (selected) cs.onPrimary else cs.onSurface
    val phase = LocalWavePhase.current
    Column(
        modifier.clip(RoundedCornerShape(corner)).background(fill)
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .padding(horizontal = 6.dp, vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterVertically)
    ) {
        // beta 54: the picture of the chosen option wobbles like jelly
        Box(Modifier.graphicsLayer {
            val p = phase
            if (selected && p != null) {
                val s = 1f + 0.12f * kotlin.math.sin(p.value)
                scaleX = s
                scaleY = 2f - s
            }
        }) { GlyphBox(o.glyph, selected) }
        Text(
            tr(o.label), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, color = ink,
            textAlign = TextAlign.Center, maxLines = 2
        )
    }
}

/** A card with a title and a grid of option tiles, each with a small picture. The chosen tile is filled with the accent colour. */
@Composable
internal fun OptionGridCard(
    title: String,
    options: List<TileOption>,
    selected: String,
    columns: Int = 3,
    subtitle: String? = null,
    onSelect: (String) -> Unit
) {
    val cs = MaterialTheme.colorScheme
    GroupItem {
        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(tr(title), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = cs.onSurface)
                if (subtitle != null) Text(tr(subtitle), style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant)
            }
            options.chunked(columns).forEach { rowOpts ->
                Row(Modifier.fillMaxWidth().height(IntrinsicSize.Max), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    rowOpts.forEach { o -> OptionTile(o, o.id == selected, Modifier.weight(1f).fillMaxHeight()) { onSelect(o.id) } }
                    repeat(columns - rowOpts.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}

/** A row of pills; the chosen one is filled with the accent colour. A long name wraps to a second line. */
@Composable
internal fun PillChips(options: List<Pair<String, String>>, selected: String, onSelect: (String) -> Unit) {
    val cs = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEach { (id, label) ->
            val on = id == selected
            val fill by animateColorAsState(if (on) cs.primary else cs.surfaceContainer, spring(dampingRatio = 1f, stiffness = 1600f), label = "chipFill")
            Box(
                Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(26.dp)).background(fill)
                    .selectable(selected = on, role = Role.RadioButton, onClick = { onSelect(id) })
                    .padding(horizontal = 8.dp, vertical = 12.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    tr(label), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold,
                    color = if (on) cs.onPrimary else cs.onSurface, textAlign = TextAlign.Center, maxLines = 2
                )
            }
        }
    }
}

/** A card at the top of a page: a big round icon, a name and a line under it, and [content] (a picture) below. */
@Composable
internal fun HeroPreviewCard(icon: ImageVector, title: String, subtitle: String, content: (@Composable () -> Unit)? = null) {
    val cs = MaterialTheme.colorScheme
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(36.dp)).background(glassSurface(cs.primaryContainer)).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            BlobBadge(icon, 56.dp, cs.primary, cs.onPrimary)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(tr(title), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.ExtraBold, color = cs.onPrimaryContainer)
                Text(tr(subtitle), style = MaterialTheme.typography.bodyMedium, color = cs.onPrimaryContainer.copy(alpha = 0.8f))
            }
        }
        if (content != null) {
            Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(glassSurface(cs.surfaceBright))) { content() }
        }
    }
}

/** A text card with a big round icon on the left (the notes at the top of a page). */
@Composable
internal fun InfoBanner(icon: ImageVector, text: String) {
    val cs = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(36.dp)).background(glassSurface(cs.primaryContainer)).padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        BlobBadge(icon, 64.dp, cs.primary, cs.onPrimary)
        Text(tr(text), Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge, color = cs.onPrimaryContainer)
    }
}

/** A tile with a round icon on top, a bold name and a short text. Two of them stand side by side in a section. */
@Composable
internal fun ShareTile(icon: ImageVector, title: String, subtitle: String, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Column(
        Modifier.layoutId(TILE_ID).fillMaxWidth()
            .clip(RoundedCornerShape(28.dp)).background(glassSurface(cs.surfaceBright)).clickable(onClick = onClick).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        BlobBadge(icon, 52.dp)
        Text(tr(title), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = cs.onSurface)
        Text(tr(subtitle), style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant)
    }
}

/** A big card with a plus: the first thing to tap when there is nothing yet (a new animation). */
@Composable
internal fun CreateCard(icon: ImageVector, title: String, subtitle: String, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Column(
        Modifier.layoutId(WIDE_TILE_ID).fillMaxWidth()
            .clip(RoundedCornerShape(28.dp)).background(glassSurface(cs.primaryContainer)).clickable(onClick = onClick).padding(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        BlobBadge(icon, 72.dp, cs.primary, cs.onPrimary)
        Text(tr(title), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.ExtraBold, color = cs.onPrimaryContainer, textAlign = TextAlign.Center)
        Text(tr(subtitle), style = MaterialTheme.typography.bodyMedium, color = cs.onPrimaryContainer.copy(alpha = 0.85f), textAlign = TextAlign.Center)
    }
}

/** The empty state of a list: a dashed frame, a big plus, a line of text and one button. */
@Composable
internal fun EmptyStateCard(icon: ImageVector, title: String, subtitle: String, button: String, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val dash = cs.primary
    GroupItem {
        Box(Modifier.fillMaxWidth().padding(8.dp)) {
            Column(
                Modifier.fillMaxWidth()
                    .drawDashedFrame(dash)
                    .padding(horizontal = 16.dp, vertical = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                BlobBadge(icon, 72.dp, cs.primary, cs.onPrimary)
                Text(tr(title), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.ExtraBold, color = cs.onSurface, textAlign = TextAlign.Center)
                Text(tr(subtitle), style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant, textAlign = TextAlign.Center)
                Spacer(Modifier.height(4.dp))
                Box(
                    Modifier.fillMaxWidth().clip(CircleShape).background(cs.primary).clickable(onClick = onClick).padding(vertical = 16.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(tr(button), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.ExtraBold, color = cs.onPrimary, textAlign = TextAlign.Center)
                }
            }
        }
    }
}

private fun Modifier.drawDashedFrame(color: Color): Modifier = this.drawBehind {
    drawRoundRect(
        color = color, cornerRadius = CornerRadius(28.dp.toPx(), 28.dp.toPx()),
        style = Stroke(width = 2.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(18f, 12f)))
    )
}

/** A small pill button for a row ("Del"). */
@Composable
internal fun RowPillButton(label: String, color: Color, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Box(
        Modifier.clip(CircleShape).background(cs.surfaceContainerHighest).clickable(onClick = onClick).padding(horizontal = 18.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(tr(label), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = color, maxLines = 1)
    }
}

// ---------------------------------------------------------------------------------------------- pictures

/** The colour wave as a strip: a bright band in the middle that fades out to both sides. */
@Composable
internal fun WaveStrip(strength: Float) {
    val cs = MaterialTheme.colorScheme
    Box(Modifier.layoutId(WIDE_TILE_ID).fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(glassSurface(cs.surfaceBright)).padding(12.dp)) {
        Box(
            Modifier.fillMaxWidth().height(32.dp).clip(CircleShape).background(
                Brush.horizontalGradient(listOf(cs.secondaryContainer, cs.primary.copy(alpha = strength.coerceIn(0.2f, 1f)), cs.secondaryContainer))
            )
        )
    }
}

/** Nine keys, the middle one pressed; the other eight show how the neighbours move (pushed away, pulled in, swirled), then the choice. */
@Composable
internal fun NeighbourCard(mode: String, onSelect: (String) -> Unit) {
    val cs = MaterialTheme.colorScheme
    GroupItem {
        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                for (r in 0..2) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        for (c in 0..2) {
                            val centre = r == 1 && c == 1
                            val k = when (mode) { "TOWARD" -> -0.12f; "SWIRL" -> 0f; else -> 0.12f }
                            Box(
                                Modifier.size(width = 64.dp, height = 40.dp)
                                    .graphicsLayer {
                                        if (!centre) {
                                            translationX = (c - 1) * k * size.width
                                            translationY = (r - 1) * k * size.height
                                            rotationZ = if (mode == "SWIRL") 14f else 0f
                                        }
                                    }
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(if (centre) cs.primary else cs.secondaryContainer.copy(alpha = 0.55f))
                            )
                        }
                    }
                }
            }
            Text(tr("Как двигаются соседи"), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = cs.onSurface)
            PillChips(listOf("AWAY" to "Отталкиваются", "TOWARD" to "Притягиваются", "SWIRL" to "Закручиваются"), mode, onSelect)
        }
    }
}

/** The keyboard drawn small, from the current numbers: key height, corner, gap, row gap, frame and the width of the one-hand or floating mode. */
@Composable
internal fun SizeLivePreview(settings: KeyboardSettings) {
    val cs = MaterialTheme.colorScheme
    val oneHand = settings.oneHanded
    val frac = when {
        settings.floating -> settings.floatWidth
        oneHand != "OFF" -> settings.oneHandedWidth
        else -> settings.keyboardWidth
    }.coerceIn(0.3f, 1f)
    val keyH = (settings.keyHeightDp * 0.5f).coerceIn(14f, 40f).dp
    val corner = (settings.cornerRadiusDp * 0.5f).dp
    val gap = (settings.keySpacingDp * 0.75f).dp
    val rowGap = (settings.rowSpacingDp * 0.6f).dp
    val pad = settings.sidePaddingDp.coerceIn(4f, 12f).dp
    HeroPreviewCard(Icons.Rounded.Height, "Live preview", "Height, width, floating mode and one-handed mode") {
        Box(
            Modifier.fillMaxWidth().padding(10.dp),
            contentAlignment = when (oneHand) { "LEFT" -> Alignment.CenterStart; "RIGHT" -> Alignment.CenterEnd; else -> Alignment.Center }
        ) {
            Column(
                Modifier.fillMaxWidth(frac).clip(RoundedCornerShape(16.dp)).background(cs.surfaceContainerHighest).padding(pad),
                verticalArrangement = Arrangement.spacedBy(rowGap)
            ) {
                listOf(10, 9, 9).forEach { n ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(gap)) {
                        repeat(n) { Box(Modifier.weight(1f).height(keyH).clip(RoundedCornerShape(corner)).background(cs.surface)) }
                    }
                }
            }
        }
    }
}

/** The bottom row: where the emoji key stands and how wide it is. */
@Composable
internal fun EmojiStripPreview(settings: KeyboardSettings) {
    val cs = MaterialTheme.colorScheme
    val order = when (settings.emojiKeyPos) {
        "START" -> listOf("emoji", "lang", "space", "enter")
        "AFTER_SPACE" -> listOf("lang", "space", "emoji", "enter")
        else -> listOf("lang", "emoji", "space", "enter")
    }
    Row(
        Modifier.layoutId(WIDE_TILE_ID).fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(glassSurface(cs.surfaceBright)).padding(12.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        order.forEach { id ->
            val w = when (id) { "emoji" -> settings.emojiKeyWidth; "space" -> 4f; "enter" -> 1.4f; else -> 1f }
            Box(
                Modifier.weight(w).height(36.dp).clip(RoundedCornerShape(14.dp))
                    .background(if (id == "emoji") cs.primary else cs.surfaceContainerHigh)
            )
        }
    }
}

/** The frame: five keys inside a tray as wide and as padded as the sliders say. */
@Composable
internal fun FramePreview(settings: KeyboardSettings) {
    val cs = MaterialTheme.colorScheme
    Box(
        Modifier.layoutId(WIDE_TILE_ID).fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(glassSurface(cs.surfaceBright)).padding(12.dp),
        contentAlignment = Alignment.Center
    ) {
        Row(
            Modifier.fillMaxWidth(settings.keyboardWidth.coerceIn(0.5f, 1f)).clip(RoundedCornerShape(20.dp)).background(cs.primaryContainer)
                .padding(horizontal = settings.sidePaddingDp.coerceIn(2f, 16f).dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            repeat(5) { Box(Modifier.weight(1f).height(30.dp).clip(RoundedCornerShape(10.dp)).background(cs.surface)) }
        }
    }
}

/** The bar above the keys: the top bar and the paste offer, each as high as its slider says. */
@Composable
internal fun BarPreview(headerDp: Float, pasteDp: Float) {
    val cs = MaterialTheme.colorScheme
    Column(
        Modifier.layoutId(WIDE_TILE_ID).fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(glassSurface(cs.surfaceBright)).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Box(
            Modifier.fillMaxWidth().height(headerDp.dp).clip(RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp)).background(cs.secondaryContainer),
            contentAlignment = Alignment.Center
        ) { Text("${tr("Top bar")} · ${headerDp.roundToInt()} dp", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, color = cs.onSecondaryContainer) }
        Box(
            Modifier.fillMaxWidth().height(pasteDp.dp).clip(RoundedCornerShape(bottomStart = 16.dp, bottomEnd = 16.dp)).background(cs.primaryContainer),
            contentAlignment = Alignment.Center
        ) { Text("${tr("Paste offer")} · ${pasteDp.roundToInt()} dp", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, color = cs.onPrimaryContainer) }
    }
}

/** Keyboard density: the letter A grows with the number, the chosen pill is filled. */
@Composable
internal fun DpiCard(selected: String, systemDpi: Int, onSelect: (String) -> Unit) {
    val cs = MaterialTheme.colorScheme
    val opts = listOf("0" to "Auto", "320" to "320", "360" to "360", "420" to "420", "480" to "480", "560" to "560")
    GroupItem {
        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(tr("Плотность экрана клавиатуры"), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = cs.onSurface)
            Text(
                tr("Меняет только клавиатуру, а не весь телефон. Больше DPI — всё крупнее, меньше — мельче. Сейчас в системе: {0} dpi", systemDpi),
                style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.Bottom) {
                opts.forEachIndexed { i, (id, label) ->
                    val on = id == selected
                    val fill by animateColorAsState(if (on) cs.primary else cs.surfaceContainer, spring(dampingRatio = 1f, stiffness = 1600f), label = "dpiFill")
                    Column(
                        Modifier.weight(1f).selectable(selected = on, role = Role.RadioButton, onClick = { onSelect(id) }),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text("A", fontSize = (16 + i * 5).sp, fontWeight = FontWeight.ExtraBold, color = if (on) cs.primary else cs.onSurface)
                        Box(Modifier.fillMaxWidth().clip(CircleShape).background(fill).padding(vertical = 10.dp), contentAlignment = Alignment.Center) {
                            Text(tr(label), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, color = if (on) cs.onPrimary else cs.onSurface, maxLines = 1)
                        }
                    }
                }
            }
        }
    }
}

/** One-handed mode: three little phones with the keys in the middle, on the left or on the right. */
@Composable
internal fun OneHandCard(selected: String, onSelect: (String) -> Unit) {
    val cs = MaterialTheme.colorScheme
    val opts = listOf("OFF" to "Выкл", "LEFT" to "Слева", "RIGHT" to "Справа")
    GroupItem {
        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(tr("Положение"), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = cs.onSurface)
                Text(tr("Также включается кнопкой ⇄ на панели инструментов"), style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant)
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                opts.forEach { (id, label) ->
                    val on = id == selected
                    val shape = RoundedCornerShape(20.dp)
                    Column(
                        Modifier.weight(1f).selectable(selected = on, role = Role.RadioButton, onClick = { onSelect(id) }),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Box(
                            Modifier.fillMaxWidth().height(104.dp).clip(shape)
                                .background(if (on) cs.primaryContainer else cs.surfaceContainer)
                                .border(2.dp, if (on) cs.primary else cs.surfaceContainerHighest, shape)
                                .padding(8.dp),
                            contentAlignment = when (id) { "LEFT" -> Alignment.BottomStart; "RIGHT" -> Alignment.BottomEnd; else -> Alignment.BottomCenter }
                        ) {
                            Box(Modifier.fillMaxWidth(if (id == "OFF") 1f else 0.72f).height(30.dp).clip(RoundedCornerShape(10.dp)).background(cs.primary))
                        }
                        val fill by animateColorAsState(if (on) cs.primary else cs.surfaceContainer, spring(dampingRatio = 1f, stiffness = 1600f), label = "handFill")
                        Box(Modifier.fillMaxWidth().clip(CircleShape).background(fill).padding(vertical = 12.dp), contentAlignment = Alignment.Center) {
                            Text(tr(label), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, color = if (on) cs.onPrimary else cs.onSurface, maxLines = 1)
                        }
                    }
                }
            }
        }
    }
}

/** A small keyboard window with its drag bar, floating over a plain background. */
@Composable
internal fun FloatingPreview() {
    val cs = MaterialTheme.colorScheme
    Box(
        Modifier.layoutId(WIDE_TILE_ID).fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(glassSurface(cs.surfaceBright)).padding(12.dp),
        contentAlignment = Alignment.Center
    ) {
        Box(Modifier.fillMaxWidth().height(150.dp).clip(RoundedCornerShape(24.dp)).background(cs.surfaceContainerHighest), contentAlignment = Alignment.Center) {
            Column(
                Modifier.fillMaxWidth(0.66f).clip(RoundedCornerShape(20.dp)).background(cs.primaryContainer)
                    .border(2.dp, cs.primary, RoundedCornerShape(20.dp)).padding(10.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box(Modifier.size(width = 84.dp, height = 14.dp).clip(CircleShape).background(cs.primary))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    repeat(6) { Box(Modifier.weight(1f).height(28.dp).clip(RoundedCornerShape(8.dp)).background(cs.surfaceBright)) }
                }
            }
        }
    }
}

/** A card with a title, a line under it and a row of pills. */
@Composable
internal fun OptionPillCard(title: String, subtitle: String?, options: List<Pair<String, String>>, selected: String, onSelect: (String) -> Unit) {
    val cs = MaterialTheme.colorScheme
    GroupItem {
        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(tr(title), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = cs.onSurface)
                if (subtitle != null) Text(tr(subtitle), style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant)
            }
            PillChips(options, selected, onSelect)
        }
    }
}
