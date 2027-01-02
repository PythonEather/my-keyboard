package com.expressive.keyboard

import android.opengl.GLES20
import android.opengl.GLES30
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer

/*
 * Draws the scene of the built-in 3D engine inside a GL layer, on the layer's GL thread (see GlRenderer in GlLayer.kt).
 * The objects are drawn into the SAME framebuffer and depth buffer as the layer's own shader, after it. That is how a mesh
 * and a raycaster/raymarcher share depth: the background shader can write gl_FragDepth, and the objects are hidden behind it.
 * The code that decides what a scene means (models, lights, patches, camera) is in Scene3dCore/Models/State.kt and is unit-tested.
 */
/** The uniform locations of one program, looked up once (before 12.1.0 each uniform call found its location by name in a map). */
internal class Locs(p: Int, depthOnly: Boolean) {
    private val prog = p
    private fun u(name: String): Int = if (prog != 0) GLES20.glGetUniformLocation(prog, name) else -1
    val uViewProj = u("uViewProj")
    val uModel = u("uModel")
    val uSkin = u("uSkin")
    val uPal = u("uPal")
    // the shadow pass uses a vertex shader with the same inputs, but only these four are set there
    val uNormalMat = if (depthOnly) -1 else u("uNormalMat")
    val uCamPos = if (depthOnly) -1 else u("uCamPos")
    val uAmbient = if (depthOnly) -1 else u("uAmbient")
    val uFog = if (depthOnly) -1 else u("uFog")
    val uFogP = if (depthOnly) -1 else u("uFogP")
    val uFogH = if (depthOnly) -1 else u("uFogH")
    val uKbMist = if (depthOnly) -1 else u("uKbMist")
    val uKbEdge = if (depthOnly) -1 else u("uKbEdge")
    val uFx = if (depthOnly) -1 else u("uFx")
    val uUvOff = if (depthOnly) -1 else u("uUvOff")
    val uMatcap = if (depthOnly) -1 else u("uMatcap")
    val uOccA = if (depthOnly) -1 else u("uOccA")
    val uOccTop = if (depthOnly) -1 else u("uOccTop")
    val uOccN = if (depthOnly) -1 else u("uOccN")
    val uSunDir = if (depthOnly) -1 else u("uSunDir")
    val uSunCol = if (depthOnly) -1 else u("uSunCol")
    val uLightPos = if (depthOnly) -1 else u("uLightPos")
    val uLightCol = if (depthOnly) -1 else u("uLightCol")
    val uLightCount = if (depthOnly) -1 else u("uLightCount")
    val uColor = if (depthOnly) -1 else u("uColor")
    val uEmissive = if (depthOnly) -1 else u("uEmissive")
    val uSpec = if (depthOnly) -1 else u("uSpec")
    val uHasTex = if (depthOnly) -1 else u("uHasTex")
    val uUnlit = if (depthOnly) -1 else u("uUnlit")
    val uAlphaCut = if (depthOnly) -1 else u("uAlphaCut")
    val uTex = if (depthOnly) -1 else u("uTex")
    val uGi = if (depthOnly) -1 else u("uGi")
    val uSky = if (depthOnly) -1 else u("uSky")
    val uGround = if (depthOnly) -1 else u("uGround")
    val uReflect = if (depthOnly) -1 else u("uReflect")
    val uShadowMat = if (depthOnly) -1 else u("uShadowMat")
    /** 12.2.0 beta 94: the push off the surface for the shadow coordinate (0: no sun shadow this frame); the vertex shader works the coordinate out. */
    val uShadowOff = if (depthOnly) -1 else u("uShadowOff")
    val uShadowMap = if (depthOnly) -1 else u("uShadowMap")
    val uShadow = if (depthOnly) -1 else u("uShadow")
    val uAo = if (depthOnly) -1 else u("uAo")
    /** 12.2.0 beta 11: only a program made from a material's shader file has it (the others give -1, and a call with -1 does nothing). */
    val uTime = if (depthOnly) -1 else u("uTime")
    /** 12.2.0 beta 75: the picture slots of a shader file (a program that does not declare them gives -1). */
    val uNormalMap = if (depthOnly) -1 else u("uNormalMap")
    val uHasNormalMap = if (depthOnly) -1 else u("uHasNormalMap")
    /** 12.2.0 beta 87: the packed ambient occlusion / roughness / metallic picture and the glow picture of a shader file. */
    val uOrmMap = if (depthOnly) -1 else u("uOrmMap")
    val uHasOrmMap = if (depthOnly) -1 else u("uHasOrmMap")
    val uEmissiveMap = if (depthOnly) -1 else u("uEmissiveMap")
    val uHasEmissiveMap = if (depthOnly) -1 else u("uHasEmissiveMap")
    val uEnvMap = if (depthOnly) -1 else u("uEnvMap")
    val uHasEnvMap = if (depthOnly) -1 else u("uHasEnvMap")
    /** 12.2.0 beta 75: the cube map version of the environment picture (texture unit 4). */
    val uEnvCube = if (depthOnly) -1 else u("uEnvCube")
    val uHasEnvCube = if (depthOnly) -1 else u("uHasEnvCube")

    companion object {
        /** No program: every location is -1, and a call with -1 does nothing. */
        val NONE = Locs(0, true)
    }
}

/** Shared by every surface that has no colour or emissive of its own; never changed in place. */
private val WHITE = floatArrayOf(1f, 1f, 1f, 1f)
private val NO_EMISSIVE = floatArrayOf(0f, 0f, 0f)
/** 12.2.0 beta 94: a prop that covers less than this share of the screen height (about 5 pixels on a 1600 pixel screen) is left out when lower-detail copies are on. */
private const val TINY_SHARE = 0.003f

/** 12.3.0 beta 50: the most blob shadows in one frame, and how far from the camera they are drawn. */
private const val MAX_BLOBS = 128
private const val BLOB_DISTANCE = 60f
/** 12.3.0 beta 50: the colour of a flat shadow; a picture with an alpha cut keeps its shape. */
private const val FLAT_SHADOW_FRAG = "precision mediump float;\nvarying vec2 vUv;\nuniform float uHasTex;\nuniform float uAlphaCut;\nuniform sampler2D uTex;\nuniform float uShade;\n" +
    "void main() {\n  if (uAlphaCut > 0.0 && uHasTex > 0.5 && texture2D(uTex, vUv).a < uAlphaCut) discard;\n  gl_FragColor = vec4(0.0, 0.0, 0.0, uShade);\n}\n"

internal class Scene3dRenderer(
    /** Bytes of a file of the plugin (a model, its .mtl, its pictures), or null. */
    private val readFile: (String) -> ByteArray?,
    /** Changes whenever the file changes (the plugin was updated), so a model is loaded again. */
    private val stampOf: (String) -> Int,
    /** Reports an error to the mod's Script log (the host shows it once). */
    private val report: (String) -> Unit,
    /** 12.2.0 beta 12: what happened to a shader file of the plugin: its path, the stamp of the text tried, whether it compiled, and the problems (see ShaderStatus). */
    private val shaderResult: (String, Int, Boolean, List<ShaderHook.Problem>) -> Unit = { _, _, _, _ -> },
    private val glVersion: () -> Int,
    private val uintOk: () -> Boolean,
    /** 12.1.0 beta 41: where linked programs are kept, and what makes a kept one valid on this phone. */
    private val cacheDir: java.io.File,
    private val driver: () -> String,
    private val fromPack: (String, ByteArray) -> ModelData?,
    /** 12.2.0 beta 94: true when this frame drew a stand-in for a picture that is still being decoded. */
    private val texturesWaiting: () -> Boolean = { false },
    /** 12.2.0 beta 94: how many background pictures have arrived so far. */
    private val texturesLoaded: () -> Int = { 0 },
    /** 12.2.0 beta 94: false for a view that draws one frame on demand (the Mesh Editor): its model is loaded at once. */
    private val asyncLoad: Boolean = true,
    /** Binds the picture of a texture spec to [unit] and points the sampler at [loc] with it. */
    private val bindTexture: (GlTexSpec, Int, Int) -> Unit,
    /** 12.2.0 beta 60: the id of the plugin this scene belongs to (empty: not counted, like the model editor's picture), and the layer it is drawn in. */
    private val memPlugin: () -> String = { "" },
    private val memSource: String = "scene",
    /** 12.2.0 beta 61: false for the model editor's picture, which loads a model again after every edit and wants it exactly as it is (no reordering, no lower-detail copies). */
    private val optimize: Boolean = true
) {
    /** [bytes] (12.2.0 beta 60): what the two buffers of the part hold on the GPU, for the plugin's memory count. */
    private class GpuPart(val vbo: Int, val ibo: Int, val count: Int, val wide: Boolean, val material: ModelMaterial?, val texture: GlTexSpec?, val skinned: Boolean, val bytes: Long = 0L, val shortUv: Boolean = false) {
        /** 12.2.0 beta 98: the layout of the packed vertex buffer, see [VertexPack]. */
        val stride = VertexPack.stride(shortUv, skinned)
        val uvType = if (shortUv) GLES20.GL_UNSIGNED_SHORT else GLES20.GL_FLOAT
        val jointsAt = stride - 32
        /** 12.2.0 beta 97: the vertices and indices of a small still part, kept so that it can be merged with others. */
        var cpuVerts: FloatArray? = null
        var cpuIdx: IntArray? = null
    }

    /** [skeleton] is set when the GPU moves the model's skinned parts (null: it has none, or it is drawn in its rest pose). */
    private class GpuModel(
        val key: String, val parts: List<GpuPart>, val skeleton: Skeleton?, val clips: Map<String, AnimClip>, val bounds: FloatArray,
        /** 12.2.0 beta 61: the parts as they are drawn at lower detail, one list for each level (null: no part has a copy for it). They share the vertex buffer of [parts] and have an index buffer of their own. */
        val lods: Array<List<GpuPart>?> = arrayOfNulls(MeshOptimize.LEVELS),
        /** The index buffers that belong to [lods] (the vertex buffers are the ones of [parts]). */
        val lodIbos: IntArray = IntArray(0)
    ) {
        val hasLods: Boolean = lods.any { it != null }
        /** 12.3.0 beta 42: set for dug terrain, whose parts are its chunks. */
        var dugLive: DugTerrain.Live? = null
        var dugSeen = 0
        /** 12.3.0 beta 40: the built-in `sprite` shape (see [SceneSprites]). */
        var sprite = false
        /** 12.3.0 beta 1: the model with its small flat pieces glued (shares the other parts with this one), and the glued parts themselves. */
        var combined: GpuModel? = null
        var glued: GpuModel? = null
        /** The middle of the model's box and half its diagonal, in the model's own units: a ball that holds the whole model (before the object's scale). */
        val ballX = (bounds[0] + bounds[3]) * 0.5f
        val ballY = (bounds[1] + bounds[4]) * 0.5f
        val ballZ = (bounds[2] + bounds[5]) * 0.5f
        val ballR = 0.5f * kotlin.math.sqrt((bounds[3] - bounds[0]) * (bounds[3] - bounds[0]) + (bounds[4] - bounds[1]) * (bounds[4] - bounds[1]) + (bounds[5] - bounds[2]) * (bounds[5] - bounds[2]))

        /** The parts to draw at [level]: the nearest level that has copies at or below it, level 0 being the full model. */
        fun partsFor(level: Int): List<GpuPart> {
            var l = if (level > lods.size) lods.size else level
            while (l > 0 && lods[l - 1] == null) l--
            return if (l == 0) parts else lods[l - 1]!!
        }
    }

    /** One surface after the model's own material and the mod's overrides are combined. */
    private class Surface(
        var part: GpuPart, var model: FloatArray, var normal: FloatArray, var color: FloatArray, var emissive: FloatArray,
        var specular: Float, var shininess: Float, var texture: GlTexSpec?, var unlit: Boolean, var doubleSided: Boolean, var alphaCut: Float,
        var translucent: Boolean, var distance: Float,
        /** The joint matrices of the object this frame, as the rows the vertex shader reads (skinned parts only). */
        var rows: FloatArray?,
        var reflect: Float,
        /** False: outside the view. It is not drawn, but it can still cast a shadow into it. */
        var seen: Boolean,
        var mirror: Float,
        /** 12.1.0 alpha 17: drawn as one of the instances of a group this frame, so the plain loops skip it. */
        var inGroup: Boolean = false,
        /** 12.2.0 beta 94: false when the object lies outside the box of this frame's sun shadow, so the shadow pass skips it (it would be clipped there). */
        var inSun: Boolean = true
    ) {
        /** Rewrite step 2: the lane this surface is drawn in (null: not looked up yet). */
        @JvmField var lane: Lane? = null
        /** 12.3.0 beta 50: picture scroll per second, and whether the picture is a MatCap. Such a surface is drawn on its own. */
        @JvmField var scrollU = 0f
        @JvmField var scrollV = 0f
        @JvmField var matcap = false
        /** 12.1.0 beta 66: the id of the scene object this surface belongs to (for the Studio's per-object cost). */
        @JvmField var owner: String? = null
        /** 12.2.0 beta 11: the shader file of the object's material (null: the built-in shader). 12.2.0 beta 75: a solid surface joins an instanced group when the file has an instanced program; a see-through one is drawn on its own. */
        @JvmField var shader: String? = null
        /** 12.2.0 beta 75: the normal map and environment pictures of the object's material (only a surface with a shader file reads them). */
        @JvmField var normalMap: String? = null
        @JvmField var envMap: String? = null
        /** 12.2.0 beta 87: the packed ambient occlusion / roughness / metallic picture and the glow picture of the object's material. */
        @JvmField var ormMap: String? = null
        @JvmField var emissiveMap: String? = null
    }

    /** Rewrite step 2: everything that decides where a solid surface goes in the draw order. */
    private data class LaneKey(
        val part: GpuPart, val texture: GlTexSpec?, val unlit: Boolean, val doubleSided: Boolean, val alphaCut: Float, val reflect: Float,
        val shader: String?, val normalMap: String?, val envMap: String?, val ormMap: String?, val emissiveMap: String?
    )

    /** The surfaces of one material and part. The lanes stay in order from frame to frame, so nothing has to be sorted by material again. */
    private class Lane(val key: LaneKey) {
        val items = ArrayList<Surface>()
    }

    /** The surfaces of one object, kept while its model parts and material stay the same. */
    private class Kept(val parts: List<GpuPart>, val material: SceneMaterial, val gen: Int, val surfaces: ArrayList<Surface>)

    private val lanes = HashMap<LaneKey, Lane>()
    private val laneOrder = ArrayList<Lane>()
    private var keptGen = 0
    /** PowerVR removes hidden solid pixels itself, so a near-to-far order inside a lane buys nothing there. */
    private val gpuSortsItself by lazy { GLES20.glGetString(GLES20.GL_RENDERER)?.contains("PowerVR") == true }
    private val nearFirst = Comparator<Surface> { a, b -> a.distance.compareTo(b.distance) }

    private fun laneOf(s: Surface): Lane {
        val key = LaneKey(s.part, s.texture, s.unlit, s.doubleSided, s.alphaCut, s.reflect, s.shader, s.normalMap, s.envMap, s.ormMap, s.emissiveMap)
        lanes[key]?.let { return it }
        val lane = Lane(key)
        lanes[key] = lane
        var at = laneOrder.binarySearch(lane, laneSort)
        if (at < 0) at = -at - 1
        laneOrder.add(at, lane)
        return lane
    }

    /** The order of [materialOrder] without the distance. */
    private val laneSort = Comparator<Lane> { x, y ->
        val a = x.key
        val b = y.key
        var c = (if (a.alphaCut > 0f) 1 else 0).compareTo(if (b.alphaCut > 0f) 1 else 0)
        if (c == 0) c = (a.shader?.hashCode() ?: 0).compareTo(b.shader?.hashCode() ?: 0)
        if (c == 0) c = (a.texture?.key?.hashCode() ?: 0).compareTo(b.texture?.key?.hashCode() ?: 0)
        if (c == 0) c = a.part.vbo.compareTo(b.part.vbo)
        if (c == 0) c = (if (a.unlit) 1 else 0).compareTo(if (b.unlit) 1 else 0)
        if (c == 0) c = (if (a.doubleSided) 1 else 0).compareTo(if (b.doubleSided) 1 else 0)
        if (c == 0) c = a.alphaCut.compareTo(b.alphaCut)
        if (c == 0) c = a.reflect.compareTo(b.reflect)
        c
    }

    private fun enqueue(s: Surface) {
        (s.lane ?: laneOf(s).also { s.lane = it }).items.add(s)
    }

    /** Fills [opaque] lane by lane. */
    private fun gatherLanes() {
        for (lane in laneOrder) {
            val items = lane.items
            if (items.isEmpty()) continue
            if (items.size > 1 && (lane.key.alphaCut > 0f || !gpuSortsItself)) items.sortWith(nearFirst)
            opaque.addAll(items)
            items.clear()
        }
    }

    /** Forgets every kept surface and lane (the models or the GL context they point at are gone). */
    private fun dropKept() {
        keptGen++
        lanes.clear()
        laneOrder.clear()
    }

    private val quality = AutoQuality()
    private val bloomPass = Scene3dBloom()
    private val lookPass = Scene3dLook()
    private val blurPass = Scene3dBlur()
    private var lastFrameNs = 0L
    /** What the baked shadow picture was drawn from. */
    private var bakedKey = 0

    private val shadow = ShadowTarget()
    private var depthProgram = 0
    private var depthFailed = false
    private var depthLocs = Locs.NONE

    private var program = 0
    private var programFailed = false
    private var mainLocs = Locs.NONE
    // ---- 12.2.0 beta 94: the cutout variants. Only they have the alpha test (`discard`), so a solid surface never pays for it and the GPU can hide pixels before shading them.
    private var cutProgram = 0
    private var cutFailed = false
    private var cutLocs = Locs.NONE
    /** True while the cutout program is the one in use for the built-in shader (see [useCut]). */
    private var cutActive = false
    /** True while the mirror picture is drawn: the sun shadow and the ambient occlusion are off then. */
    private var phaseMirror = false
    private var depthCutProgram = 0
    private var depthCutFailed = false
    private var depthCutLocs = Locs.NONE
    private var instCutProgram = 0
    private var instCutLocs = Locs.NONE
    private var instCutFailed = false
    private var instDepthCutProgram = 0
    private var instDepthCutLocs = Locs.NONE
    private var instDepthCutFailed = false
    /** The uniform locations of the program in use (the shadow pass swaps them for its own). */
    private var cur = Locs.NONE

    // reused every frame (12.1.0): the lists, the surfaces and the light arrays are not made again
    private val opaque = ArrayList<Surface>()
    private val translucent = ArrayList<Surface>()
    private val resolvedMap = HashMap<String, GpuModel?>()
    private val surfacePool = ArrayList<Surface>()
    private val shadowFocus = FloatArray(3)
    // ---- 12.1.0 alpha 17: instanced drawing (OpenGL ES 3.0). One draw call for every surface that shares a model part and its settings.
    private class InstGroup(var part: GpuPart, var texture: GlTexSpec?, var unlit: Boolean, var doubleSided: Boolean, var alphaCut: Float, var reflect: Float) {
        val items = ArrayList<Surface>()
        /** Where the group starts in the instance buffer (in instances), how many of its surfaces are in view, and how many there are. */
        var first = 0
        var seenCount = 0
        var total = 0
        /** Instances at the start of the group that are outside the shadow box: the shadow pass leaves them out. */
        var shadowSkip = 0
        /** 12.1.0 beta 14 (see-through steps only): true = its items are drawn one by one, in this place of the order. */
        var plain = false
        /** 12.2.0 beta 60: which record of the material buffer holds this group's settings this frame. */
        var matSlot = 0
        /** 12.2.0 beta 75: the shader file and the two pictures of the group's material (null: the built-in shader). Only solid groups have them. */
        var shader: String? = null
        var normalMap: String? = null
        var envMap: String? = null
        var ormMap: String? = null
        var emissiveMap: String? = null
        fun matches(s: Surface) = s.part === part && s.texture == texture && s.unlit == unlit && s.doubleSided == doubleSided && s.alphaCut == alphaCut && s.reflect == reflect &&
            s.shader == shader && s.normalMap == normalMap && s.envMap == envMap && s.ormMap == ormMap && s.emissiveMap == emissiveMap
        fun reset(s: Surface) { part = s.part; texture = s.texture; unlit = s.unlit; doubleSided = s.doubleSided; alphaCut = s.alphaCut; reflect = s.reflect; shader = s.shader; normalMap = s.normalMap; envMap = s.envMap; ormMap = s.ormMap; emissiveMap = s.emissiveMap; plain = false; items.clear() }
    }
    private val groups = ArrayList<InstGroup>()
    private var groupCount = 0
    // 12.1.0 beta 14: the see-through surfaces, far to near, as steps. A step is a run of neighbours that share a part and settings (one instanced call) or a few surfaces drawn one by one.
    private val transSteps = ArrayList<InstGroup>()
    private var transStepCount = 0
    /** How many instances (not floats) of the instance buffer are filled this frame: the opaque groups first, then the see-through steps. */
    private var instCursor = 0
    private var instProgram = 0
    private var instDepthProgram = 0
    private var instLocs = Locs.NONE
    private var instDepthLocs = Locs.NONE
    private var instFailed = false
    private var instVbo = 0
    private var instBytes: ByteBuffer? = null
    private var instFloats: FloatBuffer? = null
    private var instData = FloatArray(InstanceLayout.FLOATS * 256)
    /** The first frames of instanced drawing are checked for GL errors; one error turns it off for good (the old way draws from then on). */
    private var instCheck = 20
    // ---- 12.2.0 beta 60: the settings of a group (picture yes or no, unlit, alpha cut, reflection) in one uniform buffer, bound once per group
    private var matUbo = 0
    private var matUboOn = false
    /** The phone refused the material block, or it gave a GL error: plain uniforms from then on. */
    private var uboOff = false
    private var uboRetry = false
    private var matStride = 256
    private var matBytes: ByteBuffer? = null
    private var matFloats: FloatBuffer? = null
    private var matCount = 0
    private var curMatSlot = -1
    private var mHas = 0f
    private var mUn = 0f
    private var mCut = 0f
    private var mRef = 0f
    private val frustum = Frustum()
    /** 12.2.0 beta 94: the box of the sun's shadow map, as a view, to tell which objects can cast into it. */
    private val sunFrustum = Frustum()
    private val cullCells = CullCells()
    /** 12.2.0 beta 94: -1 not looked up yet this frame, 0 there is no mirror floor, 1 there is one. */
    private var mirrorFloorSeen = -1
    /** 12.1.0 beta 22: read when the 3D program is built (see ensureProgram), so a scene never changes its look in the middle of a run. */
    private var fastShadow = false
    private var lightCap = Scene3dShaders.MAX_LIGHTS
    /** 12.3.0 beta 60: the built-in programs in use were made for Gouraud lighting. */
    private var gouraud = false
    private var gouraudRefused = false

    /** The vertex shader needs room for the lights next to the joints: OpenGL ES 3 phones with 256 uniform vectors or more. */
    private fun gouraudFits(): Boolean {
        if (gouraudRefused || glVersion() < 3) return false
        val v = IntArray(1)
        GLES20.glGetIntegerv(GLES20.GL_MAX_VERTEX_UNIFORM_VECTORS, v, 0)
        return v[0] >= 256
    }

    /** A scene changed to or from Gouraud lighting: the built-in programs are made again. Shader files keep their own lighting. */
    private fun switchGouraud(on: Boolean) {
        gouraud = on
        if (program != 0) GLES20.glDeleteProgram(program)
        program = 0; programFailed = false; mainLocs = Locs.NONE; cur = Locs.NONE
        if (cutProgram != 0) GLES20.glDeleteProgram(cutProgram)
        cutProgram = 0; cutFailed = false; cutLocs = Locs.NONE; cutActive = false
        dropInstPrograms()
        instFailed = false
        warmedSpec = null
    }

    /** 12.1.0 beta 69: lights shaded per pixel now: the program's cap, cut to the quality tier. The shader stops at the count it is given, so fewer lights cost less. */
    private fun lightLimit(): Int = minOf(lightCap, GlTier.current.lights)
    private val lightPos = FloatArray(Scene3dShaders.MAX_LIGHTS * 4)
    private val lightCol = FloatArray(Scene3dShaders.MAX_LIGHTS * 4)
    private val DUG_ROOM = 50f
    private val models = HashMap<String, GpuModel>()
    /** 12.2.0 beta 61: the level an object drew last frame, by its id (only objects whose model has lower-detail copies are kept here). */
    private val lodLevels = HashMap<String, Int>()
    private var lodFocal = 0f
    private val failed = HashSet<String>()
    private val reported = HashSet<String>()
    private val specs = LinkedHashMap<String, GlTexSpec>()
    private var syncedSpec: SceneSpec? = null
    private var wideWarned = false
    private var restWarned = false
    private var palCap = -1

    /** The pictures this scene uses (inside models and named by objects): the texture pool must keep them. */
    fun textureSpecs(): Collection<GlTexSpec> = specs.values

    private var spriteCount = 0

    private fun say(msg: String) {
        if (reported.size > 64) reported.clear()
        if (reported.add(msg)) report(msg)
    }

    // ------------------------------------------------------------------ 12.2.0 beta 60: what this scene holds, counted per plugin (PluginMemory)
    private var memObjects = -1
    private var memModelBytes = -1L

    /** True once the plugin was stopped for memory: nothing more is loaded or drawn for it until it is loaded again. */
    private fun memStopped(): Boolean {
        val id = memPlugin()
        return id.isNotEmpty() && PluginMemory.isStopped(id)
    }

    private fun noteModels(cause: String) {
        val id = memPlugin()
        if (id.isEmpty()) return
        var n = 0L
        for (m in models.values) {
            for (p in m.parts) n += p.bytes
            m.glued?.let { g -> for (p in g.parts) n += p.bytes }
        }
        if (n == memModelBytes) return
        memModelBytes = n
        PluginMemory.set(id, PluginMemory.MODELS, memSource, n, cause)
    }

    private fun noteObjects(count: Int) {
        if (count == memObjects) return
        val id = memPlugin()
        if (id.isEmpty()) return
        memObjects = count
        PluginMemory.setObjects(id, memSource, count)
    }

    /** A new scene item: models it no longer lists are deleted from the GPU and failed ones are tried again. */
    fun sync(spec: SceneSpec) {
        if (spec === syncedSpec) return
        syncedSpec = spec
        dropKept()
        dropClusters()
        pendingModels.clear()
        failed.clear()
        lodLevels.clear()
        val keep = spec.models.values.map { it.key }.toHashSet()
        val it = models.entries.iterator()
        var freed = false
        while (it.hasNext()) {
            val e = it.next()
            if (!e.value.key.startsWith("prim:") && !keep.any { k -> e.value.key.startsWith(k) }) {
                free(e.value)
                it.remove()
                freed = true
            }
        }
        if (freed) noteModels("models the scene no longer lists were freed")
    }

    fun release() {
        shadow.release()
        bloomPass.release()
        lookPass.release()
        blurPass.release()
        particleRenderer.release()
        blobShadows.release()
        if (flatProgram != 0) GLES20.glDeleteProgram(flatProgram)
        flatProgram = 0; flatFailed = false; flatLocs = Locs.NONE
        particleError = null
        bakedKey = 0
        if (skyProg != 0) GLES20.glDeleteProgram(skyProg)
        skyProg = 0
        skyFailed = false
        if (depthProgram != 0) GLES20.glDeleteProgram(depthProgram)
        depthProgram = 0
        depthFailed = false
        // the context is going away with its thread: the buffers go with it
        models.clear()
        clusters.clear()   // 12.2.0 beta 97: the buffers go with the context
        mergeRecs.clear()
        mergeRest.reset()
        mergeLine = null
        prepLine = null
        spriteLine = null
        spriteCount = 0
        vaos.clear()
        instVaos.clear()
        boundVao = 0
        pendingModels.clear()
        warmedSpec = null
        val memId = memPlugin()
        if (memId.isNotEmpty()) {
            PluginMemory.set(memId, PluginMemory.MODELS, memSource, 0L, "the scene was closed")
            PluginMemory.setObjects(memId, memSource, 0)
        }
        memModelBytes = -1L
        memObjects = -1
        specs.clear()
        objectSpecs.clear()
        cubes.clear()   // 12.2.0 beta 75: the cube textures go with the context
        program = 0
        programFailed = false
        // 12.2.0 beta 11: the programs of shader files go with the context too
        customProgs.clear()
        customCuts.clear()   // 12.2.0 beta 94
        customCutTried.clear()
        customInsts.clear()   // 12.2.0 beta 75: with the context
        customInstFailed.clear()
        customTried.clear()
        customSeen.clear()
        spState = null; spFrame = null; spFx = null; spSunMat = null
        palCap = -1
        mainLocs = Locs.NONE
        cur = Locs.NONE
        opaque.clear()
        translucent.clear()
        resolvedMap.clear()
        surfacePool.clear()
        dropKept()
        // the context goes with its thread: its programs and buffer go too, and a new context may do better than the last one
        instProgram = 0
        instDepthProgram = 0
        instLocs = Locs.NONE
        instDepthLocs = Locs.NONE
        instVbo = 0
        // 12.2.0 beta 94: the cutout programs go with the context too
        cutProgram = 0; cutFailed = false; cutLocs = Locs.NONE; cutActive = false; phaseMirror = false
        depthCutProgram = 0; depthCutFailed = false; depthCutLocs = Locs.NONE
        instCutProgram = 0; instCutLocs = Locs.NONE; instCutFailed = false
        instDepthCutProgram = 0; instDepthCutLocs = Locs.NONE; instDepthCutFailed = false
        matUbo = 0
        matUboOn = false
        uboRetry = false
        matBytes = null
        matFloats = null
        instFailed = false
        instCheck = 20
        groups.clear()
        groupCount = 0
    }

    /** 12.3.0 beta 1: adds the glued version of a model. A failure only means the model is drawn piece by piece as before. */
    private fun combine(key: String, data: ModelData, gpu: GpuModel) {
        // the indices must match: a part this device could not take is missing from the GPU list
        if (gpu.parts.size != data.parts.size) return
        try {
            val plan = Scene3dCombine.plan(data) ?: return
            val glued = upload(key + "|glued", ModelData(plan.parts, data.skeleton, data.clips))
            if (glued.parts.size != plan.parts.size) { free(glued); return }
            fun merged(list: List<GpuPart>) = list.filterIndexed { i, _ -> i !in plan.taken } + glued.parts
            val lods = arrayOfNulls<List<GpuPart>>(MeshOptimize.LEVELS)
            for (l in 0 until MeshOptimize.LEVELS) lods[l] = gpu.lods[l]?.let { merged(it) }
            gpu.glued = glued
            gpu.combined = GpuModel(gpu.key, merged(gpu.parts), gpu.skeleton, gpu.clips, gpu.bounds, lods)
        } catch (t: Throwable) {
            say("scene: a model could not be combined: " + (t.message ?: t.javaClass.simpleName))
        }
    }

    /** The glued version, unless this object's material needs the model's own pieces and texture coordinates. */
    private fun modelFor(gpu: GpuModel, ov: SceneMaterial): GpuModel {
        val c = gpu.combined ?: return gpu
        if (ov.texture != null || ov.shader != null || ov.matcap == true || ov.scroll != null || !ov.normalMap.isNullOrEmpty() || !ov.envMap.isNullOrEmpty() ||
            !ov.ormMap.isNullOrEmpty() || !ov.emissiveMap.isNullOrEmpty()) return gpu
        val colour = ov.color
        return if (colour != null && colour[3] < 0.999f) gpu else c
    }

    private fun free(m: GpuModel) {
        m.glued?.let { free(it) }
        dropVaos(m.parts.mapTo(HashSet()) { it.vbo })
        for (p in m.parts) GLES20.glDeleteBuffers(2, intArrayOf(p.vbo, p.ibo), 0)
        if (m.lodIbos.isNotEmpty()) GLES20.glDeleteBuffers(m.lodIbos.size, m.lodIbos, 0)
    }

    // ------------------------------------------------------------------ program

    /** How many joints the vertex shader can hold: what the phone's uniform space leaves after the matrices (3 vectors per joint), at most [Skeleton.MAX_PALETTE]. */
    private fun paletteCap(): Int {
        if (palCap >= 0) return palCap
        val v = IntArray(1)
        GLES20.glGetIntegerv(GLES20.GL_MAX_VERTEX_UNIFORM_VECTORS, v, 0)
        // the reserve covers the matrices, the sun shadow numbers and the vertex fog numbers
        palCap = ((v[0] - 32) / 3).coerceIn(0, Skeleton.MAX_PALETTE)
        return palCap
    }

    /** 12.1.0 beta 43: set when the phone refused a test variant of the fragment shader: the normal shader is used from then on. */
    private var variantOff = false

    private fun variantActive(): Boolean = !variantOff && BetaPrefs.sceneMediump

    /** 12.1.0 beta 79: the fragment shader text, with 16 bit lighting (plain or instanced). */
    private fun testFrag(inst: Boolean, ubo: Boolean = false, cutout: Boolean = false): String {
        if (!variantActive()) {
            SceneShaderApplied.variant = if (variantOff) "refused by the phone, normal shader used" else ""
            return if (inst) Scene3dShaders.instFrag(fastShadow, false, ubo, cutout, gouraud) else Scene3dShaders.frag(fastShadow, false, cutout, gouraud)
        }
        SceneShaderApplied.variant = "16 bit lighting"
        return if (inst) Scene3dShaders.instFrag(fastShadow, true, ubo, cutout, gouraud) else Scene3dShaders.frag(fastShadow, true, cutout, gouraud)
    }

    private fun ensureProgram(): Boolean {
        if (program != 0) return true
        if (programFailed) return false
        // 12.1.0 beta 31: the build time of the 3D shader goes into the report
        return ShaderTimes.time("3D scene") { buildProgram() }
    }

    private fun buildProgram(): Boolean {
        if (program != 0) return true
        if (programFailed) return false
        fastShadow = GlTier.current.fastShadow   // beta 69: the tier can ask for the cheap sun shadow
        lightCap = Scene3dShaders.MAX_LIGHTS   // beta 93: how many a scene uses comes from its quality preset
        SceneShaderApplied.fastShadow = fastShadow
        SceneShaderApplied.lights = lightCap
        SceneShaderApplied.gouraud = gouraud
        val vert = Scene3dShaders.vert(paletteCap(), true, gouraud)   // 12.2.0 beta 94: with the shadow coordinate
        val frag = testFrag(false)
        val key = binaryKey(vert, frag)
        var p = fromCache(key, "3D scene")
        if (p == 0) {
            val vs = compile(GLES20.GL_VERTEX_SHADER, vert)
            val fs = if (vs != 0) compile(GLES20.GL_FRAGMENT_SHADER, frag) else 0
            if (vs == 0 || fs == 0) {
                if (gouraud) {
                    if (vs != 0) GLES20.glDeleteShader(vs)
                    if (fs != 0) GLES20.glDeleteShader(fs)
                    gouraud = false
                    gouraudRefused = true
                    say("scene: the Gouraud shader was refused, light is worked out per pixel")
                    return buildProgram()
                }
                if (variantActive()) {
                    if (vs != 0) GLES20.glDeleteShader(vs)
                    if (fs != 0) GLES20.glDeleteShader(fs)
                    variantOff = true
                    say("scene: the test shader was refused, the normal one is used")
                    return buildProgram()
                }
                programFailed = true
                return false
            }
            p = GLES20.glCreateProgram()
            GLES20.glAttachShader(p, vs)
            GLES20.glAttachShader(p, fs)
            GLES20.glBindAttribLocation(p, 0, "aPos")
            GLES20.glBindAttribLocation(p, 1, "aNormal")
            GLES20.glBindAttribLocation(p, 2, "aUv")
            GLES20.glBindAttribLocation(p, 3, "aJoints")
            GLES20.glBindAttribLocation(p, 4, "aWeights")
            if (glVersion() >= 3) GlBinary.keep(p)
            GLES20.glLinkProgram(p)
            GLES20.glDeleteShader(vs)
            GLES20.glDeleteShader(fs)
            val ok = IntArray(1)
            GLES20.glGetProgramiv(p, GLES20.GL_LINK_STATUS, ok, 0)
            if (ok[0] == 0) {
                say("scene: the 3D shader did not link: " + GLES20.glGetProgramInfoLog(p).trim())
                GLES20.glDeleteProgram(p)
                if (gouraud) {
                    gouraud = false
                    gouraudRefused = true
                    say("scene: the Gouraud shader was refused, light is worked out per pixel")
                    return buildProgram()
                }
                if (variantActive()) {
                    variantOff = true
                    say("scene: the test shader was refused, the normal one is used")
                    return buildProgram()
                }
                programFailed = true
                return false
            }
            built(p, key, "3D scene")
        }
        program = p
        mainLocs = Locs(p, false)
        cur = mainLocs
        return true
    }

    private fun ensureDepthProgram(): Boolean {
        if (depthProgram != 0) return true
        if (depthFailed) return false
        return ShaderTimes.time("3D scene shadows") { buildDepthProgram() }
    }

    private fun buildDepthProgram(): Boolean {
        if (depthProgram != 0) return true
        if (depthFailed) return false
        val vert = Scene3dShaders.vert(paletteCap())
        val key = binaryKey(vert, Scene3dShaders.DEPTH_FRAG)
        var p = fromCache(key, "3D scene shadows")
        if (p == 0) {
            val vs = compile(GLES20.GL_VERTEX_SHADER, vert)
            val fs = if (vs != 0) compile(GLES20.GL_FRAGMENT_SHADER, Scene3dShaders.DEPTH_FRAG) else 0
            p = GLES20.glCreateProgram()
            if (vs != 0 && fs != 0) {
                GLES20.glAttachShader(p, vs)
                GLES20.glAttachShader(p, fs)
                for ((i, n) in listOf("aPos", "aNormal", "aUv", "aJoints", "aWeights").withIndex()) GLES20.glBindAttribLocation(p, i, n)
                if (glVersion() >= 3) GlBinary.keep(p)
                GLES20.glLinkProgram(p)
            }
            if (vs != 0) GLES20.glDeleteShader(vs)
            if (fs != 0) GLES20.glDeleteShader(fs)
            val ok = IntArray(1)
            GLES20.glGetProgramiv(p, GLES20.GL_LINK_STATUS, ok, 0)
            if (ok[0] == 0) {
                say("scene: shadows are off, their shader did not link")
                GLES20.glDeleteProgram(p)
                depthFailed = true
                return false
            }
            built(p, key, "3D scene shadows")
        }
        depthProgram = p
        depthLocs = Locs(p, true)
        return true
    }

    /**
     * 12.2.0 beta 94: a plain program from a vertex and a fragment text (the kept copy when there is one). 0 when it did not build; the reason goes to the log.
     * Used for the variants that are made on first use (the cutout programs); the attribute locations are the ones of the main program.
     */
    private fun plainProgramOf(vert: String, frag: String, what: String): Int {
        val key = binaryKey(vert, frag)
        val kept = fromCache(key, what)
        if (kept != 0) return kept
        val vs = compile(GLES20.GL_VERTEX_SHADER, vert)
        val fs = if (vs != 0) compile(GLES20.GL_FRAGMENT_SHADER, frag) else 0
        if (vs == 0 || fs == 0) {
            if (vs != 0) GLES20.glDeleteShader(vs)
            if (fs != 0) GLES20.glDeleteShader(fs)
            return 0
        }
        val p = GLES20.glCreateProgram()
        GLES20.glAttachShader(p, vs)
        GLES20.glAttachShader(p, fs)
        for ((i, n) in listOf("aPos", "aNormal", "aUv", "aJoints", "aWeights").withIndex()) GLES20.glBindAttribLocation(p, i, n)
        if (glVersion() >= 3) GlBinary.keep(p)
        GLES20.glLinkProgram(p)
        GLES20.glDeleteShader(vs)
        GLES20.glDeleteShader(fs)
        val ok = IntArray(1)
        GLES20.glGetProgramiv(p, GLES20.GL_LINK_STATUS, ok, 0)
        if (ok[0] == 0) {
            say("scene: the $what shader did not link: " + GLES20.glGetProgramInfoLog(p).trim())
            GLES20.glDeleteProgram(p)
            return 0
        }
        built(p, key, what)
        return p
    }

    /** 12.2.0 beta 94: the plain program with the alpha test, made when the first surface with an alpha cut is drawn. False when it did not build. */
    private fun ensureCutProgram(): Boolean {
        if (cutProgram != 0) return true
        if (cutFailed) return false
        return ShaderTimes.time("3D scene cutout") { buildCutProgram() }
    }

    private fun buildCutProgram(): Boolean {
        val vert = Scene3dShaders.vert(paletteCap(), true, gouraud)
        var p = plainProgramOf(vert, Scene3dShaders.frag(fastShadow, variantActive(), true, gouraud), "3D scene cutout")
        if (p == 0 && variantActive()) p = plainProgramOf(vert, Scene3dShaders.frag(fastShadow, false, true, gouraud), "3D scene cutout")
        if (p == 0) {
            cutFailed = true
            say("scene: the cutout shader did not build, surfaces with an alpha cut are drawn without it")
            return false
        }
        cutProgram = p
        cutLocs = Locs(p, false)
        return true
    }

    /** 12.2.0 beta 94: the shadow pass program for surfaces with an alpha cut (it reads the picture, so a leaf casts the shadow of its shape). */
    private fun ensureDepthCutProgram(): Boolean {
        if (depthCutProgram != 0) return true
        if (depthCutFailed) return false
        val p = plainProgramOf(Scene3dShaders.vert(paletteCap()), Scene3dShaders.DEPTH_FRAG_CUT, "3D scene shadows cutout")
        if (p == 0) {
            depthCutFailed = true
            say("scene: the shadow shader for an alpha cut did not build, those shadows keep the shape of the whole quad")
            return false
        }
        depthCutProgram = p
        depthCutLocs = Locs(p, false)
        return true
    }

    /** The built-in program in use: the solid one or the one with the alpha test. */
    private fun plainProgram(): Int = if (cutActive) cutProgram else program
    private fun plainLocs(): Locs = if (cutActive) cutLocs else mainLocs

    /** Back to the solid program (before anything that sets the main program's numbers, and after the last surface of a run). */
    private fun endCut() {
        if (!cutActive) return
        cutActive = false
        GLES20.glUseProgram(program)
        cur = mainLocs
        resetDrawCache()
    }

    /** The main program is in use and no cutout program (after an instanced or a sky draw left it). */
    private fun toMain() {
        cutActive = false
        GLES20.glUseProgram(program)
        cur = mainLocs
    }

    /**
     * Makes the program of the next plain surface the one with the alpha test ([cut]) or the solid one. The cutout program gets the same scene numbers
     * as the main one, in the state of the pass that is running (no shadow and no occlusion while the mirror picture is drawn).
     * False when the cutout program is not there: the solid program stays and the surface is drawn without its alpha test.
     */
    private fun useCut(cut: Boolean): Boolean {
        if (cut == cutActive) return true
        if (!cut) { endCut(); return true }
        val st = spState ?: return false
        val fr = spFrame ?: return false
        val fx = spFx ?: return false
        if (!ensureCutProgram()) return false
        GLES20.glUseProgram(cutProgram)
        cur = cutLocs
        cutActive = true
        setSceneUniforms(cutLocs, st, fr, fx, spLights, if (phaseMirror) null else spSunMat, spSun, spShadowSize, !phaseMirror)
        resetDrawCache()
        return true
    }

    // 12.1.0 beta 41: the scene programs are kept on disk like the GL layer's, so a new process does not compile them again.
    // The attribute locations are part of the kept program; change "3d1" when they are bound differently.
    private fun binaryKey(vert: String, frag: String): String = GlProgramCache.key(driver(), "3d1\n" + vert, frag)

    private fun fromCache(key: String, what: String): Int = if (glVersion() >= 3) GlBinary.load(cacheDir, key, what) else 0

    private fun built(program: Int, key: String, what: String) {
        ShaderTimes.from(what, ShaderTimes.COMPILED)
        if (glVersion() >= 3) GlBinary.save(cacheDir, key, program)
    }

    private fun compile(type: Int, src: String): Int {
        val s = GLES20.glCreateShader(type)
        GLES20.glShaderSource(s, src)
        GLES20.glCompileShader(s)
        val ok = IntArray(1)
        GLES20.glGetShaderiv(s, GLES20.GL_COMPILE_STATUS, ok, 0)
        if (ok[0] == 0) {
            say("scene: the 3D ${if (type == GLES20.GL_VERTEX_SHADER) "vertex" else "fragment"} shader did not compile: " + GLES20.glGetShaderInfoLog(s).trim())
            GLES20.glDeleteShader(s)
            return 0
        }
        return s
    }

    // ------------------------------------------------------------------ 12.2.0 beta 11: a material's own shader (see ShaderHook)

    /** The program made from one shader file, with the stamp of the file text it was made from. */
    private class CustomProg(val stamp: Int, val program: Int, val locs: Locs, /** 12.2.0 beta 12: the shader reads the time, so the scene must be drawn every frame. */ val animated: Boolean, /** 12.2.0 beta 75: the plain fragment text, for the instanced version. */ val text: String = "",
        /** 12.2.0 beta 94: the file's own text and whether it was built on the 16 bit text, to build the cutout variant the same way. */ val code: String = "", val mediump: Boolean = false)

    /** The last program of each shader file that compiled. A new version that does not compile leaves it in use. */
    private val customProgs = HashMap<String, CustomProg>()
    /** The stamp of the version of each shader file that was tried last (it compiled or not), so a bad file is not tried again every frame. */
    private val customTried = HashMap<String, Int>()
    /** The frame in which each shader file was looked up last, so a file's stamp is read once a frame and not once for every surface. */
    private val customSeen = HashMap<String, Int>()
    private var customFrame = 0
    /** 12.2.0 beta 12: set while drawing a frame when a surface used a shader that reads the time: the frame then says it is moving, so the next one is drawn. */
    private var customMoving = false
    /** What setSceneUniforms needs for the programs of shader files; written once a frame, before the main pass. */
    private var spState: SceneState? = null
    private var spFrame: SceneFrame? = null
    private var spFx: SceneRender? = null
    private var spSunMat: FloatArray? = null
    private var spSun = -1
    private var spShadowSize = 0
    private var spLights = 0

    /** 12.3.0 beta 51: a lit surface with a reflection amount and an environment picture, but no shader file, gets the engine's own reflection shader. */
    private fun useEnvShader(s: Surface) {
        if (s.shader == null && s.envMap != null && s.reflect > 0f && !s.unlit) s.shader = ShaderHook.ENV_BUILTIN
    }

    /** Seconds for `time` in a shader file. It starts again every hour, so a float keeps its small steps. */
    private fun customTime(): Float = ((SceneClock.nowNs() / 1_000_000L) % 3_600_000L) / 1000f

    /**
     * The program for the shader file [path], or null when there is none yet (the surface is then drawn with the built-in shader). A file that does
     * not exist, does not pass the text check or does not compile is written to the Script log once, and the last version that compiled stays in use.
     */
    private fun customFor(path: String): CustomProg? {
        if (customSeen[path] == customFrame) return customProgs[path]
        customSeen[path] = customFrame
        val have = customProgs[path]
        val stamp = stampOf(path)
        if (customTried[path] == stamp) return have
        customTried[path] = stamp
        val bytes = if (path == ShaderHook.ENV_BUILTIN) StarterShaders.ENV_REFLECT.toByteArray(Charsets.UTF_8)
            else try { readFile(path) } catch (t: Throwable) { null }
        if (bytes == null) {
            say("scene: shader $path: there is no such file in the plugin" + (if (have != null) ", the last version is used" else ", the built-in shader is used"))
            shaderResult(path, stamp, false, listOf(ShaderHook.Problem(null, "there is no such file in the plugin")))
            return have
        }
        val code = String(bytes, Charsets.UTF_8)
        val report = ShaderHook.check(code)
        if (!report.ok) {
            say("scene: shader $path: " + report.errors.joinToString(" ") + (if (have != null) " The last version is used." else " The built-in shader is used."))
            shaderResult(path, stamp, false, report.errors.map { ShaderHook.Problem(null, it) } + report.warnings.map { ShaderHook.Problem(null, it, true) })
            return have
        }
        for (w in report.warnings) say("scene: shader $path: $w")
        // 12.2.0 beta 94: a shader file is built on the 16 bit text, like the built-in program. If that does not build, the 32 bit text is tried and
        // only the last attempt is reported, so a file that worked before never shows an error it did not have.
        var mp = variantActive()
        var builtText: ShaderHook.Built? = null
        var buildError: Throwable? = null
        var p = 0
        val found = ArrayList<ShaderHook.Problem>()
        while (true) {
            found.clear()
            buildError = null
            p = 0
            builtText = try { ShaderHook.build(code, fastShadow, mp, false) } catch (t: Throwable) { buildError = t; null }
            if (builtText != null) p = linkCustom(builtText, path, found, mp)
            if (p != 0 || !mp) break
            mp = false
        }
        val err = buildError
        if (err != null) {
            say("scene: shader $path: " + (err.message ?: err.javaClass.simpleName))
            shaderResult(path, stamp, false, listOf(ShaderHook.Problem(null, err.message ?: err.javaClass.simpleName)))
            return have
        }
        if (p == 0 || builtText == null) {
            shaderResult(path, stamp, false, found + report.warnings.map { ShaderHook.Problem(null, it, true) })
            return have
        }
        have?.let { GLES20.glDeleteProgram(it.program) }
        val made = CustomProg(stamp, p, Locs(p, false), ShaderHook.usesTime(code), builtText.text, code, mp)
        customProgs[path] = made
        shaderResult(path, stamp, true, found + report.warnings.map { ShaderHook.Problem(null, it, true) })
        return made
    }

    /** Compiles and links the vertex shader of the scene with the fragment shader [built]. Returns the program, or 0 after saying why not (and adding the problems to [found]). */
    private fun linkCustom(built: ShaderHook.Built, path: String, found: MutableList<ShaderHook.Problem>, quiet: Boolean = false): Int {
        val vert = Scene3dShaders.vert(paletteCap(), true)
        val key = binaryKey(vert, built.text)
        val kept = fromCache(key, "3D scene shader file")
        if (kept != 0) return kept
        val vs = compile(GLES20.GL_VERTEX_SHADER, vert)
        if (vs == 0) { if (!quiet) found += ShaderHook.Problem(null, "the vertex shader of the engine did not compile (see the Log tab)"); return 0 }
        val fs = GLES20.glCreateShader(GLES20.GL_FRAGMENT_SHADER)
        GLES20.glShaderSource(fs, built.text)
        GLES20.glCompileShader(fs)
        val ok = IntArray(1)
        GLES20.glGetShaderiv(fs, GLES20.GL_COMPILE_STATUS, ok, 0)
        if (ok[0] == 0) {
            val log = GLES20.glGetShaderInfoLog(fs)
            if (!quiet) {
                say("scene: shader $path did not compile: " + ShaderHook.explain(log, built.offset))
                found += ShaderHook.problems(log, built.offset).ifEmpty { listOf(ShaderHook.Problem(null, "the phone's compiler refused the shader and gave no text")) }
            }
            GLES20.glDeleteShader(fs)
            GLES20.glDeleteShader(vs)
            return 0
        }
        val p = GLES20.glCreateProgram()
        GLES20.glAttachShader(p, vs)
        GLES20.glAttachShader(p, fs)
        GLES20.glBindAttribLocation(p, 0, "aPos")
        GLES20.glBindAttribLocation(p, 1, "aNormal")
        GLES20.glBindAttribLocation(p, 2, "aUv")
        GLES20.glBindAttribLocation(p, 3, "aJoints")
        GLES20.glBindAttribLocation(p, 4, "aWeights")
        if (glVersion() >= 3) GlBinary.keep(p)
        GLES20.glLinkProgram(p)
        GLES20.glDeleteShader(vs)
        GLES20.glDeleteShader(fs)
        GLES20.glGetProgramiv(p, GLES20.GL_LINK_STATUS, ok, 0)
        if (ok[0] == 0) {
            val log = GLES20.glGetProgramInfoLog(p).trim()
            if (!quiet) {
                say("scene: shader $path did not link: " + log)
                found += ShaderHook.Problem(null, "did not link: " + log)
            }
            GLES20.glDeleteProgram(p)
            return 0
        }
        this.built(p, key, "3D scene shader file")
        return p
    }

    /** 12.2.0 beta 94: the programs of the shader files with the alpha test (for surfaces with an alpha cut), made from the same file text as the plain ones. */
    private val customCuts = HashMap<String, CustomProg>()
    private val customCutTried = HashMap<String, Int>()

    /** The cutout variant of the shader file [path], or null when it did not build (the surface is then drawn with the built-in shader). */
    private fun customCutFor(path: String): CustomProg? {
        val cp = customFor(path) ?: return null
        val have = customCuts[path]
        if (have != null && have.stamp == cp.stamp) return have
        if (customCutTried[path] == cp.stamp) return null
        customCutTried[path] = cp.stamp
        if (have != null) { GLES20.glDeleteProgram(have.program); customCuts.remove(path) }
        val b = try { ShaderHook.build(cp.code, fastShadow, cp.mediump, true) } catch (t: Throwable) {
            say("scene: shader $path: " + (t.message ?: t.javaClass.simpleName))
            return null
        }
        val problems = ArrayList<ShaderHook.Problem>()
        val p = linkCustom(b, path, problems)
        if (p == 0) return null
        val made = CustomProg(cp.stamp, p, Locs(p, false), cp.animated, b.text, cp.code, cp.mediump)
        customCuts[path] = made
        return made
    }

    // ------------------------------------------------------------------ 12.2.0 beta 75: shader files in instanced groups

    /** The instanced (OpenGL ES 3.0) program of one shader file: the instanced vertex shader and the file's fragment shader in ES 3.00 words. */
    private class CustomInst(val stamp: Int, val program: Int, val locs: Locs, val ubo: Boolean, val animated: Boolean)
    private val customInsts = HashMap<String, CustomInst>()
    /** What was tried and refused, as "stamp|ubo", so a refused file is not built again every frame. */
    private val customInstFailed = HashMap<String, String>()

    /**
     * The instanced program of the shader file [path], or null when the surface has to be drawn on its own (the plain program did not build, the phone
     * refused the instanced version, or instancing is off). The plain program is looked up first, so the file's problems are reported once, as before.
     */
    private fun customInstFor(path: String, cut: Boolean = false): CustomInst? {
        if (instProgram == 0) return null
        val cp = (if (cut) customCutFor(path) else customFor(path)) ?: return null
        val slot = if (cut) path + "\u0001cut" else path   // 12.2.0 beta 94: the cutout variant of a file has its own entry
        val have = customInsts[slot]
        if (have != null && have.stamp == cp.stamp && have.ubo == matUboOn) return have
        val tag = cp.stamp.toString() + "|" + matUboOn
        if (customInstFailed[slot] == tag) return null
        have?.let { GLES20.glDeleteProgram(it.program); customInsts.remove(slot) }
        var made: CustomInst? = null
        val vert = Scene3dShaders.instVert()
        val frag = Scene3dShaders.instFromPlain(cp.text, matUboOn)
        val key = binaryKey(vert, frag)
        var p = fromCache(key, "3D scene shader file instanced")
        if (p == 0) {
            val vs = compile(GLES20.GL_VERTEX_SHADER, vert)
            if (vs != 0) {
                val fs = compile(GLES20.GL_FRAGMENT_SHADER, frag)
                if (fs != 0) {
                    p = linkProgram(vs, fs, "3D")
                    GLES20.glDeleteShader(fs)
                    if (p != 0) this.built(p, key, "3D scene shader file instanced")
                }
                GLES20.glDeleteShader(vs)
            }
        }
        if (p != 0) {
            var ok = true
            if (matUboOn) {
                val bi = GLES30.glGetUniformBlockIndex(p, Scene3dShaders.MATERIAL_BLOCK_NAME)
                if (bi == GLES30.GL_INVALID_INDEX) ok = false else GLES30.glUniformBlockBinding(p, bi, MAT_BINDING)
            }
            if (ok) made = CustomInst(cp.stamp, p, Locs(p, false), matUboOn, cp.animated) else GLES20.glDeleteProgram(p)
        }
        if (made == null) {
            customInstFailed[slot] = tag
            say("scene: shader $path has no instanced version on this phone, so its objects are drawn one by one")
            return null
        }
        customInsts[slot] = made
        return made
    }

    /** Throws the instanced programs of the shader files away (with the instanced programs; they are made again on use). */
    private fun dropCustomInsts() {
        for (ci in customInsts.values) GLES20.glDeleteProgram(ci.program)
        customInsts.clear()
        customInstFailed.clear()
    }

    /**
     * 12.2.0 beta 75: points a shader file's picture samplers at its material's pictures: the normal map on unit 2, the 2 : 1 environment picture on
     * unit 3 and the cube map on unit 4 (unit 1 is the colour picture and 7 the shadow map). Used for a surface drawn on its own and for an instanced group.
     */
    private fun bindCustomPictures(pl: Locs, normalMap: String?, envMap: String?, ormMap: String?, emissiveMap: String?) {
        if (pl.uNormalMap >= 0) {
            val nm = normalMap
            GLES20.glUniform1f(pl.uHasNormalMap, if (nm != null) 1f else 0f)
            if (nm != null) bindTexture(texSpec(nm), pl.uNormalMap, 2) else GLES20.glUniform1i(pl.uNormalMap, 2)
        }
        // 12.2.0 beta 87: the packed picture on unit 5 and the glow picture on unit 6
        if (pl.uOrmMap >= 0) {
            GLES20.glUniform1f(pl.uHasOrmMap, if (ormMap != null) 1f else 0f)
            if (ormMap != null) bindTexture(texSpec(ormMap), pl.uOrmMap, 5) else GLES20.glUniform1i(pl.uOrmMap, 5)
        }
        if (pl.uEmissiveMap >= 0) {
            GLES20.glUniform1f(pl.uHasEmissiveMap, if (emissiveMap != null) 1f else 0f)
            if (emissiveMap != null) bindTexture(texSpec(emissiveMap), pl.uEmissiveMap, 6) else GLES20.glUniform1i(pl.uEmissiveMap, 6)
        }
        if (pl.uEnvMap >= 0 || pl.uEnvCube >= 0) {
            val em = envMap
            // a 6 : 1 or 4 : 3 picture is a cube map (unit 4), any other is the 2 : 1 picture (unit 3); the shader prefers the cube map
            val cube = if (em != null) cubeFor(em) else 0
            val flat = if (em != null && cube == 0) em else null
            GLES20.glUniform1f(pl.uHasEnvMap, if (flat != null) 1f else 0f)
            if (flat != null) bindTexture(texSpec(flat), pl.uEnvMap, 3) else GLES20.glUniform1i(pl.uEnvMap, 3)
            GLES20.glUniform1f(pl.uHasEnvCube, if (cube != 0) 1f else 0f)
            GLES20.glUniform1i(pl.uEnvCube, 4)   // two sampler types must never share a unit, so it is set even when there is no cube map
            if (cube != 0) {
                GLES20.glActiveTexture(GLES20.GL_TEXTURE0 + 4)
                GLES20.glBindTexture(GLES20.GL_TEXTURE_CUBE_MAP, cube)
                GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
            }
        }
    }

    /** Draws [s] with the program of its shader file, then goes back to the main program. */
    private fun drawCustom(s: Surface, cp: CustomProg, culling: Boolean): Boolean {
        val st = spState ?: return drawBuiltIn(s, culling)
        val fr = spFrame ?: return drawBuiltIn(s, culling)
        val fx = spFx ?: return drawBuiltIn(s, culling)
        GLES20.glUseProgram(cp.program)
        cur = cp.locs
        setSceneUniforms(cp.locs, st, fr, fx, spLights, spSunMat, spSun, spShadowSize)
        GLES20.glUniform1f(cp.locs.uTime, customTime())
        bindCustomPictures(cp.locs, s.normalMap, s.envMap, s.ormMap, s.emissiveMap)
        if (cp.animated) customMoving = true
        val c = drawSurface(s, culling)   // `cur` is not the main program now, so this is the normal way of drawing a surface
        GLES20.glUseProgram(plainProgram())   // 12.2.0 beta 94: the solid program or the cutout one, whichever was in use
        cur = plainLocs()
        resetDrawCache()
        return c
    }

    /** The surface with the built-in shader, whatever its material says (used when the frame's numbers are not set). */
    private fun drawBuiltIn(s: Surface, culling: Boolean): Boolean {
        val keep = s.shader
        s.shader = null
        val c = drawSurface(s, culling)
        s.shader = keep
        return c
    }

    // ------------------------------------------------------------------ models

    /** 12.2.0 beta 75: the cube textures of the environment pictures. [id] 0 means the picture is not a cube layout (or could not be read). */
    private class CubeTex(val stamp: Int, val id: Int)
    private val cubes = HashMap<String, CubeTex>()

    /** The cube texture of the picture [src], or 0 when it is not a cube layout (see [CubeLayout]). Made once per picture and file stamp. */
    private fun cubeFor(src: String): Int {
        val stamp = if (src.startsWith("data:")) src.length else stampOf(src)
        val have = cubes[src]
        if (have != null && have.stamp == stamp) return have.id
        if (have != null && have.id != 0) GLES20.glDeleteTextures(1, intArrayOf(have.id), 0)
        val bytes = CubeMaps.bytesOf(src, readFile)
        val id = if (bytes == null) 0 else CubeMaps.upload(bytes)
        cubes[src] = CubeTex(stamp, id)
        if (id != 0) say("scene: environment cube map $src is on the GPU")
        return id
    }

    private val objectSpecs = HashMap<String, GlTexSpec>()

    /** The picture an object's material names; made once per source, not every frame. */
    private fun texSpec(src: String): GlTexSpec = objectSpecs.getOrPut(src) {
        GlTexSpec("scene:$src", src, GlTexSpec.Wrap.REPEAT, false, true).also { specs.putIfAbsent(it.key, it) }
    }

    // 12.2.0 beta 94: model files are read and parsed off the GL thread, and uploaded a few per frame
    private val pendingModels = HashMap<String, java.util.concurrent.Future<ModelData>>()
    private var uploadNs = 0L
    private var loadPending = false

    private fun gpuModel(name: String, spec: SceneSpec): GpuModel? {
        val ms = spec.models[name]
        val key: String
        val src: String
        if (ms != null) {
            key = ms.key + "#" + (if (ModelLoader.isFile(ms.src)) stampOf(ms.src) else 0) + ms.anims.joinToString("") { "#" + stampOf(it) }
            src = ms.src
        } else if (name in Primitives.NAMES) {
            key = "prim:$name"
            src = name
        } else {
            say("scene: no model \"$name\" (declare it in models: { $name: \"file.glb\" } or use cube, plane, quad, sphere, cylinder, sprite)")
            return null
        }
        if (ms != null && Terrain.isTerrainPath(src)) DugTerrain.get(memPlugin(), src)?.let { return dugModel(name, ms, "$key|dug", it) }
        models[name]?.let { if (it.key == key) return it else { free(it); models.remove(name) } }
        if (key in failed) return null
        // 12.2.0 beta 60: a plugin that was stopped for memory loads nothing more
        if (memStopped()) return null
        // a built-in shape costs next to nothing: it is made here
        val job = if (!asyncLoad || !ModelLoader.isFile(src)) null else pendingModels.getOrPut(key) {
            SceneLoadThread.submit {
                if (ms != null) ModelLoader.loadSpec(ms, fromPack, readFile) else ModelLoader.load(src, fromPack, readFile)
            }
        }
        if (job != null && (!job.isDone || uploadNs >= SceneLoadThread.UPLOAD_BUDGET_NS)) {
            loadPending = true
            return null
        }
        return try {
            val data = if (job != null) {
                pendingModels.remove(key)
                try { job.get() } catch (e: java.util.concurrent.ExecutionException) { throw e.cause ?: e }
            } else if (ms != null) ModelLoader.loadSpec(ms, fromPack, readFile) else ModelLoader.load(src, fromPack, readFile)
            val t0 = System.nanoTime()
            // a chunked terrain keeps its shape: lower-detail copies would open cracks between the chunks
            val chunked = Terrain.isTerrainPath(src) && data.parts.size > 1
            val gpu = upload(key, data, chunked)
            gpu.sprite = src == SceneSprites.MODEL
            if (!chunked) combine(key, data, gpu)
            uploadNs += System.nanoTime() - t0
            models[name] = gpu
            SceneBounds.put(memPlugin(), name, gpu.bounds)
            noteModels("model \"$name\" was loaded (" + MemoryBudgetLogic.mb(gpu.parts.sumOf { it.bytes } + (gpu.glued?.parts?.sumOf { it.bytes } ?: 0L)) + " on the GPU)")
            gpu
        } catch (t: Throwable) {
            failed.add(key)
            say("scene: model $name: " + (t.message ?: t.javaClass.simpleName))
            null
        }
    }

    private fun plainSpec(ms: SceneModelSpec) = ms.rotate == null && ms.center == "none" && ms.fit == 0f && ms.scale == 1f

    /** 12.3.0 beta 42: a dug terrain is made from the heights in memory, one part for each chunk; later digs only refill the changed ones. */
    private fun dugModel(name: String, ms: SceneModelSpec, key: String, live: DugTerrain.Live): GpuModel? {
        models[name]?.let { m ->
            if (m.key == key && m.dugLive === live && (m.dugSeen == live.version || refill(m, ms, live))) return m
            free(m)
            models.remove(name)
        }
        if (key in failed || memStopped()) return null
        return try {
            val seen = live.version
            var data = ModelData(Terrain.chunkParts(live.data))
            if (!plainSpec(ms)) data = data.baked(ms.rotate, ms.center, ms.fit, ms.scale)
            val up = upload(key, data, true)
            // room above and below, so a hole or a heap is not culled away
            val bounds = up.bounds.copyOf()
            bounds[1] -= DUG_ROOM
            bounds[4] += DUG_ROOM
            val gpu = GpuModel(key, up.parts, null, up.clips, bounds)
            gpu.dugLive = live
            gpu.dugSeen = seen
            models[name] = gpu
            noteModels("dug terrain \"$name\" was built")
            gpu
        } catch (t: Throwable) {
            failed.add(key)
            say("scene: model $name: " + (t.message ?: t.javaClass.simpleName))
            null
        }
    }

    private fun refill(m: GpuModel, ms: SceneModelSpec, live: DugTerrain.Live): Boolean {
        if (!plainSpec(ms) || m.parts.size != live.chunkVersion.size) return false
        val version = live.version
        for (c in m.parts.indices) {
            if (live.chunkVersion[c] <= m.dugSeen) continue
            val vbuf = VertexPack.pack(Terrain.chunkPart(live.data, c).interleaved(), false, m.parts[c].shortUv, scratch = true)
            GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, m.parts[c].vbo)
            GLES20.glBufferData(GLES20.GL_ARRAY_BUFFER, vbuf.limit(), vbuf, GLES20.GL_STATIC_DRAW)
        }
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0)
        m.dugSeen = version
        return true
    }

    /** 12.2.0 beta 61: puts [indices] in the index buffer [ibo] (16 bit, or 32 bit when [wide]). Gives the bytes it takes on the GPU. */
    private fun uploadIndices(ibo: Int, indices: IntArray, wide: Boolean): Int {
        val ibuf: ByteBuffer
        if (wide) {
            ibuf = ByteBuffer.allocateDirect(indices.size * 4).order(ByteOrder.nativeOrder())
            ibuf.asIntBuffer().put(indices)
        } else {
            ibuf = ByteBuffer.allocateDirect(indices.size * 2).order(ByteOrder.nativeOrder())
            val sb = ibuf.asShortBuffer()
            for (i in indices) sb.put(i.toShort())
        }
        GLES20.glBindBuffer(GLES20.GL_ELEMENT_ARRAY_BUFFER, ibo)
        GLES20.glBufferData(GLES20.GL_ELEMENT_ARRAY_BUFFER, ibuf.capacity(), ibuf, GLES20.GL_STATIC_DRAW)
        GLES20.glBindBuffer(GLES20.GL_ELEMENT_ARRAY_BUFFER, 0)
        return ibuf.capacity()
    }

    private fun upload(key: String, data: ModelData, keepAsIs: Boolean = false): GpuModel {
        val parts = ArrayList<GpuPart>()
        val wideOk = glVersion() >= 3 || uintOk()
        val sk = data.skeleton
        val onGpu = sk != null && sk.paletteSize <= paletteCap()
        var restPalette: FloatArray? = null
        if (sk != null && !onGpu && data.parts.any { it.skinned } && !restWarned) {
            restWarned = true
            say("scene: a model has ${sk.paletteSize} joints, this phone's vertex shader holds ${paletteCap()}: it is drawn in its rest pose")
        }
        // 12.2.0 beta 61: one list of parts for each lower-detail level; a part without a copy for a level is drawn as it is
        val lodParts = Array(MeshOptimize.LEVELS) { ArrayList<GpuPart>() }
        val lodUsed = BooleanArray(MeshOptimize.LEVELS)
        val lodIbos = ArrayList<Int>()
        val optimizeOn = optimize && !keepAsIs && MeshOptimize.available()
        val lodOn = optimizeOn
        for (src in data.parts) {
            var p = src
            if (p.skinned && !onGpu && sk != null) {
                // too many joints for this phone: skin once in the rest pose on the CPU and draw the part as a plain mesh
                val pal = restPalette ?: Skinning.palette(sk, emptyMap(), AnimPlayState(), emptyMap(), 0L).also { restPalette = it }
                val op = FloatArray(p.positions.size)
                val on = FloatArray(p.normals.size)
                Skinning.skinPart(p, pal, op, on)
                p = ModelPart(op, on, p.uvs, p.indices, p.material)
            }
            var vb = if (p.skinned) p.interleavedSkinned() else p.interleaved()
            var indices = p.indices
            var lodIndices: Array<IntArray?>? = null
            if (optimizeOn) {
                // a see-through part keeps its order of triangles: it is part of how it looks. It gets no copies either
                val m0 = p.material
                val seeThrough = m0 != null && (m0.translucent || m0.color[3] < 0.999f)
                val t0 = System.nanoTime()
                val r = MeshOptimize.optimize(vb, if (p.skinned) 16 else 8, indices, !seeThrough, lodOn && !seeThrough && m0?.palette != true)
                MeshOptimizeStats.part(r != null, r?.lods, indices.size / 3, System.nanoTime() - t0)
                if (r != null) {
                    vb = r.vertices
                    indices = r.indices
                    if (r.hasLods) lodIndices = r.lods
                }
            }
            val wide = vb.size / (if (p.skinned) 16 else 8) > 65535
            if (wide && !wideOk) {
                if (!wideWarned) { wideWarned = true; say("scene: this device cannot draw a model part of more than 65535 vertices (no OES_element_index_uint)") }
                continue
            }
            val ids = IntArray(2)
            GLES20.glGenBuffers(2, ids, 0)
            val shortUv = VertexPack.fitsShortUv(vb, if (p.skinned) 16 else 8)
            val vbuf = VertexPack.pack(vb, p.skinned, shortUv)
            GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, ids[0])
            GLES20.glBufferData(GLES20.GL_ARRAY_BUFFER, vbuf.limit(), vbuf, GLES20.GL_STATIC_DRAW)
            val ibufBytes = uploadIndices(ids[1], indices, wide)
            GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0)
            val m = p.material
            val picBytes = m?.textureBytes
            val picFile = m?.textureFile
            val tex = when {
                picBytes != null && m?.palette == true -> GlTexSpec("model:" + key.hashCode() + ":" + parts.size, "data:image/png;base64," + java.util.Base64.getEncoder().encodeToString(picBytes), GlTexSpec.Wrap.CLAMP, true, false)
                picBytes != null -> GlTexSpec("model:" + key.hashCode() + ":" + parts.size, "data:image/png;base64," + java.util.Base64.getEncoder().encodeToString(picBytes), GlTexSpec.Wrap.REPEAT, false, true)
                picFile != null -> GlTexSpec("model:$picFile", picFile, GlTexSpec.Wrap.REPEAT, false, true)
                else -> null
            }
            tex?.let { specs.putIfAbsent(it.key, it) }
            var gpuBytes = vbuf.limit().toLong() + ibufBytes
            val copies = arrayOfNulls<GpuPart>(MeshOptimize.LEVELS)
            if (lodIndices != null) {
                for (l in 0 until MeshOptimize.LEVELS) {
                    val li = lodIndices[l] ?: continue
                    val id = IntArray(1)
                    GLES20.glGenBuffers(1, id, 0)
                    val bytes = uploadIndices(id[0], li, wide)
                    lodIbos.add(id[0])
                    gpuBytes += bytes
                    // the copy shares the vertex buffer of the full part, so the buffer is deleted once, with the full part
                    copies[l] = GpuPart(ids[0], id[0], li.size, wide, m, tex, p.skinned, 0L, shortUv)
                    lodUsed[l] = true
                }
            }
            val full = GpuPart(ids[0], ids[1], indices.size, wide, m, tex, p.skinned, gpuBytes, shortUv)
            if (MERGE_ON && asyncLoad && !keepAsIs && !p.skinned && vb.size / 8 <= MERGE_PART_VERTS) {
                full.cpuVerts = vb
                full.cpuIdx = indices
            }
            parts.add(full)
            // a part with no copy for a level is drawn as the level before it (or as it is)
            var last = full
            for (l in 0 until MeshOptimize.LEVELS) {
                last = copies[l] ?: last
                lodParts[l].add(last)
            }
        }
        val lods = arrayOfNulls<List<GpuPart>>(MeshOptimize.LEVELS)
        for (l in 0 until MeshOptimize.LEVELS) if (lodUsed[l]) lods[l] = lodParts[l]
        return GpuModel(key, parts, if (onGpu && parts.any { it.skinned }) sk else null, data.clips, data.bounds(), lods, lodIbos.toIntArray())
    }

    // ------------------------------------------------------------------ drawing

    /**
     * 12.1.0 beta 8: numbers of the last frame for the kb.glDebug line. Plain fields, written and read on the GL thread only.
     * frameCalls counts the GL calls of the per-object and per-group paths (uniforms, buffer binds, attribute setup, draw); a texture bind counts as one call.
     */
    @JvmField var frameDraws = 0
    @JvmField var frameInstDraws = 0
    @JvmField var frameCalls = 0
    @JvmField var frameObjects = 0
    /** 12.2.0 beta 61: how many objects were drawn at lower-detail level 1 and level 2 in the last frame. */
    @JvmField var frameLod1 = 0
    @JvmField var frameLod2 = 0
    /** 12.1.0 beta 10: nanoseconds of the last frame spent collecting the surfaces, and sorting them and packing the instance groups. */
    @JvmField var frameCollectNs = 0L
    @JvmField var frameGroupNs = 0L

    private val stages = FrameStages()

    /**
     * Draws the objects of [state] seen by [frame]. [depthBuffer] is false when the phone gave no depth buffer
     * (objects then simply overlap in drawing order). [blendOn] is the layer's own blend state, restored afterwards.
     * Returns true while an object is playing an animation, so the layer must keep drawing frames.
     */
    /** Returns true while another frame is wanted: something is animating, or a model or picture is still loading. */
    fun draw(spec: SceneSpec, state: SceneState, frame: SceneFrame, depthBuffer: Boolean, blendOn: Boolean, targetMs: Float = 33f, skyLast: Boolean = false): Boolean {
        uploadNs = 0L
        loadPending = false
        stages.startFrame()
        val t0 = System.nanoTime()
        val moving = drawFrame(spec, state, frame, depthBuffer, blendOn, targetMs, skyLast)
        stages.endFrame(System.nanoTime() - t0, frameCollectNs, frameGroupNs, uploadNs, state.objects.size, frameObjects, frameDraws, frameCalls)
            ?.let { stageLine = it }
        if (MERGE_ON && stages.wantsCensus()) stages.setCensus(mergeCensus(state))
        unbindVao() // the layer's own drawing uses the default array
        return moving || loadPending || texturesWaiting()
    }

    private var warmedSpec: SceneSpec? = null

    /**
     * 12.2.0 beta 94: the first frame of a scene builds the programs it can need, so none is built in the middle of play.
     * The plain ones also draw one empty triangle, because some drivers finish a program only at its first draw.
     * The instanced ones are only linked: they need their material block bound to draw.
     */
    private fun warmUp(state: SceneState, shadows: Boolean, inst: Boolean) {
        val plain = ArrayList<Int>()
        plain.add(program)
        if (ensureCutProgram()) plain.add(cutProgram)
        if (shadows) {
            if (ensureDepthProgram()) plain.add(depthProgram)
            if (ensureDepthCutProgram()) plain.add(depthCutProgram)
        }
        val files = HashSet<String>()
        for (o in state.objects.values) {
            o.material.shader?.let { files.add(it) }
            if (o.material.shader == null && !o.material.envMap.isNullOrEmpty() && (o.material.reflect ?: 0f) > 0f) files.add(ShaderHook.ENV_BUILTIN)
        }
        for (path in files) customFor(path)?.let { plain.add(it.program) }
        if (inst && ensureInstPrograms()) {
            ensureInstCutProgram()
            if (shadows) ensureInstDepthCut()
            for (path in files) customInstFor(path)
        }
        unbindVao()
        for (a in 0..4) GLES20.glDisableVertexAttribArray(a)
        GLES20.glColorMask(false, false, false, false)
        GLES20.glDepthMask(false)
        for (p in plain) {
            GLES20.glUseProgram(p)
            GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, 3)
        }
        GLES20.glColorMask(true, true, true, true)
        GLES20.glDepthMask(true)
        GLES20.glGetError() // a driver may refuse the empty draw: that must not be blamed on the next upload
        resetDrawCache()
    }

    private fun drawFrame(spec: SceneSpec, state: SceneState, frame: SceneFrame, depthBuffer: Boolean, blendOn: Boolean, targetMs: Float, skyLast: Boolean): Boolean {
        frameDraws = 0
        frameInstDraws = 0
        frameCalls = 0
        frameObjects = 0
        frameCollectNs = 0L
        frameGroupNs = 0L
        customFrame++
        customMoving = false
        val profiling = ObjectProfile.on
        // 12.2.0 beta 60: a plugin that reached its memory budget draws nothing more; the objects of the scene are counted first
        noteObjects(state.objects.size)
        if (memStopped()) return false
        sync(spec)
        val wantGouraud = state.render.lighting == 3 && gouraudFits()
        if (wantGouraud != gouraud) switchGouraud(wantGouraud)
        if (!ensureProgram()) return false
        cur = mainLocs
        cutActive = false
        phaseMirror = false
        val now = SceneClock.nowNs()
        // 12.3.0 beta 49: a time of day changes the sky here; the sun and the ambient light are changed where they are sent
        val day = if (state.render.timeOfDay >= 0f) DayNight.at(state.render.timeOfDay) else null
        dayNow = day
        val fx = if (day == null) state.render else state.render.copy(
            skyTop = day.top, skyHorizon = day.horizon, skyBottom = day.bottom,
            sky = List(3) { state.render.sky[it] * day.ambientTint[it] }, ground = List(3) { state.render.ground[it] * day.ambientTint[it] }
        )
        prepareLod(fx, frame)
        var sun = -1
        val lightsInUse = minOf(state.lights.size, lightLimit(), fx.lightMax)
        for (k in 0 until lightsInUse) if (state.lights[k].directional) { sun = k; break }
        // 12.1.0: a switch (Diagnostics → Performance) keeps the old way of collecting the surfaces
        // 12.2.0 beta 60: no object cap any more, with or without instanced drawing; the plugin's memory budget is the limit (PluginMemory)
        if (uboRetry) {
            uboRetry = false
            dropInstPrograms()
        }
        val inst = depthBuffer && wantInstancing()
        if (warmedSpec !== spec) {
            warmedSpec = spec
            mergeRest.reset()
            prepWait = 0
            warmUp(state, fx.shadows && depthBuffer, inst)
        }
        val cap = Int.MAX_VALUE
        // 12.2.0 beta 94: the quality level, the shadow size and the sun's matrix are worked out before the surfaces are collected: an object outside the
        // box of the shadow map casts no shadow (it is clipped there), so it needs no work this frame
        if (fx.autoQuality && lastFrameNs != 0L) quality.frame((now - lastFrameNs) / 1_000_000f, targetMs)
        lastFrameNs = now
        val level = if (fx.autoQuality) quality.level else 0
        val shadowSize = if (level == 1) maxOf(256, fx.shadowSize / 2) else fx.shadowSize
        val sunBox: FloatArray? = if (fx.shadows && level < 2 && sun >= 0 && depthBuffer && ensureDepthProgram()) {
            val focus = shadowFocus
            for (k in 0 until 3) focus[k] = if (fx.shadowBaked) fx.shadowCenter[k] else frame.pos[k] + frame.forward[k] * fx.shadowArea * 0.6f
            SceneEffects.sunMatrix(day?.sunDir ?: state.lights[sun].vector, focus, fx.shadowArea, shadowSize)
        } else null
        // 12.3.0 beta 50: switching flat shadows changes what may be merged
        val flat = fx.dropShadow == 2 && depthBuffer
        if (flat != flatShadows) { flatShadows = flat; dropClusters() }
        val tCollect = System.nanoTime()
        particleCount = 0
        val moving = if (BetaPrefs.sceneFast) collectFast(spec, state, frame, depthBuffer, now, sun, cap, sunBox) else collectLegacy(spec, state, frame, now, cap)
        val tGroups = System.nanoTime()
        frameCollectNs = tGroups - tCollect
        lastInstanced = 0
        lastInstDraws = 0
        frameObjects = opaque.size + translucent.size
        MeshOptimizeStats.frame(frameLod1, frameLod2)
        if (opaque.isEmpty() && translucent.isEmpty() && particleCount == 0) {
            drawBareSky(fx, state, frame, depthBuffer, blendOn)
            return moving
        }
        if (!BetaPrefs.sceneFast) gatherGrounding(state, fx, frame, depthBuffer)   // 12.3.0 beta 55: collectFast gathers as it goes
        sortFarToNear(translucent)
        // near things first: the pixels behind them are then skipped (moved up from the main pass in alpha 17: the instances are packed in this order)
        // 12.2.0 beta 60 (always, since beta 63): grouped by material first and near to far inside a material
        if (!BetaPrefs.sceneFast) opaque.sortWith(materialOrder)
        var useInst = false
        var useTransInst = false
        if (inst) {
            useInst = buildGroups()
            useTransInst = buildTransSteps()
            if (instCursor > 0) uploadInstances(instCursor * InstanceLayout.FLOATS)
            if (matUboOn && (groupCount > 0 || transStepCount > 0)) {
                assignMaterials()
                uploadMaterials()
            }
        }
        frameGroupNs = System.nanoTime() - tGroups
        if (stages.wantsCensus()) stages.drawSources = drawSources(useInst)
        var sunMat: FloatArray? = null
        val tShadow = System.nanoTime()
        val drawsBeforeShadow = frameDraws
        if (sunBox != null) {
            // baked shadows stay around a fixed place and are drawn again only when something is moved
            val mat: FloatArray = sunBox
            var key = 31 * mat.contentHashCode() + shadowSize
            if (fx.shadowBaked) {
                // the sum does not depend on the order of the surfaces (they are sorted by distance now); 12.2.0 beta 94: only the ones inside the shadow box count
                var acc = 0
                for (s in opaque) if (s.inSun) acc += 31 * s.model.contentHashCode() + s.part.vbo
                // 12.2.0 beta 94: a cutout picture that arrives later must draw the baked shadows again
                key = 31 * (31 * (31 * key + acc) + texturesLoaded()) + mergeGen
            }
            if (fx.shadowBaked && key == bakedKey) {
                shadow.bind()
                sunMat = mat
            } else if (shadow.begin(shadowSize)) {
                bakedKey = key
                val savedLocs = cur
                cur = depthLocs
                GLES20.glUseProgram(depthProgram)
                GLES20.glUniformMatrix4fv(cur.uViewProj, 1, false, mat, 0)
                GLES20.glEnable(GLES20.GL_DEPTH_TEST)
                GLES20.glDepthFunc(GLES20.GL_LEQUAL)
                GLES20.glDisable(GLES20.GL_BLEND)
                var c = false
                if (useInst) c = drawInstancedDepth(mat, c)
                resetDrawCache()
                for (s in opaque) if (!s.inGroup && s.inSun) {
                    // 12.2.0 beta 94: a surface with an alpha cut casts the shadow of its picture, not of the whole quad
                    if (s.alphaCut > 0f && ensureDepthCutProgram()) {
                        if (cur !== depthCutLocs) {
                            GLES20.glUseProgram(depthCutProgram)
                            cur = depthCutLocs
                            GLES20.glUniformMatrix4fv(cur.uViewProj, 1, false, mat, 0)
                            resetDrawCache()
                        }
                    } else if (cur !== depthLocs) {
                        GLES20.glUseProgram(depthProgram)
                        cur = depthLocs
                        resetDrawCache()
                    }
                    c = drawSurface(s, c)
                }
                resetDrawCache()
                if (c) GLES20.glDisable(GLES20.GL_CULL_FACE)
                cur = savedLocs
                // only the colour picture of the shadow pass is read later
                GlInvalidate.depth(glVersion())
                shadow.end()
                sunMat = mat
            }
        }

        stages.shadowNs = System.nanoTime() - tShadow
        stages.shadowDraws = frameDraws - drawsBeforeShadow

        // 12.2.0 beta 11: what the programs of shader files are given, the same as the main program gets below
        spState = state; spFrame = frame; spFx = fx; spSunMat = sunMat; spSun = sun; spShadowSize = shadowSize; spLights = lightsInUse
        // a mirror floor is blended over what is behind it, so with one the sky has to be there first
        val floor = if (depthBuffer) opaque.firstOrNull { it.mirror > 0f } else null
        val skyAfter = fx.skybox && skyLast && depthBuffer && floor == null
        if (fx.skybox && !skyAfter) {
            val tSky = System.nanoTime()
            drawSky(fx, state, frame, false)
            stages.skyNs += System.nanoTime() - tSky
        }
        GLES20.glUseProgram(program)
        GLES20.glUniform1i(cur.uTex, 1)
        GLES20.glUniformMatrix4fv(cur.uViewProj, 1, false, frame.viewProj, 0)
        GLES20.glUniform3fv(cur.uCamPos, 1, frame.pos, 0)
        GLES20.glUniform3fv(cur.uAmbient, 1, ambientOf(state), 0)
        setFog(cur, state, fx)
        val n = lightsInUse
        val lp = lightPos
        val lc = lightCol
        lp.fill(0f)
        lc.fill(0f)
        for (i in 0 until n) {
            val l = state.lights[i]
            val dayLight = if (i == sun) day else null
            var x = dayLight?.sunDir?.get(0) ?: l.vector[0]
            var y = dayLight?.sunDir?.get(1) ?: l.vector[1]
            var z = dayLight?.sunDir?.get(2) ?: l.vector[2]
            if (l.directional) {
                // made one unit long here, so the shader does not have to do it for every pixel
                val len = kotlin.math.sqrt(x * x + y * y + z * z)
                if (len > 0.000001f) { x /= len; y /= len; z /= len }
            }
            lp[i * 4] = x; lp[i * 4 + 1] = y; lp[i * 4 + 2] = z; lp[i * 4 + 3] = if (l.directional) 0f else 1f
            lc[i * 4] = l.color[0] * (dayLight?.sunTint?.get(0) ?: 1f)
            lc[i * 4 + 1] = l.color[1] * (dayLight?.sunTint?.get(1) ?: 1f)
            lc[i * 4 + 2] = l.color[2] * (dayLight?.sunTint?.get(2) ?: 1f)
            lc[i * 4 + 3] = l.range
        }
        GLES20.glUniform4fv(cur.uLightPos, Scene3dShaders.MAX_LIGHTS, lp, 0)
        GLES20.glUniform4fv(cur.uLightCol, Scene3dShaders.MAX_LIGHTS, lc, 0)
        GLES20.glUniform1f(cur.uLightCount, n.toFloat())
        GLES20.glUniform1f(cur.uGi, if (fx.gi) 1f else 0f)
        GLES20.glUniform3f(cur.uSky, fx.sky[0], fx.sky[1], fx.sky[2])
        GLES20.glUniform3f(cur.uGround, fx.ground[0], fx.ground[1], fx.ground[2])
        // always its own unit: two kinds of sampler must never share one
        GLES20.glUniform1i(cur.uShadowMap, ShadowTarget.UNIT)
        if (sunMat != null) {
            GLES20.glUniformMatrix4fv(cur.uShadowMat, 1, false, sunMat, 0)
            // the last number pushes the point off its surface by about two texels, against striped self-shadows
            GLES20.glUniform4f(cur.uShadow, fx.shadowStrength, fx.shadowTexel(shadowSize), sun.toFloat(), 4f * fx.shadowArea / shadowSize)
            GLES20.glUniform1f(cur.uShadowOff, 4f * fx.shadowArea / shadowSize)   // 12.2.0 beta 94: the vertex shader works the coordinate out
        } else {
            GLES20.glUniform4f(cur.uShadow, 0f, 0f, -1f, 0f)
            GLES20.glUniform1f(cur.uShadowOff, 0f)
        }

        if (depthBuffer) {
            GLES20.glEnable(GLES20.GL_DEPTH_TEST)
            GLES20.glDepthFunc(GLES20.GL_LEQUAL)
        } else {
            GLES20.glDisable(GLES20.GL_DEPTH_TEST)
        }
        GLES20.glDepthMask(true)
        GLES20.glDisable(GLES20.GL_BLEND)
        var culling = false
        GLES20.glUniform3f(cur.uAo, 0f, 0f, 1f)
        if (floor != null) {
            // the mirror picture: everything above the floor drawn upside down, pushed to the far half of the depth range
            val h = floor.model[13]
            GLES20.glUniform4f(cur.uShadow, 0f, 0f, -1f, 0f)
            GLES20.glDepthRangef(0.5f, 1f)
            GLES20.glFrontFace(GLES20.GL_CW)
            resetDrawCache()
            phaseMirror = true
            for (s in opaque) {
                if (s.mirror > 0f || s.model[13] < h) continue
                val model = s.model
                val normal = s.normal
                s.model = SceneEffects.mirrored(model, h)
                s.normal = Mat4.normalMatrix(s.model)
                culling = drawSurface(s, culling)
                s.model = model
                s.normal = normal
            }
            endCut()
            phaseMirror = false
            GLES20.glFrontFace(GLES20.GL_CCW)
            GLES20.glDepthRangef(0f, 1f)
            if (sunMat != null) GLES20.glUniform4f(cur.uShadow, fx.shadowStrength, fx.shadowTexel(shadowSize), sun.toFloat(), 4f * fx.shadowArea / shadowSize)
        }
        if (fx.ao) GLES20.glUniform3f(cur.uAo, fx.aoStrength, fx.aoGround, fx.aoHeight)
        if (floor != null) {
            // the floor itself, partly see-through so that the picture under it shows
            GLES20.glEnable(GLES20.GL_BLEND)
            GLES20.glBlendFunc(GLES20.GL_ONE, GLES20.GL_ONE_MINUS_SRC_ALPHA)
            resetDrawCache()
            for (s in opaque) if (s.mirror > 0f && s.seen) {
                val solid = s.color
                s.color = floatArrayOf(solid[0], solid[1], solid[2], solid[3] * (1f - 0.85f * s.mirror))
                culling = drawSurface(s, culling)
                s.color = solid
            }
            GLES20.glDisable(GLES20.GL_BLEND)
        }
        // 12.2.0 beta 94: all the solid surfaces first, then all the ones with an alpha cut. Only those run the alpha test, so a solid pixel can be hidden before it is shaded.
        endCut()
        if (useInst) culling = drawInstancedMain(culling, state, frame, fx, n, sunMat, sun, shadowSize, false)
        resetDrawCache()
        for (s in opaque) if (s.alphaCut <= 0f && s.seen && !s.inGroup && (floor == null || s.mirror <= 0f)) culling = drawTimed(s, culling)
        if (useInst) culling = drawInstancedMain(culling, state, frame, fx, n, sunMat, sun, shadowSize, true)
        resetDrawCache()
        for (s in opaque) if (s.alphaCut > 0f && s.seen && !s.inGroup && (floor == null || s.mirror <= 0f)) culling = drawTimed(s, culling)
        endCut()
        if (skyAfter) {
            val tSky = System.nanoTime()
            val drawn = drawSky(fx, state, frame, true)
            stages.skyNs += System.nanoTime() - tSky
            if (drawn) {
                culling = false   // the sky is drawn without back-face culling
                GLES20.glUseProgram(program)
            }
        }
        if (depthBuffer && ((fx.dropShadow == 1 && blobCount > 0) || fx.dropShadow == 2)) {
            endCut()
            unbindVao()
            if (fx.dropShadow == 1) blobShadows.draw(frame.viewProj, blobs, blobCount, fx.dropShadowStrength)
            else {
                val light = day?.sunDir ?: state.lights.firstOrNull { it.directional }?.vector
                if (light != null) drawFlatShadows(light, frame, fx)
            }
            culling = false
            GLES20.glDisable(GLES20.GL_CULL_FACE)
            GLES20.glUseProgram(program)
            cur = mainLocs
            resetDrawCache()
            dsVbo = -1
            dsIbo = -1
        }
        if (translucent.isNotEmpty()) {
            // after the solid objects, far to near, blended over them; they do not write depth, so they cannot hide each other wrongly
            GLES20.glEnable(GLES20.GL_BLEND)
            GLES20.glBlendFunc(GLES20.GL_ONE, GLES20.GL_ONE_MINUS_SRC_ALPHA)
            GLES20.glDepthMask(false)
            resetDrawCache()
            if (useTransInst) culling = drawTransSteps(culling, state, frame, fx, n, sunMat, sun, shadowSize)
            else for (s in translucent) if (s.seen) culling = drawTimed(s, culling)
            GLES20.glDepthMask(true)
        }
        endCut()
        val cardFog = fogOf(state, fx)
        if (cardFog != null && cardFog.cards.isNotEmpty()) {
            unbindVao()
            dsVbo = -1
            dsIbo = -1
            dsLocs = null
            drawFogCards(cardFog, frame, depthBuffer)
            culling = false
        }
        if (particleCount > 0) {
            // 12.2.0 beta 117: the particles, in one batch, after everything else and before the glow. The renderer uses its own program and
            // buffers, so the draw cache and the vertex array are let go first, and culling is left off
            unbindVao()
            dsVbo = -1
            dsIbo = -1
            dsLocs = null
            particleRenderer.draw(particleDraw, particleCount, frame, fogOf(state, fx), depthBuffer)
            culling = false
            val why = particleRenderer.error
            if (why != null && why != particleError) {
                particleError = why
                say("particles are not drawn: $why")
            }
        }
        if (culling) GLES20.glDisable(GLES20.GL_CULL_FACE)
        GLES20.glDepthFunc(GLES20.GL_LESS)
        // auto quality drops the glow first when frames come late
        if (fx.bloom > 0 && level == 0) {
            // the glow switches framebuffers: the depth is dropped first
            unbindVao()
            // 12.3.0 beta 51: the sky and solid fog do not glow, however bright; a lamp of the same colour in front of them does
            val fog = fogOf(state, fx)
            bloomPass.draw(
                fx.bloom, fx.bloomStrength, fx.bloomThreshold,
                if (fx.skybox) arrayOf(fx.skyTop, fx.skyHorizon, fx.skyBottom) else null, fog?.color,
                depthBuffer, solidFogZ(fog, state.camera)
            )
            if (depthBuffer) GlInvalidate.depth(glVersion())
        }
        // 12.3.0 beta 1: the scene's own look, over everything it drew
        if (!fx.look.neutral) {
            if (depthBuffer) GlInvalidate.depth(glVersion())
            unbindVao()
            lookPass.draw(fx.look)
        }
        if (fx.motionBlur > 0f && level == 0) {
            if (depthBuffer) GlInvalidate.depth(glVersion())
            unbindVao()
            blurPass.draw(fx.motionBlur)
        }
        if (blendOn) {
            GLES20.glEnable(GLES20.GL_BLEND)
            GLES20.glBlendFunc(GLES20.GL_ONE, GLES20.GL_ONE_MINUS_SRC_ALPHA)
        } else {
            GLES20.glDisable(GLES20.GL_BLEND)
        }
        // 12.2.0 beta 96: this has to come first. The index buffer and the attributes belong to the bound vertex array, so the cleanup below
        // would switch off the last part drawn, for good
        unbindVao()
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0)
        GLES20.glBindBuffer(GLES20.GL_ELEMENT_ARRAY_BUFFER, 0)
        for (a in 0..4) GLES20.glDisableVertexAttribArray(a)
        if ((useInst || useTransInst) && instCheck > 0) instCheck--
        if (profiling) ObjectProfile.endFrame()
        return moving || customMoving
    }

    /** The collection of the surfaces as it was before 12.1.0 (everything is built first, the view test comes last). Kept behind the switch. */
    /**
     * The see-through surfaces, far ones first. A stable insertion sort in place: the list is short, and the library sort makes a
     * comparator and a copy of the list every frame. A long list goes to the library sort.
     */
    private fun sortFarToNear(list: ArrayList<Surface>) {
        val n = list.size
        if (n < 2) return
        if (n > 48) { list.sortByDescending { it.distance }; return }
        for (i in 1 until n) {
            val s = list[i]
            var j = i - 1
            while (j >= 0 && list[j].distance < s.distance) { list[j + 1] = list[j]; j-- }
            list[j + 1] = s
        }
    }

    // ------------------------------------------------------------------ 12.1.0 beta 77: particles (12.2.0 beta 117: one batch, see ParticleRenderer)

    private val particleDraw = ParticleDraw(ParticleCaps.HARD_TOTAL)
    private val particleRenderer = ParticleRenderer()
    private var cardDraw: ParticleDraw? = null

    /** 12.3.0 beta 59: fog cards are drawn as soft particles that stand still. One fades out as the camera gets close to it. */
    private fun drawFogCards(fog: SceneFog, frame: SceneFrame, depthBuffer: Boolean) {
        val out = cardDraw ?: ParticleDraw(FogCard.MAX).also { cardDraw = it }
        var n = 0
        for (c in fog.cards) {
            if (n >= out.capacity) break
            val dx = c.x - frame.pos[0]
            val dy = c.y - frame.pos[1]
            val dz = c.z - frame.pos[2]
            val dist = kotlin.math.sqrt(dx * dx + dy * dy + dz * dz)
            val a = c.alpha * ((dist - c.size * 0.25f) / (c.size * 0.5f)).coerceIn(0f, 1f)
            if (a <= 0.004f) continue
            out.x[n] = c.x; out.y[n] = c.y; out.z[n] = c.z
            out.size[n] = c.size
            out.rot[n] = 0f
            out.color[n * 4] = c.r; out.color[n * 4 + 1] = c.g; out.color[n * 4 + 2] = c.b; out.color[n * 4 + 3] = a
            out.shape[n] = ParticleShape.SOFT.ordinal
            out.blend[n] = ParticleBlend.ALPHA.ordinal
            out.sheet[n] = ParticleSheet.NONE.ordinal
            out.frame[n] = 0
            n++
        }
        out.n = n
        particleRenderer.draw(out, n, frame, fog, depthBuffer)
    }
    private var particleCount = 0
    private var particlesActive = false
    private var particleError: String? = null

    /**
     * Moves the particles of [state] to [now] and writes the live ones into [particleDraw] (position, size, spin, colour, picture). They are not
     * objects of the scene any more: [ParticleRenderer] draws them as one batch after the see-through objects, so a patch never sees them and
     * they cost no object work. [particleCount] is 0 when the scene has none.
     */
    private fun particleStep(state: SceneState, now: Long) {
        particlesActive = false
        particleCount = 0
        val ps = state.particles ?: return
        val t0 = System.nanoTime()
        particlesActive = ps.update(now, ParticleCaps.forTier(GlTier.current.id))
        val n = ps.collect(particleDraw)
        if (ps.hasLog) ps.drainLog { line -> say(line) }
        particleCount = n
        ps.report(System.nanoTime() - t0)
    }

    private fun collectLegacy(spec: SceneSpec, state: SceneState, frame: SceneFrame, now: Long, cap: Int): Boolean {
        opaque.clear()
        translucent.clear()
        val resolved = HashMap<String, GpuModel?>()
        val cam = frame.pos
        var moving = false
        var visited = 0
        for (o in state.objects.values) {
            if (visited++ >= cap) break
            if (!o.visible) continue
            val gpu = resolved.getOrPut(o.model) { gpuModel(o.model, spec) } ?: continue
            val turn = if (gpu.sprite) floatArrayOf(o.rot[0], SceneSprites.yaw(frame.forward), o.rot[2]) else o.rot
            val model = Mat4.trs(o.pos, turn, o.scale)
            val normal = Mat4.normalMatrix(model)
            val dx = o.pos[0] - cam[0]
            val dy = o.pos[1] - cam[1]
            val dz = o.pos[2] - cam[2]
            val dist = dx * dx + dy * dy + dz * dz
            var rows: FloatArray? = null
            val sk = gpu.skeleton
            if (sk != null) {
                // the joint matrices of this object for this moment: its clip (and the fade from the last one) plus the joint poses of the mod
                rows = Skinning.packRows(Skinning.palette(sk, gpu.clips, o.anim, o.pose, now))
                if (o.anim.isMoving(now, gpu.clips)) moving = true
                o.anim.machine?.let { mc -> if (mc.hasLog) mc.drainLog { line -> say(line) } }
            }
            val ov = o.material
            // animations move limbs outside the resting box, so skinned models get a wider one
            val seen = !cullOn(state.render) || SceneEffects.visible(frame.viewProj, model, gpu.bounds, if (sk != null) 0.6f else 0.02f)
            for (p in lodPartsOf(modelFor(gpu, ov), o, model, cam)) {
                val m = p.material
                val color = ov.color ?: m?.color ?: floatArrayOf(1f, 1f, 1f, 1f)
                val emissive = ov.emissive ?: m?.emissive ?: floatArrayOf(0f, 0f, 0f)
                val tex = when {
                    ov.texture == null -> if (ov.color != null && m?.palette == true) null else p.texture   // an object colour replaces the palette
                    ov.texture!!.isEmpty() -> null
                    else -> texSpec(ov.texture!!)
                }
                val s = Surface(
                    p, model, normal, color, emissive,
                    ov.specular ?: m?.specular ?: 0.2f, ov.shininess ?: m?.shininess ?: 32f, tex,
                    ov.unlit ?: (gpu.sprite || ov.matcap == true), ov.doubleSided ?: m?.doubleSided ?: false, ov.alphaCut ?: m?.alphaCut ?: if (gpu.sprite) SceneSprites.ALPHA_CUT else 0f,
                    color[3] < 0.999f || m?.translucent == true, dist,
                    if (p.skinned) rows else null, ov.reflect ?: 0f, seen, ov.mirror ?: 0f
                )
                s.owner = o.id
                s.shader = ov.shader
                s.scrollU = ov.scroll?.get(0) ?: 0f
                s.scrollV = ov.scroll?.get(1) ?: 0f
                s.matcap = ov.matcap == true
                s.normalMap = ov.normalMap?.takeIf { it.isNotEmpty() }
                s.envMap = ov.envMap?.takeIf { it.isNotEmpty() }
                s.ormMap = ov.ormMap?.takeIf { it.isNotEmpty() }
                s.emissiveMap = ov.emissiveMap?.takeIf { it.isNotEmpty() }
                useEnvShader(s)
                if (s.translucent) translucent.add(s) else opaque.add(s)
            }
        }
        return moving
    }

    private fun surfaceFor(
        i: Int, part: GpuPart, model: FloatArray, normal: FloatArray, color: FloatArray, emissive: FloatArray,
        specular: Float, shininess: Float, texture: GlTexSpec?, unlit: Boolean, doubleSided: Boolean, alphaCut: Float,
        translucent: Boolean, distance: Float, rows: FloatArray?, reflect: Float, seen: Boolean, mirror: Float
    ): Surface {
        if (i < surfacePool.size) {
            val s = surfacePool[i]
            s.part = part; s.model = model; s.normal = normal; s.color = color; s.emissive = emissive
            s.specular = specular; s.shininess = shininess; s.texture = texture; s.unlit = unlit; s.doubleSided = doubleSided
            s.alphaCut = alphaCut; s.translucent = translucent; s.distance = distance; s.rows = rows; s.reflect = reflect
            s.seen = seen; s.mirror = mirror; s.inGroup = false; s.inSun = true; s.lane = null
            return s
        }
        val s = Surface(part, model, normal, color, emissive, specular, shininess, texture, unlit, doubleSided, alphaCut, translucent, distance, rows, reflect, seen, mirror)
        surfacePool.add(s)
        return s
    }

    /**
     * 12.1.0 beta 27: whether the view test and the near-to-far order are on for this scene: the scene asked for `culling: true`, or it said
     * nothing about culling and the switch "Skip and sort objects in every 3D scene" is on. `culling: false` always wins.
     */
    private fun cullOn(fx: SceneRender): Boolean = fx.culling || (!fx.cullingSet && BetaPrefs.sceneAutoCull)

    /**
     * The collection of the surfaces from 12.1.0. With culling on, the view test comes first: an object outside the view costs no
     * normal matrix, no joint palette and no surfaces. Its animation is still followed, so the layer keeps drawing while it plays.
     * An object outside the view is kept (as a surface that is not drawn) only while something can still use it: its shadow can fall
     * into the view, or its reflection can show in a mirror floor. Surfaces and lists are reused from frame to frame.
     */
    private fun collectFast(spec: SceneSpec, state: SceneState, frame: SceneFrame, depthBuffer: Boolean, now: Long, sun: Int, cap: Int, sunBox: FloatArray?): Boolean {
        opaque.clear()
        translucent.clear()
        resolvedMap.clear()
        if (laneOrder.size > 4096) dropKept()
        for (lane in laneOrder) lane.items.clear()
        val fx = state.render
        val cull = cullOn(fx)
        val dd = GlTier.distanceFor(fx.drawDistance)   // beta 69: a tier can set a draw distance
        // 12.2.0 beta 94: an object outside the view is kept only while something can use it: its shadow lands in the shadow box (the sun's view, below), or a mirror
        // floor can show its reflection (looked up when the first object needs it)
        mirrorFloorSeen = -1
        if (sunBox != null) sunFrustum.set(sunBox)
        if (cull) frustum.set(frame.viewProj)
        cullCells.nextFrame()
        var moving = false
        var used = 0
        val cam = frame.pos
        var visited = 0
        val reuse = BetaPrefs.sceneReuseOn
        dsOn = reuse   // 12.1.0 beta 13: the same switch also turns off the skipping of repeated GL state in drawSurface
        fastLane = BetaPrefs.sceneFastLane
        val tMerge = System.nanoTime()
        val visible = shownOf(state)
        if (MERGE_ON) updateMerge(state, visible)
        stages.mergeNs = System.nanoTime() - tMerge
        particleStep(state, now)
        val grounding = beginGrounding(fx, depthBuffer)
        if (visible != null) stages.hidden += state.objects.size - visible.size
        val base: Collection<SceneObject> = visible ?: state.objects.values
        val source: Collection<SceneObject> = base
        val spriteYaw = SceneSprites.yaw(frame.forward)
        val spriteRot = FloatArray(3)
        var sprites = 0
        if (visible != null && BetaPrefs.sceneMoreCores) {
            prepareOnCores(visible, spriteYaw)
        } else {
            prepLine = null
        }
        for (o in source) {
            if (visited++ >= cap) break
            if (!o.visible) { stages.hidden++; continue }
            if (clusters.isNotEmpty() && mergeRecs[o.id]?.cluster != null) {   // drawn with its cluster below
                if (grounding) models[o.model]?.let { groundOne(o, it, fx, cam, depthBuffer) }
                stages.merged++
                continue
            }
            val gpu = resolvedMap.getOrPut(o.model) { gpuModel(o.model, spec) } ?: continue
            if (grounding) groundOne(o, gpu, fx, cam, depthBuffer)
            val sk = gpu.skeleton
            // animations move limbs outside the resting box, so skinned models get a wider one
            val pad = if (sk != null) 0.6f else 0.02f
            // rewrite step 1: matrices and spheres are remembered in the object and worked out again only when it moves or changes model
            val memo = o.memo ?: ObjMemo().also { o.memo = it }
            // 12.3.0 beta 56: an unchanged object in a block that is wholly out of view needs no tests of its own
            val cell = memo.cell
            if (cull && cell != null && memo.same(o.pos, o.rot, o.scale, gpu.bounds) &&
                cullCells.outside(cell, frustum, if (sunBox != null) sunFrustum else null) && !(depthBuffer && mirrorFloorExists(state))
            ) {
                stages.outOfView++
                continue
            }
            var turn = o.rot
            if (gpu.sprite) {
                spriteRot[0] = o.rot[0]; spriteRot[1] = spriteYaw; spriteRot[2] = o.rot[2]
                turn = spriteRot
            }
            memo.update(o.pos, turn, o.scale, gpu.bounds, pad, fastLane)
            // 12.1.0 beta 27: draw distance, taken to the nearest edge of the object, so a big ground plane is not dropped while you stand on it
            if (dd > 0f) {
                val ex = o.pos[0] - cam[0]
                val ey = o.pos[1] - cam[1]
                val ez = o.pos[2] - cam[2]
                val lim = dd + memo.reach
                if (ex * ex + ey * ey + ez * ez > lim * lim) { stages.far++; continue }
            }
            val model = memo.model
            var seen = true
            // 12.2.0 beta 94: the share of the screen height the object covers, the number the lower-detail copies use; a prop that covers almost nothing is dropped
            var share = Float.MAX_VALUE
            if (lodFocal > 0f) {
                val tx = memo.x - cam[0]
                val ty = memo.y - cam[1]
                val tz = memo.z - cam[2]
                share = MeshOptimize.screenShare(gpu.ballR * memo.maxScale, kotlin.math.sqrt(tx * tx + ty * ty + tz * tz), lodFocal)
                if (share < TINY_SHARE && tinyOk(o, gpu)) {
                    if (sk != null && o.anim.isMoving(now, gpu.clips)) moving = true
                    stages.tiny++
                    continue
                }
            }
            // 12.2.0 beta 94: an object outside the box of the sun's shadow map casts no shadow: the shadow pass leaves it out
            val inSun = sunBox == null || sunFrustum.visibleAt(sunBox, model, gpu.bounds, pad, memo.x, memo.y, memo.z, memo.radius)
            if (cull) {
                seen = frustum.visibleAt(frame.viewProj, model, gpu.bounds, pad, memo.x, memo.y, memo.z, memo.radius)
                if (!seen && !(sunBox != null && inSun) && !(depthBuffer && mirrorFloorExists(state))) {
                    if (sk != null && o.anim.isMoving(now, gpu.clips)) moving = true
                    // models with bones, sprites and particles keep their own tests
                    if (memo.cell == null && sk == null && !gpu.sprite && !o.id.startsWith("~p")) {
                        memo.cell = cullCells.of(memo.x, memo.y, memo.z, memo.radius)
                    }
                    stages.outOfView++
                    continue
                }
            }
            if (gpu.sprite) sprites++
            val normal = memo.normal
            val dx = o.pos[0] - cam[0]
            val dy = o.pos[1] - cam[1]
            val dz = o.pos[2] - cam[2]
            val dist = dx * dx + dy * dy + dz * dz
            var rows: FloatArray? = null
            if (sk != null) {
                val anim = o.anim
                val animating = anim.isMoving(now, gpu.clips)
                if (animating) moving = true
                // a pose that holds still is worked out once (a state machine is always asked)
                val still = !animating && anim.machine == null
                if (still && memo.restGpu === gpu && memo.restCur === anim.cur && memo.restPrev === anim.prev && memo.restPose === o.pose) rows = memo.restRows
                if (rows == null) {
                    rows = Skinning.packRows(Skinning.palette(sk, gpu.clips, anim, o.pose, now))
                    memo.restRows = if (still) rows else null
                    memo.restGpu = gpu
                    memo.restCur = anim.cur
                    memo.restPrev = anim.prev
                    memo.restPose = o.pose
                }
            }
            val ov = o.material
            val parts = lodPartsOf(modelFor(gpu, ov), o, model, cam, share)
            // rewrite step 2: the surfaces of an object are made once and only their per-frame numbers are written again.
            // Particles change their material in place, so they are made every frame as before.
            val particle = o.id.startsWith("~p")
            var kept = if (particle) null else memo.kept as? Kept
            if (kept == null || kept.parts !== parts || kept.material !== ov || kept.gen != keptGen) {
                val list = ArrayList<Surface>(parts.size)
                for (p in parts) {
                    val m = p.material
                    val color = ov.color ?: m?.color ?: WHITE
                    val emissive = ov.emissive ?: m?.emissive ?: NO_EMISSIVE
                    val tex = when {
                        ov.texture == null -> if (ov.color != null && m?.palette == true) null else p.texture   // an object colour replaces the palette
                        ov.texture!!.isEmpty() -> null
                        else -> texSpec(ov.texture!!)
                    }
                    val isTranslucent = color[3] < 0.999f || m?.translucent == true
                    val spec1 = ov.specular ?: m?.specular ?: 0.2f
                    val shine = ov.shininess ?: m?.shininess ?: 32f
                    val unlit = ov.unlit ?: (gpu.sprite || ov.matcap == true)
                    val twoSided = ov.doubleSided ?: m?.doubleSided ?: false
                    val cut = ov.alphaCut ?: m?.alphaCut ?: if (gpu.sprite) SceneSprites.ALPHA_CUT else 0f
                    val s = if (particle) surfaceFor(used++, p, model, normal, color, emissive, spec1, shine, tex, unlit, twoSided, cut, isTranslucent, dist, null, ov.reflect ?: 0f, seen, ov.mirror ?: 0f)
                    else Surface(p, model, normal, color, emissive, spec1, shine, tex, unlit, twoSided, cut, isTranslucent, dist, null, ov.reflect ?: 0f, seen, ov.mirror ?: 0f)
                    s.owner = o.id
                    s.shader = ov.shader
                    s.scrollU = ov.scroll?.get(0) ?: 0f
                    s.scrollV = ov.scroll?.get(1) ?: 0f
                    s.matcap = ov.matcap == true
                    s.normalMap = ov.normalMap?.takeIf { it.isNotEmpty() }
                    s.envMap = ov.envMap?.takeIf { it.isNotEmpty() }
                    s.ormMap = ov.ormMap?.takeIf { it.isNotEmpty() }
                    s.emissiveMap = ov.emissiveMap?.takeIf { it.isNotEmpty() }
                    useEnvShader(s)
                    list.add(s)
                }
                kept = Kept(parts, ov, keptGen, list)
                if (!particle) memo.kept = kept
            }
            val list = kept.surfaces
            for (i in 0 until list.size) {
                val s = list[i]
                // outside the view a see-through surface is neither drawn nor used for a shadow or a mirror
                if (!seen && s.translucent) continue
                s.distance = dist
                s.rows = if (s.part.skinned) rows else null
                s.seen = seen
                s.inSun = inSun
                s.inGroup = false
                if (s.translucent) translucent.add(s) else enqueue(s)
            }
        }
        if (sprites != spriteCount) {
            spriteCount = sprites
            spriteLine = if (sprites == 0) null else "3D sprites: $sprites drawn"
        }
        for (c in clusters) for (b in c.batches) {
            val box = b.bounds
            val ex = maxOf(box[0] - cam[0], 0f, cam[0] - box[3])
            val ey = maxOf(box[1] - cam[1], 0f, cam[1] - box[4])
            val ez = maxOf(box[2] - cam[2], 0f, cam[2] - box[5])
            if (dd > 0f && ex * ex + ey * ey + ez * ez > dd * dd) continue
            val inSun = sunBox == null || sunFrustum.visible(sunBox, oneModel, box, 0.02f)
            val seen = !cull || frustum.visible(frame.viewProj, oneModel, box, 0.02f)
            if (!seen && !(sunBox != null && inSun)) continue
            val dx = (box[0] + box[3]) * 0.5f - cam[0]
            val dy = (box[1] + box[4]) * 0.5f - cam[1]
            val dz = (box[2] + box[5]) * 0.5f - cam[2]
            val k = b.key
            val s = surfaceFor(
                used++, b.part, oneModel, oneNormal, b.color, b.emissive, k.specular, k.shininess, k.tex, k.unlit, k.doubleSided, k.alphaCut,
                false, dx * dx + dy * dy + dz * dz, null, k.reflect, seen, 0f
            )
            s.owner = c.ids[0]
            s.inSun = inSun
            s.shader = null
            s.scrollU = 0f
            s.scrollV = 0f
            s.matcap = false
            s.normalMap = null
            s.envMap = null
            s.ormMap = null
            s.emissiveMap = null
            enqueue(s)
        }
        gatherLanes()
        if (particlesActive) moving = true
        return moving
    }

    /**
     * 12.3.0 beta 61: works out the matrices of moved objects on spare cores before the object loop, which then finds them ready.
     * It only fills each object's own memo, so the loop gives the same picture with or without it. When few objects moved it
     * costs more than it saves, so it waits a while before the next try.
     */
    private fun prepareOnCores(visible: ArrayList<SceneObject>, spriteYaw: Float) {
        if (prepBroken || scenePrep.workers == 0 || visible.size < PREP_MIN_OBJECTS) return
        if (prepWait > 0) { prepWait--; return }
        try {
            val moved = scenePrep.run(visible.size) { from, to ->
                var done = 0
                var spriteRot: FloatArray? = null
                for (i in from until to) {
                    val o = visible[i]
                    // [models] is only written by this GL thread, which waits here until every part is done
                    val gpu = models[o.model] ?: continue
                    val memo = o.memo ?: ObjMemo().also { o.memo = it }
                    var turn = o.rot
                    if (gpu.sprite) {
                        val r = spriteRot ?: FloatArray(3).also { spriteRot = it }
                        r[0] = o.rot[0]; r[1] = spriteYaw; r[2] = o.rot[2]
                        turn = r
                    }
                    if (!memo.same(o.pos, turn, o.scale, gpu.bounds)) {
                        memo.update(o.pos, turn, o.scale, gpu.bounds, if (gpu.skeleton != null) 0.6f else 0.02f, fastLane)
                        done++
                    }
                }
                done
            }
            if (moved < PREP_MIN_MOVED) prepWait = PREP_WAIT
            prepLine = "3D extra cores: ${scenePrep.workers} helpers, $moved moved objects in the last shared pass"
        } catch (e: Exception) {
            prepBroken = true
            prepLine = "3D extra cores: switched off after an error (${e.cause?.javaClass?.simpleName})"
        }
    }

    // ------------------------------------------------------------------ 12.2.0 beta 97: still objects are merged

    /*
     * Objects that have not changed for a while are baked into shared buffers in world space, one buffer for each material in a square of the
     * map (a cluster). A cluster is one unit: when anything in it changes, goes away or is hidden, the whole cluster is dropped in that same
     * frame and its objects are drawn one by one again. An object that broke a cluster twice is never merged again.
     */

    private class MergeRec {
        var sig = 0L
        var still = 0
        var breaks = 0
        var frame = 0
        var cluster: Cluster? = null
        /** The drawing copy and model last examined: a copy is replaced, never edited, when its object changes. */
        var obj: SceneObject? = null
        var gpu: GpuModel? = null
        /** 12.3.0 beta 62: [SceneObject.rev] of [obj] then: with the fast lane a copy is edited, and gets a new number. */
        var rev = 0
        /** False while [sig] is out of date because the object was moving (fast lane). */
        var hashed = false
        private var pos: FloatArray? = null
        private var rot: FloatArray? = null
        private var scale: FloatArray? = null

        /** True when [o] stands, turns or is sized differently from the last time this was asked. */
        fun moved(o: SceneObject): Boolean {
            val p = pos
            val r = rot
            val s = scale
            pos = o.pos
            rot = o.rot
            scale = o.scale
            if (p == null || r == null || s == null) return false
            return !(p.contentEquals(o.pos) && r.contentEquals(o.rot) && s.contentEquals(o.scale))
        }
    }

    private data class MergeKey(
        val tex: GlTexSpec?, val r: Float, val g: Float, val b: Float, val a: Float, val er: Float, val eg: Float, val eb: Float,
        val specular: Float, val shininess: Float, val unlit: Boolean, val doubleSided: Boolean, val alphaCut: Float, val reflect: Float
    )

    private class Batch(val part: GpuPart, val key: MergeKey, val bounds: FloatArray) {
        val color = floatArrayOf(key.r, key.g, key.b, key.a)
        val emissive = floatArrayOf(key.er, key.eg, key.eb)
    }

    private class Cluster(val ids: List<String>, val batches: List<Batch>) {
        var present = 0
        /** Draw calls this cluster saves: its surfaces less its buffers. */
        var saved = 0
    }

    private class Piece(val verts: FloatArray, val indices: IntArray, val model: FloatArray, val normal: FloatArray)

    private val mergeRecs = HashMap<String, MergeRec>()
    private val mergeRest = MergeRest()
    private val scenePrep = ScenePrep()
    private var prepWait = 0
    private var prepBroken = false
    /** 12.3.0 beta 62: the fast lane switch, read once a frame before the objects are walked. */
    private var fastLane = false
    private val clusters = ArrayList<Cluster>()
    private var mergeFrame = 0
    private var mergeGen = 0
    private val oneModel = floatArrayOf(1f, 0f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 0f, 1f)
    private val oneNormal = floatArrayOf(1f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f)

    private fun mix(h: Long, v: Int): Long = h * 1000003L + v
    private fun mix(h: Long, v: Float): Long = mix(h, java.lang.Float.floatToRawIntBits(v))
    private fun mix(h: Long, a: FloatArray?): Long {
        if (a == null) return mix(h, -7)
        var x = h
        for (v in a) x = mix(x, v)
        return x
    }

    /** Everything about an object that changes how it looks when merged. */
    private fun mergeSig(o: SceneObject, gpu: GpuModel): Long {
        val m = o.material
        var h = mix(17L, o.model.hashCode())
        h = mix(h, System.identityHashCode(gpu))
        h = mix(mix(mix(h, o.pos), o.rot), o.scale)
        h = mix(mix(h, m.color), m.emissive)
        h = mix(h, m.specular ?: -1f)
        h = mix(h, m.shininess ?: -1f)
        h = mix(h, m.texture?.hashCode() ?: -1)
        h = mix(h, m.shader?.hashCode() ?: -1)
        h = mix(h, m.unlit?.hashCode() ?: -1)
        h = mix(h, m.doubleSided?.hashCode() ?: -1)
        h = mix(h, m.alphaCut ?: -1f)
        h = mix(h, m.reflect ?: -1f)
        h = mix(h, m.envMap?.hashCode() ?: -1)
        h = mix(h, m.normalMap?.hashCode() ?: -1)
        h = mix(h, m.ormMap?.hashCode() ?: -1)
        h = mix(h, m.emissiveMap?.hashCode() ?: -1)
        h = mix(h, m.matcap?.hashCode() ?: -1)
        h = mix(h, m.scroll?.contentHashCode() ?: -1)
        h = mix(h, m.dropShadow?.hashCode() ?: -1)
        return mix(h, m.mirror ?: -1f)
    }

    /** The material of [p] on [o], or null when this surface must stay on its own (see-through). */
    private fun mergeKey(o: SceneObject, p: GpuPart): MergeKey? {
        val ov = o.material
        val m = p.material
        val c = ov.color ?: m?.color ?: WHITE
        if (c[3] < 0.999f || m?.translucent == true) return null
        val e = ov.emissive ?: m?.emissive ?: NO_EMISSIVE
        val own = ov.texture
        val tex = when {
            own == null -> if (ov.color != null && m?.palette == true) null else p.texture
            own.isEmpty() -> null
            else -> texSpec(own)
        }
        return MergeKey(
            tex, c[0], c[1], c[2], c[3], e[0], e[1], e[2], ov.specular ?: m?.specular ?: 0.2f, ov.shininess ?: m?.shininess ?: 32f,
            ov.unlit ?: false, ov.doubleSided ?: m?.doubleSided ?: false, ov.alphaCut ?: m?.alphaCut ?: 0f, ov.reflect ?: 0f
        )
    }

    private fun mergeable(o: SceneObject, gpu: GpuModel): Boolean {
        val ov = o.material
        if (gpu.sprite || gpu.skeleton != null || ov.shader != null || (ov.mirror ?: 0f) > 0f || gpu.parts.isEmpty()) return false
        if (ov.matcap == true || ov.scroll != null) return false
        if (!ov.normalMap.isNullOrEmpty() || !ov.ormMap.isNullOrEmpty() || !ov.emissiveMap.isNullOrEmpty()) return false
        if (!ov.envMap.isNullOrEmpty() && (ov.reflect ?: 0f) > 0f) return false
        // 12.3.0 beta 50: with flat shadows, things that cast none stay out of the merged buffers, so a merged floor never casts onto itself
        if (flatShadows) {
            if (ov.dropShadow == false) return false
            val b = gpu.bounds
            if (SceneGrounding.isFlat((b[3] - b[0]) * o.scale[0], (b[4] - b[1]) * o.scale[1], (b[5] - b[2]) * o.scale[2])) return false
        }
        return gpu.parts.all { it.cpuVerts != null && mergeKey(o, it) != null }
    }

    private fun dropCluster(c: Cluster) {
        if (!clusters.remove(c)) return
        stages.dropped++
        for (id in c.ids) mergeRecs[id]?.let { it.cluster = null; it.still = 0 }
        dropVaos(c.batches.mapTo(HashSet()) { it.part.vbo })
        for (b in c.batches) GLES20.glDeleteBuffers(2, intArrayOf(b.part.vbo, b.part.ibo), 0)
        mergeGen++
        noteMerge()
    }

    private fun dropClusters() {
        while (clusters.isNotEmpty()) dropCluster(clusters[clusters.size - 1])
        mergeRecs.clear()
    }

    private fun noteMerge() {
        var objects = 0
        var batches = 0
        for (c in clusters) { objects += c.ids.size; batches += c.batches.size }
        mergeLine = if (clusters.isEmpty()) null else "3D merged still objects: $objects objects in $batches buffers"
    }

    /** 12.2.0 beta 99: one reason for every visible object that is in no merged buffer, for the diagnostics report. */
    private fun mergeCensus(state: SceneState): String {
        if (!asyncLoad) return "Merging is off in this view\n"
        if (ObjectProfile.on) return "Merging is off while the per-object cost measuring is on\n"
        if (mirrorFloorExists(state)) return "Merging is off because the scene has a mirror floor\n"
        if (mergeRest.resting) return "Merging is resting: it saved too few draw calls, and is tried again later\n"
        val count = LinkedHashMap<String, Int>()
        fun add(why: String) { count[why] = (count[why] ?: 0) + 1 }
        val ready = ArrayList<GpuModel>()
        val uses = HashMap<GpuPart, Int>()
        for (o in state.objects.values) {
            if (!o.visible) continue
            val rec = mergeRecs[o.id]
            val gpu = models[o.model]
            when {
                gpu == null || rec == null -> add("model not loaded")
                rec.cluster != null -> add("merged")
                gpu.skeleton != null -> add("has a skeleton")
                o.material.shader != null -> add("has its own shader")
                gpu.parts.any { it.cpuVerts == null } -> add("model over $MERGE_PART_VERTS vertices or skinned")
                !mergeable(o, gpu) -> add("see-through or mirror")
                rec.breaks >= 2 -> add("changed twice after merging, never again")
                rec.still < MERGE_STILL -> add("changed in the last $MERGE_STILL frames")
                else -> {
                    ready.add(gpu)
                    for (p in gpu.parts) uses[p] = (uses[p] ?: 0) + 1
                }
            }
        }
        for (gpu in ready) add(if (gpu.parts.any { (uses[it] ?: 0) >= MERGE_INSTANCED_FROM }) "left to instancing" else "too few matching neighbours in its square")
        return "Visible objects and merging: " + count.entries.sortedByDescending { it.value }.joinToString { "${it.value} ${it.key}" } + "\n"
    }

    /** Looks for changes before anything is skipped, then now and then merges what has been still. */
    private fun updateMerge(state: SceneState, visible: ArrayList<SceneObject>?) {
        // a mirror floor draws objects upside down one by one, and the Studio's cost view wants each object: nothing is merged then
        if (!asyncLoad || ObjectProfile.on || mirrorFloorExists(state)) {
            if (clusters.isNotEmpty() || mergeRecs.isNotEmpty()) dropClusters()
            return
        }
        // 12.3.0 beta 61: merging that saved too little is off for a while
        if (mergeRest.skip()) return
        val walked: Collection<SceneObject> = visible ?: state.objects.values
        var seen = 0
        mergeFrame++
        for (c in clusters) c.present = 0
        var broken: HashSet<Cluster>? = null
        for (o in walked) {
            if (!o.visible) continue
            seen++
            val gpu = models[o.model] ?: continue
            val rec = mergeRecs.getOrPut(o.id) { MergeRec() }
            rec.frame = mergeFrame
            // the same copy and model as last frame: nothing to work out
            val same = o === rec.obj && o.rev == rec.rev && gpu === rec.gpu
            rec.obj = o
            rec.rev = o.rev
            rec.gpu = gpu
            var changed = false
            if (fastLane && !same && rec.moved(o)) {
                // 12.3.0 beta 62: a moving object cannot be merged, so its look is not hashed until it stops
                rec.hashed = false
                changed = true
            } else if (!same || !rec.hashed) {
                val sig = mergeSig(o, gpu)
                // after a move there is no old number to compare with
                changed = rec.hashed && sig != rec.sig
                rec.sig = sig
                rec.hashed = true
            }
            if (changed) {
                rec.still = 0
                rec.cluster?.let { rec.breaks++; (broken ?: HashSet<Cluster>().also { s -> broken = s }).add(it) }
            } else rec.still++
            rec.cluster?.let { it.present++ }
        }
        broken?.forEach { dropCluster(it) }
        var i = clusters.size - 1
        while (i >= 0) {
            val c = clusters[i--]
            if (c.present == c.ids.size) continue
            // something was removed or hidden
            for (id in c.ids) mergeRecs[id]?.let { if (it.frame != mergeFrame) it.breaks++ }
            dropCluster(c)
        }
        if (mergeRecs.size > state.objects.size * 2 + 64) mergeRecs.values.removeAll { it.frame != mergeFrame && it.cluster == null }
        if (mergeFrame % MERGE_EVERY == 0) buildClusters(walked)
        var saved = 0
        for (c in clusters) saved += c.saved
        if (mergeRest.measure(saved, seen)) dropClusters()
    }

    private fun buildClusters(walked: Collection<SceneObject>) {
        val cells = HashMap<Long, ArrayList<SceneObject>>()
        val uses = HashMap<GpuPart, Int>()
        for (o in walked) {
            if (!o.visible) continue
            val rec = mergeRecs[o.id] ?: continue
            if (rec.cluster != null || rec.still < MERGE_STILL || rec.breaks >= 2) continue
            val gpu = models[o.model] ?: continue
            if (!mergeable(o, gpu)) continue
            val cx = kotlin.math.floor(o.pos[0] / MERGE_CELL).toInt()
            val cz = kotlin.math.floor(o.pos[2] / MERGE_CELL).toInt()
            cells.getOrPut((cx.toLong() shl 32) or (cz.toLong() and 0xffffffffL)) { ArrayList() }.add(o)
            for (p in gpu.parts) uses[p] = (uses[p] ?: 0) + 1
        }
        var budget = MERGE_VERTS_PER_PASS
        for (list in cells.values) {
            if (budget <= 0) break
            val ids = ArrayList<String>()
            val pieces = LinkedHashMap<MergeKey, ArrayList<Piece>>()
            var surfaces = 0
            for (o in list) {
                val gpu = models[o.model] ?: continue
                // a part that many objects share is already drawn in one instanced call, without copies of its triangles
                if (gpu.parts.any { (uses[it] ?: 0) >= MERGE_INSTANCED_FROM }) continue
                val model = FloatArray(16)
                val normal = FloatArray(9)
                Mat4.trsInto(o.pos, o.rot, o.scale, model)
                Mat4.normalMatrixInto(model, normal)
                for (p in gpu.parts) {
                    val key = mergeKey(o, p) ?: continue
                    val v = p.cpuVerts ?: continue
                    val ix = p.cpuIdx ?: continue
                    pieces.getOrPut(key) { ArrayList() }.add(Piece(v, ix, model, normal))
                    surfaces++
                }
                ids.add(o.id)
            }
            // only worth the memory when it saves a few draw calls
            if (surfaces - pieces.size < MERGE_MIN_SAVED) continue
            val batches = ArrayList<Batch>()
            for ((key, group) in pieces) {
                var from = 0
                while (from < group.size) {
                    var to = from
                    var verts = 0
                    while (to < group.size && verts + group[to].verts.size / 8 <= 65535) { verts += group[to].verts.size / 8; to++ }
                    if (to == from) break
                    batches.add(bake(key, group.subList(from, to), verts))
                    budget -= verts
                    from = to
                }
            }
            val c = Cluster(ids, batches)
            c.saved = surfaces - batches.size
            clusters.add(c)
            stages.built++
            for (id in ids) mergeRecs[id]?.cluster = c
            mergeGen++
            noteMerge()
        }
    }

    private fun bake(key: MergeKey, group: List<Piece>, vertexCount: Int): Batch {
        val out = FloatArray(vertexCount * 8)
        val indices = IntArray(group.sumOf { it.indices.size })
        val box = floatArrayOf(Float.MAX_VALUE, Float.MAX_VALUE, Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE)
        var v = 0
        var n = 0
        for (piece in group) {
            val m = piece.model
            val nm = piece.normal
            val src = piece.verts
            val base = v
            var s = 0
            while (s < src.size) {
                val x = src[s]; val y = src[s + 1]; val z = src[s + 2]
                val o = v * 8
                for (k in 0 until 3) {
                    val w = m[k] * x + m[4 + k] * y + m[8 + k] * z + m[12 + k]
                    out[o + k] = w
                    if (w < box[k]) box[k] = w
                    if (w > box[3 + k]) box[3 + k] = w
                }
                val a = src[s + 3]; val b = src[s + 4]; val c = src[s + 5]
                var nx = nm[0] * a + nm[3] * b + nm[6] * c
                var ny = nm[1] * a + nm[4] * b + nm[7] * c
                var nz = nm[2] * a + nm[5] * b + nm[8] * c
                val len = kotlin.math.sqrt(nx * nx + ny * ny + nz * nz)
                if (len > 0.000001f) { nx /= len; ny /= len; nz /= len }
                out[o + 3] = nx; out[o + 4] = ny; out[o + 5] = nz
                out[o + 6] = src[s + 6]; out[o + 7] = src[s + 7]
                s += 8
                v++
            }
            // a mirrored object (an odd number of negative scales) has its triangles turned the other way round
            val det = m[0] * (m[5] * m[10] - m[6] * m[9]) - m[4] * (m[1] * m[10] - m[2] * m[9]) + m[8] * (m[1] * m[6] - m[2] * m[5])
            val idx = piece.indices
            var t = 0
            while (t + 2 < idx.size) {
                indices[n++] = base + idx[t]
                indices[n++] = base + idx[if (det < 0f) t + 2 else t + 1]
                indices[n++] = base + idx[if (det < 0f) t + 1 else t + 2]
                t += 3
            }
        }
        unbindVao()
        val ids = IntArray(2)
        GLES20.glGenBuffers(2, ids, 0)
        val shortUv = VertexPack.fitsShortUv(out, 8)
        val buf = VertexPack.pack(out, false, shortUv)
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, ids[0])
        GLES20.glBufferData(GLES20.GL_ARRAY_BUFFER, buf.limit(), buf, GLES20.GL_STATIC_DRAW)
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0)
        // ES 2.0 reads 16 bit numbers as unsigned, so up to 65535 vertices fit
        val bytes = uploadIndices(ids[1], indices, false)
        return Batch(GpuPart(ids[0], ids[1], n, false, null, null, false, buf.limit() + bytes.toLong(), shortUv), key, box)
    }

    /** 12.2.0 beta 94: the share of the screen height the object's ball covers (see [MeshOptimize.screenShare]); needs [lodFocal] above 0. */
    private fun shareOf(gpu: GpuModel, o: SceneObject, model: FloatArray, cam: FloatArray): Float {
        val x = model[0] * gpu.ballX + model[4] * gpu.ballY + model[8] * gpu.ballZ + model[12] - cam[0]
        val y = model[1] * gpu.ballX + model[5] * gpu.ballY + model[9] * gpu.ballZ + model[13] - cam[1]
        val z = model[2] * gpu.ballX + model[6] * gpu.ballY + model[10] * gpu.ballZ + model[14] - cam[2]
        val sc = maxOf(kotlin.math.abs(o.scale[0]), maxOf(kotlin.math.abs(o.scale[1]), kotlin.math.abs(o.scale[2])))
        return MeshOptimize.screenShare(gpu.ballR * sc, kotlin.math.sqrt(x * x + y * y + z * z), lodFocal)
    }

    /**
     * 12.2.0 beta 94: whether a prop that covers almost nothing may be left out. Never one that glows, is unlit (particles, lamps, stars), is see-through,
     * mirrors, reflects, or has a shader file: those can show from far away however small they are.
     */
    private fun tinyOk(o: SceneObject, gpu: GpuModel): Boolean {
        val ov = o.material
        if (ov.unlit == true || ov.shader != null || (ov.mirror ?: 0f) > 0f || (ov.reflect ?: 0f) > 0f) return false
        val oc = ov.color
        if (oc != null && oc[3] < 0.999f) return false
        val oe = ov.emissive
        if (oe != null && (oe[0] > 0f || oe[1] > 0f || oe[2] > 0f)) return false
        if (!ov.emissiveMap.isNullOrEmpty()) return false
        for (p in gpu.parts) {
            val m = p.material ?: continue
            val e = m.emissive
            if (e[0] > 0f || e[1] > 0f || e[2] > 0f || m.translucent || m.color[3] < 0.999f) return false
        }
        return true
    }

    private var shownListRev = -1

    /**
     * The visible objects of [state], or null to walk all of them. The list is made the second time the same set of objects is
     * seen, so a scene that adds or removes objects all the time does not pay for making it.
     */
    private fun shownOf(state: SceneState): ArrayList<SceneObject>? {
        if (!state.indexed) return null
        val s = state.shown ?: run {
            if (state.fromListRev != shownListRev) {
                shownListRev = state.fromListRev
                return null
            }
            ShownObjects(state.objects).also { state.shown = it }
        }
        return s.visible()
    }

    /** True when a mirror floor is in the scene (its picture can show an object that is outside the view). Looked up once a frame, when the first object needs it. */
    private fun mirrorFloorExists(state: SceneState): Boolean {
        if (mirrorFloorSeen < 0) {
            mirrorFloorSeen = 0
            val objects: Collection<SceneObject> = state.shown?.visible() ?: state.objects.values
            for (o in objects) if (o.visible && (o.material.mirror ?: 0f) > 0f) { mirrorFloorSeen = 1; break }
        }
        return mirrorFloorSeen == 1
    }

    /** 12.2.0 beta 61: reads whether lower-detail copies may be used this frame, and what the camera's field of view is. */
    private fun prepareLod(fx: SceneRender, frame: SceneFrame) {
        frameLod1 = 0
        frameLod2 = 0
        lodFocal = if (optimize && fx.lod) MeshOptimize.focalOf(frame.viewProj) else 0f
        if (lodLevels.size > 8192) lodLevels.clear()
    }

    /**
     * 12.2.0 beta 61: the parts of [gpu] to draw for [o] this frame. A model with lower-detail copies is drawn from them when the object covers
     * little of the screen (a ball round its box, seen from [cam], against the camera's field of view, so zooming in brings the detail back).
     * [model] is the object's model matrix, which holds its scale and turn.
     */
    private fun lodPartsOf(gpu: GpuModel, o: SceneObject, model: FloatArray, cam: FloatArray, known: Float = -1f): List<GpuPart> {
        if (lodFocal <= 0f || !gpu.hasLods) return gpu.parts
        val share = if (known >= 0f) known else shareOf(gpu, o, model, cam)   // 12.2.0 beta 94: the caller may have worked it out already
        val before = lodLevels[o.id] ?: 0
        val level = MeshOptimize.levelFor(share, before, MeshOptimize.LEVELS)
        if (level != before) lodLevels[o.id] = level
        val list = gpu.partsFor(level)
        if (list !== gpu.parts) { if (level == 1) frameLod1++ else frameLod2++ }
        return list
    }

    // ------------------------------------------------------------------ 12.1.0 alpha 17: instanced drawing

    companion object {
        /** What the last frame drew through instanced calls (surfaces, and calls); the benchmark line reads them. */
        @Volatile var lastInstanced = 0
        @Volatile var lastInstDraws = 0
        /** 12.2.0 beta 97: how much is merged now, for the diagnostic report (null: nothing). */
        @Volatile var mergeLine: String? = null
        @Volatile var spriteLine: String? = null
        /** 12.3.0 beta 61: what the spare cores did, for the diagnostic report (null: the switch is off). */
        @Volatile var prepLine: String? = null
        private const val PREP_MIN_OBJECTS = 256
        private const val PREP_MIN_MOVED = 48
        private const val PREP_WAIT = 30

        /** 12.2.0 beta 99: kept after the game screen is closed, so that a report made afterwards still has it. */
        @Volatile var stageLine: String? = null
        /** 12.2.0 beta 97: a part with more vertices than this is not merged (its CPU copy is not kept). */
        /** 12.3.0 beta 53: on again. Only an object that a patch replaced is examined again (see updateMerge); beta 100 had turned it off. */
        private const val MERGE_ON = true
        private const val MERGE_PART_VERTS = 1000
        private const val MERGE_STILL = 45
        private const val MERGE_EVERY = 30
        private const val MERGE_CELL = 12f
        private const val MERGE_MIN_SAVED = 2
        private const val MERGE_INSTANCED_FROM = 8
        private const val MERGE_VERTS_PER_PASS = 20000
        /** 12.2.0 beta 60: where the settings of the instanced groups come from now, for the diagnostic report. */
        @Volatile var materialBuffer = "not used yet (no instanced scene has drawn)"
        /** The binding point of the material block. */
        const val MAT_BINDING = 5
    }

    /** Switches back-face culling to what a surface wants; returns whether it is on afterwards. */
    private fun applyCull(doubleSided: Boolean, culling: Boolean): Boolean {
        var cull = culling
        if (doubleSided) {
            if (cull) { GLES20.glDisable(GLES20.GL_CULL_FACE); cull = false }
        } else if (!cull) {
            GLES20.glEnable(GLES20.GL_CULL_FACE)
            GLES20.glCullFace(GLES20.GL_BACK)
            cull = true
        }
        return cull
    }

    /** True when this frame may draw through instanced calls: switch on, OpenGL ES 3.0, and the programs built (they are made on first use). */
    private fun wantInstancing(): Boolean {
        if (instFailed || !BetaPrefs.sceneInstanced || glVersion() < 3) return false
        return ensureInstPrograms()
    }

    // ------------------------------------------------------------------ 12.1.0 beta 67: the sky

    private var skyProg = 0
    private var skyFailed = false
    private var skyLocs = IntArray(0)
    private val SKY_UNIFORMS = arrayOf("uInvVP", "uCam", "uTop", "uHorizon", "uBottom", "uSun", "uSunCol")
    private val skyTri: java.nio.FloatBuffer = java.nio.ByteBuffer.allocateDirect(6 * 4).order(java.nio.ByteOrder.nativeOrder()).asFloatBuffer().also {
        it.put(floatArrayOf(-1f, -1f, 3f, -1f, -1f, 3f)); it.position(0)
    }

    private fun buildSky(): Boolean {
        if (skyProg != 0) return true
        if (skyFailed) return false
        val key = binaryKey(SKY_VERT, SKY_FRAG)
        var p = fromCache(key, "3D sky")
        if (p == 0) {
            val vs = compile(GLES20.GL_VERTEX_SHADER, SKY_VERT)
            val fs = if (vs != 0) compile(GLES20.GL_FRAGMENT_SHADER, SKY_FRAG) else 0
            if (vs == 0 || fs == 0) { skyFailed = true; return false }
            p = GLES20.glCreateProgram()
            GLES20.glAttachShader(p, vs)
            GLES20.glAttachShader(p, fs)
            GLES20.glBindAttribLocation(p, 0, "aPos")
            if (glVersion() >= 3) GlBinary.keep(p)
            GLES20.glLinkProgram(p)
            val ok = IntArray(1)
            GLES20.glGetProgramiv(p, GLES20.GL_LINK_STATUS, ok, 0)
            GLES20.glDeleteShader(vs)
            GLES20.glDeleteShader(fs)
            if (ok[0] == 0) {
                say("scene: the sky shader did not link: " + GLES20.glGetProgramInfoLog(p).trim())
                GLES20.glDeleteProgram(p)
                skyFailed = true
                return false
            }
            this.built(p, key, "3D sky")
        }
        skyProg = p
        skyLocs = IntArray(SKY_UNIFORMS.size) { GLES20.glGetUniformLocation(p, SKY_UNIFORMS[it]) }
        return true
    }

    /** 12.3.0 beta 62: a frame with no object and no particle still has its sky and fog cards; without them what is behind the layer shows through. */
    private fun drawBareSky(fx: SceneRender, state: SceneState, frame: SceneFrame, depthBuffer: Boolean, blendOn: Boolean) {
        val cardFog = fogOf(state, fx)
        val cards = cardFog != null && cardFog.cards.isNotEmpty()
        if (!fx.skybox && !cards) return
        if (fx.skybox) drawSky(fx, state, frame, false)
        if (cardFog != null && cards) {
            unbindVao()
            drawFogCards(cardFog, frame, depthBuffer)
        }
        resetDrawCache()
        GLES20.glDepthMask(true)
        GLES20.glDepthFunc(GLES20.GL_LESS)
        if (blendOn) {
            GLES20.glEnable(GLES20.GL_BLEND)
            GLES20.glBlendFunc(GLES20.GL_ONE, GLES20.GL_ONE_MINUS_SRC_ALPHA)
        } else {
            GLES20.glDisable(GLES20.GL_BLEND)
        }
        unbindVao()
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0)
        GLES20.glBindBuffer(GLES20.GL_ELEMENT_ARRAY_BUFFER, 0)
        for (a in 0..4) GLES20.glDisableVertexAttribArray(a)
    }

    /**
     * One big triangle that covers the screen, far behind everything; it never writes depth. With [behind] it is drawn after the solid objects and
     * the depth test skips the pixels they cover. Returns false when nothing was drawn.
     */
    private fun drawSky(fx: SceneRender, state: SceneState, frame: SceneFrame, behind: Boolean): Boolean {
        if (!buildSky()) return false
        GLES20.glUseProgram(skyProg)
        GLES20.glUniformMatrix4fv(skyLocs[0], 1, false, frame.invViewProj, 0)
        GLES20.glUniform3fv(skyLocs[1], 1, frame.pos, 0)
        GLES20.glUniform3f(skyLocs[2], fx.skyTop[0], fx.skyTop[1], fx.skyTop[2])
        GLES20.glUniform3f(skyLocs[3], fx.skyHorizon[0], fx.skyHorizon[1], fx.skyHorizon[2])
        GLES20.glUniform3f(skyLocs[4], fx.skyBottom[0], fx.skyBottom[1], fx.skyBottom[2])
        // the sun is the first directional light: its direction (toward the light) and its colour
        val sun = if (fx.skySun) state.lights.firstOrNull { it.directional } else null
        if (sun != null) {
            val d = Mat4.normalize((dayNow?.sunDir ?: sun.vector).copyOf(3))
            GLES20.glUniform4f(skyLocs[5], d[0], d[1], d[2], 1f)
            val tint = dayNow?.sunTint
            GLES20.glUniform3f(skyLocs[6], minOf(sun.color[0] * (tint?.get(0) ?: 1f), 1.5f), minOf(sun.color[1] * (tint?.get(1) ?: 1f), 1.5f), minOf(sun.color[2] * (tint?.get(2) ?: 1f), 1.5f))
        } else {
            GLES20.glUniform4f(skyLocs[5], 0f, 1f, 0f, 0f)
            GLES20.glUniform3f(skyLocs[6], 0f, 0f, 0f)
        }
        if (behind) {
            GLES20.glEnable(GLES20.GL_DEPTH_TEST)
            GLES20.glDepthFunc(GLES20.GL_LEQUAL)
        } else {
            GLES20.glDisable(GLES20.GL_DEPTH_TEST)
        }
        GLES20.glDepthMask(false)
        GLES20.glDisable(GLES20.GL_BLEND)
        GLES20.glDisable(GLES20.GL_CULL_FACE)
        unbindVao()
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0)
        GLES20.glBindBuffer(GLES20.GL_ELEMENT_ARRAY_BUFFER, 0)
        GLES20.glEnableVertexAttribArray(0)
        GLES20.glVertexAttribPointer(0, 2, GLES20.GL_FLOAT, false, 0, skyTri)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, 3)
        for (a in 0..4) GLES20.glDisableVertexAttribArray(a)
        GLES20.glDepthMask(true)
        resetDrawCache()
        return true
    }

    private fun linkProgram(vs: Int, fs: Int, what: String): Int {
        val p = GLES20.glCreateProgram()
        GLES20.glAttachShader(p, vs)
        GLES20.glAttachShader(p, fs)
        GlBinary.keep(p)
        GLES20.glLinkProgram(p)
        val ok = IntArray(1)
        GLES20.glGetProgramiv(p, GLES20.GL_LINK_STATUS, ok, 0)
        if (ok[0] == 0) {
            say("scene: the instanced $what shader did not link: " + GLES20.glGetProgramInfoLog(p).trim())
            GLES20.glDeleteProgram(p)
            return 0
        }
        return p
    }

    private fun ensureInstPrograms(): Boolean {
        if (instProgram != 0 && instDepthProgram != 0) return true
        return ShaderTimes.time("3D scene instanced") { buildInstPrograms() }
    }

    private fun buildInstPrograms(): Boolean {
        if (instProgram != 0 && instDepthProgram != 0) return true
        val what = "3D scene instanced"
        val vert = Scene3dShaders.instVert(gouraud)
        // 12.2.0 beta 60: the group settings come from a uniform block, unless the phone refused it before
        val useUbo = !uboOff && glVersion() >= 3
        val frag = testFrag(true, useUbo)
        val depthFrag = Scene3dShaders.instDepthFrag()
        val keyA = binaryKey(vert, frag)
        val keyB = binaryKey(vert, depthFrag)
        var a = fromCache(keyA, what)
        var b = fromCache(keyB, what)
        if (a == 0 || b == 0) {
            val vs = compile(GLES20.GL_VERTEX_SHADER, vert)
            if (vs != 0) {
                if (a == 0) {
                    val fs = compile(GLES20.GL_FRAGMENT_SHADER, frag)
                    if (fs != 0) {
                        a = linkProgram(vs, fs, "3D")
                        GLES20.glDeleteShader(fs)
                        if (a != 0) built(a, keyA, what)
                    }
                }
                if (b == 0) {
                    val ds = compile(GLES20.GL_FRAGMENT_SHADER, depthFrag)
                    if (ds != 0) {
                        b = linkProgram(vs, ds, "shadow")
                        GLES20.glDeleteShader(ds)
                        if (b != 0) built(b, keyB, what)
                    }
                }
                GLES20.glDeleteShader(vs)
            }
        }
        if (a == 0 || b == 0) {
            if (a != 0) GLES20.glDeleteProgram(a)
            if (b != 0) GLES20.glDeleteProgram(b)
            if (useUbo) {
                uboOff = true
                materialBuffer = "refused by the phone (the shader did not build), plain uniforms are used"
                say("scene: the instanced shader with the material block was refused, plain uniforms are used")
                return buildInstPrograms()
            }
            if (variantActive()) {
                variantOff = true
                say("scene: the test shader was refused, the normal one is used")
                return buildInstPrograms()
            }
            instFailed = true
            say("scene: the instanced programs did not build, the old drawing is used")
            return false
        }
        matUboOn = false
        if (useUbo) {
            if (!setupMaterialBuffer(a)) {
                GLES20.glDeleteProgram(a)
                GLES20.glDeleteProgram(b)
                uboOff = true
                materialBuffer = "refused by the phone (no material block in the program), plain uniforms are used"
                say("scene: the phone gave no material block, plain uniforms are used")
                return buildInstPrograms()
            }
            materialBuffer = "on (record stride $matStride bytes)"
        } else {
            materialBuffer = if (glVersion() < 3) "off (no OpenGL ES 3.0)" else materialBuffer
        }
        instProgram = a
        instDepthProgram = b
        instLocs = Locs(a, false)
        instDepthLocs = Locs(b, true)
        val ids = IntArray(1)
        GLES20.glGenBuffers(1, ids, 0)
        instVbo = ids[0]
        return true
    }

    /**
     * 12.2.0 beta 94: the instanced program with the alpha test, for groups of surfaces with an alpha cut. It is made when the first such group is
     * built. False when the phone refused it: those surfaces are then drawn one by one (see buildGroups).
     */
    private fun ensureInstCutProgram(): Boolean {
        if (instCutProgram != 0) return true
        if (instCutFailed || instProgram == 0) return false
        val vert = Scene3dShaders.instVert(gouraud)
        val frag = testFrag(true, matUboOn, true)
        val key = binaryKey(vert, frag)
        var p = fromCache(key, "3D scene instanced cutout")
        if (p == 0) {
            val vs = compile(GLES20.GL_VERTEX_SHADER, vert)
            if (vs != 0) {
                val fs = compile(GLES20.GL_FRAGMENT_SHADER, frag)
                if (fs != 0) {
                    p = linkProgram(vs, fs, "3D")
                    GLES20.glDeleteShader(fs)
                    if (p != 0) built(p, key, "3D scene instanced cutout")
                }
                GLES20.glDeleteShader(vs)
            }
        }
        if (p != 0 && matUboOn && !setupMaterialBuffer(p)) {
            GLES20.glDeleteProgram(p)
            p = 0
        }
        if (p == 0) {
            instCutFailed = true
            say("scene: the instanced cutout shader did not build, surfaces with an alpha cut are drawn one by one")
            return false
        }
        instCutProgram = p
        instCutLocs = Locs(p, false)
        return true
    }

    /** 12.2.0 beta 94: the instanced shadow pass program for groups with an alpha cut. False when it did not build (the group casts a solid shadow, as before). */
    private fun ensureInstDepthCut(): Boolean {
        if (instDepthCutProgram != 0) return true
        if (instDepthCutFailed || instProgram == 0) return false
        val vert = Scene3dShaders.instVert()
        val frag = Scene3dShaders.instDepthFragCut()
        val key = binaryKey(vert, frag)
        var p = fromCache(key, "3D scene instanced shadows cutout")
        if (p == 0) {
            val vs = compile(GLES20.GL_VERTEX_SHADER, vert)
            if (vs != 0) {
                val fs = compile(GLES20.GL_FRAGMENT_SHADER, frag)
                if (fs != 0) {
                    p = linkProgram(vs, fs, "shadow")
                    GLES20.glDeleteShader(fs)
                    if (p != 0) built(p, key, "3D scene instanced shadows cutout")
                }
                GLES20.glDeleteShader(vs)
            }
        }
        if (p == 0) {
            instDepthCutFailed = true
            say("scene: the instanced shadow shader for an alpha cut did not build, those shadows keep the shape of the whole quad")
            return false
        }
        instDepthCutProgram = p
        instDepthCutLocs = Locs(p, false)
        return true
    }

    // ------------------------------------------------------------------ 12.2.0 beta 60: material sorting and the material buffer

    /**
     * Solid surfaces in the order that changes the GPU's state least: shader file, picture, model part, then the flags and numbers a draw sets,
     * and near to far inside one material (the same order as before for objects that share everything). On a tile-based GPU, which skips hidden
     * pixels itself, sorting by distance buys nothing, so the state changes are what is worth saving.
     */
    private val materialOrder = Comparator<Surface> { a, b ->
        // 12.2.0 beta 94: every solid surface before every surface with an alpha cut (those run the alpha test, so they are drawn last)
        var c = (if (a.alphaCut > 0f) 1 else 0).compareTo(if (b.alphaCut > 0f) 1 else 0)
        if (c == 0) c = (a.shader?.hashCode() ?: 0).compareTo(b.shader?.hashCode() ?: 0)
        if (c == 0) c = (a.texture?.key?.hashCode() ?: 0).compareTo(b.texture?.key?.hashCode() ?: 0)
        if (c == 0) c = a.part.vbo.compareTo(b.part.vbo)
        if (c == 0) c = (if (a.unlit) 1 else 0).compareTo(if (b.unlit) 1 else 0)
        if (c == 0) c = (if (a.doubleSided) 1 else 0).compareTo(if (b.doubleSided) 1 else 0)
        if (c == 0) c = a.alphaCut.compareTo(b.alphaCut)
        if (c == 0) c = a.reflect.compareTo(b.reflect)
        if (c == 0) c = a.distance.compareTo(b.distance)
        c
    }

    /** Binds the program's material block to its binding point and makes the buffer. False when the block is not there (the phone dropped it). */
    private fun setupMaterialBuffer(prog: Int): Boolean {
        val bi = GLES30.glGetUniformBlockIndex(prog, Scene3dShaders.MATERIAL_BLOCK_NAME)
        if (bi == GLES30.GL_INVALID_INDEX) return false
        GLES30.glUniformBlockBinding(prog, bi, MAT_BINDING)
        if (matUbo == 0) {
            val ids = IntArray(1)
            GLES20.glGenBuffers(1, ids, 0)
            matUbo = ids[0]
            val v = IntArray(1)
            GLES20.glGetIntegerv(GLES30.GL_UNIFORM_BUFFER_OFFSET_ALIGNMENT, v, 0)
            matStride = maxOf(16, v[0])
        }
        matUboOn = matUbo != 0
        return matUboOn
    }

    /** Gives every instanced group of this frame (solid groups and see-through steps) a record of the buffer; neighbours with the same settings share one. */
    private fun assignMaterials() {
        matCount = 0
        val need = (groupCount + transStepCount) * matStride
        var buf = matBytes
        if (buf == null || buf.capacity() < need) {
            var cap = 4096
            while (cap < need) cap = cap shl 1
            buf = ByteBuffer.allocateDirect(cap).order(ByteOrder.nativeOrder())
            matBytes = buf
            matFloats = buf.asFloatBuffer()
        }
        for (i in 0 until groupCount) giveSlot(groups[i])
        for (i in 0 until transStepCount) {
            val g = transSteps[i]
            if (!g.plain) giveSlot(g)
        }
    }

    private fun giveSlot(g: InstGroup) {
        val has = if (g.texture != null) 1f else 0f
        val un = if (g.unlit) 1f else 0f
        if (matCount > 0 && has == mHas && un == mUn && g.alphaCut == mCut && g.reflect == mRef) {
            g.matSlot = matCount - 1
            return
        }
        val fb = matFloats ?: return
        val at = matCount * matStride / 4
        fb.put(at, has)
        fb.put(at + 1, un)
        fb.put(at + 2, g.alphaCut)
        fb.put(at + 3, g.reflect)
        g.matSlot = matCount
        matCount++
        mHas = has; mUn = un; mCut = g.alphaCut; mRef = g.reflect
    }

    /** The records of this frame go to the GPU as a new buffer (the old contents are dropped, so the GPU never waits for the last frame). */
    private fun uploadMaterials() {
        val buf = matBytes ?: return
        if (matCount == 0 || matUbo == 0) return
        GLES20.glBindBuffer(GLES30.GL_UNIFORM_BUFFER, matUbo)
        GLES20.glBufferData(GLES30.GL_UNIFORM_BUFFER, matCount * matStride, buf, GLES30.GL_STREAM_DRAW)
        GLES20.glBindBuffer(GLES30.GL_UNIFORM_BUFFER, 0)
    }

    /** Sets the settings of [g] for the next instanced call: one buffer binding (when the buffer is on), or the four plain uniform calls. */
    private fun setGroupMaterial(g: InstGroup) {
        if (matUboOn) {
            if (g.matSlot == curMatSlot) return
            curMatSlot = g.matSlot
            GLES30.glBindBufferRange(GLES30.GL_UNIFORM_BUFFER, MAT_BINDING, matUbo, g.matSlot * matStride, 16)
            return
        }
        GLES20.glUniform1f(cur.uUnlit, if (g.unlit) 1f else 0f)
        GLES20.glUniform1f(cur.uAlphaCut, g.alphaCut)
        GLES20.glUniform1f(cur.uReflect, g.reflect)
        GLES20.glUniform1f(cur.uHasTex, if (g.texture != null) 1f else 0f)
    }

    /** Throws the instanced programs away (the material buffer gave an error): they are built again, without the block, on the next frame. */
    private fun dropInstPrograms() {
        dropCustomInsts()
        if (instProgram != 0) GLES20.glDeleteProgram(instProgram)
        if (instDepthProgram != 0) GLES20.glDeleteProgram(instDepthProgram)
        if (instVbo != 0) GLES20.glDeleteBuffers(1, intArrayOf(instVbo), 0)
        if (instCutProgram != 0) GLES20.glDeleteProgram(instCutProgram)
        if (instDepthCutProgram != 0) GLES20.glDeleteProgram(instDepthCutProgram)
        instCutProgram = 0; instCutLocs = Locs.NONE; instCutFailed = false   // 12.2.0 beta 94: made again on use
        instDepthCutProgram = 0; instDepthCutLocs = Locs.NONE; instDepthCutFailed = false
        instProgram = 0
        instDepthProgram = 0
        instLocs = Locs.NONE
        instDepthLocs = Locs.NONE
        instVbo = 0
        instCheck = 20
    }

    /** For the report: which models the solid draw calls of this frame come from, and why some are drawn on their own. One frame, now and then. */
    private fun drawSources(useInst: Boolean): String {
        val names = HashMap<Int, String>()
        for (m in models.values) {
            for (p in m.parts) names[p.vbo] = m.key
            m.glued?.let { g -> for (p in g.parts) names[p.vbo] = m.key }
        }
        val calls = HashMap<String, Int>()
        val surfaces = HashMap<String, Int>()
        fun count(part: GpuPart, draws: Int, items: Int) {
            val name = names[part.vbo] ?: "other"
            calls[name] = (calls[name] ?: 0) + draws
            surfaces[name] = (surfaces[name] ?: 0) + items
        }
        var batched = 0
        var alone = 0
        var skinned = 0
        var special = 0
        if (useInst) for (i in 0 until groupCount) {
            val g = groups[i]
            if (g.seenCount > 0) { count(g.part, 1, g.seenCount); batched++ }
        }
        for (s in opaque) {
            if (!s.seen || (useInst && s.inGroup)) continue
            count(s.part, 1, 1)
            if (s.part.skinned) skinned++ else if (s.mirror > 0f || s.shader != null) special++ else alone++
        }
        val top = calls.entries.sortedByDescending { it.value }.take(10)
        return "Solid draw calls (one sample frame): $batched batched, $alone alone, $skinned skinned, $special mirror or shader file; see-through surfaces ${translucent.size}\n" +
            top.joinToString("") { "  ${it.value} calls, ${surfaces[it.key]} surfaces: ${it.key.take(60)}\n" }
    }

    /**
     * Sorts the opaque surfaces that can share one call into groups (same model part, picture and flags; colour, matrices and
     * shininess differ per instance), writes their numbers into one buffer and sends it to the GPU. Within a group the surfaces in view come
     * first, in the order of [opaque] (near ones first), so the main pass draws the first [InstGroup.seenCount] and the shadow pass all of them.
     * Skinned parts and mirror floors are not grouped, and a group of fewer than [InstanceLayout.MIN_GROUP] is not worth it.
     * Returns whether any group exists.
     */
    private fun buildGroups(): Boolean {
        for (g in groups) g.items.clear()
        groupCount = 0
        for (s in opaque) {
            s.inGroup = false
            if (s.part.skinned || s.mirror > 0f || s.matcap || s.scrollU != 0f || s.scrollV != 0f) continue
            // 12.2.0 beta 75: a surface with a shader file joins a group when the file has an instanced program that built; if not, it is drawn on its own as before
            // 12.2.0 beta 94: a surface with an alpha cut needs the instanced program that has the alpha test; without it, it is drawn on its own
            val cutS = s.alphaCut > 0f
            if (cutS && !ensureInstCutProgram()) continue
            val sh = s.shader
            if (sh != null && customInstFor(sh, cutS) == null) continue
            var g: InstGroup? = if (groupCount > 0 && groups[groupCount - 1].matches(s)) groups[groupCount - 1] else null
            if (g == null) for (i in 0 until groupCount) if (groups[i].matches(s)) { g = groups[i]; break }
            if (g == null) {
                if (groupCount < groups.size) g = groups[groupCount].also { it.reset(s) }
                else { g = InstGroup(s.part, s.texture, s.unlit, s.doubleSided, s.alphaCut, s.reflect).also { it.reset(s) }; groups.add(g) }
                groupCount++
            }
            g.items.add(s)
        }
        var w = 0
        for (i in 0 until groupCount) {
            val g = groups[i]
            if (g.items.size < InstanceLayout.MIN_SOLID_GROUP) { g.items.clear(); continue }
            if (i != w) { groups[i] = groups[w]; groups[w] = g }
            w++
        }
        groupCount = w
        instCursor = 0
        if (groupCount == 0) return false
        var need = 0
        for (i in 0 until groupCount) need += groups[i].items.size
        if (instData.size < need * InstanceLayout.FLOATS) instData = FloatArray(maxOf(need * InstanceLayout.FLOATS, instData.size * 2))
        var cursor = 0
        var seenTotal = 0
        for (i in 0 until groupCount) {
            val g = groups[i]
            g.first = cursor
            var n = 0
            val items = g.items
            // in view: first the ones that cast no shadow into the box, then the ones that do
            for (pass in 0..1) {
                for (j in 0 until items.size) {
                    val s = items[j]
                    s.inGroup = true
                    if (!s.seen || s.inSun != (pass == 1)) continue
                    InstanceLayout.write(instData, (cursor + n) * InstanceLayout.FLOATS, s.model, s.normal, s.color, s.emissive, s.specular, s.shininess)
                    n++
                }
                if (pass == 0) g.shadowSkip = n
            }
            g.seenCount = n
            for (j in 0 until items.size) {
                val s = items[j]
                if (s.seen) continue
                InstanceLayout.write(instData, (cursor + n) * InstanceLayout.FLOATS, s.model, s.normal, s.color, s.emissive, s.specular, s.shininess)
                n++
            }
            g.total = n
            cursor += n
            seenTotal += g.seenCount
        }
        instCursor = cursor
        lastInstanced = seenTotal
        lastInstDraws = groupCount
        return true
    }

    /**
     * 12.1.0 beta 14: the see-through surfaces in view, in their far-to-near order, become steps. Neighbours in that order that share a part and
     * settings are one instanced call; the instances of a call are blended in buffer order, so the result is the same as drawing them one by one.
     * A run shorter than [InstanceLayout.MIN_GROUP], a skinned part or a mirror floor is drawn one by one in its place of the order. Returns false
     * (the old drawing is used) when the switch is off, nothing would be instanced, or the steps change between the two ways too often.
     * Appends the instances after the opaque groups in [instData]; the caller uploads the buffer.
     */
    private fun buildTransSteps(): Boolean {
        transStepCount = 0
        if (!BetaPrefs.sceneInstAlpha || translucent.size < InstanceLayout.MIN_GROUP) return false
        var count = 0
        var step: InstGroup? = null
        for (s in translucent) {
            if (!s.seen) continue
            if (s.part.skinned || s.mirror > 0f || s.shader != null || s.alphaCut > 0f || s.matcap || s.scrollU != 0f || s.scrollV != 0f) {
                if (step != null && step.plain) { step.items.add(s); continue }
                step = nextTransStep(count++, s).also { it.plain = true }
                step.items.add(s)
                continue
            }
            if (step != null && !step.plain && step.matches(s)) { step.items.add(s); continue }
            step = nextTransStep(count++, s)
            step.items.add(s)
        }
        // a short run is drawn one by one; count the stretches of instanced steps, each costs a change of program and its numbers
        var blocks = 0
        var instanced = 0
        var inBlock = false
        var surfaces = 0
        for (i in 0 until count) {
            val g = transSteps[i]
            if (!g.plain && g.items.size < InstanceLayout.MIN_GROUP) g.plain = true
            if (g.plain) { inBlock = false; continue }
            if (!inBlock) { blocks++; inBlock = true }
            instanced++
            surfaces += g.items.size
        }
        if (instanced == 0 || blocks > 4) return false
        val need = instCursor + surfaces
        if (instData.size < need * InstanceLayout.FLOATS) instData = instData.copyOf(maxOf(need * InstanceLayout.FLOATS, instData.size * 2))
        var cursor = instCursor
        for (i in 0 until count) {
            val g = transSteps[i]
            if (g.plain) continue
            g.first = cursor
            val items = g.items
            for (j in 0 until items.size) {
                val s = items[j]
                InstanceLayout.write(instData, (cursor + j) * InstanceLayout.FLOATS, s.model, s.normal, s.color, s.emissive, s.specular, s.shininess)
            }
            g.seenCount = items.size
            g.total = items.size
            cursor += items.size
        }
        instCursor = cursor
        transStepCount = count
        lastInstanced += surfaces
        lastInstDraws += instanced
        return true
    }

    /** Step [i] of the see-through steps, made or reused, started for [s] and empty. */
    private fun nextTransStep(i: Int, s: Surface): InstGroup {
        val g: InstGroup
        if (i < transSteps.size) {
            g = transSteps[i]
            g.reset(s)
        } else {
            g = InstGroup(s.part, s.texture, s.unlit, s.doubleSided, s.alphaCut, s.reflect)
            transSteps.add(g)
        }
        return g
    }

    /**
     * The main pass for the see-through steps, far to near. An instanced step uses the instanced program and a step drawn one by one the plain one;
     * the order of the steps is the order of the surfaces, so blending is unchanged. Leaves the plain program in use; returns whether culling is on.
     */
    private fun drawTransSteps(culling: Boolean, state: SceneState, frame: SceneFrame, fx: SceneRender, n: Int, sunMat: FloatArray?, sun: Int, shadowSize: Int): Boolean {
        var c = culling
        var inInst = false
        for (i in 0 until transStepCount) {
            val g = transSteps[i]
            if (g.plain) {
                if (inInst) {
                    instEnd()
                    toMain()
                    resetDrawCache()
                    inInst = false
                }
                val items = g.items
                for (j in 0 until items.size) c = drawTimed(items[j], c)
                continue
            }
            if (!inInst) {
                endCut()
                GLES20.glUseProgram(instProgram)
                cur = instLocs
                setSceneUniforms(instLocs, state, frame, fx, n, sunMat, sun, shadowSize)
                instBegin()
                inInst = true
            }
            c = applyCull(g.doubleSided, c)
            setGroupMaterial(g)
            val tex = g.texture
            if (tex != null) bindTexture(tex, cur.uTex, 1)
            drawGroupTimed(g, g.seenCount)
        }
        if (inInst) {
            instEnd()
            toMain()
            resetDrawCache()
        }
        return c
    }

    /** One buffer for the instances of every group, made new each frame (the old contents are dropped, so the GPU never waits for the last frame's draw). */
    private fun uploadInstances(floats: Int) {
        val bytes = floats * 4
        var buf = instBytes
        if (buf == null || buf.capacity() < bytes) {
            var cap = 4096
            while (cap < bytes) cap = cap shl 1
            buf = ByteBuffer.allocateDirect(cap).order(ByteOrder.nativeOrder())
            instBytes = buf
            instFloats = buf.asFloatBuffer()
        }
        val fb = instFloats!!
        fb.clear()
        fb.put(instData, 0, floats)
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, instVbo)
        GLES20.glBufferData(GLES20.GL_ARRAY_BUFFER, bytes, buf, GLES30.GL_STREAM_DRAW)
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0)
    }

    private fun instBegin() {
        curMatSlot = -1
        unbindVao()
        if (instCheck > 0) GLES20.glGetError()
    }

    /** Leaves the default vertex array bound again. The instance attributes live in the arrays of the parts, not in the default one. */
    private fun instEnd() {
        unbindVao()
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0)
        GLES20.glBindBuffer(GLES20.GL_ELEMENT_ARRAY_BUFFER, 0)
        if (instCheck > 0) {
            val e = GLES20.glGetError()
            if (e != 0) {
                if (matUboOn) {
                    // 12.2.0 beta 60: the material buffer is the newest part, so only it is turned off; the programs are built again without it
                    uboOff = true
                    matUboOn = false
                    uboRetry = true
                    materialBuffer = "turned off after GL error 0x" + Integer.toHexString(e) + ", plain uniforms are used"
                    say("scene: the material buffer gave GL error 0x" + Integer.toHexString(e) + ", plain uniforms are used from now on")
                } else {
                    instFailed = true
                    say("scene: instanced drawing gave GL error 0x" + Integer.toHexString(e) + ", the old drawing is used from now on")
                }
            }
        }
    }

    private fun drawGroup(g: InstGroup, count: Int, from: Int = 0) {
        val p = g.part
        val setup = bindInstVao(p)
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, instVbo)
        val base = (g.first + from) * InstanceLayout.BYTES
        for (k in InstanceLayout.LOCS.indices) {
            GLES20.glVertexAttribPointer(InstanceLayout.LOCS[k], InstanceLayout.SIZES[k], GLES20.GL_FLOAT, false, InstanceLayout.BYTES, base + InstanceLayout.OFFSETS[k] * 4)
        }
        GLES30.glDrawElementsInstanced(GLES20.GL_TRIANGLES, p.count, if (p.wide) GLES20.GL_UNSIGNED_INT else GLES20.GL_UNSIGNED_SHORT, 0, count)
        frameDraws++
        frameInstDraws++
        frameCalls += setup + 2 + InstanceLayout.LOCS.size
    }

    /** The shadow pass for the grouped surfaces (every one of them, in view or not). Leaves the plain shadow program in use. */
    private fun drawInstancedDepth(viewProj: FloatArray, culling: Boolean): Boolean {
        var c = culling
        var active = instDepthProgram
        GLES20.glUseProgram(instDepthProgram)
        GLES20.glUniformMatrix4fv(instDepthLocs.uViewProj, 1, false, viewProj, 0)
        instBegin()
        for (i in 0 until groupCount) {
            val g = groups[i]
            // 12.2.0 beta 94: a group with an alpha cut casts the shadow of its picture (the groups with an alpha cut come last)
            val cut = g.alphaCut > 0f && ensureInstDepthCut()
            val want = if (cut) instDepthCutProgram else instDepthProgram
            if (want != active) {
                GLES20.glUseProgram(want)
                active = want
                GLES20.glUniformMatrix4fv((if (cut) instDepthCutLocs else instDepthLocs).uViewProj, 1, false, viewProj, 0)
            }
            if (cut) {
                val tex = g.texture
                GLES20.glUniform1f(instDepthCutLocs.uAlphaCut, g.alphaCut)
                GLES20.glUniform1f(instDepthCutLocs.uHasTex, if (tex != null) 1f else 0f)
                if (tex != null) bindTexture(tex, instDepthCutLocs.uTex, 1)
            }
            c = applyCull(g.doubleSided, c)
            if (g.total > g.shadowSkip) drawGroup(g, g.total - g.shadowSkip, g.shadowSkip)
        }
        instEnd()
        GLES20.glUseProgram(depthProgram)
        return c
    }

    // ------------------------------------------------------------------ 12.3.0 beta 50: simple shadows and contact shading

    private var flatShadows = false
    private val blobShadows = SceneBlobShadows()
    private val blobs = FloatArray(MAX_BLOBS * 4)
    private var blobCount = 0
    private val occA = FloatArray(16)
    private val occTop = FloatArray(4)
    private val occDist = FloatArray(4)
    private var occCount = 0
    private val noCast = HashSet<String>()
    private var dsUvU = 0f
    private var dsUvV = 0f
    private var dsMatcap = 0f
    private var flatProgram = 0
    private var flatFailed = false
    private var flatLocs = Locs.NONE
    private var uFlatShade = -1
    private val flatMat = FloatArray(16)
    private val flatModel = FloatArray(16)

    /** Empties what the last frame gathered. False when simple shadows and contact shading are all off. */
    private fun beginGrounding(fx: SceneRender, depthBuffer: Boolean): Boolean {
        blobCount = 0
        occCount = 0
        noCast.clear()
        return (depthBuffer && (fx.dropShadow == 1 || fx.dropShadow == 2)) || fx.contact > 0f
    }

    /** The second walk, only for the old collect path: blob places, the four nearest occluders and who casts no flat shadow. */
    private fun gatherGrounding(state: SceneState, fx: SceneRender, frame: SceneFrame, depthBuffer: Boolean) {
        if (!beginGrounding(fx, depthBuffer)) return
        val list: Collection<SceneObject> = state.shown?.visible() ?: state.objects.values
        for (o in list) {
            if (!o.visible) continue
            val gpu = models[o.model] ?: continue
            groundOne(o, gpu, fx, frame.pos, depthBuffer)
        }
    }

    /** 12.3.0 beta 55: one visible object. Its place on the ground is worked out again only when it moves, turns or is scaled. */
    private fun groundOne(o: SceneObject, gpu: GpuModel, fx: SceneRender, cam: FloatArray, depthBuffer: Boolean) {
        val wantBlobs = depthBuffer && fx.dropShadow == 1
        val wantFlat = depthBuffer && fx.dropShadow == 2
        val wantContact = fx.contact > 0f
        val memo = o.memo ?: ObjMemo().also { o.memo = it }
        val foot = memo.footprint(gpu.bounds, o.pos, if (gpu.sprite) 0f else o.rot[1], o.scale)
        val x = foot[0]
        val y0 = foot[1]
        val z = foot[2]
        val r = foot[3]
        val y1 = foot[4]
        val height = y1 - y0
        val off = SceneGrounding.isFlat(foot[5], height, foot[6])
        val casts = !off && o.material.dropShadow != false
        if (wantFlat && (!casts || y1 < fx.shadowFloor)) noCast.add(o.id)
        if (off) return
        val dx = x - cam[0]
        val dz = z - cam[2]
        val dist = dx * dx + dz * dz
        if (wantBlobs && casts && blobCount < MAX_BLOBS && dist < BLOB_DISTANCE * BLOB_DISTANCE) {
            val i = blobCount * 4
            blobs[i] = x; blobs[i + 1] = y0 + 0.02f; blobs[i + 2] = z; blobs[i + 3] = r * 1.15f
            blobCount++
        }
        if (wantContact) {
            var at = occCount
            if (at == 4) {
                at = 0
                for (k in 1 until 4) if (occDist[k] > occDist[at]) at = k
                if (dist >= occDist[at]) return
            } else occCount++
            occDist[at] = dist
            val cap = minOf(r, height * 0.5f)
            occA[at * 4] = x; occA[at * 4 + 1] = y0 + cap; occA[at * 4 + 2] = z; occA[at * 4 + 3] = r
            occTop[at] = y1 - cap
        }
    }

    private fun ensureFlatProgram(): Boolean {
        if (flatProgram != 0) return true
        if (flatFailed) return false
        val p = plainProgramOf(Scene3dShaders.vert(paletteCap()), FLAT_SHADOW_FRAG, "3D flat shadows")
        if (p == 0) { flatFailed = true; say("scene: the flat shadow shader did not build"); return false }
        flatProgram = p
        flatLocs = Locs(p, false)
        uFlatShade = GLES20.glGetUniformLocation(p, "uShade")
        return true
    }

    /**
     * Draws every solid surface once more, squashed onto the floor. The shadow writes depth and is tested with LESS, so two pieces on one
     * spot darken it once. Each casting surface costs one extra draw call.
     */
    private fun drawFlatShadows(toLight: FloatArray, frame: SceneFrame, fx: SceneRender) {
        if (!ensureFlatProgram()) return
        SceneGrounding.planar(Mat4.normalize(toLight.copyOf(3)), fx.shadowFloor + 0.01f, flatMat)
        GLES20.glUseProgram(flatProgram)
        cur = flatLocs
        resetDrawCache()
        GLES20.glUniformMatrix4fv(cur.uViewProj, 1, false, frame.viewProj, 0)
        GLES20.glUniform1i(cur.uTex, 1)
        GLES20.glUniform1f(uFlatShade, fx.dropShadowStrength)
        GLES20.glEnable(GLES20.GL_BLEND)
        GLES20.glBlendFunc(GLES20.GL_ONE, GLES20.GL_ONE_MINUS_SRC_ALPHA)
        GLES20.glDepthFunc(GLES20.GL_LESS)
        GLES20.glEnable(GLES20.GL_POLYGON_OFFSET_FILL)
        GLES20.glPolygonOffset(-1f, -2f)
        var c = false
        for (s in opaque) {
            if (!s.seen || s.mirror > 0f) continue
            val owner = s.owner
            if (owner != null && owner in noCast) continue
            val model = s.model
            val two = s.doubleSided
            android.opengl.Matrix.multiplyMM(flatModel, 0, flatMat, 0, model, 0)
            s.model = flatModel
            s.doubleSided = true   // squashing turns some faces round
            c = drawSurface(s, c)
            s.model = model
            s.doubleSided = two
        }
        GLES20.glDisable(GLES20.GL_POLYGON_OFFSET_FILL)
        GLES20.glDepthFunc(GLES20.GL_LEQUAL)
        GLES20.glDisable(GLES20.GL_BLEND)
    }

    /** 12.3.0 beta 49: this frame's time of day, null when the scene has none. */
    private var dayNow: DayNight.Moment? = null
    private val dayAmbient = FloatArray(3)

    private fun ambientOf(state: SceneState): FloatArray {
        val day = dayNow ?: return state.ambient
        for (k in 0 until 3) dayAmbient[k] = state.ambient[k] * day.ambientTint[k]
        return dayAmbient
    }

    /** The fog as it is drawn: its colour follows the sky with a time of day, or when the scene asks for it. */
    private fun fogOf(state: SceneState, fx: SceneRender): SceneFog? {
        val fog = state.fog ?: return null
        if (dayNow == null && !(fx.fogSky && fx.skybox)) return fog
        return fog.copy(color = floatArrayOf(fx.skyHorizon[0], fx.skyHorizon[1], fx.skyHorizon[2]))
    }

    /** Clip space depth from which the fog hides four fifths of a surface. */
    private fun solidFogZ(fog: SceneFog?, camera: SceneCamera): Float {
        if (fog == null) return Scene3dBloom.SKY_Z
        var d = Float.MAX_VALUE
        if (fog.density > 0f) d = when (fog.mode) {
            0 -> 1.269f / fog.density
            1 -> 1.609f / fog.density
            else -> fog.start + 0.8f * (fog.end - fog.start)
        }
        if (fog.height > 0f) {
            val atEye = kotlin.math.exp(((fog.heightBase - camera.pos[1]) * fog.heightFalloff).coerceIn(-20f, 20f))
            d = minOf(d, 1.609f / (fog.height * atEye))
        }
        val near = camera.near
        val far = camera.far
        if (d >= far || far <= near) return Scene3dBloom.SKY_Z
        val depth = far / (far - near) * (1f - near / maxOf(d, near))
        return (depth * 2f - 1f).coerceIn(-1f, Scene3dBloom.SKY_Z)
    }

    /** Fog, height fog, tonemap, exposure and the 12.3.0 beta 49 style numbers of one program. */
    private fun setFog(l: Locs, state: SceneState, fx: SceneRender) {
        val fog = fogOf(state, fx)
        GLES20.glUniform4f(l.uFog, fog?.color?.get(0) ?: 0f, fog?.color?.get(1) ?: 0f, fog?.color?.get(2) ?: 0f, fog?.density ?: 0f)
        val fogMode = (fog?.mode ?: 0) + (if (fog?.vertex == true) 10 else 0)
        GLES20.glUniform4f(l.uFogP, fogMode.toFloat(), fog?.start ?: 0f, if (fog != null) 1f / (fog.end - fog.start).coerceAtLeast(0.1f) else 0f, fx.tonemap.toFloat())
        GLES20.glUniform4f(l.uFogH, fog?.height ?: 0f, fog?.heightBase ?: 0f, fog?.heightFalloff ?: 0f, fx.exposure - 1f)
        // 12.3.0 beta 51: ground mist drifts, so a scene with it is drawn every frame
        val mist = fog?.mist ?: 0f
        if (mist > 0f) customMoving = true
        val seconds = SceneClock.nowNs() / 1e9
        GLES20.glUniform4f(l.uKbMist, mist, fog?.heightBase ?: 0f, ((seconds * 0.45) % (2.0 * Math.PI)).toFloat(), ((seconds * 0.3) % (2.0 * Math.PI)).toFloat())
        GLES20.glUniform1f(l.uKbEdge, fx.edgeShine)
        GLES20.glUniform2f(l.uOccN, occCount.toFloat(), fx.contact * 0.8f)
        if (occCount > 0) {
            GLES20.glUniform4fv(l.uOccA, 4, occA, 0)
            GLES20.glUniform1fv(l.uOccTop, 4, occTop, 0)
        }
        val sun = state.lights.firstOrNull { it.directional }
        // Gouraud (3) has no highlight: what is still lit per pixel (back faces, shader files) is lit as Lambert
        val style = if (fx.lighting == 3) 1 else fx.lighting
        GLES20.glUniform4f(l.uFx, style.toFloat(), fx.rim, if (fx.shadowFilter == 2) 1f else 0f, if (sun != null) fx.fogSun else 0f)
        if (sun != null) {
            val d = Mat4.normalize((dayNow?.sunDir ?: sun.vector).copyOf(3))
            val t = dayNow?.sunTint
            GLES20.glUniform3f(l.uSunDir, d[0], d[1], d[2])
            GLES20.glUniform3f(l.uSunCol, minOf(sun.color[0] * (t?.get(0) ?: 1f), 1f), minOf(sun.color[1] * (t?.get(1) ?: 1f), 1f), minOf(sun.color[2] * (t?.get(2) ?: 1f), 1f))
        }
    }

    /** The scene-wide numbers of a program of the main pass (the same ones the plain program gets, with the shadow and ambient occlusion state as the solid objects are drawn). */
    private fun setSceneUniforms(l: Locs, state: SceneState, frame: SceneFrame, fx: SceneRender, n: Int, sunMat: FloatArray?, sun: Int, shadowSize: Int, aoOn: Boolean = true) {
        GLES20.glUniform1i(l.uTex, 1)
        GLES20.glUniformMatrix4fv(l.uViewProj, 1, false, frame.viewProj, 0)
        GLES20.glUniform3fv(l.uCamPos, 1, frame.pos, 0)
        GLES20.glUniform3fv(l.uAmbient, 1, ambientOf(state), 0)
        setFog(l, state, fx)
        GLES20.glUniform4fv(l.uLightPos, Scene3dShaders.MAX_LIGHTS, lightPos, 0)
        GLES20.glUniform4fv(l.uLightCol, Scene3dShaders.MAX_LIGHTS, lightCol, 0)
        GLES20.glUniform1f(l.uLightCount, n.toFloat())
        GLES20.glUniform1f(l.uGi, if (fx.gi) 1f else 0f)
        GLES20.glUniform3f(l.uSky, fx.sky[0], fx.sky[1], fx.sky[2])
        GLES20.glUniform3f(l.uGround, fx.ground[0], fx.ground[1], fx.ground[2])
        GLES20.glUniform1i(l.uShadowMap, ShadowTarget.UNIT)
        if (sunMat != null) {
            GLES20.glUniformMatrix4fv(l.uShadowMat, 1, false, sunMat, 0)
            GLES20.glUniform4f(l.uShadow, fx.shadowStrength, fx.shadowTexel(shadowSize), sun.toFloat(), 4f * fx.shadowArea / shadowSize)
            GLES20.glUniform1f(l.uShadowOff, 4f * fx.shadowArea / shadowSize)   // 12.2.0 beta 94: the vertex shader works the coordinate out
        } else {
            GLES20.glUniform4f(l.uShadow, 0f, 0f, -1f, 0f)
            GLES20.glUniform1f(l.uShadowOff, 0f)
        }
        if (fx.ao && aoOn) GLES20.glUniform3f(l.uAo, fx.aoStrength, fx.aoGround, fx.aoHeight) else GLES20.glUniform3f(l.uAo, 0f, 0f, 1f)
    }

    /**
     * The main pass for the grouped surfaces that are in view. Leaves the plain program in use; returns whether culling is on.
     * 12.2.0 beta 94: [cutPass] false draws the groups without an alpha cut (the program without the alpha test), true the ones with it.
     */
    private fun drawInstancedMain(culling: Boolean, state: SceneState, frame: SceneFrame, fx: SceneRender, n: Int, sunMat: FloatArray?, sun: Int, shadowSize: Int, cutPass: Boolean): Boolean {
        var any = false
        for (i in 0 until groupCount) {
            val g = groups[i]
            if (g.seenCount > 0 && (g.alphaCut > 0f) == cutPass) { any = true; break }
        }
        if (!any) return culling
        cutActive = false
        var c = culling
        val baseProg = if (cutPass) instCutProgram else instProgram
        val baseLocs = if (cutPass) instCutLocs else instLocs
        GLES20.glUseProgram(baseProg)
        cur = baseLocs
        setSceneUniforms(baseLocs, state, frame, fx, n, sunMat, sun, shadowSize)
        instBegin()
        var active = baseProg
        for (i in 0 until groupCount) {
            val g = groups[i]
            if (g.seenCount == 0 || (g.alphaCut > 0f) != cutPass) continue
            // 12.2.0 beta 75: a group with a shader file uses that file's instanced program; the others the built-in one
            val gs = g.shader
            val ci = if (gs != null) customInstFor(gs, cutPass) else null
            val want = ci?.program ?: baseProg
            if (want != active) {
                GLES20.glUseProgram(want)
                active = want
                cur = ci?.locs ?: baseLocs
                if (ci != null) {
                    setSceneUniforms(ci.locs, state, frame, fx, n, sunMat, sun, shadowSize)
                    GLES20.glUniform1f(ci.locs.uTime, customTime())
                }
            }
            if (ci != null) {
                if (ci.animated) customMoving = true
                bindCustomPictures(ci.locs, g.normalMap, g.envMap, g.ormMap, g.emissiveMap)
            }
            c = applyCull(g.doubleSided, c)
            setGroupMaterial(g)
            val tex = g.texture
            if (tex != null) bindTexture(tex, cur.uTex, 1)
            drawGroupTimed(g, g.seenCount)
        }
        instEnd()
        GLES20.glUseProgram(program)
        cur = mainLocs
        return c
    }

    /**
     * 12.1.0 beta 66: [drawSurface] with the object's cost counted (see ObjectProfile). One flag check when the Studio's profiler is off.
     */
    private fun drawTimed(s: Surface, culling: Boolean): Boolean {
        if (!ObjectProfile.on) return drawSurface(s, culling)
        val t0 = System.nanoTime()
        val c = drawSurface(s, culling)
        if (ObjectProfile.sync) GLES20.glFinish()
        ObjectProfile.add(s.owner ?: "?", System.nanoTime() - t0, s.part.count / 3, 1)
        return c
    }

    /** [drawGroup] with the cost counted: the call's time is shared in equal parts by the objects drawn in it. */
    private fun drawGroupTimed(g: InstGroup, count: Int) {
        if (!ObjectProfile.on) { drawGroup(g, count); return }
        val t0 = System.nanoTime()
        drawGroup(g, count)
        if (ObjectProfile.sync) GLES20.glFinish()
        val dt = System.nanoTime() - t0
        val items = g.items
        var n = 0
        for (j in 0 until items.size) if (items[j].seen) n++
        if (n == 0) return
        val share = dt / n
        val tris = g.part.count / 3
        for (j in 0 until items.size) {
            val item = items[j]
            if (item.seen) ObjectProfile.add(item.owner ?: "?", share, tris, 0, true)
        }
    }

    /** Draws one surface; returns whether back-face culling is on afterwards. */
    // ------------------------------------------------------------------ 12.1.0 beta 12 -> 13: drawSurface skips what the last surface already set
    // What the GL state holds after the last drawSurface call of a run of calls (one program). A run starts at resetDrawCache() or when
    // `cur` is another program; the first surface of a run sets everything, the next ones only what differs.
    private var dsLocs: Locs? = null
    private var dsOn = true
    private var dsEm0 = Float.NaN
    private var dsEm1 = Float.NaN
    private var dsEm2 = Float.NaN
    private var dsSpec0 = Float.NaN
    private var dsSpec1 = Float.NaN
    private var dsUnlit = Float.NaN
    private var dsAlphaCut = Float.NaN
    private var dsReflect = Float.NaN
    private var dsHasTex = Float.NaN
    private var dsSkin = Float.NaN
    private var dsVbo = -1
    private var dsStride = -1
    private var dsAttrSkin = -1
    private var dsIbo = -1
    // 12.1.0 beta 40: the picture bound to unit 1 by the last surface of this run (the same one is not bound again)
    private var dsTex: GlTexSpec? = null

    /** Call before a run of drawSurface calls, and after anything else touched the program, buffers or attributes. */
    private fun resetDrawCache() {
        dsLocs = null
        unbindVao()
    }

    // 12.2.0 beta 95: on OpenGL ES 3.0 the buffers and attributes of a part are kept in a vertex array object, made the first time it is drawn
    private val vaos = HashMap<Long, Int>()
    private var boundVao = 0
    /** The vertex arrays of parts drawn with instancing: the mesh and the index buffer stay in them, only the instance pointers change. */
    private val instVaos = HashMap<Long, Int>()

    /** Binds the instancing vertex array of [p], made the first time. Returns how many GL calls it took. */
    private fun bindInstVao(p: GpuPart): Int {
        val key = (p.vbo.toLong() shl 32) or p.ibo.toLong()
        val have = instVaos[key]
        if (have != null) {
            GLES30.glBindVertexArray(have)
            boundVao = have
            return 1
        }
        val id = IntArray(1)
        GLES30.glGenVertexArrays(1, id, 0)
        GLES30.glBindVertexArray(id[0])
        boundVao = id[0]
        instVaos[key] = id[0]
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, p.vbo)
        GLES20.glEnableVertexAttribArray(0)
        GLES20.glVertexAttribPointer(0, 3, GLES20.GL_FLOAT, false, p.stride, 0)
        GLES20.glEnableVertexAttribArray(1)
        GLES20.glVertexAttribPointer(1, 4, GLES20.GL_BYTE, true, p.stride, 12)
        GLES20.glEnableVertexAttribArray(2)
        GLES20.glVertexAttribPointer(2, 2, p.uvType, p.shortUv, p.stride, VertexPack.UV_OFFSET)
        GLES20.glBindBuffer(GLES20.GL_ELEMENT_ARRAY_BUFFER, p.ibo)
        for (k in InstanceLayout.LOCS.indices) {
            GLES20.glEnableVertexAttribArray(InstanceLayout.LOCS[k])
            GLES30.glVertexAttribDivisor(InstanceLayout.LOCS[k], 1)
        }
        return 10 + 2 * InstanceLayout.LOCS.size
    }

    /**
     * Back to the default vertex array. Every path that sets attributes or an index buffer itself must call this first, or it would write into
     * the array of the last part drawn.
     */
    private fun unbindVao() {
        if (boundVao == 0) return
        GLES30.glBindVertexArray(0)
        boundVao = 0
        dsVbo = -1
        dsIbo = -1
    }

    private fun bindVao(p: GpuPart, skin: Boolean): Int {
        val key = (p.vbo.toLong() shl 32) or (p.ibo.toLong() shl 1) or (if (skin) 1L else 0L)
        val have = vaos[key]
        if (have != null) {
            if (have == boundVao) return 0
            GLES30.glBindVertexArray(have)
            boundVao = have
            return 1
        }
        val id = IntArray(1)
        GLES30.glGenVertexArrays(1, id, 0)
        GLES30.glBindVertexArray(id[0])
        boundVao = id[0]
        vaos[key] = id[0]
        val stride = p.stride
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, p.vbo)
        GLES20.glEnableVertexAttribArray(0)
        GLES20.glVertexAttribPointer(0, 3, GLES20.GL_FLOAT, false, stride, 0)
        GLES20.glEnableVertexAttribArray(1)
        GLES20.glVertexAttribPointer(1, 4, GLES20.GL_BYTE, true, stride, 12)
        GLES20.glEnableVertexAttribArray(2)
        GLES20.glVertexAttribPointer(2, 2, p.uvType, p.shortUv, stride, VertexPack.UV_OFFSET)
        if (skin) {
            GLES20.glEnableVertexAttribArray(3)
            GLES20.glVertexAttribPointer(3, 4, GLES20.GL_FLOAT, false, stride, p.jointsAt)
            GLES20.glEnableVertexAttribArray(4)
            GLES20.glVertexAttribPointer(4, 4, GLES20.GL_FLOAT, false, stride, p.jointsAt + 16)
        }
        GLES20.glBindBuffer(GLES20.GL_ELEMENT_ARRAY_BUFFER, p.ibo)
        return 12
    }

    /** The buffers of [m] are about to be deleted, and GL gives their numbers out again: the arrays that point at them go first. */
    private fun dropVaos(gone: Set<Int>) {
        if (vaos.isEmpty() && instVaos.isEmpty()) return
        unbindVao()
        for (map in arrayOf(vaos, instVaos)) {
            val it = map.entries.iterator()
            while (it.hasNext()) {
                val e = it.next()
                if ((e.key ushr 32).toInt() in gone) {
                    GLES30.glDeleteVertexArrays(1, intArrayOf(e.value), 0)
                    it.remove()
                }
            }
        }
    }

    private fun drawSurface(s: Surface, culling: Boolean): Boolean {
        // 12.2.0 beta 11: a surface whose material names a shader file is drawn with that file's program (not in the shadow pass: `cur` is the depth program there)
        val shaderFile = s.shader
        val onMain = cur === mainLocs || cur === cutLocs
        val wantCut = s.alphaCut > 0f
        if (shaderFile != null && onMain) {
            val cp = if (wantCut) customCutFor(shaderFile) else customFor(shaderFile)
            if (cp != null) return drawCustom(s, cp, culling)
        }
        // 12.2.0 beta 94: a surface with an alpha cut is drawn with the program that has the alpha test, every other one with the program that has not
        if (onMain && wantCut != cutActive) useCut(wantCut)
        val cull = applyCull(s.doubleSided, culling)
        if (dsLocs !== cur || !dsOn) {
            dsLocs = cur
            dsEm0 = Float.NaN; dsEm1 = Float.NaN; dsEm2 = Float.NaN
            dsSpec0 = Float.NaN; dsSpec1 = Float.NaN
            dsUnlit = Float.NaN; dsAlphaCut = Float.NaN; dsReflect = Float.NaN; dsHasTex = Float.NaN; dsSkin = Float.NaN
            dsVbo = -1; dsStride = -1; dsAttrSkin = -1; dsIbo = -1; dsTex = null
            dsUvU = Float.NaN; dsUvV = Float.NaN; dsMatcap = Float.NaN
        }
        var uvU = 0f
        var uvV = 0f
        if (s.scrollU != 0f || s.scrollV != 0f) {
            val seconds = SceneClock.nowNs() / 1e9
            uvU = ((seconds * s.scrollU) % 1.0).toFloat()
            uvV = ((seconds * s.scrollV) % 1.0).toFloat()
            customMoving = true
        }
        if (uvU != dsUvU || uvV != dsUvV) { GLES20.glUniform2f(cur.uUvOff, uvU, uvV); dsUvU = uvU; dsUvV = uvV }
        val matcap = if (s.matcap) 1f else 0f
        if (matcap != dsMatcap) { GLES20.glUniform1f(cur.uMatcap, matcap); dsMatcap = matcap }
        var calls = 1   // the draw itself
        // the matrices and the colour differ for almost every surface: always sent
        GLES20.glUniformMatrix4fv(cur.uModel, 1, false, s.model, 0)
        GLES20.glUniformMatrix3fv(cur.uNormalMat, 1, false, s.normal, 0)
        GLES20.glUniform4fv(cur.uColor, 1, s.color, 0)
        calls += 3
        val em = s.emissive
        if (em[0] != dsEm0 || em[1] != dsEm1 || em[2] != dsEm2) {
            GLES20.glUniform3fv(cur.uEmissive, 1, em, 0)
            dsEm0 = em[0]; dsEm1 = em[1]; dsEm2 = em[2]
            calls++
        }
        if (s.specular != dsSpec0 || s.shininess != dsSpec1) {
            GLES20.glUniform2f(cur.uSpec, s.specular, s.shininess)
            dsSpec0 = s.specular; dsSpec1 = s.shininess
            calls++
        }
        val unlit = if (s.unlit) 1f else 0f
        if (unlit != dsUnlit) { GLES20.glUniform1f(cur.uUnlit, unlit); dsUnlit = unlit; calls++ }
        if (s.alphaCut != dsAlphaCut) { GLES20.glUniform1f(cur.uAlphaCut, s.alphaCut); dsAlphaCut = s.alphaCut; calls++ }
        if (s.reflect != dsReflect) { GLES20.glUniform1f(cur.uReflect, s.reflect); dsReflect = s.reflect; calls++ }
        val tex = s.texture
        val hasTex = if (tex != null) 1f else 0f
        if (hasTex != dsHasTex) { GLES20.glUniform1f(cur.uHasTex, hasTex); dsHasTex = hasTex; calls++ }
        if (tex != null && (tex !== dsTex || !dsOn)) {
            bindTexture(tex, cur.uTex, 1)
            dsTex = tex
            calls++
        }
        val p = s.part
        val rows = s.rows
        val skin = p.skinned && rows != null
        val skinF = if (skin) 1f else 0f
        if (skinF != dsSkin) { GLES20.glUniform1f(cur.uSkin, skinF); dsSkin = skinF; calls++ }
        if (skin) { GLES20.glUniform4fv(cur.uPal, rows!!.size / 4, rows, 0); calls++ }
        val stride = p.stride
        if (glVersion() >= 3) {
            calls += bindVao(p, skin)
        } else {
        if (p.vbo != dsVbo || stride != dsStride) {
            GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, p.vbo)
            GLES20.glEnableVertexAttribArray(0)
            GLES20.glVertexAttribPointer(0, 3, GLES20.GL_FLOAT, false, stride, 0)
            GLES20.glEnableVertexAttribArray(1)
            GLES20.glVertexAttribPointer(1, 4, GLES20.GL_BYTE, true, stride, 12)
            GLES20.glEnableVertexAttribArray(2)
            GLES20.glVertexAttribPointer(2, 2, p.uvType, p.shortUv, stride, VertexPack.UV_OFFSET)
            dsVbo = p.vbo; dsStride = stride
            dsAttrSkin = -1   // the pointers of attributes 3 and 4 belong to the buffer that was bound when they were set
            calls += 7
        }
        val attrSkin = if (skin) 1 else 0
        if (attrSkin != dsAttrSkin) {
            if (skin) {
                GLES20.glEnableVertexAttribArray(3)
                GLES20.glVertexAttribPointer(3, 4, GLES20.GL_FLOAT, false, stride, p.jointsAt)
                GLES20.glEnableVertexAttribArray(4)
                GLES20.glVertexAttribPointer(4, 4, GLES20.GL_FLOAT, false, stride, p.jointsAt + 16)
                calls += 4
            } else {
                GLES20.glDisableVertexAttribArray(3)
                GLES20.glDisableVertexAttribArray(4)
                calls += 2
            }
            dsAttrSkin = attrSkin
        }
        if (p.ibo != dsIbo) {
            GLES20.glBindBuffer(GLES20.GL_ELEMENT_ARRAY_BUFFER, p.ibo)
            dsIbo = p.ibo
            calls++
        }
        }
        GLES20.glDrawElements(GLES20.GL_TRIANGLES, p.count, if (p.wide) GLES20.GL_UNSIGNED_INT else GLES20.GL_UNSIGNED_SHORT, 0)
        frameDraws++
        frameCalls += calls
        return cull
    }
}

/** 12.1.0 beta 22: what the 3D program was really built with (set when the program is built), for the report. */
internal object SceneShaderApplied {
    @Volatile @JvmField var fastShadow: Boolean? = null
    @Volatile @JvmField var lights = 0
    @Volatile @JvmField var variant = ""
    @Volatile @JvmField var gouraud = false

    fun line(): String? {
        val f = fastShadow ?: return null
        return "3D scene shader: sun shadows ${if (f) "one read (fast)" else "nine reads"}, up to $lights lights" + (if (gouraud) ", Gouraud" else "") + (if (variant.isNotEmpty()) ", test variant: $variant" else "")
    }
}

/** 12.1.0 beta 67: the sky. A triangle that covers the screen; the fragment shader turns each pixel into a view direction. */
private const val SKY_VERT = """
attribute vec2 aPos;
varying vec2 vNdc;
void main() {
    vNdc = aPos;
    gl_Position = vec4(aPos, 1.0, 1.0);
}
"""

private const val SKY_FRAG = """
#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif
uniform mat4 uInvVP;
uniform vec3 uCam;
uniform vec3 uTop;
uniform vec3 uHorizon;
uniform vec3 uBottom;
uniform vec4 uSun;
uniform vec3 uSunCol;
varying vec2 vNdc;
void main() {
    vec4 p = uInvVP * vec4(vNdc, 1.0, 1.0);
    vec3 dir = normalize(p.xyz / p.w - uCam);
    float h = dir.y;
    vec3 col;
    if (h >= 0.0) col = mix(uHorizon, uTop, sqrt(clamp(h, 0.0, 1.0)));
    else col = mix(uHorizon, uBottom, pow(clamp(-h, 0.0, 1.0), 0.4));
    if (uSun.w > 0.5) {
        float s = max(dot(dir, uSun.xyz), 0.0);
        float s2 = s * s;
        col += uSunCol * (pow(s, 900.0) * 2.0 + pow(s, 24.0) * 0.18 + s2 * s2 * 0.05);
    }
    gl_FragColor = vec4(col, 1.0);
}
"""
