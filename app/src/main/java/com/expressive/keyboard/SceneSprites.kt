package com.expressive.keyboard

import kotlin.math.atan2

/**
 * 12.3.0 beta 40: the built-in shape `sprite`, a flat picture standing in a 3D scene: 1 wide, 1 high, its feet at `pos`.
 * The renderer turns it to the camera (only round the up axis, so it stays upright) in place of the object's own y rotation.
 * It is drawn with the depth buffer like any model, so models hide it and it hides them.
 */
internal object SceneSprites {
    const val MODEL = "sprite"

    /** Pixels of the picture with less alpha than this are left out, unless the material says otherwise. */
    const val ALPHA_CUT = 0.5f

    /** The y rotation (degrees) that turns a sprite's front back along the camera's view [forward]. */
    fun yaw(forward: FloatArray): Float = Math.toDegrees(atan2(-forward[0], -forward[2]).toDouble()).toFloat()
}
