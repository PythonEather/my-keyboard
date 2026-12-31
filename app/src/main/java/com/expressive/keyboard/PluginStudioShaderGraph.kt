package com.expressive.keyboard

import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

/*
 * 12.2.0 beta 13, PocketLight Shaders: the node graph, the part you see (the model and the shader text are in ShaderGraph.kt).
 * 12.2.0 beta 14: the nodes noise, gradient, water and dissolve, and an alpha socket on the output node (rows only; the rest is in ShaderGraph.kt).
 *
 * Nodes are boxes, wires are curves. Everything is drawn from fixed sizes (NODE_W, HEAD, ROW), so a socket is always where its wire ends.
 *
 *  - Drag the empty space to move the view. Drag the title of a node to move the node. Tap a title to pick the node (then Delete works).
 *  - To wire: tap the round dot on the right of a node (it lights up), then a round dot on the left of another node. An input takes one
 *    wire; a new one replaces the old. Tap a connected dot on the left to cut its wire.
 *  - An input with no wire shows a number of its own; a colour node shows its r, g, b. The output's colour and alpha sockets show no number
 *    (nothing wired in: the object's own colour and alpha).
 *  - Add opens the list of nodes. A change that cannot be made (a wire that would loop) says why in the line under the buttons.
 */
private const val NODE_W = 136f
private const val HEAD = 22f
private const val ROW = 26f
private const val TOUCH = 26f

/** One line of a node: the output (the dot on the right), an input (the dot on the left) or a plain number. */
private class GRow(val label: String, val input: String?, val valKey: String?, val isOutput: Boolean)

private fun rowsOf(kind: String): List<GRow> = when (kind) {
    "picture" -> listOf(GRow("colour", null, null, true))
    "colour" -> listOf(GRow("colour", null, null, true), GRow("r", null, "r", false), GRow("g", null, "g", false), GRow("b", null, "b", false))
    "time" -> listOf(GRow("seconds", null, null, true))
    "multiply", "add" -> listOf(GRow("result", null, null, true), GRow("a", "a", "a", false), GRow("b", "b", "b", false))
    "mix" -> listOf(GRow("result", null, null, true), GRow("a", "a", "a", false), GRow("b", "b", "b", false), GRow("t", "t", "t", false))
    "noise" -> listOf(GRow("value", null, null, true), GRow("scale", "scale", "scale", false))
    "gradient" -> listOf(GRow("value", null, null, true))
    "water" -> listOf(GRow("value", null, null, true), GRow("scale", "scale", "scale", false), GRow("speed", "speed", "speed", false))
    "dissolve" -> listOf(GRow("alpha", null, null, true), GRow("value", "value", "value", false), GRow("amount", "amount", "amount", false))
    else -> listOf(GRow("colour", "colour", null, false), GRow("alpha", "alpha", null, false))
}

private fun nodeHeight(kind: String): Float = HEAD + rowsOf(kind).size * ROW + 4f

private fun shownNumber(v: Float): String = v.toString().removeSuffix(".0")

@Composable
internal fun ShaderGraphPane(
    graph: ShaderGraph.Graph,
    editable: Boolean,
    onGraph: (ShaderGraph.Graph) -> Unit,
    modifier: Modifier = Modifier
) {
    val cs = MaterialTheme.colorScheme
    val d = LocalDensity.current.density
    val graphNow by rememberUpdatedState(graph)
    val onGraphNow by rememberUpdatedState(onGraph)
    val editableNow by rememberUpdatedState(editable)
    var pan by remember { mutableStateOf(Offset(8f, 8f)) }
    var armed by remember { mutableStateOf<Int?>(null) }
    var selected by remember { mutableStateOf<Int?>(null) }
    var note by remember { mutableStateOf<String?>(null) }
    var menu by remember { mutableStateOf(false) }

    /** Makes a change to the graph, or says why it cannot be made. */
    fun edit(block: (ShaderGraph.Graph) -> ShaderGraph.Graph) {
        if (!editableNow) return
        try {
            onGraphNow(block(graphNow))
            note = null
        } catch (e: IllegalArgumentException) {
            note = e.message
        }
    }

    val picked = selected?.let { id -> graph.node(id) }

    if (newPagesOn(androidx.compose.ui.platform.LocalContext.current)) {
        Column(modifier.fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Add a block, then choose what goes into each part.", color = Color(0xFF9AA6B8), fontSize = 13.sp)
            if (editable) Acts {
                for (kind in ShaderGraph.KINDS.filter { it != "output" }) Act(Icons.Rounded.Add, ShaderGraph.title(kind)) { edit { g -> ShaderGraph.addNode(g, kind, 20f, 20f) } }
            }
            note?.let { Text(it, color = Color(0xFFFF7A7A), fontSize = 13.sp) }
            for (n in graph.nodes) key(n.id) {
                Column(Modifier.fillMaxWidth().background(NextCard, RoundedCornerShape(16.dp)).padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(ShaderGraph.title(n.kind) + "  #" + n.id, color = Color.White, fontSize = 16.sp)
                    for (row in rowsOf(n.kind).filter { !it.isOutput }) {
                        val input = row.input
                        val from = if (input != null) graph.wireTo(n.id, input) else null
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(row.label, Modifier.width(70.dp), color = Color.White, fontSize = 13.sp)
                            if (input != null) {
                                var open by remember { mutableStateOf(false) }
                                Box {
                                    Act(Icons.Rounded.Link, if (from != null) "Linked" else "Link", main = from != null, enabled = editable) { open = true }
                                    KitMenu(expanded = open, onDismissRequest = { open = false }) {
                                        DropdownMenuItem(text = { Text("Nothing") }, onClick = { open = false; edit { g -> ShaderGraph.disconnect(g, n.id, input) } })
                                        for (o in graph.nodes.filter { it.id != n.id && it.kind != "output" }) DropdownMenuItem(
                                            text = { Text(ShaderGraph.title(o.kind) + "  #" + o.id) },
                                            onClick = { open = false; edit { g -> ShaderGraph.connect(g, o.id, n.id, input) } }
                                        )
                                    }
                                }
                            }
                            val valueKey = row.valKey
                            if (valueKey != null && from == null) GraphNumField(n.vals[valueKey] ?: 0f, editable) { v -> edit { g -> ShaderGraph.setVal(g, n.id, valueKey, v) } }
                        }
                    }
                    if (n.kind != "output") Act(Icons.Rounded.Delete, "Remove block", enabled = editable) { edit { g -> ShaderGraph.removeNode(g, n.id) } }
                }
            }
        }
        return
    }

    Column(modifier.fillMaxSize().background(cs.surface)) {
        // ---- the buttons and the hint
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Box {
                Box(
                    Modifier.height(28.dp).clip(RoundedCornerShape(4.dp)).background(cs.surfaceVariant)
                        .clickable(enabled = editable) { menu = true }.padding(horizontal = 10.dp),
                    contentAlignment = Alignment.Center
                ) { Text(uiL("+ Node", "+ Узел"), fontSize = 12.sp, color = if (editable) cs.onSurface else cs.outline, maxLines = 1) }
                KitMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    ShaderGraph.KINDS.filter { it != "output" }.forEach { kind ->
                        DropdownMenuItem(text = { Text(ShaderGraph.title(kind)) }, onClick = {
                            menu = false
                            edit { g -> ShaderGraph.addNode(g, kind, 20f - pan.x, 20f - pan.y) }
                        })
                    }
                }
            }
            val canDelete = editable && picked != null && picked.kind != "output"
            Box(
                Modifier.height(28.dp).clip(RoundedCornerShape(4.dp)).background(cs.surfaceVariant)
                    .clickable(enabled = canDelete) { picked?.let { p -> selected = null; edit { g -> ShaderGraph.removeNode(g, p.id) } } }
                    .padding(horizontal = 10.dp),
                contentAlignment = Alignment.Center
            ) { Text(uiL("Delete", "Удалить"), fontSize = 12.sp, color = if (canDelete) cs.error else cs.outline, maxLines = 1) }
            val hint = when {
                note != null -> note!!
                armed != null -> uiL("Now tap a dot on the left of another node.", "Теперь нажмите точку слева у другого узла.")
                else -> uiL(
                    "Tap the dot on the right of a node, then a dot on the left of another. Tap a joined dot on the left to cut its wire.",
                    "Нажмите точку справа у узла, потом точку слева у другого. Нажатие на занятую точку слева обрезает провод."
                )
            }
            Text(hint, Modifier.weight(1f), style = MaterialTheme.typography.labelSmall, color = if (note != null) cs.error else cs.onSurfaceVariant, maxLines = 3)
        }

        // ---- the canvas
        val wireVec = cs.primary
        val wireFloat = cs.tertiary
        Box(
            Modifier.weight(1f).fillMaxWidth().clipToBounds().background(cs.surfaceContainerLowest)
                .pointerInput(Unit) {
                    detectTapGestures(onTap = { armed = null; selected = null })
                }
                .pointerInput(Unit) {
                    detectDragGestures { change, drag ->
                        change.consume()
                        pan = Offset(pan.x + drag.x / d, pan.y + drag.y / d)
                    }
                }
        ) {
            // the wires
            Canvas(Modifier.fillMaxSize()) {
                for (w in graph.wires) {
                    val a = graph.node(w.from) ?: continue
                    val b = graph.node(w.to) ?: continue
                    val rowIn = rowsOf(b.kind).indexOfFirst { it.input == w.input }
                    if (rowIn < 0) continue
                    val x1 = (a.x + pan.x + NODE_W) * d
                    val y1 = (a.y + pan.y + HEAD + ROW / 2) * d
                    val x2 = (b.x + pan.x) * d
                    val y2 = (b.y + pan.y + HEAD + rowIn * ROW + ROW / 2) * d
                    val reach = max(40f * d, abs(x2 - x1) / 2f)
                    val p = Path()
                    p.moveTo(x1, y1)
                    p.cubicTo(x1 + reach, y1, x2 - reach, y2, x2, y2)
                    val c = if (ShaderGraph.typeOf(graph, w.from) == ShaderGraph.Type.VEC3) wireVec else wireFloat
                    drawPath(p, c, style = Stroke(width = 2.5f * d))
                }
            }

            // the nodes
            for (n in graph.nodes) {
                val rows = rowsOf(n.kind)
                val isPicked = n.id == selected
                Column(
                    Modifier.offset { IntOffset(((n.x + pan.x) * d).roundToInt(), ((n.y + pan.y) * d).roundToInt()) }
                        .width(NODE_W.dp).height(nodeHeight(n.kind).dp)
                        .clip(RoundedCornerShape(6.dp)).background(cs.surfaceContainerHigh)
                        .border(if (isPicked) 2.dp else 1.dp, if (isPicked) cs.primary else cs.outlineVariant, RoundedCornerShape(6.dp))
                ) {
                    Box(
                        Modifier.fillMaxWidth().height(HEAD.dp).background(if (isPicked) cs.primaryContainer else cs.surfaceVariant)
                            .pointerInput(n.id) { detectTapGestures(onTap = { selected = n.id; armed = null }) }
                            .pointerInput(n.id) {
                                detectDragGestures(onDragStart = { selected = n.id }) { change, drag ->
                                    change.consume()
                                    val cur = graphNow.node(n.id)
                                    if (cur != null && editableNow) onGraphNow(ShaderGraph.moveNode(graphNow, n.id, cur.x + drag.x / d, cur.y + drag.y / d))
                                }
                            },
                        contentAlignment = Alignment.CenterStart
                    ) {
                        Text(ShaderGraph.title(n.kind), Modifier.padding(horizontal = 8.dp), fontSize = 11.sp, color = if (isPicked) cs.onPrimaryContainer else cs.onSurface, maxLines = 1)
                    }
                    rows.forEach { row ->
                        Row(Modifier.fillMaxWidth().height(ROW.dp).padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                            if (row.isOutput) {
                                Spacer(Modifier.weight(1f))
                                if (n.kind == "colour") {
                                    Box(
                                        Modifier.padding(end = 6.dp).size(14.dp).clip(RoundedCornerShape(3.dp)).background(
                                            Color(
                                                (n.vals["r"] ?: 0f).coerceIn(0f, 1f), (n.vals["g"] ?: 0f).coerceIn(0f, 1f), (n.vals["b"] ?: 0f).coerceIn(0f, 1f)
                                            )
                                        )
                                    )
                                }
                                Text(row.label, style = MaterialTheme.typography.labelSmall, color = cs.onSurfaceVariant, maxLines = 1)
                            } else {
                                Text(row.label, style = MaterialTheme.typography.labelSmall, color = cs.onSurfaceVariant, maxLines = 1)
                                val key = row.valKey
                                val wired = row.input != null && graph.wireTo(n.id, row.input) != null
                                if (key != null && !wired) {
                                    Spacer(Modifier.weight(1f))
                                    GraphNumField(n.vals[key] ?: 0f, editable) { v -> edit { g -> ShaderGraph.setVal(g, n.id, key, v) } }
                                }
                            }
                        }
                    }
                }
            }

            // the dots: on top of the nodes, so a tap on one never reaches a node
            for (n in graph.nodes) {
                rowsOf(n.kind).forEachIndexed { i, row ->
                    val isSocket = row.isOutput || row.input != null
                    if (!isSocket) return@forEachIndexed
                    val cx = if (row.isOutput) n.x + NODE_W else n.x
                    val cy = n.y + HEAD + i * ROW + ROW / 2
                    val wired = row.input != null && graph.wireTo(n.id, row.input) != null
                    val lit = if (row.isOutput) armed == n.id else wired
                    Box(
                        Modifier.offset { IntOffset(((cx + pan.x - TOUCH / 2) * d).roundToInt(), ((cy + pan.y - TOUCH / 2) * d).roundToInt()) }
                            .size(TOUCH.dp)
                            .clickable(enabled = editable) {
                                if (row.isOutput) {
                                    armed = if (armed == n.id) null else n.id
                                } else {
                                    val from = armed
                                    val input = row.input
                                    if (input != null) {
                                        if (from != null) { armed = null; edit { g -> ShaderGraph.connect(g, from, n.id, input) } }
                                        else if (wired) edit { g -> ShaderGraph.disconnect(g, n.id, input) }
                                    }
                                }
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Box(Modifier.size(10.dp).clip(CircleShape).background(if (lit) cs.primary else cs.outline).border(1.dp, cs.surface, CircleShape))
                    }
                }
            }
        }
    }
}

/** A small number box. The text is its own while you type ("0." stays "0."); a number that does not read leaves the graph as it was. */
@Composable
private fun GraphNumField(value: Float, enabled: Boolean, onValue: (Float) -> Unit) {
    val cs = MaterialTheme.colorScheme
    var text by remember { mutableStateOf(shownNumber(value)) }
    LaunchedEffect(value) { if (text.toFloatOrNull() != value) text = shownNumber(value) }
    Box(
        Modifier.width(50.dp).height(20.dp).clip(RoundedCornerShape(3.dp)).background(cs.surface).padding(horizontal = 4.dp),
        contentAlignment = Alignment.CenterStart
    ) {
        BasicTextField(
            value = text,
            onValueChange = { t ->
                text = t
                t.toFloatOrNull()?.let { onValue(it) }
            },
            enabled = enabled,
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            textStyle = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 11.sp, color = cs.onSurface),
            cursorBrush = SolidColor(cs.primary),
            modifier = Modifier.fillMaxWidth()
        )
    }
}
