package com.expressive.keyboard

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Info
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import java.util.Locale
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

// ============================================================================
// 12.2.0 beta 78: the live tabs of the Diagnostics page (CPU, GPU, Memory, Threads). They read LiveMonitor once a second and PerfRecorder.live
// for the frame numbers. A number the phone does not give is shown as "not readable", never as a guess. Everything moves with springs:
// the gauges overshoot and settle, numbers count up, bars stretch, cards pop in one after another, graphs draw themselves in.
// ============================================================================

internal const val DIAG_TAB_CPU = 0
internal const val DIAG_TAB_GPU = 1
internal const val DIAG_TAB_MEMORY = 2
internal const val DIAG_TAB_THREADS = 3

private fun fmt(v: Double, decimals: Int): String = String.format(Locale.US, "%." + decimals + "f", v)

/** Samples the monitor while a live tab is on screen, and counts up once a second so the tab redraws. */
@Composable
private fun rememberLiveTick(): Int {
    val context = LocalContext.current
    var tick by remember { mutableIntStateOf(0) }
    DisposableEffect(Unit) {
        LiveMonitor.acquire(context)
        onDispose { LiveMonitor.release() }
    }
    LaunchedEffect(Unit) {
        while (true) {
            delay(1000)
            tick++
        }
    }
    return tick
}

@Composable
internal fun WindowPicker(win: String, onChange: (String) -> Unit) {
    ButtonGroup(listOf("60" to "1m", "120" to "2m", "300" to "5m", "600" to "10m"), win, onChange)
}

@Composable
private fun LiveCard(color: Color, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier.fillMaxWidth().clip(RoundedCornerShape(36.dp)).background(color).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        content = content
    )
}

@Composable
private fun WhiteCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    val cs = MaterialTheme.colorScheme
    Column(
        modifier.fillMaxWidth().clip(RoundedCornerShape(32.dp)).background(glassSurface(cs.surfaceBright)).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        content = content
    )
}

/** A small round chip: [dot] is the colour of a status light, or null for none. */
@Composable
private fun Chip(text: String, dot: Color?, modifier: Modifier = Modifier) {
    val cs = MaterialTheme.colorScheme
    Row(
        modifier.clip(CircleShape).background(cs.surface).padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        if (dot != null) {
            // the status light breathes
            val pulse = rememberInfiniteTransition(label = "dot")
            val a by pulse.animateFloat(1f, 0.45f, infiniteRepeatable(tween(900), RepeatMode.Reverse), label = "dotAlpha")
            Box(Modifier.size(10.dp).graphicsLayer { alpha = a }.clip(CircleShape).background(dot))
        }
        Text(text, style = MaterialTheme.typography.titleSmall, color = cs.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/**
 * The ring: a 270 degree arc that springs to its value and overshoots a little, a knob at its end, and a slow breathing.
 * [center] draws what is inside the ring.
 */
@Composable
private fun RingGauge(fraction: Float, ring: Color, track: Color, diameter: Dp, center: @Composable ColumnScope.() -> Unit) {
    val f by animateFloatAsState(fraction.coerceIn(0f, 1f), spring(dampingRatio = 0.5f, stiffness = 90f), label = "gauge")
    val breathe = rememberInfiniteTransition(label = "breathe")
    val scale by breathe.animateFloat(1f, 1.025f, infiniteRepeatable(tween(2200, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "breatheScale")
    Box(
        Modifier.size(diameter).graphicsLayer { scaleX = scale; scaleY = scale },
        contentAlignment = Alignment.Center
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val stroke = this.size.minDimension * 0.115f
            val inset = stroke / 2f
            val arc = Size(this.size.width - stroke, this.size.height - stroke)
            val style = Stroke(width = stroke, cap = StrokeCap.Round)
            drawArc(color = track, startAngle = 135f, sweepAngle = 270f, useCenter = false, topLeft = Offset(inset, inset), size = arc, style = style)
            drawArc(color = ring, startAngle = 135f, sweepAngle = (270f * f).coerceAtLeast(0.01f), useCenter = false, topLeft = Offset(inset, inset), size = arc, style = style)
            val angle = Math.toRadians((135f + 270f * f).toDouble())
            val r = arc.width / 2f
            val knob = Offset(this.size.width / 2f + (r * cos(angle)).toFloat(), this.size.height / 2f + (r * sin(angle)).toFloat())
            drawCircle(Color.White.copy(alpha = 0.85f), stroke * 0.2f, knob)
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally, content = center)
    }
}

/**
 * A line graph. It draws itself in from the left when the tab opens, fills under the line when [fill] is set, and marks the points in
 * [ticks] (indexes into [values]) with dots, for example where a garbage collection ran.
 */
@Composable
private fun Sparkline(
    values: List<Float>, color: Color, modifier: Modifier = Modifier, fill: Boolean = false,
    lo: Float? = null, hi: Float? = null, ticks: List<Int> = emptyList(), tickColor: Color = color
) {
    val reveal = remember { Animatable(0f) }
    LaunchedEffect(Unit) { reveal.animateTo(1f, tween(900, easing = FastOutSlowInEasing)) }
    val cs = MaterialTheme.colorScheme
    val grid = cs.outlineVariant.copy(alpha = 0.6f)
    Canvas(modifier.fillMaxWidth().height(120.dp)) {
        val w = this.size.width
        val h = this.size.height
        for (k in 0..2) drawLine(grid, Offset(0f, h * k / 2f), Offset(w, h * k / 2f), 2f)
        if (values.size < 2) return@Canvas
        var low = lo ?: values.min()
        var high = hi ?: values.max()
        if (high - low < 0.001f) high = low + 1f
        val pad = h * 0.08f
        fun px(i: Int) = w * i / (values.size - 1).toFloat()
        fun py(v: Float) = (h - pad) - (v.coerceIn(low, high) - low) / (high - low) * (h - 2f * pad)
        val line = Path()
        line.moveTo(px(0), py(values[0]))
        for (i in 1 until values.size) {
            val mx = (px(i - 1) + px(i)) / 2f
            line.cubicTo(mx, py(values[i - 1]), mx, py(values[i]), px(i), py(values[i]))
        }
        clipRect(0f, 0f, w * reveal.value, h) {
            if (fill) {
                val area = Path()
                area.addPath(line)
                area.lineTo(w, h)
                area.lineTo(0f, h)
                area.close()
                drawPath(area, color.copy(alpha = 0.16f))
            }
            drawPath(line, color, style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
            for (i in ticks) if (i in values.indices) drawCircle(tickColor, 5.dp.toPx(), Offset(px(i), py(values[i])))
        }
    }
}

@Composable
private fun TimeAxis(window: String) {
    val cs = MaterialTheme.colorScheme
    val label = when (window) { "60" -> "1m"; "120" -> "2m"; "300" -> "5m"; else -> "10m" }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label + " " + uiL("ago", "назад"), style = MaterialTheme.typography.labelLarge, color = cs.onSurfaceVariant)
        Text(uiL("Now", "Сейчас"), style = MaterialTheme.typography.labelLarge, color = cs.onSurfaceVariant)
    }
}

@Composable
private fun CardHeader(title: String, note: String?) {
    val cs = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(tr(title), Modifier.weight(1f), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.ExtraBold, color = cs.onSurface)
        if (note != null) Text(note, style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant)
    }
}

/** One tile: a label, a number that counts up when it changes, and a bar that stretches with a spring. */
private class Tile(val label: String, val number: Float?, val decimals: Int, val unit: String?, val fraction: Float?, val text: String? = null)

@Composable
private fun MetricTile(t: Tile, order: Int, modifier: Modifier = Modifier) {
    val cs = MaterialTheme.colorScheme
    val shown by animateFloatAsState(t.number ?: 0f, spring(dampingRatio = 1f, stiffness = 140f), label = "tileNumber")
    val bar by animateFloatAsState((t.fraction ?: 0f).coerceIn(0f, 1f), spring(dampingRatio = 0.6f, stiffness = 170f), label = "tileBar")
    Column(
        modifier.popIn(order).clip(RoundedCornerShape(28.dp)).background(glassSurface(cs.surfaceBright)).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(tr(t.label), style = MaterialTheme.typography.titleSmall, color = cs.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            val value = t.text ?: (if (t.number == null) "-" else fmt(shown.toDouble(), t.decimals))
            Text(value, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.ExtraBold, color = cs.onSurface, maxLines = 1)
            if (t.unit != null && (t.number != null || t.text != null)) {
                Text(t.unit, Modifier.padding(bottom = 3.dp), style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant, maxLines = 1)
            }
        }
        if (t.fraction != null) {
            Box(Modifier.fillMaxWidth().height(8.dp).clip(CircleShape).background(cs.surfaceContainerHighest)) {
                Box(Modifier.fillMaxHeight().fillMaxWidth(bar).clip(CircleShape).background(cs.primary))
            }
        }
    }
}

@Composable
private fun MetricGrid(tiles: List<Tile>, firstOrder: Int = 1) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        var n = firstOrder
        for (row in tiles.chunked(2)) {
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                for (t in row) MetricTile(t, n++, Modifier.weight(1f).fillMaxHeight())
                if (row.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}

/** A dashed box for a number this phone does not give. */
@Composable
private fun NotReadableBox(title: String, text: String, order: Int) {
    val cs = MaterialTheme.colorScheme
    val line = cs.outline
    Column(
        Modifier.fillMaxWidth().popIn(order).drawBehind {
            drawRoundRect(
                line, cornerRadius = CornerRadius(28.dp.toPx()),
                style = Stroke(width = 2.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(18f, 12f)))
            )
        }.padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Text(tr(title), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = cs.onSurface)
        Text(text, style = MaterialTheme.typography.bodyLarge, color = cs.onSurfaceVariant)
    }
}

private fun thermalColor(status: Int): Color = when {
    status < 0 -> Color(0xFF9E9E9E)
    status == 0 -> Color(0xFF2E8B57)
    status <= 2 -> Color(0xFFE0A100)
    else -> Color(0xFFD93025)
}

// ------------------------------------------------------------------------------------------------ CPU

@Composable
internal fun LiveCpuTab(win: String) {
    val tick = rememberLiveTick()
    val cs = MaterialTheme.colorScheme
    val h = remember(tick, win) { LiveMonitor.history(win.toInt()) }
    val now = h.lastOrNull()
    val load = now?.loadPct ?: -1
    val shown by animateFloatAsState(if (load >= 0) load.toFloat() else 0f, spring(dampingRatio = 1f, stiffness = 120f), label = "cpuNumber")
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        LiveCard(cs.primaryContainer, Modifier.popIn(0)) {
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                RingGauge(if (load >= 0) load / 100f else 0f, cs.primary, cs.surface.copy(alpha = 0.55f), 230.dp) {
                    Text(
                        if (load >= 0) shown.roundToInt().toString() + "%" else "-",
                        style = MaterialTheme.typography.displayMedium, fontWeight = FontWeight.ExtraBold, color = cs.onPrimaryContainer
                    )
                    Text(tr("CPU load"), style = MaterialTheme.typography.bodyLarge, color = cs.onPrimaryContainer.copy(alpha = 0.7f))
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally)) {
                val chip = LiveMonitor.chipName()
                Chip((if (chip.isEmpty()) "CPU" else chip) + " · " + LiveMonitor.coreCount() + " " + uiL("cores", "ядер"), null)
                val th = now?.thermal ?: -1
                Chip(uiL("Thermal", "Нагрев") + " · " + LiveMonitor.thermalLabel(th), thermalColor(th))
            }
            val src = now?.loadSource ?: ""
            val note = when {
                now == null -> uiL("Reading the phone...", "Читаю данные...")
                src == "this app" -> uiL("This phone does not share the load of other apps, so this is the load of this app only.", "Телефон не отдаёт нагрузку других приложений: это нагрузка только этого приложения.")
                src == "" -> uiL("CPU load is not readable on this phone.", "Нагрузка процессора недоступна на этом телефоне.")
                else -> null
            }
            if (note != null) Text(note, style = MaterialTheme.typography.bodyMedium, color = cs.onPrimaryContainer.copy(alpha = 0.75f), textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
        }
        WhiteCard(Modifier.popIn(1)) {
            val loads = h.map { it.loadPct }.filter { it >= 0 }
            CardHeader("Load history", if (loads.isEmpty()) null else uiL("peak ", "пик ") + loads.max() + "%")
            Sparkline(loads.map { it.toFloat() }, cs.primary, fill = true, lo = 0f, hi = 100f)
            TimeAxis(win)
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(tr("Clock per core"), Modifier.weight(1f), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.ExtraBold)
            Text("MHz", style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant)
        }
        val tiles = ArrayList<Tile>()
        val clocks = now?.clocksMhz ?: IntArray(0)
        for (i in clocks.indices) {
            val mhz = clocks[i]
            val max = if (i < (now?.maxMhz?.size ?: 0)) now!!.maxMhz[i] else 0
            tiles.add(
                if (mhz < 0) Tile("cpu$i", null, 0, null, 0f, uiL("off", "выкл"))
                else Tile("cpu$i", mhz.toFloat(), 0, null, if (max > 0) mhz / max.toFloat() else 0f)
            )
        }
        if (tiles.isEmpty()) Text(uiL("Core clocks are not readable on this phone.", "Частоты ядер недоступны на этом телефоне."), color = cs.onSurfaceVariant)
        else MetricGrid(tiles, 2)
    }
}

// ------------------------------------------------------------------------------------------------ GPU

@Composable
internal fun LiveGpuTab(win: String) {
    val tick = rememberLiveTick()
    val cs = MaterialTheme.colorScheme
    val seconds = win.toInt()
    val live = remember(tick, win) { PerfRecorder.live(seconds) }
    val now = remember(tick) { LiveMonitor.latest() }
    val refresh = LiveMonitor.refreshHz().let { if (it >= 30f) it else 60f }
    val fps = live?.fps?.toFloat() ?: 0f
    val shown by animateFloatAsState(fps, spring(dampingRatio = 1f, stiffness = 120f), label = "fpsNumber")
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        LiveCard(cs.tertiaryContainer, Modifier.popIn(0)) {
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                RingGauge(fps / refresh, cs.tertiary, cs.surface.copy(alpha = 0.55f), 230.dp) {
                    Text(
                        if (live != null) shown.roundToInt().toString() else "-",
                        style = MaterialTheme.typography.displayMedium, fontWeight = FontWeight.ExtraBold, color = cs.onTertiaryContainer
                    )
                    Text(uiL("frames a second", "кадров в секунду"), style = MaterialTheme.typography.bodyLarge, color = cs.onTertiaryContainer.copy(alpha = 0.7f))
                }
            }
            val name = LiveMonitor.gpuName()
            Text(
                if (name.isEmpty()) uiL("GPU name not read", "Имя GPU не прочитано") else name,
                Modifier.fillMaxWidth(), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.ExtraBold,
                color = cs.onTertiaryContainer, textAlign = TextAlign.Center
            )
            val api = (if (LiveMonitor.glEs().isNotEmpty()) "OpenGL ES " + LiveMonitor.glEs() else "") +
                (if (LiveMonitor.vulkan().isNotEmpty()) (if (LiveMonitor.glEs().isNotEmpty()) " · " else "") + "Vulkan " + LiveMonitor.vulkan() else "")
            if (api.isNotEmpty()) Text(api, Modifier.fillMaxWidth(), style = MaterialTheme.typography.bodyLarge, color = cs.onTertiaryContainer.copy(alpha = 0.75f), textAlign = TextAlign.Center)
            if (live == null) Text(
                uiL("No 3D game is drawing. Open one, and this tab fills while it runs.", "Ни одна 3D-игра не рисует. Откройте игру, и вкладка заполнится."),
                Modifier.fillMaxWidth(), style = MaterialTheme.typography.bodyMedium, color = cs.onTertiaryContainer.copy(alpha = 0.75f), textAlign = TextAlign.Center
            )
        }
        WhiteCard(Modifier.popIn(1)) {
            CardHeader("Frame time", if (live == null) null else uiL("avg ", "в среднем ") + fmt(live.gapMs, 0) + " ms")
            val series = live?.gapSeries ?: emptyList()
            Sparkline(series, cs.tertiary, lo = 0f, hi = maxOf(34f, if (series.isEmpty()) 0f else series.max()))
            TimeAxis(win)
        }
        val tiles = listOf(
            Tile("Swap wait", live?.swapMs?.toFloat(), 1, "ms", live?.let { (it.swapMs / 34.0).toFloat() }),
            Tile("Draw time", live?.drawMs?.toFloat(), 1, "ms", live?.let { (it.drawMs / 34.0).toFloat() }),
            Tile("Draw calls", live?.drawCalls?.toFloat(), 0, null, live?.let { (it.drawCalls / 400.0).toFloat() }),
            Tile("Objects", live?.objects?.toFloat(), 0, null, live?.let { (it.objects / 1500.0).toFloat() })
        )
        MetricGrid(tiles, 2)
        val gpu = now?.gpuLoad ?: -1
        if (gpu >= 0) {
            MetricGrid(listOf(Tile("GPU load", gpu.toFloat(), 0, "%", gpu / 100f)), 6)
            Text(uiL("From ", "Из ") + (now?.gpuSource ?: ""), style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant, modifier = Modifier.padding(horizontal = 6.dp))
        } else {
            NotReadableBox(
                "GPU load",
                uiL(
                    "Not readable on this phone. The Reports tab lists the files that were tested.",
                    "Недоступно на этом телефоне. Вкладка Reports показывает, какие файлы проверены."
                ), 6
            )
        }
    }
}

// ------------------------------------------------------------------------------------------------ Memory

@Composable
internal fun LiveMemoryTab(win: String) {
    val tick = rememberLiveTick()
    val cs = MaterialTheme.colorScheme
    val h = remember(tick, win) { LiveMonitor.history(win.toInt()) }
    val now = h.lastOrNull()
    val total = (now?.totalMb ?: 0).coerceAtLeast(1)
    val game = ((now?.pssMb ?: 0).toFloat() / total).coerceIn(0f, 1f)
    val free = ((now?.freeMb ?: 0).toFloat() / total).coerceIn(0f, 1f)
    val other = (1f - game - free).coerceAtLeast(0f)
    val wGame by animateFloatAsState(game.coerceAtLeast(0.01f), spring(dampingRatio = 0.7f, stiffness = 160f), label = "memGame")
    val wOther by animateFloatAsState(other.coerceAtLeast(0.01f), spring(dampingRatio = 0.7f, stiffness = 160f), label = "memOther")
    val wFree by animateFloatAsState(free.coerceAtLeast(0.01f), spring(dampingRatio = 0.7f, stiffness = 160f), label = "memFree")
    val shown by animateFloatAsState((now?.pssMb ?: 0).toFloat(), spring(dampingRatio = 1f, stiffness = 120f), label = "pssNumber")
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        LiveCard(cs.primaryContainer, Modifier.popIn(0)) {
            Text(uiL("Game memory (PSS)", "Память игры (PSS)"), style = MaterialTheme.typography.titleMedium, color = cs.onPrimaryContainer.copy(alpha = 0.75f))
            Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(if (now == null) "-" else shown.roundToInt().toString(), style = MaterialTheme.typography.displayLarge, fontWeight = FontWeight.ExtraBold, color = cs.onPrimaryContainer)
                Text("MB", Modifier.padding(bottom = 12.dp), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, color = cs.onPrimaryContainer)
            }
            Row(Modifier.fillMaxWidth().height(30.dp).clip(CircleShape), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                Box(Modifier.weight(wGame).fillMaxHeight().background(cs.primary))
                Box(Modifier.weight(wOther).fillMaxHeight().background(cs.onPrimaryContainer.copy(alpha = 0.22f)))
                Box(Modifier.weight(wFree).fillMaxHeight().background(cs.surface))
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                val s = MaterialTheme.typography.titleSmall
                Text(uiL("Game ", "Игра ") + (game * 100).roundToInt() + "%", style = s, color = cs.onPrimaryContainer)
                Text(uiL("Other apps ", "Другие ") + (other * 100).roundToInt() + "%", style = s, color = cs.onPrimaryContainer)
                Text(uiL("Free ", "Свободно ") + (free * 100).roundToInt() + "%", style = s, color = cs.onPrimaryContainer)
            }
        }
        WhiteCard(Modifier.popIn(1)) {
            CardHeader("Heap", uiL("GC ticks marked", "Отмечены сборки мусора"))
            val used = h.map { it.heapUsedMb.toFloat() }
            val ticks = ArrayList<Int>()
            for (i in 1 until h.size) if (h[i].gcCount > h[i - 1].gcCount) ticks.add(i)
            Sparkline(used, cs.primary, ticks = ticks, tickColor = cs.tertiary)
            TimeAxis(win)
        }
        val heapMax = (Runtime.getRuntime().maxMemory() shr 20).toFloat().coerceAtLeast(1f)
        val tiles = listOf(
            Tile("Java heap", now?.javaMb?.toFloat(), 0, "MB", (now?.javaMb ?: 0) / heapMax),
            Tile("Native", now?.nativeMb?.toFloat(), 0, "MB", (now?.nativeMb ?: 0).toFloat() / maxOf(1, now?.pssMb ?: 1)),
            Tile("Free now", now?.freeMb?.toFloat(), 0, "MB", free),
            Tile("Low-memory line", now?.lowMb?.toFloat(), 0, "MB", (now?.lowMb ?: 0).toFloat() / total)
        )
        MetricGrid(tiles, 2)
    }
}

// ------------------------------------------------------------------------------------------------ Threads

@Composable
internal fun LiveThreadsTab(win: String) {
    val tick = rememberLiveTick()
    val cs = MaterialTheme.colorScheme
    val h = remember(tick) { LiveMonitor.history(5) }
    val now = h.lastOrNull()
    val sums = HashMap<Int, Int>()
    val names = HashMap<Int, String>()
    for (s in h) for (t in s.threads) { sums[t.tid] = (sums[t.tid] ?: 0) + t.percent; names[t.tid] = t.name }
    val rows = sums.entries.sortedByDescending { it.value }.take(10).map { Triple(it.key, names[it.key] ?: "?", it.value / maxOf(1, h.size)) }
    val appPct = now?.appPct ?: -1
    val shown by animateFloatAsState(if (appPct >= 0) appPct.toFloat() else 0f, spring(dampingRatio = 1f, stiffness = 120f), label = "appNumber")
    val mainPid = android.os.Process.myPid()
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        LiveCard(cs.primaryContainer, Modifier.popIn(0)) {
            Text(uiL("This app, share of the whole phone", "Это приложение, доля всего телефона"), style = MaterialTheme.typography.titleMedium, color = cs.onPrimaryContainer.copy(alpha = 0.75f))
            Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(if (appPct >= 0) shown.roundToInt().toString() else "-", style = MaterialTheme.typography.displayLarge, fontWeight = FontWeight.ExtraBold, color = cs.onPrimaryContainer)
                Text("%", Modifier.padding(bottom = 12.dp), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, color = cs.onPrimaryContainer)
            }
        }
        WhiteCard(Modifier.popIn(1)) {
            CardHeader("Busiest threads", uiL("% of one core", "% одного ядра"))
            if (rows.isEmpty()) {
                Text(uiL("No thread used the processor in the last seconds.", "Ни один поток не нагружал процессор последние секунды."), color = cs.onSurfaceVariant)
            }
            for (r in rows) {
                val bar by animateFloatAsState(r.third / 100f, spring(dampingRatio = 0.6f, stiffness = 170f), label = "threadBar")
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            if (r.first == mainPid) uiL("Main thread", "Главный поток") else r.second, Modifier.weight(1f),
                            style = MaterialTheme.typography.titleSmall, color = cs.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis
                        )
                        Text(r.third.toString() + "%", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = cs.primary)
                    }
                    Box(Modifier.fillMaxWidth().height(8.dp).clip(CircleShape).background(cs.surfaceContainerHighest)) {
                        Box(Modifier.fillMaxHeight().fillMaxWidth(bar.coerceIn(0f, 1f)).clip(CircleShape).background(cs.primary))
                    }
                }
            }
        }
    }
}

// ------------------------------------------------------------------------------------------------ Reports tab: the probe

/** The result of the probe: which files this phone lets the app read. It is also in "Share report". */
@Composable
internal fun LiveProbeSection() {
    val tick = rememberLiveTick()
    val lines = remember(tick) { LiveMonitor.probe() }
    SettingsSection("Monitor probe", collapsible = true) {
        InfoCard(
            Icons.Rounded.Info,
            "The live tabs read only files this phone lets the app open. This list shows what was tested on this phone, so a missing number is explained. Nothing here is typed text."
        )
        GroupItem {
            Text(
                if (lines.isEmpty()) tr("Running the probe...") else lines.joinToString("\n"),
                Modifier.fillMaxWidth().padding(16.dp), style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace
            )
        }
    }
}
