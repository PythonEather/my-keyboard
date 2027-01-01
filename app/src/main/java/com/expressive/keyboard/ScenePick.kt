package com.expressive.keyboard

import kotlin.math.abs
import kotlin.math.max

/** Which object is under a tap. Each object counts as a box of its scale; a sprite stands on its position. */
internal object ScenePick {
    fun at(state: SceneState, w: Int, h: Int, x: Float, y: Float): String? {
        val frame = SceneFrame.of(state.camera, w.toFloat() / h)
        val boxes = ArrayList<Pair<String, FloatArray>>()
        for (o in state.objects.values) {
            val t = SceneParents.worldOf(state.objects, o) ?: continue
            if (!t.visible) continue
            val sprite = o.model == SceneSprites.MODEL
            val half = max(abs(t.scale[0]), abs(t.scale[2])) / 2f
            val hx = if (sprite) half else abs(t.scale[0]) / 2f
            val hz = if (sprite) half else abs(t.scale[2]) / 2f
            val low = if (sprite) t.pos[1] else t.pos[1] - abs(t.scale[1]) / 2f
            boxes.add(o.id to floatArrayOf(t.pos[0] - hx, low, t.pos[2] - hz, t.pos[0] + hx, low + abs(t.scale[1]), t.pos[2] + hz))
        }
        return StudioGizmo.pickBoxes(StudioGizmo.ray(frame, w, h, x, y), boxes)
    }
}
