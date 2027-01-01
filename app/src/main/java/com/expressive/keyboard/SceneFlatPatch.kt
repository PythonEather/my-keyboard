package com.expressive.keyboard

/**
 * 12.1.0 beta 15: a kb.scene patch read straight from the flat arguments of a Lua host call into the scene.
 *
 * The old way makes a LinkedHashMap and an ArrayList per object of the patch (a patch that moves 500 objects made about 3000 small
 * objects, thirty times a second) and SceneState.apply reads them again. Here the numbers of `pos`, `rot` and `scale` and the flag
 * `visible` go from the number array to their place without that. Everything that is rare or not a plain move (a new object, a
 * material, `anim`, `pose`, the camera, lights, `objects` as a list, and every value of an unexpected shape) is read as before and
 * handled by the same SceneState functions, so the result is the same scene. SceneFlatPatchTest checks that with thousands of
 * random patches.
 *
 * The caller has checked that the next value is a map ([FlatReader.peekTag] is W_MAP). No Android class here.
 */
internal object SceneFlatPatch {
    /**
     * 12.2.0 beta 31, for PerfTicks: how many objects the last patch carried and how many of them were new (an id the scene did not have yet). The
     * thread that called [apply] reads them right after it, so they need no lock.
     */
    @JvmField var lastObjects = 0
    @JvmField var lastCreated = 0

    fun apply(r: FlatReader, s: SceneState) {
        lastObjects = 0
        lastCreated = 0
        r.readTag()
        val n = r.readVarint()
        var rest: LinkedHashMap<String, Any?>? = null
        for (i in 0 until n) {
            val key = r.readText()
            if (key == "objects") {
                s.objRev++
                readObjects(r, s)
            } else {
                val map = rest ?: LinkedHashMap<String, Any?>(8).also { rest = it }
                map[key] = r.readValue()
            }
        }
        // the objects and the rest of a patch do not depend on each other, so the order between them is free
        rest?.let { s.applyScene(it) }
    }

    private fun readObjects(r: FlatReader, s: SceneState) {
        if (r.peekTag() != FlatReader.W_MAP) {
            // a list of objects (it replaces all of them): SceneParser counted how many were new objects and how many were read into old ones
            s.applyObjectsValue(r.readValue())
            lastObjects += SceneParser.lastBuilt + SceneParser.lastRecycled
            lastCreated += SceneParser.lastBuilt
            return
        }
        r.readTag()
        val n = r.readVarint()
        lastObjects += n
        for (i in 0 until n) {
            val id = r.readText()
            val existing = s.objects[id]
            if (existing != null && r.peekTag() == FlatReader.W_MAP) readFields(r, s, existing)
            else {
                if (existing == null) lastCreated++
                s.applyObjectEntry(id, r.readValue())
            }
        }
    }

    /** The fields of an existing object, in the same way SceneObject.apply reads them (the fields do not depend on each other). */
    private fun readFields(r: FlatReader, s: SceneState, o: SceneObject) {
        r.readTag()
        val n = r.readVarint()
        for (i in 0 until n) {
            when (r.readText()) {
                "model" -> (r.readValue() as? String)?.let { o.model = it }
                "pos" -> r.readVec3(o.pos, false)?.let { o.pos = it }
                "rot" -> r.readVec3(o.rot, false)?.let { o.rot = it }
                "scale" -> r.readVec3(o.scale, true)?.let { o.scale = it }
                "visible" -> o.visible = r.readNotFalse()
                "parent" -> {
                    o.setParent(r.readValue())
                    if (o.parent != null) s.parented = true
                }
                "material" -> {
                    val m = r.readValue() as? Map<*, *>
                    if (m != null) {
                        o.applyMaterial(m)
                        if (m.containsKey("texture")) s.texturesChanged()
                    }
                }
                "anim" -> o.applyAnim(r.readValue())
                "pose" -> o.applyPose(r.readValue())
                else -> r.readValue()
            }
        }
        o.rev = SceneObject.nextRev()
        s.changed(o)
    }
}
