package com.expressive.keyboard

/**
 * 12.1.0 alpha 17: what one instance of an instanced draw carries and where it sits. This is the one place for the attribute numbers
 * of the shader, the attribute pointers of the renderer and the packing of the numbers, so the three cannot drift apart.
 * An instance is 34 floats (136 bytes): the model matrix, the normal matrix, the colour, the emissive colour with the specular
 * strength, and the shininess. Everything else (texture, unlit, alpha cut, reflect, double sided) is the same for a whole group.
 */
internal object InstanceLayout {
    /** Attribute numbers. 0 to 2 are the mesh (position, normal, uv). */
    const val LOC_MODEL = 5      // four vec4: the columns of the model matrix (5 to 8)
    const val LOC_NORMAL = 9     // three vec3: the columns of the normal matrix (9 to 11)
    const val LOC_COLOR = 12     // vec4
    const val LOC_EM_SPEC = 13   // vec4: emissive red, green, blue, specular
    const val LOC_SHININESS = 14 // float

    const val OFF_MODEL = 0
    const val OFF_NORMAL = 16
    const val OFF_COLOR = 25
    const val OFF_EM_SPEC = 29
    const val OFF_SHININESS = 33
    const val FLOATS = 34
    const val BYTES = FLOATS * 4

    /** Every instance attribute, in order: its number, its number of floats and where it starts (in floats) inside an instance. */
    val LOCS = intArrayOf(LOC_MODEL, LOC_MODEL + 1, LOC_MODEL + 2, LOC_MODEL + 3, LOC_NORMAL, LOC_NORMAL + 1, LOC_NORMAL + 2, LOC_COLOR, LOC_EM_SPEC, LOC_SHININESS)
    val SIZES = intArrayOf(4, 4, 4, 4, 3, 3, 3, 4, 4, 1)
    val OFFSETS = intArrayOf(OFF_MODEL, OFF_MODEL + 4, OFF_MODEL + 8, OFF_MODEL + 12, OFF_NORMAL, OFF_NORMAL + 3, OFF_NORMAL + 6, OFF_COLOR, OFF_EM_SPEC, OFF_SHININESS)

    /** A group of fewer surfaces than this is drawn the old way: setting up the instance attributes costs about as much as it saves. */
    const val MIN_GROUP = 3

    /** Solid surfaces: since the parts keep their instancing vertex arrays, two of a kind are already worth one call. */
    const val MIN_SOLID_GROUP = 2

    /** Writes one instance at [at] (in floats) of [dst]. [model] holds 16 numbers, [normal] 9, [color] 4 and [emissive] 3. */
    fun write(dst: FloatArray, at: Int, model: FloatArray, normal: FloatArray, color: FloatArray, emissive: FloatArray, specular: Float, shininess: Float) {
        System.arraycopy(model, 0, dst, at + OFF_MODEL, 16)
        System.arraycopy(normal, 0, dst, at + OFF_NORMAL, 9)
        System.arraycopy(color, 0, dst, at + OFF_COLOR, 4)
        dst[at + OFF_EM_SPEC] = emissive[0]
        dst[at + OFF_EM_SPEC + 1] = emissive[1]
        dst[at + OFF_EM_SPEC + 2] = emissive[2]
        dst[at + OFF_EM_SPEC + 3] = specular
        dst[at + OFF_SHININESS] = shininess
    }
}
