package com.expressive.keyboard

import androidx.compose.ui.graphics.Color

/**
 * 12.3.0 beta 3: kb.defineGroup from a Lua plugin reads rect, circle, oval and text elements straight from the flat arguments,
 * with no map and list per element. The result is the same as OverlayItem.parse. Any other shape of the call returns null, and the
 * caller reads the whole call the old way.
 */
internal object OverlayFlat {
    private const val MAX_ITEMS = 4000

    fun read(r: FlatReader): List<OverlayItem>? {
        if (r.peekTag() != FlatReader.W_LIST) return null
        r.readTag()
        val count = r.readVarint()
        if (count > MAX_ITEMS) return null
        val out = ArrayList<OverlayItem>(count)
        for (i in 0 until count) out.add(item(r) ?: return null)
        return out
    }

    private fun item(r: FlatReader): OverlayItem? {
        if (r.peekTag() != FlatReader.W_MAP) return null
        r.readTag()
        val keys = r.readVarint()
        var type = "rect"
        var x = Float.NaN
        var y = Float.NaN
        var w = Float.NaN
        var h = Float.NaN
        var rr = Float.NaN
        var radius = Float.NaN
        var stroke = Float.NaN
        var alpha = Float.NaN
        var rotation = Float.NaN
        var size = Float.NaN
        var color: String? = null
        var text = ""
        var bold = false
        var center = false
        for (k in 0 until keys) {
            when (r.readText()) {
                "type" -> type = r.readValue()?.toString() ?: "rect"
                "x" -> x = r.readNumberOrNaN()
                "y" -> y = r.readNumberOrNaN()
                "w" -> w = r.readNumberOrNaN()
                "h" -> h = r.readNumberOrNaN()
                "r" -> rr = r.readNumberOrNaN()
                "radius" -> radius = r.readNumberOrNaN()
                "stroke" -> stroke = r.readNumberOrNaN()
                "alpha" -> alpha = r.readNumberOrNaN()
                "rotation" -> rotation = r.readNumberOrNaN()
                "size" -> size = r.readNumberOrNaN()
                "color" -> color = r.readValue()?.toString()
                "text" -> text = r.readValue()?.toString().orEmpty()
                "bold" -> bold = r.readValue() == true
                "center" -> center = r.readValue() == true
                else -> r.readValue()
            }
        }
        val a = alpha.or(1f).coerceIn(0f, 1f)
        val rot = rotation.or(0f)
        val tint = PluginParser.parseColor(color)?.let { Color(it) } ?: Color.White
        return when (type) {
            "rect", "circle", "oval" -> {
                val width = w.or(rr.or(10f) * 2)
                OverlayItem.Shape(type, x.or(0f), y.or(0f), width, h.or(width), tint, radius.or(0f), stroke.or(0f), a, rot)
            }
            "text" -> OverlayItem.Label(x.or(0f), y.or(0f), text.take(500), size.or(14f).coerceIn(4f, 96f), tint, bold, center, a, rot)
            else -> null
        }
    }

    private fun Float.or(def: Float) = if (isNaN()) def else this
}
