package com.expressive.keyboard

import android.opengl.GLES20
import android.util.Log
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** 12.2.0 beta 93: a glow around bright pixels. It works on a copy of the finished frame, so the scene draw is not changed. */
internal class Scene3dBloom {
    private var prog = 0
    private var failed = false
    private val tex = IntArray(3)   // 0: copy of the frame, 1 and 2: the small pictures
    private val fbo = IntArray(2)
    private var w = 0
    private var h = 0
    private var div = 0
    private val quad = ByteBuffer.allocateDirect(32).order(ByteOrder.nativeOrder()).asFloatBuffer()
        .apply { put(floatArrayOf(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f)); position(0) }

    private fun get(name: Int): Int { val a = IntArray(4); GLES20.glGetIntegerv(name, a, 0); return a[0] }
    private fun toggle(cap: Int, on: Boolean) { if (on) GLES20.glEnable(cap) else GLES20.glDisable(cap) }

    fun draw(level: Int, strength: Float, threshold: Float) {
        if (failed || (prog == 0 && !build())) return
        val view = IntArray(4)
        GLES20.glGetIntegerv(GLES20.GL_VIEWPORT, view, 0)
        val oldFbo = get(GLES20.GL_FRAMEBUFFER_BINDING)
        val oldProg = get(GLES20.GL_CURRENT_PROGRAM)
        val oldBuf = get(GLES20.GL_ARRAY_BUFFER_BINDING)
        val oldUnit = get(GLES20.GL_ACTIVE_TEXTURE)
        val srcRgb = get(GLES20.GL_BLEND_SRC_RGB); val dstRgb = get(GLES20.GL_BLEND_DST_RGB)
        val srcA = get(GLES20.GL_BLEND_SRC_ALPHA); val dstA = get(GLES20.GL_BLEND_DST_ALPHA)
        val caps = intArrayOf(GLES20.GL_BLEND, GLES20.GL_DEPTH_TEST, GLES20.GL_SCISSOR_TEST, GLES20.GL_CULL_FACE)
        val was = BooleanArray(caps.size) { GLES20.glIsEnabled(caps[it]) }
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        val oldTex = get(GLES20.GL_TEXTURE_BINDING_2D)
        for (c in caps) GLES20.glDisable(c)

        if (size(view[2], view[3], if (level >= 2) 2 else 4)) {
            val sw = maxOf(1, w / div)
            val sh = maxOf(1, h / div)
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, tex[0])
            GLES20.glCopyTexSubImage2D(GLES20.GL_TEXTURE_2D, 0, 0, 0, view[0], view[1], w, h)
            GLES20.glUseProgram(prog)
            val pos = GLES20.glGetAttribLocation(prog, "aPos")
            val uStep = GLES20.glGetUniformLocation(prog, "uStep")
            val uCut = GLES20.glGetUniformLocation(prog, "uCut")
            val uGain = GLES20.glGetUniformLocation(prog, "uGain")
            GLES20.glUniform1i(GLES20.glGetUniformLocation(prog, "uTex"), 0)
            val on = IntArray(1)
            GLES20.glGetVertexAttribiv(pos, GLES20.GL_VERTEX_ATTRIB_ARRAY_ENABLED, on, 0)
            GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0)
            GLES20.glEnableVertexAttribArray(pos)
            GLES20.glVertexAttribPointer(pos, 2, GLES20.GL_FLOAT, false, 0, quad)

            fun pass(target: Int, source: Int, pw: Int, ph: Int, sx: Float, sy: Float, cut: Float, gain: Float) {
                GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, target)
                GLES20.glViewport(if (target == oldFbo) view[0] else 0, if (target == oldFbo) view[1] else 0, pw, ph)
                GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, source)
                GLES20.glUniform2f(uStep, sx, sy)
                GLES20.glUniform1f(uCut, cut)
                GLES20.glUniform1f(uGain, gain)
                GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
            }
            // bright parts, small
            pass(fbo[0], tex[0], sw, sh, div * 0.25f / w, div * 0.25f / h, threshold, 1f)
            // Kawase blur: one pass at quarter size, three at half size
            val passes = if (level >= 2) 3 else 1
            for (i in 0 until passes) {
                val off = if (level >= 2) i + 0.5f else 1.5f
                pass(fbo[(i + 1) % 2], tex[1 + i % 2], sw, sh, off / sw, off / sh, -1f, 1f)
            }
            // added over the frame; the alpha of the layer stays as it was
            GLES20.glEnable(GLES20.GL_BLEND)
            GLES20.glBlendFunc(GLES20.GL_ONE, GLES20.GL_ONE)
            GLES20.glColorMask(true, true, true, false)
            pass(oldFbo, tex[1 + passes % 2], view[2], view[3], 0f, 0f, -1f, strength)
            GLES20.glColorMask(true, true, true, true)
            if (on[0] == 0) GLES20.glDisableVertexAttribArray(pos)
        }

        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, oldFbo)
        GLES20.glViewport(view[0], view[1], view[2], view[3])
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, oldTex)
        GLES20.glActiveTexture(oldUnit)
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, oldBuf)
        GLES20.glUseProgram(oldProg)
        GLES20.glBlendFuncSeparate(srcRgb, dstRgb, srcA, dstA)
        for (i in caps.indices) toggle(caps[i], was[i])
    }

    private fun size(vw: Int, vh: Int, d: Int): Boolean {
        if (vw < 8 || vh < 8) return false
        if (vw == w && vh == h && d == div) return true
        free()
        w = vw; h = vh; div = d
        GLES20.glGenTextures(3, tex, 0)
        GLES20.glGenFramebuffers(2, fbo, 0)
        for (i in 0..2) {
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, tex[i])
            val tw = if (i == 0) w else maxOf(1, w / d)
            val th = if (i == 0) h else maxOf(1, h / d)
            GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGB, tw, th, 0, GLES20.GL_RGB, GLES20.GL_UNSIGNED_BYTE, null)
            for (p in intArrayOf(GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_TEXTURE_MAG_FILTER)) GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, p, GLES20.GL_LINEAR)
            for (p in intArrayOf(GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_TEXTURE_WRAP_T)) GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, p, GLES20.GL_CLAMP_TO_EDGE)
        }
        for (i in 0..1) {
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, fbo[i])
            GLES20.glFramebufferTexture2D(GLES20.GL_FRAMEBUFFER, GLES20.GL_COLOR_ATTACHMENT0, GLES20.GL_TEXTURE_2D, tex[i + 1], 0)
            if (GLES20.glCheckFramebufferStatus(GLES20.GL_FRAMEBUFFER) != GLES20.GL_FRAMEBUFFER_COMPLETE) {
                failed = true
                free()
                return false
            }
        }
        return true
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
uniform vec2 uStep;
uniform float uCut;
uniform float uGain;
varying vec2 vUv;
void main() {
  vec2 b = vec2(uStep.x, -uStep.y);
  vec3 c = (texture2D(uTex, vUv + uStep).rgb + texture2D(uTex, vUv - uStep).rgb
    + texture2D(uTex, vUv + b).rgb + texture2D(uTex, vUv - b).rgb) * 0.25;
  if (uCut >= 0.0) c *= max(max(c.r, max(c.g, c.b)) - uCut, 0.0) / (1.0 - uCut);
  gl_FragColor = vec4(c * uGain, 1.0);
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
            Log.w("Scene3dBloom", "bloom is off: " + GLES20.glGetProgramInfoLog(p))
            GLES20.glDeleteProgram(p)
            failed = true
            return false
        }
        prog = p
        return true
    }

    private fun free() {
        if (w == 0) return
        GLES20.glDeleteTextures(3, tex, 0)
        GLES20.glDeleteFramebuffers(2, fbo, 0)
        w = 0; h = 0; div = 0
    }

    fun release() {
        free()
        if (prog != 0) GLES20.glDeleteProgram(prog)
        prog = 0
        failed = false
    }
}
