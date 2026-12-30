package com.expressive.keyboard

import android.opengl.GLES20
import android.util.Log
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** 12.3.0 beta 1: the colour grade of a scene (its "look"), drawn over a copy of the finished frame. */
internal class Scene3dLook {
    private var prog = 0
    private var failed = false
    private var tex = 0
    private var w = 0
    private var h = 0
    private var format = 0
    private val quad = ByteBuffer.allocateDirect(32).order(ByteOrder.nativeOrder()).asFloatBuffer()
        .apply { put(floatArrayOf(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f)); position(0) }

    private fun get(name: Int): Int { val a = IntArray(4); GLES20.glGetIntegerv(name, a, 0); return a[0] }

    fun draw(look: SceneLook) {
        if (failed || (prog == 0 && !build())) return
        val view = IntArray(4)
        GLES20.glGetIntegerv(GLES20.GL_VIEWPORT, view, 0)
        if (view[2] < 8 || view[3] < 8) return
        val oldProg = get(GLES20.GL_CURRENT_PROGRAM)
        val oldBuf = get(GLES20.GL_ARRAY_BUFFER_BINDING)
        val oldUnit = get(GLES20.GL_ACTIVE_TEXTURE)
        val caps = intArrayOf(GLES20.GL_BLEND, GLES20.GL_DEPTH_TEST, GLES20.GL_SCISSOR_TEST, GLES20.GL_CULL_FACE)
        val was = BooleanArray(caps.size) { GLES20.glIsEnabled(caps[it]) }
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        val oldTex = get(GLES20.GL_TEXTURE_BINDING_2D)
        for (c in caps) GLES20.glDisable(c)

        // a frame without alpha cannot be copied into an RGBA picture
        val want = if (get(GLES20.GL_ALPHA_BITS) > 0) GLES20.GL_RGBA else GLES20.GL_RGB
        if (tex == 0 || view[2] != w || view[3] != h || want != format) {
            if (tex != 0) GLES20.glDeleteTextures(1, intArrayOf(tex), 0)
            val id = IntArray(1)
            GLES20.glGenTextures(1, id, 0)
            tex = id[0]
            w = view[2]; h = view[3]; format = want
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, tex)
            GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, format, w, h, 0, format, GLES20.GL_UNSIGNED_BYTE, null)
            for (p in intArrayOf(GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_TEXTURE_MAG_FILTER)) GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, p, GLES20.GL_NEAREST)
            for (p in intArrayOf(GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_TEXTURE_WRAP_T)) GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, p, GLES20.GL_CLAMP_TO_EDGE)
        }
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, tex)
        GLES20.glCopyTexSubImage2D(GLES20.GL_TEXTURE_2D, 0, 0, 0, view[0], view[1], w, h)

        GLES20.glUseProgram(prog)
        GLES20.glUniform1i(GLES20.glGetUniformLocation(prog, "uTex"), 0)
        GLES20.glUniform1f(GLES20.glGetUniformLocation(prog, "uBright"), look.brightness)
        GLES20.glUniform1f(GLES20.glGetUniformLocation(prog, "uContrast"), look.contrast)
        GLES20.glUniform1f(GLES20.glGetUniformLocation(prog, "uSat"), look.saturation)
        GLES20.glUniform3f(GLES20.glGetUniformLocation(prog, "uTint"), look.tint[0], look.tint[1], look.tint[2])
        GLES20.glUniform1f(GLES20.glGetUniformLocation(prog, "uVig"), look.vignette)
        val pos = GLES20.glGetAttribLocation(prog, "aPos")
        val on = IntArray(1)
        GLES20.glGetVertexAttribiv(pos, GLES20.GL_VERTEX_ATTRIB_ARRAY_ENABLED, on, 0)
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0)
        GLES20.glEnableVertexAttribArray(pos)
        GLES20.glVertexAttribPointer(pos, 2, GLES20.GL_FLOAT, false, 0, quad)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        if (on[0] == 0) GLES20.glDisableVertexAttribArray(pos)

        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, oldTex)
        GLES20.glActiveTexture(oldUnit)
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, oldBuf)
        GLES20.glUseProgram(oldProg)
        for (i in caps.indices) if (was[i]) GLES20.glEnable(caps[i])
    }

    private fun build(): Boolean {
        fun shader(type: Int, code: String): Int {
            val s = GLES20.glCreateShader(type)
            GLES20.glShaderSource(s, code)
            GLES20.glCompileShader(s)
            return s
        }
        val v = shader(GLES20.GL_VERTEX_SHADER, "attribute vec2 aPos; varying vec2 vUv; void main() { vUv = aPos * 0.5 + 0.5; gl_Position = vec4(aPos, 0.0, 1.0); }")
        val f = shader(GLES20.GL_FRAGMENT_SHADER, """
precision mediump float;
uniform sampler2D uTex;
uniform float uBright;
uniform float uContrast;
uniform float uSat;
uniform vec3 uTint;
uniform float uVig;
varying vec2 vUv;
void main() {
  vec4 p = texture2D(uTex, vUv);
  vec3 c = p.a > 0.001 ? p.rgb / p.a : vec3(0.0);
  c = (c - 0.5) * uContrast + 0.5 + uBright;
  float l = dot(c, vec3(0.299, 0.587, 0.114));
  c = mix(vec3(l), c, uSat) * uTint;
  vec2 d = vUv - 0.5;
  c *= 1.0 - uVig * smoothstep(0.15, 0.95, dot(d, d) * 2.0);
  gl_FragColor = vec4(clamp(c, 0.0, 1.0) * p.a, p.a);
}""")
        val p = GLES20.glCreateProgram()
        GLES20.glAttachShader(p, v)
        GLES20.glAttachShader(p, f)
        GLES20.glLinkProgram(p)
        GLES20.glDeleteShader(v)
        GLES20.glDeleteShader(f)
        val ok = IntArray(1)
        GLES20.glGetProgramiv(p, GLES20.GL_LINK_STATUS, ok, 0)
        if (ok[0] == 0) {
            Log.w("Scene3dLook", "look is off: " + GLES20.glGetProgramInfoLog(p))
            GLES20.glDeleteProgram(p)
            failed = true
            return false
        }
        prog = p
        return true
    }

    fun release() {
        if (tex != 0) GLES20.glDeleteTextures(1, intArrayOf(tex), 0)
        if (prog != 0) GLES20.glDeleteProgram(prog)
        tex = 0; prog = 0; w = 0; h = 0; format = 0
        failed = false
    }
}
