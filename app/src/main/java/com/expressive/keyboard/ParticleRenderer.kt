package com.expressive.keyboard

import android.opengl.GLES20
import android.util.Log
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.nio.ShortBuffer
import kotlin.math.cos
import kotlin.math.sin

/**
 * 12.2.0 beta 117: draws every particle of a scene in one batch. Before this the particles were `quad` objects that went through the whole
 * object path (collection, sorting, instancing), so 800 was about what a cheap phone could take. Now the particles skip all of that:
 * the processor writes four corners for each into one buffer, and the graphics chip draws the lot with two calls, one for the normal blend
 * (far to near) and one for the additive blend (any order, because adding is the same in every order).
 *
 * One program, one picture ([ParticleAtlas], made in code), one vertex buffer that is written again every frame (the old one is dropped
 * first, so the chip never waits for it) and one index buffer that is made once. The particles are tested against the depth of the solid
 * objects but write none, they are lit by nothing and they get the scene's fog (an additive one fades into the dark instead).
 *
 * The pass runs after the see-through objects and before the bloom, so a bright additive particle can glow. A particle can therefore never be
 * hidden by a see-through object that is behind it in the picture but nearer than it in the world (it is drawn over that object); the price
 * of one pass instead of a mix of two sorts.
 */
internal class ParticleRenderer {
    private var prog = 0
    private var failed = false
    private var vbo = 0
    private var ibo = 0
    private var tex = 0
    private var uViewProj = -1
    private var uCamPos = -1
    private var uFogD = -1
    private var uFogP = -1
    private var uFogH = -1
    private var uKbMist = -1
    private var uFogCol = -1
    private var uAdd = -1
    private var uTex = -1

    private val cap = ParticleCaps.HARD_TOTAL
    private val verts: FloatBuffer = ByteBuffer.allocateDirect(cap * 4 * FLOATS * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
    private val order = IntArray(cap)
    private val addIds = IntArray(cap)
    private val tmp = IntArray(cap)
    private val depth = FloatArray(cap)
    private val sorter = ParticleSorter()
    private val rect = FloatArray(4)

    /** The reason the particles are not drawn (the program did not build, ...), or null. Said once in the Script log by the caller. */
    @Volatile var error: String? = null
        private set

    /** How many quads the last [draw] sent (0 when it drew nothing). */
    var lastQuads = 0
        private set

    /**
     * Draws the first [n] particles of [d]. Call it with the default vertex array bound (no part's array), after the see-through objects.
     * It switches back-face culling off and leaves it off (the caller knows), and puts back the texture unit, the texture and the buffers it touched.
     * [fog] may be null (no fog).
     */
    fun draw(d: ParticleDraw, n: Int, frame: SceneFrame, fog: SceneFog?, depthBuffer: Boolean): Int {
        lastQuads = 0
        if (n <= 0 || failed) return 0
        if (prog == 0 && !build()) return 0
        if (tex == 0 && !makeTexture()) return 0
        if (ibo == 0) makeIndices()
        val cam = frame.pos
        val fw = frame.forward
        val rt = frame.right
        val up = frame.up
        var nA = 0
        var nB = 0
        val count = if (n < cap) n else cap
        val add = ParticleBlend.ADD.ordinal
        for (i in 0 until count) {
            val dep = (d.x[i] - cam[0]) * fw[0] + (d.y[i] - cam[1]) * fw[1] + (d.z[i] - cam[2]) * fw[2]
            if (dep < 0.05f) continue   // behind the camera
            depth[i] = dep
            if (d.blend[i] == add) addIds[nB++] = i else order[nA++] = i
        }
        val total = nA + nB
        if (total == 0) return 0
        sorter.farToNear(order, nA, depth, tmp)
        verts.clear()
        for (k in 0 until nA) put(d, order[k], rt, up)
        for (k in 0 until nB) put(d, addIds[k], rt, up)
        verts.flip()

        val oldUnit = get(GLES20.GL_ACTIVE_TEXTURE)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        val oldTex = get(GLES20.GL_TEXTURE_BINDING_2D)
        GLES20.glUseProgram(prog)
        GLES20.glUniformMatrix4fv(uViewProj, 1, false, frame.viewProj, 0)
        GLES20.glUniform3f(uCamPos, cam[0], cam[1], cam[2])
        GLES20.glUniform1f(uFogD, fog?.density ?: 0f)
        GLES20.glUniform4f(uFogP, fog?.mode?.toFloat() ?: 0f, fog?.start ?: 0f, if (fog != null) 1f / (fog.end - fog.start).coerceAtLeast(0.1f) else 0f, 0f)
        GLES20.glUniform4f(uFogH, fog?.height ?: 0f, fog?.heightBase ?: 0f, fog?.heightFalloff ?: 0f, 0f)
        val mistTime = SceneClock.nowNs() / 1e9
        GLES20.glUniform4f(uKbMist, fog?.mist ?: 0f, fog?.heightBase ?: 0f, ((mistTime * 0.45) % (2.0 * Math.PI)).toFloat(), ((mistTime * 0.3) % (2.0 * Math.PI)).toFloat())
        val fogColor = fog?.color
        if (fogColor != null) GLES20.glUniform3f(uFogCol, fogColor[0], fogColor[1], fogColor[2]) else GLES20.glUniform3f(uFogCol, 0f, 0f, 0f)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, tex)
        GLES20.glUniform1i(uTex, 0)

        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, vbo)
        // the old contents are dropped first (a null upload), then the new ones are written: no waiting for the frame before
        GLES20.glBufferData(GLES20.GL_ARRAY_BUFFER, total * 4 * FLOATS * 4, null, GLES20.GL_STREAM_DRAW)
        GLES20.glBufferData(GLES20.GL_ARRAY_BUFFER, total * 4 * FLOATS * 4, verts, GLES20.GL_STREAM_DRAW)
        GLES20.glEnableVertexAttribArray(0)
        GLES20.glVertexAttribPointer(0, 3, GLES20.GL_FLOAT, false, STRIDE, 0)
        GLES20.glEnableVertexAttribArray(1)
        GLES20.glVertexAttribPointer(1, 2, GLES20.GL_FLOAT, false, STRIDE, 12)
        GLES20.glEnableVertexAttribArray(2)
        GLES20.glVertexAttribPointer(2, 4, GLES20.GL_FLOAT, false, STRIDE, 20)
        GLES20.glBindBuffer(GLES20.GL_ELEMENT_ARRAY_BUFFER, ibo)

        GLES20.glDisable(GLES20.GL_CULL_FACE)
        if (depthBuffer) {
            GLES20.glEnable(GLES20.GL_DEPTH_TEST)
            GLES20.glDepthFunc(GLES20.GL_LEQUAL)
        }
        GLES20.glDepthMask(false)
        GLES20.glEnable(GLES20.GL_BLEND)
        GLES20.glBlendFunc(GLES20.GL_ONE, GLES20.GL_ONE_MINUS_SRC_ALPHA)
        if (nA > 0) {
            GLES20.glUniform1f(uAdd, 0f)
            GLES20.glDrawElements(GLES20.GL_TRIANGLES, nA * 6, GLES20.GL_UNSIGNED_SHORT, 0)
        }
        if (nB > 0) {
            // the same blend function: the shader writes an alpha of 0 for an additive particle, so the picture is added over what is there
            GLES20.glUniform1f(uAdd, 1f)
            GLES20.glDrawElements(GLES20.GL_TRIANGLES, nB * 6, GLES20.GL_UNSIGNED_SHORT, nA * 6 * 2)
        }
        GLES20.glDepthMask(true)
        for (a in 0..2) GLES20.glDisableVertexAttribArray(a)
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0)
        GLES20.glBindBuffer(GLES20.GL_ELEMENT_ARRAY_BUFFER, 0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, oldTex)
        GLES20.glActiveTexture(oldUnit)
        lastQuads = total
        return total
    }

    private fun get(name: Int): Int {
        val a = IntArray(1)
        GLES20.glGetIntegerv(name, a, 0)
        return a[0]
    }

    /** Four corners of one particle: position, picture position, colour (9 numbers each). */
    private fun put(d: ParticleDraw, i: Int, right: FloatArray, up: FloatArray) {
        val half = d.size[i] * 0.5f
        val rad = Math.toRadians(d.rot[i].toDouble())
        val c = cos(rad).toFloat()
        val s = sin(rad).toFloat()
        // the corner steps: the camera's right and up turned by the spin of the particle
        val ax = (right[0] * c + up[0] * s) * half
        val ay = (right[1] * c + up[1] * s) * half
        val az = (right[2] * c + up[2] * s) * half
        val bx = (-right[0] * s + up[0] * c) * half
        val by = (-right[1] * s + up[1] * c) * half
        val bz = (-right[2] * s + up[2] * c) * half
        ParticleAtlas.uv(d.sheet[i], d.shape[i], d.frame[i], rect)
        val x = d.x[i]
        val y = d.y[i]
        val z = d.z[i]
        val o = i * 4
        val r = d.color[o]
        val g = d.color[o + 1]
        val b = d.color[o + 2]
        val a = d.color[o + 3]
        // bottom left, bottom right, top right, top left (the top of the picture has the smaller v)
        corner(x - ax - bx, y - ay - by, z - az - bz, rect[0], rect[3], r, g, b, a)
        corner(x + ax - bx, y + ay - by, z + az - bz, rect[2], rect[3], r, g, b, a)
        corner(x + ax + bx, y + ay + by, z + az + bz, rect[2], rect[1], r, g, b, a)
        corner(x - ax + bx, y - ay + by, z - az + bz, rect[0], rect[1], r, g, b, a)
    }

    private fun corner(x: Float, y: Float, z: Float, u: Float, v: Float, r: Float, g: Float, b: Float, a: Float) {
        verts.put(x); verts.put(y); verts.put(z)
        verts.put(u); verts.put(v)
        verts.put(r); verts.put(g); verts.put(b); verts.put(a)
    }

    private fun makeIndices() {
        val idx: ShortBuffer = ByteBuffer.allocateDirect(cap * 6 * 2).order(ByteOrder.nativeOrder()).asShortBuffer()
        for (q in 0 until cap) {
            val b = q * 4
            idx.put(b.toShort()); idx.put((b + 1).toShort()); idx.put((b + 2).toShort())
            idx.put(b.toShort()); idx.put((b + 2).toShort()); idx.put((b + 3).toShort())
        }
        idx.position(0)
        val ids = IntArray(2)
        GLES20.glGenBuffers(2, ids, 0)
        vbo = ids[0]
        ibo = ids[1]
        GLES20.glBindBuffer(GLES20.GL_ELEMENT_ARRAY_BUFFER, ibo)
        GLES20.glBufferData(GLES20.GL_ELEMENT_ARRAY_BUFFER, cap * 6 * 2, idx, GLES20.GL_STATIC_DRAW)
        GLES20.glBindBuffer(GLES20.GL_ELEMENT_ARRAY_BUFFER, 0)
    }

    private fun makeTexture(): Boolean {
        val px = ParticleAtlas.pixels()
        val buf = ByteBuffer.allocateDirect(px.size).order(ByteOrder.nativeOrder())
        buf.put(px)
        buf.position(0)
        val ids = IntArray(1)
        GLES20.glGenTextures(1, ids, 0)
        if (ids[0] == 0) return fail("could not make a texture")
        val oldUnit = get(GLES20.GL_ACTIVE_TEXTURE)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        val oldTex = get(GLES20.GL_TEXTURE_BINDING_2D)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, ids[0])
        GLES20.glPixelStorei(GLES20.GL_UNPACK_ALIGNMENT, 4)
        GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGBA, ParticleAtlas.SIZE, ParticleAtlas.SIZE, 0, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, buf)
        for (p in intArrayOf(GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_TEXTURE_MAG_FILTER)) GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, p, GLES20.GL_LINEAR)
        for (p in intArrayOf(GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_TEXTURE_WRAP_T)) GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, p, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, oldTex)
        GLES20.glActiveTexture(oldUnit)
        tex = ids[0]
        return true
    }

    private fun fail(why: String): Boolean {
        failed = true
        error = why
        Log.w("ParticleRenderer", "particles are not drawn: $why")
        return false
    }

    private fun build(): Boolean {
        fun shader(type: Int, code: String): Int {
            val s = GLES20.glCreateShader(type)
            GLES20.glShaderSource(s, code)
            GLES20.glCompileShader(s)
            val ok = IntArray(1)
            GLES20.glGetShaderiv(s, GLES20.GL_COMPILE_STATUS, ok, 0)
            if (ok[0] == 0) {
                val log = GLES20.glGetShaderInfoLog(s)
                GLES20.glDeleteShader(s)
                error = "shader: " + log.trim().take(200)
                return 0
            }
            return s
        }
        val v = shader(GLES20.GL_VERTEX_SHADER, VERT)
        val f = if (v != 0) shader(GLES20.GL_FRAGMENT_SHADER, FRAG) else 0
        if (v == 0 || f == 0) {
            if (v != 0) GLES20.glDeleteShader(v)
            return fail(error ?: "shader did not compile")
        }
        val p = GLES20.glCreateProgram()
        GLES20.glAttachShader(p, v)
        GLES20.glAttachShader(p, f)
        GLES20.glBindAttribLocation(p, 0, "aPos")
        GLES20.glBindAttribLocation(p, 1, "aUv")
        GLES20.glBindAttribLocation(p, 2, "aColor")
        GLES20.glLinkProgram(p)
        GLES20.glDeleteShader(v)
        GLES20.glDeleteShader(f)
        val ok = IntArray(1)
        GLES20.glGetProgramiv(p, GLES20.GL_LINK_STATUS, ok, 0)
        if (ok[0] == 0) {
            val log = GLES20.glGetProgramInfoLog(p)
            GLES20.glDeleteProgram(p)
            return fail("program: " + log.trim().take(200))
        }
        prog = p
        uViewProj = GLES20.glGetUniformLocation(p, "uViewProj")
        uCamPos = GLES20.glGetUniformLocation(p, "uCamPos")
        uFogD = GLES20.glGetUniformLocation(p, "uFogD")
        uFogP = GLES20.glGetUniformLocation(p, "uFogP")
        uFogH = GLES20.glGetUniformLocation(p, "uFogH")
        uKbMist = GLES20.glGetUniformLocation(p, "uKbMist")
        uFogCol = GLES20.glGetUniformLocation(p, "uFogCol")
        uAdd = GLES20.glGetUniformLocation(p, "uAdd")
        uTex = GLES20.glGetUniformLocation(p, "uTex")
        return true
    }

    /** The context is going away: the objects go with it. A new context builds them again on the first particle. */
    fun release() {
        if (prog != 0) GLES20.glDeleteProgram(prog)
        if (vbo != 0 || ibo != 0) GLES20.glDeleteBuffers(2, intArrayOf(vbo, ibo), 0)
        if (tex != 0) GLES20.glDeleteTextures(1, intArrayOf(tex), 0)
        prog = 0; vbo = 0; ibo = 0; tex = 0
        failed = false
        error = null
    }

    companion object {
        /** position 3, picture position 2, colour 4 */
        const val FLOATS = 9
        const val STRIDE = FLOATS * 4

        const val VERT = """
attribute vec3 aPos;
attribute vec2 aUv;
attribute vec4 aColor;
uniform mat4 uViewProj;
uniform vec3 uCamPos;
uniform float uFogD;
${Scene3dShaders.FOG_FN}
varying vec2 vUv;
varying vec4 vColor;
varying float vFog;
void main() {
  vUv = aUv;
  vColor = aColor;
  vFog = kbFogKeep(uFogD, uCamPos, aPos);
  gl_Position = uViewProj * vec4(aPos, 1.0);
}
"""

        // uAdd is 0 for the normal blend and 1 for the additive one: the picture then goes out with an alpha of 0, so the blend
        // function (one, one minus source alpha) adds it. The fog of an additive particle fades it out; the fog of a normal one tints it.
        const val FRAG = """
precision mediump float;
uniform sampler2D uTex;
uniform vec3 uFogCol;
uniform float uAdd;
varying vec2 vUv;
varying vec4 vColor;
varying float vFog;
void main() {
  vec4 t = texture2D(uTex, vUv);
  float a = t.a * vColor.a;
  vec3 c = t.rgb * vColor.rgb;
  c = mix(uFogCol * (1.0 - uAdd), c, vFog);
  gl_FragColor = vec4(c * a, a * (1.0 - uAdd));
}
"""
    }
}
