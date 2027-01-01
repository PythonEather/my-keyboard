package com.expressive.keyboard

/*
 * 12.1.0 beta 66, PocketLight Phase 4: the object library. Ready-made things for a scene (a tree, a house, a fence, a car ...), each
 * built from the four basic shapes (cube, cylinder, sphere, plane) with a colour on every part, so they need no model file and cost
 * nothing to load. The Studio places one where the camera looks, as a few objects with ids that start with the item's name.
 * Sizes are in metres, the base of every item is at y = 0 and it is centred on x = 0, z = 0.
 *
 * No Android classes here, so it is unit-tested on a plain JVM.
 */
object ObjectLibrary {
    class Part(
        val model: String,
        val pos: FloatArray,
        val scale: FloatArray,
        val color: FloatArray,
        val rot: FloatArray = floatArrayOf(0f, 0f, 0f),
        val emissive: FloatArray? = null
    )

    class Item(val key: String, val label: String, val parts: List<Part>) {
        /** Height, in metres, of the highest point (for putting a thing on top of another). */
        // a sprite stands on its position; the other shapes are centred on it
        val height: Float get() = parts.maxOf { it.pos[1] + if (it.model == SceneSprites.MODEL) it.scale[1] else it.scale[1] / 2f }
    }

    private fun c(hex: Int) = floatArrayOf(((hex shr 16) and 0xFF) / 255f, ((hex shr 8) and 0xFF) / 255f, (hex and 0xFF) / 255f)
    private fun v(x: Float, y: Float, z: Float) = floatArrayOf(x, y, z)

    private val WOOD = c(0x8A5A2B)
    private val DARK_WOOD = c(0x5C3B1E)
    private val LEAF = c(0x3E8E41)
    private val STONE = c(0x8E9399)
    private val PLASTER = c(0xE6DCC8)
    private val ROOF = c(0xA6422F)
    private val METAL = c(0x3A3F46)

    val items: List<Item> = listOf(
        Item("tree", "Tree", listOf(
            Part("cylinder", v(0f, 0.9f, 0f), v(0.45f, 1.8f, 0.45f), WOOD),
            Part("sphere", v(0f, 3.0f, 0f), v(2.6f, 2.6f, 2.6f), LEAF)
        )),
        Item("bush", "Bush", listOf(
            Part("sphere", v(0f, 0.4f, 0f), v(1.4f, 0.9f, 1.4f), c(0x356F38))
        )),
        Item("rock", "Rock", listOf(
            Part("sphere", v(0f, 0.35f, 0f), v(1.6f, 0.8f, 1.2f), STONE),
            Part("sphere", v(0.7f, 0.2f, 0.3f), v(0.7f, 0.45f, 0.6f), c(0x7B8086))
        )),
        Item("house", "House", listOf(
            Part("cube", v(0f, 1.3f, 0f), v(4f, 2.6f, 5f), PLASTER),
            Part("cube", v(-1.05f, 3.15f, 0f), v(2.7f, 0.2f, 5.6f), ROOF, v(0f, 0f, 35f)),
            Part("cube", v(1.05f, 3.15f, 0f), v(2.7f, 0.2f, 5.6f), ROOF, v(0f, 0f, -35f)),
            Part("cube", v(0f, 0.9f, 2.52f), v(0.9f, 1.8f, 0.1f), DARK_WOOD),
            Part("cube", v(-1.2f, 1.5f, 2.52f), v(0.8f, 0.8f, 0.1f), c(0x9CC9E6), emissive = c(0x1B2A33)),
            Part("cube", v(1.2f, 1.5f, 2.52f), v(0.8f, 0.8f, 0.1f), c(0x9CC9E6), emissive = c(0x1B2A33))
        )),
        Item("wall", "Wall", listOf(
            Part("cube", v(0f, 1f, 0f), v(4f, 2f, 0.3f), STONE)
        )),
        Item("fence", "Fence", listOf(
            Part("cube", v(-2f, 0.5f, 0f), v(0.15f, 1f, 0.15f), WOOD),
            Part("cube", v(-1f, 0.5f, 0f), v(0.15f, 1f, 0.15f), WOOD),
            Part("cube", v(0f, 0.5f, 0f), v(0.15f, 1f, 0.15f), WOOD),
            Part("cube", v(1f, 0.5f, 0f), v(0.15f, 1f, 0.15f), WOOD),
            Part("cube", v(2f, 0.5f, 0f), v(0.15f, 1f, 0.15f), WOOD),
            Part("cube", v(0f, 0.8f, 0f), v(4.1f, 0.1f, 0.06f), DARK_WOOD),
            Part("cube", v(0f, 0.4f, 0f), v(4.1f, 0.1f, 0.06f), DARK_WOOD)
        )),
        Item("lamp", "Lamp post", listOf(
            Part("cylinder", v(0f, 1.6f, 0f), v(0.14f, 3.2f, 0.14f), METAL),
            Part("sphere", v(0f, 3.4f, 0f), v(0.5f, 0.5f, 0.5f), c(0xFFE9A8), emissive = c(0xFFD36B))
        )),
        Item("sprite", "Sprite", listOf(
            Part(SceneSprites.MODEL, v(0f, 0f, 0f), v(1f, 2f, 1f), c(0xFFFFFF))
        )),
        Item("crate", "Crate", listOf(
            Part("cube", v(0f, 0.5f, 0f), v(1f, 1f, 1f), WOOD)
        )),
        Item("barrel", "Barrel", listOf(
            Part("cylinder", v(0f, 0.55f, 0f), v(0.9f, 1.1f, 0.9f), DARK_WOOD)
        )),
        Item("car", "Car", listOf(
            Part("cube", v(0f, 0.55f, 0f), v(1.9f, 0.6f, 4.2f), c(0xC23B3B)),
            Part("cube", v(0f, 1.1f, -0.2f), v(1.6f, 0.6f, 2.2f), c(0xA5D2E8)),
            Part("cylinder", v(-0.95f, 0.35f, 1.3f), v(0.7f, 0.3f, 0.7f), METAL, v(0f, 0f, 90f)),
            Part("cylinder", v(0.95f, 0.35f, 1.3f), v(0.7f, 0.3f, 0.7f), METAL, v(0f, 0f, 90f)),
            Part("cylinder", v(-0.95f, 0.35f, -1.3f), v(0.7f, 0.3f, 0.7f), METAL, v(0f, 0f, 90f)),
            Part("cylinder", v(0.95f, 0.35f, -1.3f), v(0.7f, 0.3f, 0.7f), METAL, v(0f, 0f, 90f))
        )),
        Item("tower", "Tower", listOf(
            Part("cylinder", v(0f, 4.5f, 0f), v(2.4f, 9f, 2.4f), STONE),
            Part("cylinder", v(0f, 9.4f, 0f), v(3.1f, 0.8f, 3.1f), c(0x7B8086)),
            Part("cylinder", v(0f, 10.6f, 0f), v(2.6f, 1.6f, 2.6f), ROOF)
        )),
        Item("bridge", "Bridge", listOf(
            Part("cube", v(0f, 0.15f, 0f), v(3f, 0.3f, 10f), WOOD),
            Part("cube", v(-1.4f, 0.75f, 0f), v(0.12f, 0.9f, 10f), DARK_WOOD),
            Part("cube", v(1.4f, 0.75f, 0f), v(0.12f, 0.9f, 10f), DARK_WOOD)
        )),
        Item("platform", "Platform", listOf(
            Part("cube", v(0f, 0.15f, 0f), v(6f, 0.3f, 6f), STONE)
        )),
        Item("ramp", "Ramp", listOf(
            Part("cube", v(0f, 1.45f, 0f), v(4f, 0.25f, 8.2f), c(0x9A8F7A), v(-20f, 0f, 0f))
        )),
        Item("table", "Table", listOf(
            Part("cube", v(0f, 0.75f, 0f), v(1.6f, 0.1f, 0.9f), WOOD),
            Part("cube", v(-0.7f, 0.37f, -0.35f), v(0.1f, 0.74f, 0.1f), DARK_WOOD),
            Part("cube", v(0.7f, 0.37f, -0.35f), v(0.1f, 0.74f, 0.1f), DARK_WOOD),
            Part("cube", v(-0.7f, 0.37f, 0.35f), v(0.1f, 0.74f, 0.1f), DARK_WOOD),
            Part("cube", v(0.7f, 0.37f, 0.35f), v(0.1f, 0.74f, 0.1f), DARK_WOOD)
        ))
    )

    fun byKey(key: String): Item? = items.firstOrNull { it.key == key }

    /** The scene fields of each part of [item] placed at [at] (turned [yaw] degrees round y), by object id: `<base>_<n>`. */
    fun place(item: Item, base: String, at: FloatArray, yaw: Float = 0f): LinkedHashMap<String, Map<String, Any?>> {
        val out = LinkedHashMap<String, Map<String, Any?>>()
        val rad = Math.toRadians(yaw.toDouble())
        val cs = Math.cos(rad).toFloat()
        val sn = Math.sin(rad).toFloat()
        item.parts.forEachIndexed { i, p ->
            // a turn about y: x' = x cos + z sin, z' = -x sin + z cos
            val x = p.pos[0] * cs + p.pos[2] * sn
            val z = -p.pos[0] * sn + p.pos[2] * cs
            val f = LinkedHashMap<String, Any?>()
            f["model"] = p.model
            f["pos"] = listOf(at[0] + x, at[1] + p.pos[1], at[2] + z)
            if (p.rot.any { it != 0f } || yaw != 0f) f["rot"] = listOf(p.rot[0], p.rot[1] + yaw, p.rot[2])
            f["scale"] = p.scale.toList()
            val m = LinkedHashMap<String, Any?>()
            m["color"] = p.color.toList()
            p.emissive?.let { m["emissive"] = it.toList() }
            f["material"] = m
            out[base + "_" + (i + 1)] = f
        }
        return out
    }

    /** A free base name for [item]: `tree1`, `tree2` ... the first none of whose parts is taken. */
    fun freeBase(item: Item, taken: (String) -> Boolean): String {
        var n = 1
        while (n < 10_000 && item.parts.indices.any { taken(item.key + n + "_" + (it + 1)) }) n++
        return item.key + n
    }
}
