package com.expressive.keyboard

import android.opengl.GLES20
import android.opengl.GLES30

/**
 * 12.1.0 alpha 18: the GPU side of the GL data feed (the arithmetic is in GlFeedLogic.kt and is tested on a computer).
 * Everything here runs on the GL thread of one layer and needs OpenGL ES 3.0.
 */

/** The `KbBuiltins` uniform block of one linked program, and its buffer on the GPU. */
internal class GlBuiltinsBlock private constructor(val block: GlBlockData, private val blockIndex: Int) {
    private var buffer = 0

    /** Things a shader got wrong (a member of the wrong type). Shown like a shader error; the rest of the block still works. */
    val warnings = ArrayList<String>()

    /** Puts the block into the buffer when something changed, and attaches the buffer to the block's binding point. One call to the GPU for all the built-ins. */
    fun upload(staging: GlStaging) {
        if (buffer == 0) {
            val ids = IntArray(1)
            GLES20.glGenBuffers(1, ids, 0)
            buffer = ids[0]
            GLES20.glBindBuffer(GLES30.GL_UNIFORM_BUFFER, buffer)
            GLES20.glBufferData(GLES30.GL_UNIFORM_BUFFER, block.sizeBytes, null, GLES20.GL_DYNAMIC_DRAW)
        } else {
            GLES20.glBindBuffer(GLES30.GL_UNIFORM_BUFFER, buffer)
        }
        if (block.dirty) {
            GLES20.glBufferSubData(GLES30.GL_UNIFORM_BUFFER, 0, block.sizeBytes, staging.floats(block.data))
            block.clean()
        }
        GLES30.glBindBufferBase(GLES30.GL_UNIFORM_BUFFER, GlFeed.BLOCK_BINDING, buffer)
        GLES20.glBindBuffer(GLES30.GL_UNIFORM_BUFFER, 0)
    }

    fun release() {
        if (buffer != 0) {
            GLES20.glDeleteBuffers(1, intArrayOf(buffer), 0)
            buffer = 0
        }
    }

    companion object {
        private const val GL_FLOAT = 0x1406
        private const val GL_FLOAT_VEC3 = 0x8B54

        /** The block of [program] if its shader declares one named [GlFeed.BLOCK_NAME] (and the program is current or not: only queries are made), else null. */
        fun find(program: Int): GlBuiltinsBlock? {
            val index = GLES30.glGetUniformBlockIndex(program, GlFeed.BLOCK_NAME)
            if (index == GLES30.GL_INVALID_INDEX) return null
            val one = IntArray(1)
            GLES30.glGetActiveUniformBlockiv(program, index, GLES30.GL_UNIFORM_BLOCK_DATA_SIZE, one, 0)
            val size = one[0]
            if (size <= 0 || size > MAX_BLOCK_BYTES) return null
            GLES30.glGetActiveUniformBlockiv(program, index, GLES30.GL_UNIFORM_BLOCK_ACTIVE_UNIFORMS, one, 0)
            val n = one[0]
            if (n <= 0 || n > MAX_MEMBERS) return null
            val indices = IntArray(n)
            GLES30.glGetActiveUniformBlockiv(program, index, GLES30.GL_UNIFORM_BLOCK_ACTIVE_UNIFORM_INDICES, indices, 0)
            val offsets = IntArray(n)
            GLES30.glGetActiveUniformsiv(program, n, indices, 0, GLES30.GL_UNIFORM_OFFSET, offsets, 0)
            val data = GlBlockData(size)
            val found = GlBuiltinsBlock(data, index)
            val sz = IntArray(1)
            val type = IntArray(1)
            for (k in 0 until n) {
                val name = GLES20.glGetActiveUniform(program, indices[k], sz, 0, type, 0)
                val member = GlFeed.memberOf(name)
                if (member < 0) continue
                val want = if (GlFeed.componentsOf(member) == 3) GL_FLOAT_VEC3 else GL_FLOAT
                if (sz[0] != 1 || type[0] != want) {
                    found.warnings.add(GlFeed.BLOCK_NAME + "." + GlFeed.MEMBERS[member] + " must be a " + (if (want == GL_FLOAT_VEC3) "vec3" else "float") + ", it is left at 0")
                    continue
                }
                data.setOffset(member, offsets[k])
            }
            GLES30.glUniformBlockBinding(program, index, GlFeed.BLOCK_BINDING)
            return found
        }

        private const val MAX_BLOCK_BYTES = 4096
        private const val MAX_MEMBERS = 64
    }
}

/**
 * The float texture `iData`: a plugin's list of numbers, 4 per texel, 256 texels per row. It grows (4, 8, ... 256 rows) and never shrinks,
 * and only the rows that differ from the last upload go to the GPU.
 */
internal class GlDataTexture(private val staging: GlStaging) {
    private var id = 0
    private var rows = 0
    private var uploaded: FloatArray? = null

    /** The texture could not be made (the driver refused a float texture). The feed then stops asking. */
    var failed = false
        private set

    /** (texels per row, rows) as the shader's `iDataSize`. A new array whenever the rows change, so setCached sees it. */
    var size: FloatArray = floatArrayOf(GlFeed.DATA_WIDTH.toFloat(), 1f)
        private set

    /** Makes sure the texture holds [src] (null = nothing: all zeros) and leaves it bound to the active texture unit. */
    fun update(src: FloatArray?) {
        if (failed) return
        val data = src ?: EMPTY
        if (id == 0) {
            val ids = IntArray(1)
            GLES20.glGenTextures(1, ids, 0)
            id = ids[0]
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, id)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_NEAREST)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_NEAREST)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
        } else {
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, id)
        }
        val need = GlFeed.rowsFor(data.size)
        if (rows == 0 || need > rows) {
            val newRows = GlFeed.growRows(need, rows)
            // zeros, so a row the list does not reach reads 0 (a new texture holds nothing defined)
            val zeros = staging.floatsPadded(EMPTY, 0, 0, newRows * GlFeed.FLOATS_PER_ROW)
            GLES20.glGetError()
            GLES20.glTexImage2D(
                GLES20.GL_TEXTURE_2D, 0, GLES30.GL_RGBA32F, GlFeed.DATA_WIDTH, newRows, 0,
                GLES20.GL_RGBA, GLES20.GL_FLOAT, zeros
            )
            if (GLES20.glGetError() != GLES20.GL_NO_ERROR) {
                failed = true
                return
            }
            rows = newRows
            uploaded = null
            size = floatArrayOf(GlFeed.DATA_WIDTH.toFloat(), rows.toFloat())
        }
        val range = GlFeed.changedRows(uploaded, data) ?: return
        val first = range.first
        val count = range.last - range.first + 1
        val from = first * GlFeed.FLOATS_PER_ROW
        val total = count * GlFeed.FLOATS_PER_ROW
        val limit = minOf(data.size, GlFeed.DATA_MAX_FLOATS)
        GLES20.glTexSubImage2D(
            GLES20.GL_TEXTURE_2D, 0, 0, first, GlFeed.DATA_WIDTH, count,
            GLES20.GL_RGBA, GLES20.GL_FLOAT, staging.floatsPadded(data, from, minOf(total, limit - from), total)
        )
        uploaded = data
    }

    /** The context is going away (or the layer stops): the texture goes with it, a later use makes a new one. */
    fun release() {
        if (id != 0) GLES20.glDeleteTextures(1, intArrayOf(id), 0)
        id = 0
        rows = 0
        uploaded = null
        failed = false
        size = floatArrayOf(GlFeed.DATA_WIDTH.toFloat(), 1f)
    }

    private companion object {
        val EMPTY = FloatArray(0)
    }
}
