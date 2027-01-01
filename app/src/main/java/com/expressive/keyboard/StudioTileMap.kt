package com.expressive.keyboard

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

private class MapTile(val label: String, val argb: Long, val height: Float)

private val TILES = listOf(MapTile("Grass", 0xFF4C8C3A, 0.2f), MapTile("Path", 0xFFC2A36B, 0.22f), MapTile("Water", 0xFF3A6EA5, 0.1f), MapTile("Wall", 0xFF8E9399, 2f), MapTile("Hill", 0xFF6B4A2B, 1f))
private const val SIDE = 8
private const val SIZE = 2f

/** Paint squares, then put them in the 3D scene as real blocks: flat ground, walls and hills. Equal neighbours in a row become one block. */
@Composable
internal fun TileMapPanel(onPlace: (ObjectLibrary.Item) -> Unit) {
    var brush by remember { mutableIntStateOf(3) }
    val cells = remember { mutableStateListOf<Int>().apply { repeat(SIDE * SIDE) { add(0) } } }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        var open by remember { mutableStateOf(false) }
        InspectorHeader(uiL("Block builder", "Строитель блоков"), uiL("Paint squares, then place them as 3D blocks. This adds new objects; it does not change the ground.", "Раскрасьте клетки и поставьте их как 3D-блоки. Это новые объекты, земля не меняется."), open) { open = !open }
        if (open) {
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            TILES.forEachIndexed { i, t ->
                Text(t.label, color = Color.White, maxLines = 1, softWrap = false, modifier = Modifier.background(Color(t.argb)).clickable { brush = i }.padding(if (brush == i) 10.dp else 5.dp))
            }
        }
        for (y in 0 until SIDE) Row(Modifier.fillMaxWidth()) {
            for (x in 0 until SIDE) Box(Modifier.weight(1f).aspectRatio(1f).padding(1.dp).background(Color(TILES[cells[y * SIDE + x]].argb)).clickable { cells[y * SIDE + x] = brush })
        }
        Button(onClick = {
            val parts = tileParts(cells)
            onPlace(ObjectLibrary.Item("tilemap", "Tile map", parts))
        }) { Text(uiL("Place blocks", "Поставить блоки")) }
        }
    }
}

/** The blocks of a tile map of 8 by 8 cells (indexes into [TILES]). */
internal fun tileParts(cells: List<Int>): List<ObjectLibrary.Part> {
    val parts = ArrayList<ObjectLibrary.Part>()
    for (y in 0 until SIDE) {
        var x = 0
        while (x < SIDE) {
            val kind = cells[y * SIDE + x]
            var end = x + 1
            while (end < SIDE && cells[y * SIDE + end] == kind) end++
            val t = TILES[kind]
            val c = floatArrayOf(((t.argb shr 16) and 0xFF) / 255f, ((t.argb shr 8) and 0xFF) / 255f, (t.argb and 0xFF) / 255f)
            parts.add(ObjectLibrary.Part("cube", floatArrayOf(((x + end) / 2f - SIDE / 2f) * SIZE, t.height / 2f, (y + 0.5f - SIDE / 2f) * SIZE), floatArrayOf((end - x) * SIZE, t.height, SIZE), c))
            x = end
        }
    }
    return parts
}
