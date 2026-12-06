package com.expressive.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.util.Random

/**
 * 12.1.0 beta 15: a kb.scene patch read straight from the flat arguments (SceneFlatPatch) must give the scene that the old way gives
 * (FlatReader.readValue makes maps and lists, SceneState.apply reads them). The flat arguments are made here the way plugin_lua.c makes them.
 */
class SceneFlatPatchTest {
    /** The flat arguments of one value, in the format of "Lua -> Java, flat" in plugin_lua.c. */
    private class Flat {
        val bytes = ByteArrayOutputStream()
        val nums = ArrayList<Double>()
        val chars = StringBuilder()

        private fun varint(v: Int) {
            var x = v
            while (x >= 0x80) {
                bytes.write((x and 0x7F) or 0x80)
                x = x ushr 7
            }
            bytes.write(x)
        }

        private fun text(s: String) {
            varint(s.length)
            chars.append(s)
        }

        fun value(v: Any?) {
            when (v) {
                null -> bytes.write(FlatReader.W_NIL)
                is Boolean -> bytes.write(if (v) FlatReader.W_TRUE else FlatReader.W_FALSE)
                is Number -> { bytes.write(FlatReader.W_NUM); nums.add(v.toDouble()) }
                is String -> { bytes.write(FlatReader.W_STR); text(v) }
                is List<*> -> {
                    // a list of 8 or more numbers crosses as one array, a shorter one (and any other list) item by item
                    if (v.size >= 8 && v.all { it is Number }) {
                        bytes.write(FlatReader.W_NUMS)
                        varint(v.size)
                        for (x in v) nums.add((x as Number).toDouble())
                    } else {
                        bytes.write(FlatReader.W_LIST)
                        varint(v.size)
                        for (x in v) value(x)
                    }
                }
                is Map<*, *> -> {
                    // a table with nothing in it is a list with nothing in it
                    if (v.isEmpty()) {
                        bytes.write(FlatReader.W_LIST)
                        varint(0)
                    } else {
                        bytes.write(FlatReader.W_MAP)
                        varint(v.size)
                        for ((k, x) in v) {
                            text(k.toString())
                            value(x)
                        }
                    }
                }
                else -> error("no such value")
            }
        }

        fun reader(): FlatReader {
            val r = FlatReader { null }
            r.start(bytes.toByteArray(), nums.toDoubleArray(), chars.toString().toCharArray())
            return r
        }
    }

    private fun scene(): SceneState {
        val s = SceneState()
        for (i in 0 until 12) {
            val o = SceneObject("o$i", "cube")
            o.pos = floatArrayOf(i.toFloat(), 0.5f, -i.toFloat())
            o.material.color = floatArrayOf(0.1f * i, 0.2f, 0.3f, 1f)
            s.objects["o$i"] = o
        }
        s.objects["tex"] = SceneObject("tex", "cube").also { it.material.texture = "a.png" }
        return s
    }

    /** Everything a patch may change, as text; the same text means the same scene. */
    private fun dump(s: SceneState): String = buildString {
        val c = s.camera
        append("cam ${c.pos.contentToString()} ${c.yaw} ${c.pitch} ${c.roll} ${c.fov} ${c.near} ${c.far} ${c.target?.contentToString()}\n")
        append("amb ${s.ambient.contentToString()} fog ${s.fog?.density} ${s.fog?.color?.contentToString()}\n")
        append("lights ${s.lights.map { it.directional.toString() + it.vector.contentToString() + it.color.contentToString() + it.range }}\n")
        append("render ${s.render}\n")
        append("objRev ${s.objRev} textures ${s.textureSources()}\n")
        for ((k, o) in s.objects) {
            val m = o.material
            append("$k ${o.id} ${o.model} ${o.pos.contentToString()} ${o.rot.contentToString()} ${o.scale.contentToString()} ${o.visible} ")
            append("mat ${m.color?.contentToString()} ${m.emissive?.contentToString()} ${m.specular} ${m.shininess} ${m.texture} ${m.unlit} ${m.doubleSided} ${m.alphaCut} ${m.reflect} ${m.mirror} ")
            val a = o.anim
            append("anim ${a.cur?.let { "${it.clip} ${it.speed} ${it.loop} ${it.offset}" }} ${a.prev?.clip} ")
            append("pose ${o.pose.map { (n, p) -> n + p.rot?.contentToString() + p.pos?.contentToString() + p.scale?.contentToString() + p.absolute }}\n")
        }
    }

    private fun applyOldWay(s: SceneState, patch: Map<*, *>) {
        val f = Flat().also { it.value(patch) }
        s.apply(f.reader().readValue() as Map<*, *>)
    }

    private fun applyDirect(s: SceneState, patch: Map<*, *>) {
        val f = Flat().also { it.value(patch) }
        val r = f.reader()
        SceneFlatPatch.apply(r, s)
    }

    // ---------------------------------------------------------------- random patches

    private fun num(r: Random): Any = when (r.nextInt(12)) {
        0 -> Double.NaN
        1 -> Double.POSITIVE_INFINITY
        2 -> r.nextInt(100)
        3 -> 1e300
        else -> (r.nextDouble() - 0.5) * 200
    }

    private fun vec(r: Random): Any? = when (r.nextInt(12)) {
        0 -> listOf(num(r), num(r))                       // too short: changes nothing
        1 -> listOf(num(r), "x", num(r))                  // a part that is no number
        2 -> List(8 + r.nextInt(4)) { num(r) }            // a long list crosses as one array
        3 -> num(r)                                       // one number (scale spreads it, the others ignore it)
        4 -> "text"
        5 -> mapOf("a" to 1)
        6 -> listOf(num(r), num(r), num(r), listOf(1, 2), mapOf("k" to "v"))   // more than three, some of them lists
        else -> listOf(num(r), num(r), num(r))
    }

    private fun fields(r: Random, existing: Boolean): Map<String, Any?> {
        val m = LinkedHashMap<String, Any?>()
        if (!existing || r.nextInt(8) == 0) m["model"] = if (r.nextBoolean()) "cube" else "sphere"
        if (r.nextInt(3) > 0) m["pos"] = vec(r)
        if (r.nextInt(2) == 0) m["rot"] = vec(r)
        if (r.nextInt(4) == 0) m["scale"] = vec(r)
        if (r.nextInt(6) == 0) m["visible"] = when (r.nextInt(4)) { 0 -> false; 1 -> true; 2 -> 0; else -> "no" }
        if (r.nextInt(6) == 0) {
            val mat = LinkedHashMap<String, Any?>()
            if (r.nextBoolean()) mat["color"] = if (r.nextBoolean()) listOf(r.nextDouble(), 0.5, 0.2) else "#ff8800"
            if (r.nextInt(3) == 0) mat["texture"] = listOf("b.png", "", "user:photo:3", "data:image/png;base64,AA")[r.nextInt(4)]
            if (r.nextInt(3) == 0) mat["specular"] = r.nextDouble() * 3
            if (mat.isNotEmpty()) m["material"] = mat
        }
        if (r.nextInt(10) == 0) m["anim"] = listOf("walk", mapOf("clip" to "run", "speed" to 2), false)[r.nextInt(3)]
        if (r.nextInt(10) == 0) m["pose"] = mapOf("head" to mapOf("rot" to listOf(1, 2, 3), "mode" to "set"), "arm" to null)
        if (r.nextInt(12) == 0) m["unknownField"] = listOf(1, 2, 3)
        return m
    }

    private fun patch(r: Random): Map<String, Any?> {
        val p = LinkedHashMap<String, Any?>()
        if (r.nextInt(3) == 0) p["camera"] = mapOf("pos" to vec(r), "yaw" to r.nextInt(360), "fov" to 20 + r.nextInt(100))
        if (r.nextInt(8) == 0) p["ambient"] = listOf("#334455", listOf(0.1, 0.2, 0.3))[r.nextInt(2)]
        if (r.nextInt(8) == 0) p["lights"] = listOf(listOf(mapOf("type" to "sun", "dir" to listOf(0, -1, 0)), mapOf("type" to "point", "pos" to listOf(1, 2, 3), "range" to 9)))[0]
        if (r.nextInt(8) == 0) p["shadows"] = if (r.nextBoolean()) true else mapOf("size" to 512, "strength" to 0.5)
        if (r.nextInt(10) == 0) p["fog"] = mapOf("color" to "#888888", "density" to 0.1)
        if (r.nextInt(10) > 0) {
            when (r.nextInt(14)) {
                0 -> p["objects"] = listOf(mapOf("id" to "n0", "model" to "cube"), mapOf("id" to "n1", "model" to "sphere", "pos" to listOf(1, 2, 3)))
                1 -> p["objects"] = 5
                2 -> p["objects"] = emptyMap<String, Any?>()
                else -> {
                    val objs = LinkedHashMap<String, Any?>()
                    for (i in 0 until 1 + r.nextInt(10)) {
                        val id = if (r.nextInt(10) == 0) "new${r.nextInt(5)}" else if (r.nextInt(12) == 0) "tex" else "o${r.nextInt(12)}"
                        objs[id] = when (r.nextInt(16)) {
                            0 -> null
                            1 -> listOf(1, 2)
                            2 -> 7
                            3 -> "string"
                            else -> fields(r, true)
                        }
                    }
                    p["objects"] = objs
                }
            }
        }
        return p
    }

    @Test
    fun directPatchGivesTheSameSceneAsTheOldWay() {
        SceneClock.nowNs = { 5_000_000_000L }
        try {
            var patches = 0
            for (seed in 1..300) {
                val r = Random(seed.toLong())
                val old = scene()
                val direct = scene()
                for (step in 0 until 12) {
                    val p = patch(r)
                    if (p.isEmpty()) continue   // a table with nothing in it crosses as an empty list: kb.scene does nothing with it
                    applyOldWay(old, p)
                    applyDirect(direct, p)
                    patches++
                    assertEquals("seed $seed step $step\npatch $p", dump(old), dump(direct))
                }
            }
            assertTrue(patches > 3000)
        } finally {
            SceneClock.nowNs = { System.nanoTime() }
        }
    }

    @Test
    fun aMovedObjectGetsNewArraysAndItsCopiesAreNotChanged() {
        val s = scene()
        val before = s.objects["o1"]!!.pos
        val copy = s.copy()
        applyDirect(s, mapOf("objects" to mapOf("o1" to mapOf("pos" to listOf(9, 9, 9)))))
        assertNotSame(before, s.objects["o1"]!!.pos)
        assertEquals(1f, copy.objects["o1"]!!.pos[0], 0f)
        assertEquals(9f, s.objects["o1"]!!.pos[0], 0f)
    }

    @Test
    fun theListOfPicturesIsKeptUntilAPatchCouldChangeIt() {
        val s = scene()
        val first = s.textureSources()
        assertEquals(listOf("a.png"), first)
        applyDirect(s, mapOf("camera" to mapOf("yaw" to 5), "objects" to mapOf("o1" to mapOf("pos" to listOf(1, 2, 3)))))
        assertSame(first, s.textureSources())
        applyDirect(s, mapOf("objects" to mapOf("o2" to mapOf("material" to mapOf("texture" to "c.png")))))
        assertEquals(listOf("c.png", "a.png"), s.textureSources())   // in the order of the objects
        applyOldWay(s, mapOf("objects" to mapOf("tex" to null)))
        assertEquals(listOf("c.png"), s.textureSources())
        applyOldWay(s, mapOf("objects" to listOf(mapOf("id" to "x", "model" to "cube", "material" to mapOf("texture" to "d.png")))))
        assertEquals(listOf("d.png"), s.textureSources())
    }

    @Test
    fun theReaderGoesBackWhenAFasterPathCannotReadTheArguments() {
        val f = Flat()
        f.value("layer")
        f.value(mapOf("camera" to mapOf("yaw" to 3)))
        val r = f.reader()
        r.mark()
        assertEquals("layer", r.readValue())
        r.rewind()
        assertEquals("layer", r.readValue())
        assertEquals(mapOf("camera" to mapOf("yaw" to 3.0)), r.readValue())
    }

    @Test
    fun vec3ReadsLikeSceneValues() {
        val fb = floatArrayOf(1f, 2f, 3f)
        val cases = listOf<Any?>(
            listOf(4, 5, 6), listOf(4, 5), listOf(4, "x", 6), listOf(Double.NaN, 5, Double.POSITIVE_INFINITY), 7, "s", null, true,
            List(9) { it + 1 }, listOf(1, 2, 3, 4, 5), mapOf("a" to 1), emptyList<Any?>()
        )
        for (spread in listOf(false, true)) for (c in cases) {
            val f = Flat().also { it.value(c) }
            val got = f.reader().readVec3(fb, spread)
            val expected = SceneValues.vec3(Flat().also { it.value(c) }.reader().readValue(), fb, spread)
            // null stands for "vec3 gives back the fallback itself"
            assertEquals("$c spread $spread", expected.contentToString(), (got ?: fb).contentToString())
            val r = Flat().also { it.value(c); it.value("after") }.reader()
            r.readVec3(fb, spread)
            assertEquals("the value is read to its end: $c", "after", r.readValue())
        }
    }
}
