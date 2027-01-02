package com.expressive.keyboard

import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.tan

/*
 * The scene of the built-in 3D engine: what a mod describes in `scene: { ... }` of a gl element and changes with kb.scene(id, patch).
 * Plain Kotlin with no Android classes, so it is unit-tested on a plain JVM.
 */

class SceneCamera(
    var pos: FloatArray = floatArrayOf(0f, 0f, 0f),
    var yaw: Float = 0f,
    var pitch: Float = 0f,
    var roll: Float = 0f,
    var fov: Float = 60f,
    var near: Float = 0.05f,
    var far: Float = 200f,
    /** When set the camera looks at this point and yaw/pitch are ignored. */
    var target: FloatArray? = null
) {
    fun copy() = SceneCamera(pos.copyOf(), yaw, pitch, roll, fov, near, far, target?.copyOf())

    fun apply(m: Map<*, *>) {
        if (m.containsKey("pos")) pos = SceneValues.vec3(m["pos"], pos)
        if (m.containsKey("yaw")) yaw = SceneValues.num(m["yaw"], yaw)
        if (m.containsKey("pitch")) pitch = SceneValues.num(m["pitch"], pitch).coerceIn(-89.9f, 89.9f)
        if (m.containsKey("roll")) roll = SceneValues.num(m["roll"], roll)
        if (m.containsKey("fov")) fov = SceneValues.num(m["fov"], fov).coerceIn(5f, 170f)
        if (m.containsKey("far")) far = SceneValues.num(m["far"], far).coerceIn(1f, 100_000f)
        if (m.containsKey("near")) near = SceneValues.num(m["near"], near).coerceIn(0.001f, 1000f)
        if (near >= far) near = far / 1000f
        if (m.containsKey("target")) target = (m["target"] as? List<*>)?.let { SceneValues.vec3(it, floatArrayOf(0f, 0f, 0f)) }
    }
}

/** Point light (position) or directional light (the direction the light travels, like the sun's rays). */
class SceneLight(val directional: Boolean, val vector: FloatArray, val color: FloatArray, val range: Float) {
    companion object {
        fun parse(v: Any?): SceneLight? {
            val m = v as? Map<*, *> ?: return null
            val c = SceneValues.color(m["color"], floatArrayOf(1f, 1f, 1f, 1f))
            val k = SceneValues.num(m["intensity"], 1f).coerceIn(0f, 100f)
            val col = floatArrayOf(c[0] * k, c[1] * k, c[2] * k)
            return if (m["type"] == "directional" || m["type"] == "sun") {
                val dir = Mat4.normalize(SceneValues.vec3(m["dir"], floatArrayOf(0f, -1f, 0f)))
                // stored as the direction TOWARD the light, which is what the shader wants
                SceneLight(true, floatArrayOf(-dir[0], -dir[1], -dir[2]), col, 0f)
            } else {
                SceneLight(false, SceneValues.vec3(m["pos"], floatArrayOf(0f, 0f, 0f)), col, SceneValues.num(m["range"], 0f).coerceIn(0f, 100_000f))
            }
        }
    }
}

/** What a mod may override on the material of an object; null = keep what the model has. */
class SceneMaterial(
    var color: FloatArray? = null,
    var emissive: FloatArray? = null,
    var specular: Float? = null,
    var shininess: Float? = null,
    /** null: the model's own picture; "": no picture; otherwise a plugin file, `data:` URI or `user:` source. */
    var texture: String? = null,
    var unlit: Boolean? = null,
    var doubleSided: Boolean? = null,
    var alphaCut: Float? = null,
    /** 0..1: how much the surface mirrors the sky and ground colours of `gi`. */
    var reflect: Float? = null,
    /** 0..1: a flat floor or water surface that shows a mirror picture of the objects above it. */
    var mirror: Float? = null,
    /**
     * 12.2.0 beta 6: the name of the material slot of the scene file (`materials` in scenes/<name>.json) this material was taken from, or
     * null. Only the scene file reader sets it (a `slot` key in the material); any other change to the material lets go of the slot, so
     * Save scene writes the object's own values instead of a name that no longer matches them.
     */
    var slot: String? = null,
    /**
     * 12.2.0 beta 11: a shader file of the plugin (.frag or .glsl) that makes the colour of this surface before it is lit (see [ShaderHook]), or
     * null for the built-in shader. A name that is not a usable shader file name is dropped.
     */
    var shader: String? = null,
    /**
     * 12.2.0 beta 75: a normal map picture (OpenGL style, green up) for a shader file that asks for it with the line `// kb: normalmap`, or null. "" means none.
     * Only an object whose material also names such a shader file uses it.
     */
    var normalMap: String? = null,
    /** 12.2.0 beta 75: an environment picture (2:1, sky at the top) a shader file reads with kbEnv or uEnvMap, or null. "" means none. */
    var envMap: String? = null,
    /** 12.2.0 beta 87: a packed picture (red ambient occlusion, green roughness, blue metallic) a shader file reads with kbAo, kbRough and kbMetal, or null. "" means none. */
    var ormMap: String? = null,
    /** 12.2.0 beta 87: a glow picture a shader file reads with kbEmissive, or null. "" means none. */
    var emissiveMap: String? = null
) {
    /** 12.3.0 beta 50: how fast the picture slides (u, v in pictures per second). A new array on each change. */
    var scroll: FloatArray? = null
    /** 12.3.0 beta 50: the picture is a MatCap: read by the direction of the surface as the camera sees it, and drawn unlit. */
    var matcap: Boolean? = null
    /** 12.3.0 beta 50: false = no simple (blob or flat) shadow for this object. */
    var dropShadow: Boolean? = null

    /**
     * 12.1.0 beta 12: the colour arrays are shared, not copied. A patch always puts a new array into [color] and [emissive] (it never
     * writes into the old one), so a copy cannot be changed through the original.
     */
    fun copy() = SceneMaterial(color, emissive, specular, shininess, texture, unlit, doubleSided, alphaCut, reflect, mirror, slot, shader, normalMap, envMap, ormMap, emissiveMap)
        .also { it.scroll = scroll; it.matcap = matcap; it.dropShadow = dropShadow }

    fun apply(m: Map<*, *>) {
        if (m.containsKey("slot")) slot = (m["slot"] as? String)?.takeIf { it.isNotBlank() } else if (m.isNotEmpty()) slot = null
        if (m.containsKey("color")) color = m["color"]?.let { SceneValues.color(it, floatArrayOf(1f, 1f, 1f, 1f)) }
        if (m.containsKey("emissive")) emissive = m["emissive"]?.let { SceneValues.color(it, floatArrayOf(0f, 0f, 0f, 1f)) }
        if (m.containsKey("specular")) specular = (m["specular"] as? Number)?.toFloat()?.coerceIn(0f, 4f)
        if (m.containsKey("shininess")) shininess = (m["shininess"] as? Number)?.toFloat()?.coerceIn(1f, 512f)
        if (m.containsKey("texture")) texture = m["texture"]?.toString()?.let { if (it.isBlank()) "" else GlTextures.cleanSrc(it) ?: "" }
        if (m.containsKey("unlit")) unlit = m["unlit"] as? Boolean
        if (m.containsKey("doubleSided")) doubleSided = m["doubleSided"] as? Boolean
        if (m.containsKey("mirror")) mirror = (m["mirror"] as? Number)?.toFloat()?.coerceIn(0f, 1f)
        if (m.containsKey("reflect")) reflect = (m["reflect"] as? Number)?.toFloat()?.coerceIn(0f, 1f)
        if (m.containsKey("alphaCut")) alphaCut = (m["alphaCut"] as? Number)?.toFloat()?.coerceIn(0f, 1f)
        if (m.containsKey("scroll")) scroll = (m["scroll"] as? List<*>)?.let { l ->
            FloatArray(2) { ((l.getOrNull(it) as? Number)?.toFloat() ?: 0f).coerceIn(-4f, 4f) }.takeIf { it[0] != 0f || it[1] != 0f }
        }
        if (m.containsKey("matcap")) matcap = m["matcap"] as? Boolean
        if (m.containsKey("dropShadow")) dropShadow = m["dropShadow"] as? Boolean
        if (m.containsKey("shader")) shader = (m["shader"] as? String)?.let { ShaderHook.cleanPath(it) }
        if (m.containsKey("normalMap")) normalMap = m["normalMap"]?.toString()?.let { if (it.isBlank()) "" else GlTextures.cleanSrc(it) ?: "" }
        if (m.containsKey("envMap")) envMap = m["envMap"]?.toString()?.let { if (it.isBlank()) "" else GlTextures.cleanSrc(it) ?: "" }
        if (m.containsKey("ormMap")) ormMap = m["ormMap"]?.toString()?.let { if (it.isBlank()) "" else GlTextures.cleanSrc(it) ?: "" }
        if (m.containsKey("emissiveMap")) emissiveMap = m["emissiveMap"]?.toString()?.let { if (it.isBlank()) "" else GlTextures.cleanSrc(it) ?: "" }
    }
}

class SceneObject(
    val id: String,
    var model: String,
    var pos: FloatArray = floatArrayOf(0f, 0f, 0f),
    var rot: FloatArray = floatArrayOf(0f, 0f, 0f),
    var scale: FloatArray = floatArrayOf(1f, 1f, 1f),
    var visible: Boolean = true,
    var material: SceneMaterial = SceneMaterial(),
    anim: AnimPlayState = AnimPlayState(),
    pose: LinkedHashMap<String, JointPose> = LinkedHashMap()
) {
    /**
     * 12.1.0 beta 11: a number that is new every time the object is made or changed by a patch. A copy for drawing remembers the number of
     * the object it was made from (srcRev), so the next copy can reuse it when the object has not changed since.
     */
    @JvmField var rev: Int = nextRev()
    @JvmField var srcRev: Int = -1

    /** Only in objects made for drawing: what the renderer remembers about this object (matrices, bounding spheres). */
    @JvmField internal var memo: ObjMemo? = null

    /** Only in objects made for drawing: the place in [ShownObjects]. */
    @JvmField internal var slot: Int = -1

    /** 12.3.0 beta 55, only in objects made for drawing: the newest rev in the parent chain when this one was put in its world place. */
    @JvmField internal var placedKey: Int = 0

    /** 12.3.0 beta 39: the id of the object this one is attached to; pos, rot and scale are then relative to it (see [SceneParents]). */
    @JvmField var parent: String? = null

    /**
     * The clip a skinned model plays (`anim` of the object).
     * 12.1.0 beta 16: shared with the copies made for drawing. A patch puts a new state here and never writes into the old one.
     */
    var anim: AnimPlayState = anim

    /**
     * Joint poses set by the mod (`pose` of the object), by joint name.
     * 12.1.0 beta 16: shared with the copies made for drawing, like [anim]: a patch puts a new map (with a new entry for each joint it changes) here.
     */
    var pose: LinkedHashMap<String, JointPose> = pose

    /**
     * 12.1.0 beta 12: pos, rot and scale are shared, not copied. A patch puts a new array into them (it never writes into the old one),
     * so a copy cannot be changed through the original.
     * 12.1.0 beta 16: material, anim and pose are shared the same way (a patch now puts a new material, animation state or pose map into
     * the object before it changes anything, see [apply] and SceneFlatPatch), so a copy is one small object, not five.
     */
    fun copy(): SceneObject = SceneObject(id, model, pos, rot, scale, visible, material, anim, pose).also { it.parent = parent }

    /**
     * 12.3.0 beta 62, only for a copy made for drawing (fast lane): takes the new place, turn and size of [from] into this copy, so no new
     * copy is made. The arrays are shared like in [copy]. [rev] is new, so the renderer sees that this copy changed. False, and nothing is
     * touched, when anything else differs: then a new copy is needed.
     */
    internal fun takeTransform(from: SceneObject): Boolean {
        if (model != from.model || visible != from.visible || material !== from.material || anim !== from.anim || pose !== from.pose || parent != from.parent) return false
        pos = from.pos
        rot = from.rot
        scale = from.scale
        srcRev = from.rev
        rev = nextRev()
        reusedCopies++
        return true
    }

    /**
     * 12.2.0 beta 31: makes this object, which an earlier list of `objects` named by the same id, look like one that SceneParser.objects has just
     * made (the same defaults as the constructor), so the new list is read into it and not into a new object.
     * pos, rot and scale get the shared default arrays: nothing writes into the arrays of a scene object (a patch puts a new array, see above), so
     * sharing them is safe. Material, anim and pose are new objects as in the constructor, because an animation state is changed by its machine.
     * rev is new, so a copy for drawing made from the old state is made again.
     */
    internal fun recycle(newModel: String) {
        model = newModel
        parent = null
        pos = DEF_POS
        rot = DEF_ROT
        scale = DEF_SCALE
        visible = true
        material = SceneMaterial()
        anim = AnimPlayState()
        pose = LinkedHashMap()
        srcRev = -1
        memo = null
        rev = nextRev()
    }

    fun apply(m: Map<*, *>) {
        if (m["model"] is String) model = m["model"] as String
        if (m.containsKey("pos")) pos = SceneValues.vec3(m["pos"], pos)
        if (m.containsKey("rot")) rot = SceneValues.vec3(m["rot"], rot)
        if (m.containsKey("scale")) scale = SceneValues.vec3(m["scale"], scale, spread = true)
        if (m.containsKey("visible")) visible = m["visible"] != false
        if (m.containsKey("parent")) setParent(m["parent"])
        (m["material"] as? Map<*, *>)?.let { applyMaterial(it) }
        if (m.containsKey("anim")) applyAnim(m["anim"])
        if (m.containsKey("pose")) applyPose(m["pose"])
        rev = nextRev()
    }

    /** `parent: "id"` attaches; false, null or an empty text lets go. An object cannot be its own parent. */
    internal fun setParent(v: Any?) {
        val next = (v as? String)?.take(40)?.takeIf { it.isNotBlank() && it != id }
        if (next != parent) {
            parent = next
            parentChanges.incrementAndGet()
        }
    }

    companion object {
        private val revCounter = java.util.concurrent.atomic.AtomicInteger()
        // 12.2.0 beta 31: the defaults of a recycled object (see recycle). Never written into.
        private val DEF_POS = floatArrayOf(0f, 0f, 0f)
        private val DEF_ROT = floatArrayOf(0f, 0f, 0f)
        private val DEF_SCALE = floatArrayOf(1f, 1f, 1f)
        fun nextRev(): Int = revCounter.incrementAndGet()
        /** 12.3.0 beta 62: how often [takeTransform] saved a copy (for the report; drawing threads only, so a lost count does no harm). */
        @Volatile var reusedCopies = 0L
        // 12.3.0 beta 55: goes up when any object gets another parent (see SceneState.children)
        private val parentChanges = java.util.concurrent.atomic.AtomicInteger()
        fun parentStamp(): Int = parentChanges.get()
    }

    /** 12.1.0 beta 16: a material patch changes a new material, because the old one may be shared with copies made for drawing. */
    internal fun applyMaterial(m: Map<*, *>) {
        material = material.copy().also { it.apply(m) }
    }

    /** 12.1.0 beta 16: an animation patch changes a new state, because the old one may be shared with copies made for drawing. */
    internal fun applyAnim(v: Any?) {
        anim = anim.copy().also { it.apply(v, SceneClock.nowNs()) }
    }

    /**
     * `pose: { jointName: { rot, pos, scale, mode } }`: a joint with `null` is released, `pose: null` releases all of them.
     * 12.1.0 beta 16: the map (and the pose of a joint) that copies for drawing share is never changed: the first change makes a new map.
     */
    internal fun applyPose(v: Any?) {
        if (v == null) {
            if (pose.isNotEmpty()) pose = LinkedHashMap()
            return
        }
        val m = v as? Map<*, *> ?: return
        var next: LinkedHashMap<String, JointPose>? = null
        for ((k, jv) in m) {
            val name = k?.toString()?.take(80)?.takeIf { it.isNotEmpty() } ?: continue
            val cur = next ?: pose
            if (jv == null) {
                if (cur.containsKey(name)) (next ?: LinkedHashMap(pose).also { next = it }).remove(name)
                continue
            }
            val fields = jv as? Map<*, *> ?: continue
            val existing = cur[name]
            if (existing == null && cur.size >= JointPose.MAX_POSES) continue
            val target = next ?: LinkedHashMap(pose).also { next = it }
            val jp = existing?.copy() ?: JointPose()
            jp.apply(fields)
            if (jp.isEmpty) target.remove(name) else target[name] = jp
        }
        next?.let { pose = it }
    }
}

/** 12.3.0 beta 59: one soft see-through patch of fog that always faces the camera. */
data class FogCard(val x: Float, val y: Float, val z: Float, val size: Float, val r: Float, val g: Float, val b: Float, val alpha: Float) {
    fun toMap(): LinkedHashMap<String, Any?> = linkedMapOf("pos" to listOf(x, y, z), "size" to size, "color" to listOf(r, g, b), "alpha" to alpha)

    companion object {
        const val MAX = 64

        /** Six cards round the middle of the map, for the Studio switch. */
        fun ring(ground: Float): List<FogCard> = List(6) { i ->
            val a = i * Math.PI / 3.0
            FogCard((kotlin.math.cos(a) * 7.0).toFloat(), ground + 1f, (kotlin.math.sin(a) * 7.0).toFloat(), 8f, 0.75f, 0.78f, 0.82f, 0.25f)
        }
    }
}

/**
 * Distance fog and height fog. [mode] is how distance fog grows: [EXP2] (the old one), [EXP] or [LINEAR] (from [start] to [end]).
 * [height] above 0 adds fog that lies low: thickest at [heightBase], thinner upwards by [heightFalloff].
 */
data class SceneFog(
    val color: FloatArray, val density: Float,
    val mode: Int = EXP2, val start: Float = 10f, val end: Float = 60f,
    val height: Float = 0f, val heightBase: Float = 0f, val heightFalloff: Float = 0.2f,
    /** 12.3.0 beta 51: 0 = off, up to 1: moving mist just above [heightBase]. */
    val mist: Float = 0f,
    /** 12.3.0 beta 59: fog worked out at the corners of triangles, not at every pixel. Off by default. */
    val vertex: Boolean = false,
    /** 12.3.0 beta 59: soft patches of fog placed in the world. None by default. */
    val cards: List<FogCard> = emptyList()
) {
    /** What a scene file or a patch writes. Keys at their old meaning are left out. */
    fun toMap(): LinkedHashMap<String, Any?> {
        val m = linkedMapOf<String, Any?>("color" to color.take(3), "density" to density)
        if (mode == EXP) m["mode"] = "exp"
        if (mode == LINEAR) { m["mode"] = "linear"; m["start"] = start; m["end"] = end }
        if (height > 0f) { m["height"] = height; m["heightBase"] = heightBase; m["heightFalloff"] = heightFalloff }
        if (mist > 0f) { m["mist"] = mist; m["heightBase"] = heightBase }
        if (vertex) m["vertex"] = true
        if (cards.isNotEmpty()) m["cards"] = cards.map { it.toMap() }
        return m
    }

    companion object {
        const val EXP2 = 0
        const val EXP = 1
        const val LINEAR = 2
    }
}

class SceneModelSpec(
    val src: String, val rotate: FloatArray?, val center: String, val fit: Float, val scale: Float,
    /** Animation files whose clips are added to the model by bone name (`anims: ["walk.glb"]`), see AnimRetarget. */
    val anims: List<String> = emptyList()
) {
    /** Cache key: the same file with other options is another model. */
    val key: String get() = src + "|" + (rotate?.joinToString(",") ?: "") + "|" + center + "|" + fit + "|" + scale + (if (anims.isEmpty()) "" else "|" + anims.joinToString(","))
}

class SceneState(
    val camera: SceneCamera = SceneCamera(),
    var ambient: FloatArray = floatArrayOf(0.2f, 0.2f, 0.2f),
    var fog: SceneFog? = null,
    var lights: List<SceneLight> = emptyList(),
    val objects: LinkedHashMap<String, SceneObject> = LinkedHashMap()
) {
    /** 12.3.0 beta 51: per edited object, what the game itself last set (see [SceneEdits]). */
    internal val kept = java.util.concurrent.ConcurrentHashMap<String, SceneEdits.Run>()

    var render = SceneRender()

    /** 12.1.0 beta 77: the particle emitters of the scene (`particles` in a patch). One system, shared by every copy for drawing: it lives on. */
    @Volatile internal var particles: Particle3dSystem? = null

    /**
     * 12.1.0 beta 12: a number that goes up whenever a patch touches the objects (changes, adds or removes one). A copy for drawing
     * remembers it in [fromObjRev], so the next copy knows nothing changed in the objects when the numbers are equal.
     */
    @JvmField var objRev: Int = 0
    @JvmField var fromObjRev: Int = -1

    /** Goes up when an object is added, removed or replaced. A copy for drawing remembers it in [fromListRev]. */
    @JvmField var listRev: Int = 0
    @JvmField var fromListRev: Int = -1

    /** 12.3.0 beta 39: true once any object of this scene has had a parent. Scenes without one do no parent work at all. */
    @JvmField var parented = false

    /** Only in the live state: which objects changed. [fromJournal] of a copy is how far it has read. */
    private var journal: SceneJournal? = null
    @JvmField var fromJournal: Long = -1L

    /** Only in copies for drawing. [indexed]: the copy is updated in place from one patch to the next, so [shown] pays off. */
    @JvmField internal var indexed = false
    @JvmField internal var shown: ShownObjects? = null

    // 12.3.0 beta 55: the objects that have a parent, so that one attached object does not make every patch look at all of them
    private var kids: ArrayList<SceneObject>? = null
    private var kidsListRev = -1
    private var kidsParentStamp = -1
    private var kidsSize = -1

    internal fun children(): List<SceneObject> {
        val stamp = SceneObject.parentStamp()
        val known = kids
        if (known != null && kidsListRev == listRev && kidsParentStamp == stamp && kidsSize == objects.size) return known
        val out = known ?: ArrayList<SceneObject>().also { kids = it }
        out.clear()
        for (o in objects.values) if (o.parent != null) out.add(o)
        kidsListRev = listRev
        kidsParentStamp = stamp
        kidsSize = objects.size
        return out
    }

    /** A patch changed an object that was already there. */
    internal fun changed(o: SceneObject) {
        journal?.add(o)
    }

    private fun snapshot(map: LinkedHashMap<String, SceneObject>): SceneState {
        val j = journal ?: SceneJournal().also { journal = it }
        return SceneState(camera.copy(), ambient.copyOf(), fog, lights, map).also {
            it.render = render
            it.particles = particles
            it.parented = parented
            it.fromObjRev = objRev
            it.fromListRev = listRev
            it.fromJournal = j.end
        }
    }

    fun copy(): SceneState {
        val o = LinkedHashMap<String, SceneObject>()
        for ((k, v) in objects) o[k] = v.copy().also { it.srcRev = v.rev }
        return snapshot(o).also { it.kept.putAll(kept) }
    }

    /**
     * 12.1.0 beta 11: like [copy], but an object that has not changed since [prev] was made is taken from [prev] as it is, so a patch
     * that moves the camera or a few objects no longer copies the other thousands. The order of the objects stays the same.
     */
    fun copyReusing(prev: SceneState): SceneState {
        // 12.1.0 beta 12: no patch touched the objects since [prev] was made (a camera-only patch): the whole map of [prev] is used
        // again. It is never changed after it was made, so two states can hold the same one.
        if (prev.fromObjRev == objRev) {
            return snapshot(prev.objects).also { it.shown = prev.shown }
        }
        val o = LinkedHashMap<String, SceneObject>(objects.size * 2)
        for ((k, v) in objects) {
            val p = prev.objects[k]
            o[k] = if (p != null && p.srcRev == v.rev) p else v.copy().also { it.srcRev = v.rev; it.memo = p?.memo }
        }
        return snapshot(o)
    }

    /**
     * 12.1.0 beta 16: like [copyReusing], but when [prev] holds the same objects (the same ids in the same order: a patch that only
     * moves, shows or changes objects) its map is updated in place, and only the objects that changed are put into it. That
     * saves building a new map of thousands of entries for every patch. When objects were added, removed or replaced it works as
     * [copyReusing] does.
     *
     * [prev] must not be used after this call (its map is the one the new state holds, and some of its objects are replaced). The
     * GL thread, the only reader of the snapshots of its layer, drops [prev] as soon as it has the new one.
     */
    fun copyReusingInPlace(prev: SceneState, moveInPlace: Boolean = false): SceneState =
        (copyChanged(prev, moveInPlace) ?: copyWalking(prev, moveInPlace)).also { it.indexed = true }

    /** Takes over only the objects the journal names. Null when that is not possible (the list changed, or too much happened). */
    private fun copyChanged(prev: SceneState, moveInPlace: Boolean): SceneState? {
        val j = journal ?: return null
        if (prev.fromObjRev == objRev || prev.fromListRev < replacedRev || !j.holds(prev.fromJournal)) return null
        // 12.3.0 beta 54: objects added or removed one by one are in the journal too, so the map is not built again for them
        val listChanged = prev.fromListRev != listRev
        if (!listChanged && prev.objects.size != objects.size) return null
        val po = prev.objects
        // 12.3.0 beta 61: the list of visible objects follows adds and removes too
        var index = prev.shown
        var remake = false
        var at = prev.fromJournal
        while (at < j.end) {
            val v = j.get(at++)
            // removed, or another object has the id now: the drawn one goes, and a newer one is added at the end, as in the live map
            if (objects[v.id] !== v) {
                if (!listChanged) return null
                val gone = po.remove(v.id)
                if (gone != null && index?.remove(gone) == false) { index = null; remake = true }
                continue
            }
            val old = po[v.id]
            if (old == null) {
                if (!listChanged) return null
                val added = v.copy().also { it.srcRev = v.rev }
                po[v.id] = added
                index?.add(added)
                continue
            }
            if (old.srcRev == v.rev) continue
            // fast lane: only the place changed, so the drawn copy stays and the list of visible objects needs nothing
            if (moveInPlace && old.takeTransform(v)) continue
            val c = v.copy().also { it.srcRev = v.rev; it.memo = old.memo }
            po[v.id] = c
            if (index?.replace(old, c) == false) { index = null; remake = true }
        }
        if (po.size != objects.size) return null
        // made again at once: a game that spawns things in every patch would never give the renderer a quiet moment to do it
        if (remake) index = ShownObjects(po)
        return snapshot(po).also { it.shown = index }
    }

    /** The [listRev] at which a whole list of objects last replaced them; the journal does not say what changed there. */
    private var replacedRev = 0

    private fun copyWalking(prev: SceneState, moveInPlace: Boolean): SceneState {
        if (prev.fromObjRev != objRev && prev.objects.size == objects.size) {
            val po = prev.objects
            val it = po.entries.iterator()
            var same = true
            for ((k, v) in objects) {
                val e = it.next()
                if (e.key != k) { same = false; break }
                if (e.value.srcRev != v.rev && !(moveInPlace && e.value.takeTransform(v))) e.setValue(v.copy().also { c -> c.srcRev = v.rev; c.memo = e.value.memo })
            }
            // an entry replaced above before a difference was seen is still right: it is a copy of the live object as it is now
            if (same) return snapshot(po)
        }
        return copyReusing(prev)
    }

    /**
     * 12.3.0 beta 63: gives the objects named by [ids] their new pos and rot from flat lists (see [SceneMove]). An id that
     * names no object is passed over. Returns how many objects changed.
     */
    internal fun move(ids: Array<String>, pos: List<*>?, rot: List<*>?): Int {
        var moved = 0
        for (i in ids.indices) {
            val o = objects[ids[i]] ?: continue
            val p = SceneMove.triple(pos, i, o.pos)
            val r = SceneMove.triple(rot, i, o.rot)
            if (p === o.pos && r === o.rot) continue
            o.pos = p
            o.rot = r
            o.rev = SceneObject.nextRev()
            changed(o)
            moved++
        }
        if (moved > 0) objRev++
        return moved
    }

    /** Changes only what the patch names. `objects` is a map id → fields (null removes one), or a list that replaces all of them. */
    fun apply(patch: Map<*, *>) {
        applyScene(patch)
        if (patch.containsKey("objects")) {
            objRev++
            applyObjectsValue(patch["objects"])
        }
    }

    /** The part of a patch that is not about objects: the render settings, camera, ambient light, fog and lights. */
    internal fun applyScene(patch: Map<*, *>) {
        render = render.apply(patch)
        (patch["camera"] as? Map<*, *>)?.let { camera.apply(it) }
        if (patch.containsKey("ambient")) ambient = SceneValues.color(patch["ambient"], ambient).copyOf(3)
        if (patch.containsKey("fog")) fog = SceneParser.fog(patch["fog"])
        if (patch.containsKey("lights")) lights = SceneParser.lights(patch["lights"])
        if (patch.containsKey("particles")) {
            val v = patch["particles"]
            if (v == null || v == false) particles?.clear()
            else (particles ?: Particle3dSystem().also { particles = it }).applyPatch(v)
        }
    }

    /** The value of `objects` in a patch: a map id → fields (null removes one), or a list that replaces all of them. Anything else changes nothing. */
    internal fun applyObjectsValue(o: Any?) {
        when (o) {
            is Map<*, *> -> for ((k, v) in o) {
                val id = k?.toString() ?: continue
                applyObjectEntry(id, v)
            }
            is List<*> -> {
                listRev++
                replacedRev = listRev
                // 12.2.0 beta 31: the old objects wait in [spare] while the list is read, so an id the list names again is read into its old object
                // (SceneParser.objects takes it from there) and not into a new one. What is left over is dropped, as before.
                spare.clear()
                spare.putAll(objects)
                objects.clear()
                SceneParser.objects(o, spare).forEach { objects[it.id] = it }
                spare.clear()
                texList = null
                if (!parented && objects.values.any { it.parent != null }) parented = true
            }
        }
    }

    /** One entry of an `objects` map that is not an existing object with a map of fields (which SceneFlatPatch reads straight into place). */
    internal fun applyObjectEntry(id: String, v: Any?) {
        if (v == null) {
            val gone = objects.remove(id)
            if (gone != null) {
                // the list of pictures stays: naming one that no object uses any more does no harm
                journal?.add(gone)
                listRev++
            }
            return
        }
        val fields = v as? Map<*, *> ?: return
        val existing = objects[id]
        if (existing != null) {
            existing.apply(fields)
            if (existing.parent != null) parented = true
            changed(existing)
            if ((fields["material"] as? Map<*, *>)?.containsKey("texture") == true) texList = null
        } else if (fields["model"] is String) {
            val made = SceneObject(id, fields["model"] as String).also { it.apply(fields); if (it.parent != null) parented = true }
            objects[id] = made
            journal?.add(made)
            // the pictures are only looked up again when this object brings a new one
            val picture = made.material.texture
            if (!picture.isNullOrEmpty() && texList?.contains(picture) == false) texList = null
            listRev++
        }
    }

    /** 12.2.0 beta 31: the objects of the scene before a list of `objects` replaced them, only while that list is read (see applyObjectsValue). */
    private val spare = HashMap<String, SceneObject>()

    /** 12.1.0 beta 15: the pictures the objects name, kept until a patch could change them (a new or removed object, or a `texture` in a material). */
    private var texList: List<String>? = null

    /** A patch put a `texture` into an object's material (SceneFlatPatch reads that straight into place). */
    internal fun texturesChanged() {
        texList = null
    }

    /** Every picture the objects name (in the order of the objects), so the host can make the files known to the GL thread. The same list comes back until a patch could change it. */
    fun textureSources(): List<String> {
        texList?.let { return it }
        val out = LinkedHashSet<String>()
        for (o in objects.values) o.material.texture?.takeIf { it.isNotEmpty() }?.let { out.add(it) }
        return out.toList().also { texList = it }
    }
}

class SceneSpec(val models: Map<String, SceneModelSpec>, val initial: SceneState) {
    /** [initial] with children in their world places, for drawing a scene that is not live. */
    val drawnInitial: SceneState by lazy { SceneParents.view(initial) }

    /** Files the models need: the model files themselves (the host also makes their folder's pictures and .mtl known). */
    fun modelFiles(): List<String> = models.values.flatMap { listOf(it.src) + it.anims }.filter { ModelLoader.isFile(it) }.distinct()
}

object SceneParser {
    // 12.2.0 beta 60: no fixed number of objects or models any more. What a plugin may hold depends on the phone's memory (see PluginMemory.kt).
    const val MAX_LIGHTS = 8
    private val NAME = Regex("[A-Za-z0-9_.-]{1,40}")

    fun parse(raw: Any?): SceneSpec? {
        val m = raw as? Map<*, *> ?: return null
        val models = LinkedHashMap<String, SceneModelSpec>()
        (m["models"] as? Map<*, *>)?.forEach { (k, v) ->
            val name = k?.toString().orEmpty()
            if (!NAME.matches(name)) return@forEach
            val spec = when (v) {
                is String -> cleanModel(v)?.let { SceneModelSpec(it, null, "none", 0f, 1f) }
                is Map<*, *> -> cleanModel(v["src"]?.toString().orEmpty())?.let { src ->
                    SceneModelSpec(
                        src,
                        (v["rotate"] as? List<*>)?.let { SceneValues.vec3(it, floatArrayOf(0f, 0f, 0f)) },
                        when (v["center"]?.toString()) { "base", "center" -> v["center"].toString(); else -> "none" },
                        SceneValues.num(v["fit"], 0f).coerceIn(0f, 100_000f),
                        SceneValues.num(v["scale"], 1f).coerceIn(0.00001f, 100_000f),
                        anims(v["anims"] ?: v["animations"])
                    )
                }
                else -> null
            }
            if (spec != null) models[name] = spec
        }
        val state = SceneState()
        (m["camera"] as? Map<*, *>)?.let { state.camera.apply(it) }
        if (m.containsKey("ambient")) state.ambient = SceneValues.color(m["ambient"], state.ambient).copyOf(3)
        state.fog = fog(m["fog"])
        state.render = state.render.apply(m)
        state.lights = lights(m["lights"])
        objects(m["objects"] as? List<*>).forEach { state.objects[it.id] = it }
        state.parented = state.objects.values.any { it.parent != null }
        if (m["particles"] is Map<*, *>) state.applyScene(mapOf("particles" to m["particles"]))
        return SceneSpec(models, state)
    }

    const val MAX_ANIM_FILES = 16

    /** `anims: "walk.glb"` or `anims: ["walk.glb", "run.glb"]`: paths of animation files in the plugin. */
    private fun anims(v: Any?): List<String> {
        val raw: List<*> = when (v) { is String -> listOf(v); is List<*> -> v; else -> return emptyList() }
        val out = ArrayList<String>()
        for (x in raw) {
            if (out.size >= MAX_ANIM_FILES) break
            val p = GlTextures.cleanSrc(x as? String ?: continue) ?: continue
            if (p.startsWith("data:") || p in out) continue
            out.add(p)
        }
        return out
    }

    /** A primitive name (`cube`), or a path of a .obj / .glb / .gltf file in the plugin. */
    private fun cleanModel(s: String): String? {
        if (s in Primitives.NAMES) return s
        val p = GlTextures.cleanSrc(s) ?: return null
        if (p.startsWith("data:")) return null
        return p
    }

    fun fog(v: Any?): SceneFog? {
        val m = v as? Map<*, *> ?: return null
        val cards = (m["cards"] as? List<*>)?.mapNotNull { fogCard(it) }?.take(FogCard.MAX) ?: emptyList()
        // cards on their own add no distance fog
        val d = SceneValues.num(m["density"], if (cards.isEmpty()) 0.05f else 0f).coerceIn(0f, 10f)
        val height = SceneValues.num(m["height"], 0f).coerceIn(0f, 10f)
        val mist = SceneValues.num(m["mist"], 0f).coerceIn(0f, 1f)
        if (d <= 0f && height <= 0f && mist <= 0f && cards.isEmpty()) return null
        val c = SceneValues.color(m["color"], floatArrayOf(0f, 0f, 0f, 1f))
        val mode = when ((m["mode"] as? String)?.lowercase()) {
            "exp" -> SceneFog.EXP
            "linear" -> SceneFog.LINEAR
            else -> SceneFog.EXP2
        }
        val start = SceneValues.num(m["start"], 10f).coerceIn(0f, 100000f)
        val end = SceneValues.num(m["end"], 60f).coerceIn(start + 0.1f, 200000f)
        return SceneFog(
            floatArrayOf(c[0], c[1], c[2]), d, mode, start, end, height,
            SceneValues.num(m["heightBase"], 0f).coerceIn(-100000f, 100000f),
            SceneValues.num(m["heightFalloff"], 0.2f).coerceIn(0.001f, 10f),
            mist,
            (m["vertex"] as? Boolean) == true,
            cards
        )
    }

    private fun fogCard(v: Any?): FogCard? {
        val m = v as? Map<*, *> ?: return null
        val p = m["pos"] as? List<*> ?: return null
        if (p.size < 3) return null
        val c = SceneValues.color(m["color"], floatArrayOf(0.75f, 0.78f, 0.82f, 1f))
        return FogCard(
            SceneValues.num(p[0], 0f), SceneValues.num(p[1], 0f), SceneValues.num(p[2], 0f),
            SceneValues.num(m["size"], 4f).coerceIn(0.1f, 200f),
            c[0], c[1], c[2],
            SceneValues.num(m["alpha"], 0.25f).coerceIn(0f, 1f)
        )
    }

    fun lights(v: Any?): List<SceneLight> = (v as? List<*>)?.mapNotNull { SceneLight.parse(it) }?.take(MAX_LIGHTS) ?: emptyList()

    /** 12.2.0 beta 31, for PerfTicks: of the objects the last list made, how many were new objects and how many were old ones read again (see `spare`). */
    @JvmField var lastBuilt = 0
    @JvmField var lastRecycled = 0

    /** [spare]: objects of the scene that this list replaces, by id. One the list names again is made new in place (SceneObject.recycle). */
    fun objects(list: List<*>?, spare: MutableMap<String, SceneObject>? = null): List<SceneObject> {
        lastBuilt = 0
        lastRecycled = 0
        if (list == null) return emptyList()
        val out = ArrayList<SceneObject>()
        val seen = HashSet<String>()
        for ((i, v) in list.withIndex()) {
            val m = v as? Map<*, *> ?: continue
            val model = m["model"] as? String ?: continue
            var id = m["id"]?.toString()?.take(40)?.takeIf { it.isNotBlank() } ?: "o$i"
            if (!seen.add(id)) id = "o$i"
            seen.add(id)
            val old = spare?.remove(id)
            if (old != null) {
                old.recycle(model)
                old.apply(m)
                out.add(old)
                lastRecycled++
            } else {
                out.add(SceneObject(id, model).also { it.apply(m) })
                lastBuilt++
            }
        }
        return out
    }
}

/** What the camera sees this frame: matrices and the numbers a background shader needs to match the engine's camera. */
class SceneFrame(
    val view: FloatArray,
    val proj: FloatArray,
    val viewProj: FloatArray,
    val invViewProj: FloatArray,
    val pos: FloatArray,
    val forward: FloatArray,
    val right: FloatArray,
    val up: FloatArray,
    /** tan(fov / 2), aspect (width / height), near, far */
    val params: FloatArray
) {
    /** The value of a uniform a background shader may declare (`uViewProj`, `uCamPos`, ...), or null. */
    fun uniform(name: String): FloatArray? = when (name) {
        "uViewProj" -> viewProj
        "uInvViewProj" -> invViewProj
        "uCamPos" -> pos
        "uCamForward" -> forward
        "uCamRight" -> right
        "uCamUp" -> up
        "uCamParams" -> params
        else -> null
    }

    companion object {
        val UNIFORMS = setOf("uViewProj", "uInvViewProj", "uCamPos", "uCamForward", "uCamRight", "uCamUp", "uCamParams")

        fun of(c: SceneCamera, aspect: Float): SceneFrame {
            val fwd: FloatArray
            val t = c.target
            if (t != null) {
                fwd = Mat4.normalize(floatArrayOf(t[0] - c.pos[0], t[1] - c.pos[1], t[2] - c.pos[2]))
            } else {
                val yaw = Math.toRadians(c.yaw.toDouble())
                val pitch = Math.toRadians(c.pitch.toDouble())
                fwd = floatArrayOf((-sin(yaw) * cos(pitch)).toFloat(), sin(pitch).toFloat(), (-cos(yaw) * cos(pitch)).toFloat())
            }
            var right = Mat4.cross(fwd, floatArrayOf(0f, 1f, 0f))
            if (right[0] * right[0] + right[1] * right[1] + right[2] * right[2] < 1e-8f) right = floatArrayOf(1f, 0f, 0f)
            right = Mat4.normalize(right)
            var up = Mat4.cross(right, fwd)
            if (c.roll != 0f) {
                val r = Math.toRadians(c.roll.toDouble())
                val cr = cos(r).toFloat()
                val sr = sin(r).toFloat()
                val nr = floatArrayOf(right[0] * cr + up[0] * sr, right[1] * cr + up[1] * sr, right[2] * cr + up[2] * sr)
                val nu = floatArrayOf(-right[0] * sr + up[0] * cr, -right[1] * sr + up[1] * cr, -right[2] * sr + up[2] * cr)
                right = nr
                up = nu
            }
            val a = if (aspect > 0.0001f) aspect else 1f
            val view = Mat4.view(c.pos, right, up, fwd)
            val proj = Mat4.perspective(c.fov, a, c.near, c.far)
            val vp = Mat4.multiply(proj, view)
            val inv = Mat4.invert(vp) ?: Mat4.identity()
            val tanHalf = tan(Math.toRadians(c.fov.toDouble() / 2.0)).toFloat()
            return SceneFrame(view, proj, vp, inv, c.pos.copyOf(), fwd, right, up, floatArrayOf(tanHalf, a, c.near, c.far))
        }

        /** The depth-buffer value (0..1) of a point that is [viewZ] units in front of the camera: what a background shader writes to gl_FragDepth. */
        fun depthOf(viewZ: Float, near: Float, far: Float): Float {
            val ndc = (far + near) / (far - near) - 2f * far * near / ((far - near) * viewZ)
            return ndc * 0.5f + 0.5f
        }
    }
}
