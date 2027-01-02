package com.expressive.keyboard

import kotlin.math.abs
import kotlin.math.max

/** Optional rendering of a scene, all off by default: `shadows`, `gi` (sky and ground light) and `culling`. Pure Kotlin. */
data class SceneRender(
    val shadows: Boolean = false, val shadowStrength: Float = 0.65f, val shadowSize: Int = 1024, val shadowArea: Float = 20f,
    val gi: Boolean = false, val sky: List<Float> = listOf(0.30f, 0.38f, 0.52f), val ground: List<Float> = listOf(0.16f, 0.13f, 0.10f),
    val culling: Boolean = false,
    val shadowBaked: Boolean = false, val shadowCenter: List<Float> = listOf(0f, 0f, 0f),
    val ao: Boolean = false, val aoStrength: Float = 0.6f, val aoGround: Float = 0f, val aoHeight: Float = 1.5f,
    val autoQuality: Boolean = false,
    /** 12.1.0 beta 27: true once the plugin said anything about `culling` (true or false), so the "cull every scene" switch leaves that scene alone. */
    val cullingSet: Boolean = false,
    /** 12.1.0 beta 27: objects further than this from the camera (world units, measured to the nearest edge of the object's box) are not drawn. 0 = off. */
    val drawDistance: Float = 0f,
    /** 12.2.0 beta 61: far objects are drawn from the lower-detail copies of their models. On by default; `lod: false` keeps a scene at full detail. */
    val lod: Boolean = true,
    /** 12.1.0 beta 67: a sky behind everything: a gradient from [skyBottom] (below the horizon) through [skyHorizon] to [skyTop], with the sun's glow when [skySun]. */
    val skybox: Boolean = false,
    val skyTop: List<Float> = SkyPresets.DAY.top,
    val skyHorizon: List<Float> = SkyPresets.DAY.horizon,
    val skyBottom: List<Float> = SkyPresets.DAY.bottom,
    val skySun: Boolean = true,
    /** 12.2.0 beta 93: "low", "medium", "high" or "" (no preset). */
    val quality: String = "",
    /** 12.2.0 beta 93: 0 off, 1 quarter size with one blur, 2 half size with three. */
    val bloom: Int = 0, val bloomStrength: Float = 0.7f, val bloomThreshold: Float = 0.75f,
    val lightMax: Int = 4,
    /** 12.3.0 beta 1: the colour grade over the whole scene. */
    val look: SceneLook = SceneLook(),
    /** 12.3.0 beta 47: 0 = off, up to 0.8: how much of the last frame stays on the next one. */
    val motionBlur: Float = 0f,
    /** 12.3.0 beta 48: 0 = off, 1 = soft (Reinhard), 2 = film (ACES). Done in the object shader, no extra pass. */
    val tonemap: Int = 0,
    /** 12.3.0 beta 48: how bright lit objects are, 1 = as before. */
    val exposure: Float = 1f,
    /** 12.3.0 beta 49: 0 = Blinn-Phong (as before), 1 = Lambert (no highlight), 2 = half-Lambert (soft, no highlight), 3 = Gouraud (light per vertex, no highlight). */
    val lighting: Int = 0,
    /** 12.3.0 beta 49: light on the edges of lit objects, 0 = off, in the sky colour of [sky]. */
    val rim: Float = 0f,
    /** 12.3.0 beta 49: shadow edge: 0 = by quality (as before), 1 = hard, 2 = 4-tap dithered, 3 = soft 9-tap. */
    val shadowFilter: Int = 0,
    /** 12.3.0 beta 49: how much the fog takes the sun's colour when you look toward it. */
    val fogSun: Float = 0f,
    /** 12.3.0 beta 49: the fog takes the horizon colour of the sky (only with a sky). */
    val fogSky: Boolean = false,
    /** 12.3.0 beta 49: hour of the day, 0 to 24; below 0 = off. Tints sun, ambient and sky, and moves the first sun light. */
    val timeOfDay: Float = -1f,
    /** 12.3.0 beta 50: simple shadows: 0 = off, 1 = blob (soft round), 2 = flat (the object's shape on a flat floor). */
    val dropShadow: Int = 0,
    val dropShadowStrength: Float = 0.5f,
    /** 12.3.0 beta 50: the height of the floor the flat shadows lie on. */
    val shadowFloor: Float = 0f,
    /** 12.3.0 beta 50: darkening near the four closest objects, 0 = off. */
    val contact: Float = 0f,
    /** 12.3.0 beta 51: highlights get stronger where you look along a surface (Fresnel), 0 = off. */
    val edgeShine: Float = 0f
) {
    val dropShadowName: String get() = when (dropShadow) { 1 -> "blob"; 2 -> "flat"; else -> "off" }
    val lightingName: String get() = when (lighting) { 1 -> "lambert"; 2 -> "halfLambert"; 3 -> "gouraud"; else -> "blinn" }
    val shadowFilterName: String get() = when (shadowFilter) { 1 -> "hard"; 2 -> "dither4"; 3 -> "soft9"; else -> "auto" }
    val tonemapName: String get() = when (tonemap) { 1 -> "reinhard"; 2 -> "aces"; else -> "off" }

    /** A negative texel tells the shader to read the shadow picture once; only medium and high ask for the soft edge. */
    fun shadowTexel(size: Int): Float {
        val soft = when (shadowFilter) { 1 -> false; 2, 3 -> true; else -> quality == "medium" || quality == "high" }
        return (if (soft) 1f else -1f) / size
    }

    /** Only the keys [m] names are changed. `shadows` and `gi` take true, false or a table of settings. */
    fun apply(m: Map<*, *>): SceneRender {
        var r = this
        // the preset goes first, so keys named beside it win
        if (m.containsKey("quality")) {
            r = when ((m["quality"] as? String)?.lowercase()) {
                "low" -> r.copy(quality = "low", shadows = true, shadowSize = 512, bloom = 0, lightMax = 4)
                "medium" -> r.copy(quality = "medium", shadows = true, shadowSize = 1024, bloom = 1, lightMax = 8)
                "high" -> r.copy(quality = "high", shadows = true, shadowSize = 2048, bloom = 2, lightMax = 8)
                else -> r.copy(quality = "", lightMax = 4)
            }
        }
        if (m.containsKey("shadows")) {
            val v = m["shadows"]
            val t = v as? Map<*, *>
            r = r.copy(shadows = v == true || t != null)
            if (t != null) r = r.copy(
                shadowStrength = SceneValues.num(t["strength"], r.shadowStrength).coerceIn(0f, 1f),
                shadowSize = SceneValues.num(t["size"], r.shadowSize.toFloat()).toInt().coerceIn(256, 2048),
                shadowArea = SceneValues.num(t["area"], r.shadowArea).coerceIn(1f, 2000f),
                shadowBaked = t["baked"] == true,
                shadowCenter = (t["center"] as? List<*>)?.let { SceneValues.vec3(it, floatArrayOf(0f, 0f, 0f)).toList() } ?: r.shadowCenter
            )
        }
        if (m.containsKey("gi")) {
            val v = m["gi"]
            val t = v as? Map<*, *>
            r = r.copy(gi = v == true || t != null)
            fun colour(x: Any?, d: List<Float>) =
                if (x == null) d else SceneValues.color(x, floatArrayOf(d[0], d[1], d[2], 1f)).take(3)
            if (t != null) r = r.copy(sky = colour(t["sky"], r.sky), ground = colour(t["ground"], r.ground))
        }
        if (m.containsKey("ao")) {
            val v = m["ao"]
            val t = v as? Map<*, *>
            r = r.copy(ao = v == true || t != null)
            if (t != null) r = r.copy(
                aoStrength = SceneValues.num(t["strength"], r.aoStrength).coerceIn(0f, 1f),
                aoGround = SceneValues.num(t["ground"], r.aoGround),
                aoHeight = SceneValues.num(t["height"], r.aoHeight).coerceIn(0.01f, 1000f)
            )
        }
        if (m.containsKey("skybox")) {
            val v = m["skybox"]
            val t = v as? Map<*, *>
            val preset = (v as? String)?.let { SkyPresets.byName(it) }
            r = r.copy(skybox = v == true || t != null || preset != null)
            if (preset != null) r = r.copy(skyTop = preset.top, skyHorizon = preset.horizon, skyBottom = preset.bottom)
            if (t != null) {
                fun colour(x: Any?, d: List<Float>) =
                    if (x == null) d else SceneValues.color(x, floatArrayOf(d[0], d[1], d[2], 1f)).take(3)
                val base = (t["preset"] as? String)?.let { SkyPresets.byName(it) }
                if (base != null) r = r.copy(skyTop = base.top, skyHorizon = base.horizon, skyBottom = base.bottom)
                r = r.copy(
                    skyTop = colour(t["top"], r.skyTop), skyHorizon = colour(t["horizon"], r.skyHorizon), skyBottom = colour(t["bottom"], r.skyBottom),
                    skySun = t["sun"] != false
                )
            }
        }
        if (m.containsKey("bloom")) {
            val v = m["bloom"]
            val t = v as? Map<*, *>
            val level = when {
                t != null -> SceneValues.num(t["level"], 1f).toInt().coerceIn(0, 2)
                v == true -> if (r.bloom > 0) r.bloom else 1
                else -> 0
            }
            r = r.copy(bloom = level)
            if (t != null) r = r.copy(
                bloomStrength = SceneValues.num(t["strength"], r.bloomStrength).coerceIn(0f, 3f),
                bloomThreshold = SceneValues.num(t["threshold"], r.bloomThreshold).coerceIn(0f, 0.99f)
            )
        }
        if (m.containsKey("autoQuality")) r = r.copy(autoQuality = m["autoQuality"] == true)
        if (m.containsKey("culling")) r = r.copy(culling = m["culling"] == true, cullingSet = true)
        if (m.containsKey("drawDistance")) r = r.copy(drawDistance = SceneValues.num(m["drawDistance"], 0f).coerceIn(0f, 100000f))
        if (m.containsKey("lod")) r = r.copy(lod = m["lod"] != false)
        if (m.containsKey("motionBlur")) r = r.copy(motionBlur = SceneValues.num(m["motionBlur"], 0f).coerceIn(0f, 0.8f))
        if (m.containsKey("tonemap")) r = r.copy(tonemap = when ((m["tonemap"] as? String)?.lowercase()) { "reinhard" -> 1; "aces" -> 2; else -> 0 })
        if (m.containsKey("exposure")) r = r.copy(exposure = SceneValues.num(m["exposure"], 1f).coerceIn(0.25f, 4f))
        if (m.containsKey("lighting")) r = r.copy(lighting = when ((m["lighting"] as? String)?.lowercase()) { "lambert" -> 1; "halflambert" -> 2; "gouraud" -> 3; else -> 0 })
        if (m.containsKey("rim")) r = r.copy(rim = SceneValues.num(m["rim"], 0f).coerceIn(0f, 1f))
        if (m.containsKey("shadowFilter")) r = r.copy(shadowFilter = when ((m["shadowFilter"] as? String)?.lowercase()) { "hard" -> 1; "dither4" -> 2; "soft9" -> 3; else -> 0 })
        if (m.containsKey("fogSun")) r = r.copy(fogSun = SceneValues.num(m["fogSun"], 0f).coerceIn(0f, 1f))
        if (m.containsKey("fogSky")) r = r.copy(fogSky = m["fogSky"] == true)
        if (m.containsKey("timeOfDay")) {
            val h = SceneValues.num(m["timeOfDay"], -1f)
            r = r.copy(timeOfDay = if (h < 0f) -1f else h % 24f)
        }
        if (m.containsKey("dropShadows")) r = r.copy(dropShadow = when ((m["dropShadows"] as? String)?.lowercase()) { "blob" -> 1; "flat" -> 2; else -> 0 })
        if (m.containsKey("dropShadowStrength")) r = r.copy(dropShadowStrength = SceneValues.num(m["dropShadowStrength"], 0.5f).coerceIn(0f, 1f))
        if (m.containsKey("shadowFloor")) r = r.copy(shadowFloor = SceneValues.num(m["shadowFloor"], 0f).coerceIn(-1000f, 1000f))
        if (m.containsKey("contactShading")) r = r.copy(contact = SceneValues.num(m["contactShading"], 0f).coerceIn(0f, 1f))
        if (m.containsKey("edgeShine")) r = r.copy(edgeShine = SceneValues.num(m["edgeShine"], 0f).coerceIn(0f, 1f))
        if (m.containsKey("look")) r = r.copy(look = SceneLook.from(m["look"], r.look))
        return r
    }
}

/**
 * 12.3.0 beta 49: what an hour of the day looks like. The tints multiply the scene's own sun and ambient light, so noon is the scene
 * as its creator lit it. At night the "sun" is a dim moon. Pure Kotlin.
 */
object DayNight {
    class Moment(
        val sunDir: FloatArray, val sunTint: FloatArray, val ambientTint: FloatArray,
        val top: List<Float>, val horizon: List<Float>, val bottom: List<Float>
    )

    private class Key(val hour: Float, val sun: List<Float>, val ambient: List<Float>, val sky: SkyPresets.Preset)

    private val NIGHT = listOf(0.18f, 0.22f, 0.38f) to listOf(0.35f, 0.40f, 0.60f)
    private val DAWN = listOf(1.00f, 0.62f, 0.40f) to listOf(0.75f, 0.65f, 0.70f)
    private val NOON = listOf(1f, 1f, 1f) to listOf(1f, 1f, 1f)

    private val keys by lazy {
        fun k(h: Float, l: Pair<List<Float>, List<Float>>, s: SkyPresets.Preset) = Key(h, l.first, l.second, s)
        listOf(
            k(0f, NIGHT, SkyPresets.NIGHT), k(5f, NIGHT, SkyPresets.NIGHT), k(6.5f, DAWN, SkyPresets.SUNSET),
            k(9f, NOON, SkyPresets.DAY), k(16f, NOON, SkyPresets.DAY), k(18f, DAWN, SkyPresets.SUNSET),
            k(19.5f, NIGHT, SkyPresets.NIGHT), k(24f, NIGHT, SkyPresets.NIGHT)
        )
    }

    fun at(hour: Float): Moment {
        val h = hour.coerceIn(0f, 24f)
        val i = keys.indexOfLast { it.hour <= h }.coerceIn(0, keys.size - 2)
        val a = keys[i]
        val b = keys[i + 1]
        val t = ((h - a.hour) / (b.hour - a.hour)).coerceIn(0f, 1f)
        fun mix(x: List<Float>, y: List<Float>) = List(3) { x[it] + (y[it] - x[it]) * t }
        // sun from 6 to 18, moon for the rest; both rise on one side and set on the other
        val arc = (((h - 6f + 24f) % 12f) / 12f) * Math.PI.toFloat()
        val up = kotlin.math.sin(arc)
        val x = kotlin.math.cos(arc)
        val y = maxOf(up, 0.12f)
        val z = 0.35f
        val len = kotlin.math.sqrt(x * x + y * y + z * z)
        // the light fades out at the horizon, so the swap from sun to moon does not show
        val fade = (up / 0.25f).coerceIn(0f, 1f)
        val sun = mix(a.sun, b.sun)
        return Moment(
            floatArrayOf(x / len, y / len, z / len),
            floatArrayOf(sun[0] * fade, sun[1] * fade, sun[2] * fade),
            mix(a.ambient, b.ambient).toFloatArray(),
            mix(a.sky.top, b.sky.top), mix(a.sky.horizon, b.sky.horizon), mix(a.sky.bottom, b.sky.bottom)
        )
    }
}

/** 12.3.0 beta 1: how a whole scene is graded. [preset] is the name of a ready look, or "" for own values. Pure Kotlin. */
data class SceneLook(
    val preset: String = "", val brightness: Float = 0f, val contrast: Float = 1f, val saturation: Float = 1f,
    val tint: List<Float> = listOf(1f, 1f, 1f), val vignette: Float = 0f
) {
    val neutral: Boolean
        get() = brightness == 0f && contrast == 1f && saturation == 1f && vignette == 0f && tint.all { it == 1f }

    /** What a scene file or a patch writes: the preset's name, or the values. */
    fun toValue(): Any =
        if (preset.isNotEmpty()) preset
        else linkedMapOf<String, Any?>(
            "brightness" to brightness, "contrast" to contrast, "saturation" to saturation, "tint" to tint, "vignette" to vignette
        )

    companion object {
        val WAR_FILM = SceneLook("warFilm", -0.03f, 1.15f, 0.55f, listOf(0.92f, 1f, 0.88f), 0.35f)
        val LEGACY_SUNSET = SceneLook("legacySunset", 0.02f, 1.08f, 1.2f, listOf(1.08f, 0.98f, 0.86f), 0.2f)

        fun byName(n: String): SceneLook? = when (n.lowercase().filter { it.isLetter() }) {
            "clean", "off" -> SceneLook()
            "warfilm" -> WAR_FILM
            "legacysunset" -> LEGACY_SUNSET
            else -> null
        }

        /** [v] is a preset name, false, or a table that changes [now] (or its own `preset`). Anything else keeps [now]. */
        fun from(v: Any?, now: SceneLook): SceneLook {
            if (v == false) return SceneLook()
            if (v is String) return byName(v) ?: now
            val t = v as? Map<*, *> ?: return now
            val base = (t["preset"] as? String)?.let { byName(it) } ?: now
            val own = t.keys.any { it != "preset" }
            val tint = (t["tint"] as? List<*>)?.takeIf { it.size >= 3 }
            return SceneLook(
                if (own) "" else base.preset,
                SceneValues.num(t["brightness"], base.brightness).coerceIn(-0.5f, 0.5f),
                SceneValues.num(t["contrast"], base.contrast).coerceIn(0.5f, 1.5f),
                SceneValues.num(t["saturation"], base.saturation).coerceIn(0f, 2f),
                if (tint == null) base.tint else List(3) { SceneValues.num(tint[it], base.tint[it]).coerceIn(0f, 2f) },
                SceneValues.num(t["vignette"], base.vignette).coerceIn(0f, 1f)
            )
        }
    }
}

/**
 * 12.1.0 beta 67: ready colours for the sky: the top of the sky, the horizon, below the horizon, and the fog colour that melts into the horizon.
 * Pure Kotlin.
 */
object SkyPresets {
    class Preset(val name: String, val top: List<Float>, val horizon: List<Float>, val bottom: List<Float>, val fog: List<Float>)

    val DAY = Preset("day", listOf(0.20f, 0.45f, 0.85f), listOf(0.72f, 0.85f, 0.96f), listOf(0.32f, 0.36f, 0.32f), listOf(0.72f, 0.85f, 0.96f))
    val SUNSET = Preset("sunset", listOf(0.18f, 0.22f, 0.50f), listOf(0.98f, 0.60f, 0.36f), listOf(0.25f, 0.18f, 0.20f), listOf(0.90f, 0.58f, 0.42f))
    val NIGHT = Preset("night", listOf(0.01f, 0.02f, 0.09f), listOf(0.08f, 0.11f, 0.22f), listOf(0.02f, 0.02f, 0.04f), listOf(0.06f, 0.08f, 0.16f))
    val OVERCAST = Preset("overcast", listOf(0.52f, 0.57f, 0.63f), listOf(0.78f, 0.80f, 0.82f), listOf(0.40f, 0.42f, 0.42f), listOf(0.74f, 0.76f, 0.78f))

    val all = listOf(DAY, SUNSET, NIGHT, OVERCAST)

    fun byName(n: String): Preset? = all.firstOrNull { it.name.equals(n.trim(), ignoreCase = true) }
}

/** Lowers the cost of the effects while frames come late: level 0 full, 1 half size shadows, 2 no shadows. */
class AutoQuality {
    var level = 0
        private set
    private var slow = 0
    private var fast = 0

    /** [frameMs] since the last frame, [targetMs] what the layer's fps asks for. Long pauses (nothing moved) are ignored. */
    fun frame(frameMs: Float, targetMs: Float) {
        if (frameMs <= 0f || frameMs > 250f) return
        if (frameMs > targetMs * 1.35f) { slow++; fast = 0 } else { fast++; if (slow > 0) slow-- }
        if (slow >= 45 && level < 2) { level++; slow = 0 }
        // going back up needs a long smooth stretch, so the picture does not flicker between levels
        if (fast >= 600 && level > 0) { level--; fast = 0 }
    }
}

object SceneEffects {
    /** [model] mirrored in the flat plane y = [h] (column-major). */
    fun mirrored(model: FloatArray, h: Float): FloatArray =
        Mat4.multiply(floatArrayOf(1f, 0f, 0f, 0f, 0f, -1f, 0f, 0f, 0f, 0f, 1f, 0f, 0f, 2f * h, 0f, 1f), model)

    /**
     * The matrix of the sun's shadow picture (column-major): a box of half size [area] around [focus], seen from the direction
     * [toSun] points to. The focus is snapped to whole texels of a [size] picture so that shadow edges do not crawl.
     */
    fun sunMatrix(toSun: FloatArray, focus: FloatArray, area: Float, size: Int): FloatArray {
        val z = Mat4.normalize(toSun.copyOf(3))
        val up = if (abs(z[1]) > 0.99f) floatArrayOf(0f, 0f, 1f) else floatArrayOf(0f, 1f, 0f)
        val x = Mat4.normalize(Mat4.cross(up, z))
        val y = Mat4.cross(z, x)
        val texel = 2f * area / size
        val cx = Math.round(Mat4.dot(x, focus) / texel) * texel
        val cy = Math.round(Mat4.dot(y, focus) / texel) * texel
        val cz = Mat4.dot(z, focus)
        val depth = area * 4f
        val s = 1f / area
        val d = -1f / depth
        return floatArrayOf(
            x[0] * s, y[0] * s, z[0] * d, 0f,
            x[1] * s, y[1] * s, z[1] * d, 0f,
            x[2] * s, y[2] * s, z[2] * d, 0f,
            -cx * s, -cy * s, -cz * d, 1f
        )
    }

    /** False when the box [b] (min xyz, max xyz) of a model lies wholly outside one side of the view. [grow] widens it. */
    fun visible(viewProj: FloatArray, model: FloatArray, b: FloatArray, grow: Float): Boolean {
        val m = Mat4.multiply(viewProj, model)
        val pad = grow * max(b[3] - b[0], max(b[4] - b[1], b[5] - b[2]))
        var outside = 63
        for (i in 0 until 8) {
            val px = if (i and 1 == 0) b[0] - pad else b[3] + pad
            val py = if (i and 2 == 0) b[1] - pad else b[4] + pad
            val pz = if (i and 4 == 0) b[2] - pad else b[5] + pad
            val cx = m[0] * px + m[4] * py + m[8] * pz + m[12]
            val cy = m[1] * px + m[5] * py + m[9] * pz + m[13]
            val cz = m[2] * px + m[6] * py + m[10] * pz + m[14]
            val w = m[3] * px + m[7] * py + m[11] * pz + m[15]
            var o = 0
            if (cx < -w) o = o or 1
            if (cx > w) o = o or 2
            if (cy < -w) o = o or 4
            if (cy > w) o = o or 8
            if (cz < -w) o = o or 16
            if (cz > w) o = o or 32
            outside = outside and o
        }
        return outside == 0
    }
}
