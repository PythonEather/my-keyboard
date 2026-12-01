package com.expressive.keyboard

import android.opengl.GLES20
import java.nio.ByteBuffer
import java.nio.ByteOrder

/*
 * Draws the scene of the built-in 3D engine inside a GL layer, on the layer's GL thread (see GlRenderer in GlLayer.kt).
 * The objects are drawn into the SAME framebuffer and depth buffer as the layer's own shader, after it. That is how a mesh
 * and a raycaster/raymarcher share depth: the background shader can write gl_FragDepth, and the objects are hidden behind it.
 * The code that decides what a scene means (models, lights, patches, camera) is in Scene3dCore/Models/State.kt and is unit-tested.
 */
internal object Scene3dShaders {
    const val MAX_LIGHTS = 8

    /**
     * The vertex shader. A skinned part is moved by up to 4 joint matrices before the object's own matrix: [palette] is how many joints
     * the phone's vertex shader can hold (3 rows of a vec4 each), 0 for none. [uSkin] is 0 for plain parts, which do not use the joints.
     */
    fun vert(palette: Int): String {
        val skin = palette > 0
        val sb = StringBuilder()
        sb.append("attribute vec3 aPos;\nattribute vec3 aNormal;\nattribute vec2 aUv;\n")
        if (skin) sb.append("attribute vec4 aJoints;\nattribute vec4 aWeights;\nuniform float uSkin;\nuniform vec4 uPal[").append(palette * 3).append("];\n")
        sb.append("uniform mat4 uViewProj;\nuniform mat4 uModel;\nuniform mat3 uNormalMat;\nvarying vec3 vWorld;\nvarying vec3 vNormal;\nvarying vec2 vUv;\nvoid main() {\n")
        sb.append("  vec4 lp = vec4(aPos, 1.0);\n  vec3 ln = aNormal;\n")
        if (skin) sb.append(
            "  if (uSkin > 0.5) {\n" +
                "    vec3 sp = vec3(0.0);\n    vec3 sn = vec3(0.0);\n" +
                "    for (int k = 0; k < 4; k++) {\n" +
                "      float wt = aWeights[k];\n" +
                "      if (wt > 0.0) {\n" +
                "        int j = int(aJoints[k] + 0.5) * 3;\n" +
                "        vec4 r0 = uPal[j];\n        vec4 r1 = uPal[j + 1];\n        vec4 r2 = uPal[j + 2];\n" +
                "        sp += wt * vec3(dot(r0, lp), dot(r1, lp), dot(r2, lp));\n" +
                "        sn += wt * vec3(dot(r0.xyz, ln), dot(r1.xyz, ln), dot(r2.xyz, ln));\n" +
                "      }\n    }\n" +
                "    lp = vec4(sp, 1.0);\n    ln = sn;\n  }\n"
        )
        sb.append("  vec4 w = uModel * lp;\n  vWorld = w.xyz;\n  vNormal = uNormalMat * ln;\n  vUv = aUv;\n  gl_Position = uViewProj * w;\n}\n")
        return sb.toString()
    }

    /** The shadow pass: the depth of the surface, packed into the four colour channels. */
    const val DEPTH_FRAG = """
#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif
void main() {
  vec4 e = fract(gl_FragCoord.z * vec4(1.0, 255.0, 65025.0, 16581375.0));
  e -= e.yzww * vec4(1.0 / 255.0, 1.0 / 255.0, 1.0 / 255.0, 0.0);
  gl_FragColor = e;
}
"""

    const val FRAG = """
#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif
#define MAXL 8
varying vec3 vWorld;
varying vec3 vNormal;
varying vec2 vUv;
uniform vec3 uCamPos;
uniform vec3 uAmbient;
uniform vec4 uFog;
uniform vec4 uLightPos[MAXL];
uniform vec4 uLightCol[MAXL];
uniform float uLightCount;
uniform vec4 uColor;
uniform vec3 uEmissive;
uniform vec2 uSpec;
uniform float uHasTex;
uniform float uUnlit;
uniform float uAlphaCut;
uniform sampler2D uTex;
uniform float uGi;
uniform vec3 uSky;
uniform vec3 uGround;
uniform float uReflect;
uniform mat4 uShadowMat;
uniform sampler2D uShadowMap;
uniform vec4 uShadow; // strength, texel, light index (-1: off), offset
uniform vec3 uAo; // strength, ground height, fade height
float sunShadow(vec3 N) {
  vec3 p = (uShadowMat * vec4(vWorld + N * uShadow.w, 1.0)).xyz * 0.5 + 0.5;
  if (p.x <= 0.0 || p.x >= 1.0 || p.y <= 0.0 || p.y >= 1.0 || p.z >= 1.0) return 1.0;
  float dark = 0.0;
  for (int x = -1; x <= 1; x++) {
    for (int y = -1; y <= 1; y++) {
      vec4 t = texture2D(uShadowMap, p.xy + vec2(float(x), float(y)) * uShadow.y);
      float d = dot(t, vec4(1.0, 1.0 / 255.0, 1.0 / 65025.0, 1.0 / 16581375.0));
      if (p.z - 0.0015 > d) dark += 1.0;
    }
  }
  return 1.0 - uShadow.x * dark / 9.0;
}
void main() {
  vec4 base = uColor;
  if (uHasTex > 0.5) {
    vec4 t = texture2D(uTex, vUv);
    if (t.a > 0.001) t.rgb = t.rgb / t.a;
    base *= t;
  }
  if (base.a < uAlphaCut) discard;
  vec3 N = normalize(vNormal);
  if (!gl_FrontFacing) N = -N;
  vec3 V = normalize(uCamPos - vWorld);
  vec3 col;
  if (uUnlit > 0.5) {
    col = base.rgb;
  } else {
    vec3 lit = uAmbient;
    if (uGi > 0.5) lit += mix(uGround, uSky, N.y * 0.5 + 0.5);
    // ambient occlusion by height: less ambient light close to the ground
    lit *= 1.0 - uAo.x * (1.0 - clamp((vWorld.y - uAo.y) / uAo.z, 0.0, 1.0));
    vec3 spec = vec3(0.0);
    for (int i = 0; i < MAXL; i++) {
      if (float(i) >= uLightCount) break;
      vec3 L;
      float att = 1.0;
      if (uLightPos[i].w < 0.5) {
        L = normalize(uLightPos[i].xyz);
      } else {
        vec3 d = uLightPos[i].xyz - vWorld;
        float dist = length(d);
        L = d / max(dist, 0.0001);
        float r = uLightCol[i].w;
        if (r > 0.0) {
          float x = clamp(1.0 - (dist * dist) / (r * r), 0.0, 1.0);
          att = x * x;
        } else {
          att = 1.0 / (1.0 + dist * dist);
        }
      }
      if (abs(float(i) - uShadow.z) < 0.5) att *= sunShadow(N);
      float nl = max(dot(N, L), 0.0);
      lit += uLightCol[i].rgb * (nl * att);
      if (nl > 0.0) {
        vec3 H = normalize(L + V);
        spec += uLightCol[i].rgb * (pow(max(dot(N, H), 0.0), uSpec.y) * uSpec.x * att);
      }
    }
    col = base.rgb * lit + spec;
  }
  if (uReflect > 0.0 && uUnlit < 0.5) {
    vec3 env = mix(uGround, uSky, smoothstep(-0.2, 0.4, reflect(-V, N).y)) * 1.6;
    float edge = pow(1.0 - max(dot(N, V), 0.0), 3.0);
    col = mix(col, env, uReflect * (0.35 + 0.65 * edge));
  }
  col += uEmissive;
  float camDist = length(uCamPos - vWorld);
  float fogK = exp(-uFog.a * uFog.a * camDist * camDist);
  col = mix(uFog.rgb, col, fogK);
  gl_FragColor = vec4(col * base.a, base.a);
}
"""
}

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
    val uShadowMap = if (depthOnly) -1 else u("uShadowMap")
    val uShadow = if (depthOnly) -1 else u("uShadow")
    val uAo = if (depthOnly) -1 else u("uAo")

    companion object {
        /** No program: every location is -1, and a call with -1 does nothing. */
        val NONE = Locs(0, true)
    }
}

/** Shared by every surface that has no colour or emissive of its own; never changed in place. */
private val WHITE = floatArrayOf(1f, 1f, 1f, 1f)
private val NO_EMISSIVE = floatArrayOf(0f, 0f, 0f)

internal class Scene3dRenderer(
    /** Bytes of a file of the plugin (a model, its .mtl, its pictures), or null. */
    private val readFile: (String) -> ByteArray?,
    /** Changes whenever the file changes (the plugin was updated), so a model is loaded again. */
    private val stampOf: (String) -> Int,
    /** Reports an error to the mod's Script log (the host shows it once). */
    private val report: (String) -> Unit,
    private val glVersion: () -> Int,
    private val uintOk: () -> Boolean,
    /** Binds the picture of a texture spec to [unit] and points the sampler at [loc] with it. */
    private val bindTexture: (GlTexSpec, Int, Int) -> Unit
) {
    private class GpuPart(val vbo: Int, val ibo: Int, val count: Int, val wide: Boolean, val material: ModelMaterial?, val texture: GlTexSpec?, val skinned: Boolean)

    /** [skeleton] is set when the GPU moves the model's skinned parts (null: it has none, or it is drawn in its rest pose). */
    private class GpuModel(val key: String, val parts: List<GpuPart>, val skeleton: Skeleton?, val clips: Map<String, AnimClip>, val bounds: FloatArray)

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
        var mirror: Float
    )

    private val quality = AutoQuality()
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
    /** The uniform locations of the program in use (the shadow pass swaps them for its own). */
    private var cur = Locs.NONE

    // reused every frame (12.1.0): the lists, the surfaces and the light arrays are not made again
    private val opaque = ArrayList<Surface>()
    private val translucent = ArrayList<Surface>()
    private val resolvedMap = HashMap<String, GpuModel?>()
    private val surfacePool = ArrayList<Surface>()
    // 12.1.0 alpha 4: one model matrix and one normal matrix per drawn object, kept from frame to frame (slot i = the i-th object drawn)
    private val modelPool = ArrayList<FloatArray>()
    private val normalPool = ArrayList<FloatArray>()
    private val shadowFocus = FloatArray(3)
    private val frustum = Frustum()
    private val lightPos = FloatArray(Scene3dShaders.MAX_LIGHTS * 4)
    private val lightCol = FloatArray(Scene3dShaders.MAX_LIGHTS * 4)
    private val models = HashMap<String, GpuModel>()
    private val failed = HashSet<String>()
    private val reported = HashSet<String>()
    private val specs = LinkedHashMap<String, GlTexSpec>()
    private var syncedSpec: SceneSpec? = null
    private var wideWarned = false
    private var restWarned = false
    private var palCap = -1

    /** The pictures this scene uses (inside models and named by objects): the texture pool must keep them. */
    fun textureSpecs(): Collection<GlTexSpec> = specs.values

    private fun say(msg: String) {
        if (reported.size > 64) reported.clear()
        if (reported.add(msg)) report(msg)
    }

    /** A new scene item: models it no longer lists are deleted from the GPU and failed ones are tried again. */
    fun sync(spec: SceneSpec) {
        if (spec === syncedSpec) return
        syncedSpec = spec
        failed.clear()
        val keep = spec.models.values.map { it.key }.toHashSet()
        val it = models.entries.iterator()
        while (it.hasNext()) {
            val e = it.next()
            if (!e.value.key.startsWith("prim:") && !keep.any { k -> e.value.key.startsWith(k) }) {
                free(e.value)
                it.remove()
            }
        }
    }

    fun release() {
        shadow.release()
        bakedKey = 0
        if (depthProgram != 0) GLES20.glDeleteProgram(depthProgram)
        depthProgram = 0
        depthFailed = false
        // the context is going away with its thread: the buffers go with it
        models.clear()
        specs.clear()
        objectSpecs.clear()
        program = 0
        programFailed = false
        palCap = -1
        mainLocs = Locs.NONE
        cur = Locs.NONE
        opaque.clear()
        translucent.clear()
        resolvedMap.clear()
        surfacePool.clear()
    }

    private fun free(m: GpuModel) {
        for (p in m.parts) GLES20.glDeleteBuffers(2, intArrayOf(p.vbo, p.ibo), 0)
    }

    // ------------------------------------------------------------------ program

    /** How many joints the vertex shader can hold: what the phone's uniform space leaves after the matrices (3 vectors per joint), at most [Skeleton.MAX_PALETTE]. */
    private fun paletteCap(): Int {
        if (palCap >= 0) return palCap
        val v = IntArray(1)
        GLES20.glGetIntegerv(GLES20.GL_MAX_VERTEX_UNIFORM_VECTORS, v, 0)
        palCap = ((v[0] - 16) / 3).coerceIn(0, Skeleton.MAX_PALETTE)
        return palCap
    }

    private fun ensureProgram(): Boolean {
        if (program != 0) return true
        if (programFailed) return false
        val vs = compile(GLES20.GL_VERTEX_SHADER, Scene3dShaders.vert(paletteCap()))
        val fs = if (vs != 0) compile(GLES20.GL_FRAGMENT_SHADER, Scene3dShaders.FRAG) else 0
        if (vs == 0 || fs == 0) {
            programFailed = true
            return false
        }
        val p = GLES20.glCreateProgram()
        GLES20.glAttachShader(p, vs)
        GLES20.glAttachShader(p, fs)
        GLES20.glBindAttribLocation(p, 0, "aPos")
        GLES20.glBindAttribLocation(p, 1, "aNormal")
        GLES20.glBindAttribLocation(p, 2, "aUv")
        GLES20.glBindAttribLocation(p, 3, "aJoints")
        GLES20.glBindAttribLocation(p, 4, "aWeights")
        GLES20.glLinkProgram(p)
        GLES20.glDeleteShader(vs)
        GLES20.glDeleteShader(fs)
        val ok = IntArray(1)
        GLES20.glGetProgramiv(p, GLES20.GL_LINK_STATUS, ok, 0)
        if (ok[0] == 0) {
            say("scene: the 3D shader did not link: " + GLES20.glGetProgramInfoLog(p).trim())
            GLES20.glDeleteProgram(p)
            programFailed = true
            return false
        }
        program = p
        mainLocs = Locs(p, false)
        cur = mainLocs
        return true
    }

    private fun ensureDepthProgram(): Boolean {
        if (depthProgram != 0) return true
        if (depthFailed) return false
        val vs = compile(GLES20.GL_VERTEX_SHADER, Scene3dShaders.vert(paletteCap()))
        val fs = if (vs != 0) compile(GLES20.GL_FRAGMENT_SHADER, Scene3dShaders.DEPTH_FRAG) else 0
        val p = GLES20.glCreateProgram()
        if (vs != 0 && fs != 0) {
            GLES20.glAttachShader(p, vs)
            GLES20.glAttachShader(p, fs)
            for ((i, n) in listOf("aPos", "aNormal", "aUv", "aJoints", "aWeights").withIndex()) GLES20.glBindAttribLocation(p, i, n)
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
        depthProgram = p
        depthLocs = Locs(p, true)
        return true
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

    // ------------------------------------------------------------------ models

    private val objectSpecs = HashMap<String, GlTexSpec>()

    /** The picture an object's material names; made once per source, not every frame. */
    private fun texSpec(src: String): GlTexSpec = objectSpecs.getOrPut(src) {
        GlTexSpec("scene:$src", src, GlTexSpec.Wrap.REPEAT, false, true).also { specs.putIfAbsent(it.key, it) }
    }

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
            say("scene: no model \"$name\" (declare it in models: { $name: \"file.glb\" } or use cube, plane, quad, sphere, cylinder)")
            return null
        }
        models[name]?.let { if (it.key == key) return it else { free(it); models.remove(name) } }
        if (key in failed) return null
        return try {
            val data = if (ms != null) ModelLoader.loadSpec(ms, readFile) else ModelLoader.load(src, readFile)
            val gpu = upload(key, data)
            models[name] = gpu
            gpu
        } catch (t: Throwable) {
            failed.add(key)
            say("scene: model $name: " + (t.message ?: t.javaClass.simpleName))
            null
        }
    }

    private fun upload(key: String, data: ModelData): GpuModel {
        val parts = ArrayList<GpuPart>()
        val wideOk = glVersion() >= 3 || uintOk()
        val sk = data.skeleton
        val onGpu = sk != null && sk.paletteSize <= paletteCap()
        var restPalette: FloatArray? = null
        if (sk != null && !onGpu && data.parts.any { it.skinned } && !restWarned) {
            restWarned = true
            say("scene: a model has ${sk.paletteSize} joints, this phone's vertex shader holds ${paletteCap()}: it is drawn in its rest pose")
        }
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
            val wide = p.vertexCount > 65535
            if (wide && !wideOk) {
                if (!wideWarned) { wideWarned = true; say("scene: this device cannot draw a model part of more than 65535 vertices (no OES_element_index_uint)") }
                continue
            }
            val ids = IntArray(2)
            GLES20.glGenBuffers(2, ids, 0)
            val vb = if (p.skinned) p.interleavedSkinned() else p.interleaved()
            val vbuf = ByteBuffer.allocateDirect(vb.size * 4).order(ByteOrder.nativeOrder())
            vbuf.asFloatBuffer().put(vb)
            GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, ids[0])
            GLES20.glBufferData(GLES20.GL_ARRAY_BUFFER, vb.size * 4, vbuf, GLES20.GL_STATIC_DRAW)
            val ibuf: ByteBuffer
            if (wide) {
                ibuf = ByteBuffer.allocateDirect(p.indices.size * 4).order(ByteOrder.nativeOrder())
                ibuf.asIntBuffer().put(p.indices)
            } else {
                ibuf = ByteBuffer.allocateDirect(p.indices.size * 2).order(ByteOrder.nativeOrder())
                val sb = ibuf.asShortBuffer()
                for (i in p.indices) sb.put(i.toShort())
            }
            GLES20.glBindBuffer(GLES20.GL_ELEMENT_ARRAY_BUFFER, ids[1])
            GLES20.glBufferData(GLES20.GL_ELEMENT_ARRAY_BUFFER, ibuf.capacity(), ibuf, GLES20.GL_STATIC_DRAW)
            GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0)
            GLES20.glBindBuffer(GLES20.GL_ELEMENT_ARRAY_BUFFER, 0)
            val m = p.material
            val picBytes = m?.textureBytes
            val picFile = m?.textureFile
            val tex = when {
                picBytes != null -> GlTexSpec("model:" + key.hashCode() + ":" + parts.size, "data:image/png;base64," + java.util.Base64.getEncoder().encodeToString(picBytes), GlTexSpec.Wrap.REPEAT, false, true)
                picFile != null -> GlTexSpec("model:$picFile", picFile, GlTexSpec.Wrap.REPEAT, false, true)
                else -> null
            }
            tex?.let { specs.putIfAbsent(it.key, it) }
            parts.add(GpuPart(ids[0], ids[1], p.indices.size, wide, m, tex, p.skinned))
        }
        return GpuModel(key, parts, if (onGpu && parts.any { it.skinned }) sk else null, data.clips, data.bounds())
    }

    // ------------------------------------------------------------------ drawing

    /**
     * Draws the objects of [state] seen by [frame]. [depthBuffer] is false when the phone gave no depth buffer
     * (objects then simply overlap in drawing order). [blendOn] is the layer's own blend state, restored afterwards.
     * Returns true while an object is playing an animation, so the layer must keep drawing frames.
     */
    fun draw(spec: SceneSpec, state: SceneState, frame: SceneFrame, depthBuffer: Boolean, blendOn: Boolean, targetMs: Float = 33f): Boolean {
        sync(spec)
        if (!ensureProgram()) return false
        cur = mainLocs
        val now = SceneClock.nowNs()
        val fx = state.render
        var sun = -1
        val lightsInUse = minOf(state.lights.size, Scene3dShaders.MAX_LIGHTS)
        for (k in 0 until lightsInUse) if (state.lights[k].directional) { sun = k; break }
        // 12.1.0: a switch (Diagnostics → Performance) keeps the old way of collecting the surfaces
        val moving = if (BetaPrefs.sceneFast) collectFast(spec, state, frame, depthBuffer, now, sun) else collectLegacy(spec, state, frame, now)
        if (opaque.isEmpty() && translucent.isEmpty()) return moving
        sortFarToNear(translucent)
        var sunMat: FloatArray? = null
        if (fx.autoQuality && lastFrameNs != 0L) quality.frame((now - lastFrameNs) / 1_000_000f, targetMs)
        lastFrameNs = now
        val level = if (fx.autoQuality) quality.level else 0
        val shadowSize = if (level == 1) maxOf(256, fx.shadowSize / 2) else fx.shadowSize
        if (fx.shadows && level < 2 && sun >= 0 && depthBuffer && ensureDepthProgram()) {
            // baked shadows stay around a fixed place and are drawn again only when something is moved
            val focus = shadowFocus
            for (k in 0 until 3) focus[k] = if (fx.shadowBaked) fx.shadowCenter[k] else frame.pos[k] + frame.forward[k] * fx.shadowArea * 0.6f
            val mat = SceneEffects.sunMatrix(state.lights[sun].vector, focus, fx.shadowArea, shadowSize)
            var key = 31 * mat.contentHashCode() + shadowSize
            if (fx.shadowBaked) for (s in opaque) key = 31 * (31 * key + s.model.contentHashCode()) + System.identityHashCode(s.part)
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
                for (s in opaque) c = drawSurface(s, c)
                if (c) GLES20.glDisable(GLES20.GL_CULL_FACE)
                cur = savedLocs
                shadow.end()
                sunMat = mat
            }
        }

        GLES20.glUseProgram(program)
        GLES20.glUniform1i(cur.uTex, 1)
        GLES20.glUniformMatrix4fv(cur.uViewProj, 1, false, frame.viewProj, 0)
        GLES20.glUniform3fv(cur.uCamPos, 1, frame.pos, 0)
        GLES20.glUniform3fv(cur.uAmbient, 1, state.ambient, 0)
        val fog = state.fog
        GLES20.glUniform4f(cur.uFog, fog?.color?.get(0) ?: 0f, fog?.color?.get(1) ?: 0f, fog?.color?.get(2) ?: 0f, fog?.density ?: 0f)
        val n = minOf(state.lights.size, Scene3dShaders.MAX_LIGHTS)
        val lp = lightPos
        val lc = lightCol
        lp.fill(0f)
        lc.fill(0f)
        for (i in 0 until n) {
            val l = state.lights[i]
            lp[i * 4] = l.vector[0]; lp[i * 4 + 1] = l.vector[1]; lp[i * 4 + 2] = l.vector[2]; lp[i * 4 + 3] = if (l.directional) 0f else 1f
            lc[i * 4] = l.color[0]; lc[i * 4 + 1] = l.color[1]; lc[i * 4 + 2] = l.color[2]; lc[i * 4 + 3] = l.range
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
            GLES20.glUniform4f(cur.uShadow, fx.shadowStrength, 1f / shadowSize, sun.toFloat(), 4f * fx.shadowArea / shadowSize)
        } else {
            GLES20.glUniform4f(cur.uShadow, 0f, 0f, -1f, 0f)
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
        // near things first: the pixels behind them are then skipped
        if (fx.culling) opaque.sortBy { it.distance }
        val floor = if (depthBuffer) opaque.firstOrNull { it.mirror > 0f } else null
        GLES20.glUniform3f(cur.uAo, 0f, 0f, 1f)
        if (floor != null) {
            // the mirror picture: everything above the floor drawn upside down, pushed to the far half of the depth range
            val h = floor.model[13]
            GLES20.glUniform4f(cur.uShadow, 0f, 0f, -1f, 0f)
            GLES20.glDepthRangef(0.5f, 1f)
            GLES20.glFrontFace(GLES20.GL_CW)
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
            GLES20.glFrontFace(GLES20.GL_CCW)
            GLES20.glDepthRangef(0f, 1f)
            if (sunMat != null) GLES20.glUniform4f(cur.uShadow, fx.shadowStrength, 1f / shadowSize, sun.toFloat(), 4f * fx.shadowArea / shadowSize)
        }
        if (fx.ao) GLES20.glUniform3f(cur.uAo, fx.aoStrength, fx.aoGround, fx.aoHeight)
        if (floor != null) {
            // the floor itself, partly see-through so that the picture under it shows
            GLES20.glEnable(GLES20.GL_BLEND)
            GLES20.glBlendFunc(GLES20.GL_ONE, GLES20.GL_ONE_MINUS_SRC_ALPHA)
            for (s in opaque) if (s.mirror > 0f && s.seen) {
                val solid = s.color
                s.color = floatArrayOf(solid[0], solid[1], solid[2], solid[3] * (1f - 0.85f * s.mirror))
                culling = drawSurface(s, culling)
                s.color = solid
            }
            GLES20.glDisable(GLES20.GL_BLEND)
        }
        for (s in opaque) if (s.seen && (floor == null || s.mirror <= 0f)) culling = drawSurface(s, culling)
        if (translucent.isNotEmpty()) {
            // after the solid objects, far to near, blended over them; they do not write depth, so they cannot hide each other wrongly
            GLES20.glEnable(GLES20.GL_BLEND)
            GLES20.glBlendFunc(GLES20.GL_ONE, GLES20.GL_ONE_MINUS_SRC_ALPHA)
            GLES20.glDepthMask(false)
            for (s in translucent) if (s.seen) culling = drawSurface(s, culling)
            GLES20.glDepthMask(true)
        }
        if (culling) GLES20.glDisable(GLES20.GL_CULL_FACE)
        GLES20.glDepthFunc(GLES20.GL_LESS)
        if (blendOn) {
            GLES20.glEnable(GLES20.GL_BLEND)
            GLES20.glBlendFunc(GLES20.GL_ONE, GLES20.GL_ONE_MINUS_SRC_ALPHA)
        } else {
            GLES20.glDisable(GLES20.GL_BLEND)
        }
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0)
        GLES20.glBindBuffer(GLES20.GL_ELEMENT_ARRAY_BUFFER, 0)
        for (a in 0..4) GLES20.glDisableVertexAttribArray(a)
        return moving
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

    private fun collectLegacy(spec: SceneSpec, state: SceneState, frame: SceneFrame, now: Long): Boolean {
        opaque.clear()
        translucent.clear()
        val resolved = HashMap<String, GpuModel?>()
        val cam = frame.pos
        var moving = false
        for (o in state.objects.values) {
            if (!o.visible) continue
            val gpu = resolved.getOrPut(o.model) { gpuModel(o.model, spec) } ?: continue
            val model = Mat4.trs(o.pos, o.rot, o.scale)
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
            }
            val ov = o.material
            // animations move limbs outside the resting box, so skinned models get a wider one
            val seen = !state.render.culling || SceneEffects.visible(frame.viewProj, model, gpu.bounds, if (sk != null) 0.6f else 0.02f)
            for (p in gpu.parts) {
                val m = p.material
                val color = ov.color ?: m?.color ?: floatArrayOf(1f, 1f, 1f, 1f)
                val emissive = ov.emissive ?: m?.emissive ?: floatArrayOf(0f, 0f, 0f)
                val tex = when {
                    ov.texture == null -> p.texture
                    ov.texture!!.isEmpty() -> null
                    else -> texSpec(ov.texture!!)
                }
                val s = Surface(
                    p, model, normal, color, emissive,
                    ov.specular ?: m?.specular ?: 0.2f, ov.shininess ?: m?.shininess ?: 32f, tex,
                    ov.unlit ?: false, ov.doubleSided ?: m?.doubleSided ?: false, ov.alphaCut ?: m?.alphaCut ?: 0f,
                    color[3] < 0.999f || m?.translucent == true, dist,
                    if (p.skinned) rows else null, ov.reflect ?: 0f, seen, ov.mirror ?: 0f
                )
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
            s.seen = seen; s.mirror = mirror
            return s
        }
        val s = Surface(part, model, normal, color, emissive, specular, shininess, texture, unlit, doubleSided, alphaCut, translucent, distance, rows, reflect, seen, mirror)
        surfacePool.add(s)
        return s
    }

    /**
     * The collection of the surfaces from 12.1.0. With culling on, the view test comes first: an object outside the view costs no
     * normal matrix, no joint palette and no surfaces. Its animation is still followed, so the layer keeps drawing while it plays.
     * An object outside the view is kept (as a surface that is not drawn) only while something can still use it: its shadow can fall
     * into the view, or its reflection can show in a mirror floor. Surfaces and lists are reused from frame to frame.
     */
    private fun collectFast(spec: SceneSpec, state: SceneState, frame: SceneFrame, depthBuffer: Boolean, now: Long, sun: Int): Boolean {
        opaque.clear()
        translucent.clear()
        resolvedMap.clear()
        val fx = state.render
        val cull = fx.culling
        var keepUnseen = false
        if (cull) {
            frustum.set(frame.viewProj)
            if (depthBuffer) {
                if (fx.shadows && sun >= 0) keepUnseen = true
                else for (o in state.objects.values) if (o.visible && (o.material.mirror ?: 0f) > 0f) { keepUnseen = true; break }
            }
        }
        var moving = false
        var used = 0
        var drawn = 0
        val cam = frame.pos
        for (o in state.objects.values) {
            if (!o.visible) continue
            val gpu = resolvedMap.getOrPut(o.model) { gpuModel(o.model, spec) } ?: continue
            if (drawn == modelPool.size) { modelPool.add(FloatArray(16)); normalPool.add(FloatArray(9)) }
            val model = modelPool[drawn]
            Mat4.trsInto(o.pos, o.rot, o.scale, model)
            val sk = gpu.skeleton
            var seen = true
            if (cull) {
                // animations move limbs outside the resting box, so skinned models get a wider one
                seen = frustum.visible(frame.viewProj, model, gpu.bounds, if (sk != null) 0.6f else 0.02f)
                if (!seen && !keepUnseen) {
                    if (sk != null && o.anim.isMoving(now, gpu.clips)) moving = true
                    continue
                }
            }
            val normal = normalPool[drawn]
            Mat4.normalMatrixInto(model, normal)
            drawn++
            val dx = o.pos[0] - cam[0]
            val dy = o.pos[1] - cam[1]
            val dz = o.pos[2] - cam[2]
            val dist = dx * dx + dy * dy + dz * dz
            var rows: FloatArray? = null
            if (sk != null) {
                rows = Skinning.packRows(Skinning.palette(sk, gpu.clips, o.anim, o.pose, now))
                if (o.anim.isMoving(now, gpu.clips)) moving = true
            }
            val ov = o.material
            for (p in gpu.parts) {
                val m = p.material
                val color = ov.color ?: m?.color ?: WHITE
                val emissive = ov.emissive ?: m?.emissive ?: NO_EMISSIVE
                val tex = when {
                    ov.texture == null -> p.texture
                    ov.texture!!.isEmpty() -> null
                    else -> texSpec(ov.texture!!)
                }
                val isTranslucent = color[3] < 0.999f || m?.translucent == true
                // outside the view a see-through surface is neither drawn nor used for a shadow or a mirror
                if (!seen && isTranslucent) continue
                val s = surfaceFor(
                    used++, p, model, normal, color, emissive,
                    ov.specular ?: m?.specular ?: 0.2f, ov.shininess ?: m?.shininess ?: 32f, tex,
                    ov.unlit ?: false, ov.doubleSided ?: m?.doubleSided ?: false, ov.alphaCut ?: m?.alphaCut ?: 0f,
                    isTranslucent, dist, if (p.skinned) rows else null, ov.reflect ?: 0f, seen, ov.mirror ?: 0f
                )
                if (isTranslucent) translucent.add(s) else opaque.add(s)
            }
        }
        return moving
    }

    /** Draws one surface; returns whether back-face culling is on afterwards. */
    private fun drawSurface(s: Surface, culling: Boolean): Boolean {
        var cull = culling
        if (s.doubleSided) {
            if (cull) { GLES20.glDisable(GLES20.GL_CULL_FACE); cull = false }
        } else if (!cull) {
            GLES20.glEnable(GLES20.GL_CULL_FACE)
            GLES20.glCullFace(GLES20.GL_BACK)
            cull = true
        }
        GLES20.glUniformMatrix4fv(cur.uModel, 1, false, s.model, 0)
        GLES20.glUniformMatrix3fv(cur.uNormalMat, 1, false, s.normal, 0)
        GLES20.glUniform4fv(cur.uColor, 1, s.color, 0)
        GLES20.glUniform3fv(cur.uEmissive, 1, s.emissive, 0)
        GLES20.glUniform2f(cur.uSpec, s.specular, s.shininess)
        GLES20.glUniform1f(cur.uUnlit, if (s.unlit) 1f else 0f)
        GLES20.glUniform1f(cur.uAlphaCut, s.alphaCut)
        GLES20.glUniform1f(cur.uReflect, s.reflect)
        val tex = s.texture
        if (tex != null) {
            GLES20.glUniform1f(cur.uHasTex, 1f)
            bindTexture(tex, cur.uTex, 1)
        } else {
            GLES20.glUniform1f(cur.uHasTex, 0f)
        }
        val p = s.part
        val rows = s.rows
        val skin = p.skinned && rows != null
        GLES20.glUniform1f(cur.uSkin, if (skin) 1f else 0f)
        if (skin) GLES20.glUniform4fv(cur.uPal, rows!!.size / 4, rows, 0)
        val stride = if (p.skinned) 64 else 32
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, p.vbo)
        GLES20.glEnableVertexAttribArray(0)
        GLES20.glVertexAttribPointer(0, 3, GLES20.GL_FLOAT, false, stride, 0)
        GLES20.glEnableVertexAttribArray(1)
        GLES20.glVertexAttribPointer(1, 3, GLES20.GL_FLOAT, false, stride, 12)
        GLES20.glEnableVertexAttribArray(2)
        GLES20.glVertexAttribPointer(2, 2, GLES20.GL_FLOAT, false, stride, 24)
        if (skin) {
            GLES20.glEnableVertexAttribArray(3)
            GLES20.glVertexAttribPointer(3, 4, GLES20.GL_FLOAT, false, stride, 32)
            GLES20.glEnableVertexAttribArray(4)
            GLES20.glVertexAttribPointer(4, 4, GLES20.GL_FLOAT, false, stride, 48)
        } else {
            GLES20.glDisableVertexAttribArray(3)
            GLES20.glDisableVertexAttribArray(4)
        }
        GLES20.glBindBuffer(GLES20.GL_ELEMENT_ARRAY_BUFFER, p.ibo)
        GLES20.glDrawElements(GLES20.GL_TRIANGLES, p.count, if (p.wide) GLES20.GL_UNSIGNED_INT else GLES20.GL_UNSIGNED_SHORT, 0)
        return cull
    }
}
