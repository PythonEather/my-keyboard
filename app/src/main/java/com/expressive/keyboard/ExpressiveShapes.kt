@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.foundation.ExperimentalFoundationApi::class,
    androidx.compose.ui.text.ExperimentalTextApi::class
)

package com.expressive.keyboard

import android.Manifest
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.graphics.Color as AndroidColor
import android.graphics.Paint as AndroidPaint
import android.graphics.Typeface as AndroidTypeface
import android.graphics.drawable.ColorDrawable
import android.inputmethodservice.InputMethodService
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.provider.OpenableColumns
import android.provider.Settings
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.text.InputType
import android.view.HapticFeedbackConstants
import android.view.KeyEvent
import android.view.View
import android.view.Window
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputMethodManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.*
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.layout.*
import androidx.compose.ui.platform.*
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.*
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.*
import androidx.compose.ui.unit.*
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.core.view.inputmethod.EditorInfoCompat
import androidx.core.view.inputmethod.InputConnectionCompat
import androidx.core.view.inputmethod.InputContentInfoCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import coil.ImageLoader
import coil.compose.AsyncImage
import coil.decode.GifDecoder
import coil.decode.ImageDecoderDecoder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt
import androidx.graphics.shapes.CornerRounding
import androidx.graphics.shapes.RoundedPolygon
import androidx.graphics.shapes.star
import androidx.graphics.shapes.toPath

// ============================================================================
// 1. ФИГУРЫ MATERIAL 3 EXPRESSIVE
// Формы — официальные MaterialShapes из material3 (androidx.graphics.shapes.RoundedPolygon).
// Если пользователь сам поменял число волн или их глубину, фигура строится тем же способом,
// что и в MaterialShapes: RoundedPolygon.star со скруглёнными вершинами.
// ============================================================================

/** SINE/LOBES — волны, число и глубину можно менять; CIRCLE — круг; FIXED — готовая форма MaterialShapes, как есть. */
enum class ShapeProfile { SINE, LOBES, CIRCLE, FIXED }

enum class ExpressiveShapePreset(
    val id: String,
    val title: String,
    val profile: ShapeProfile,
    val defaultWaves: Int,
    val defaultAmplitude: Float
) {
    COOKIE_12("COOKIE_12", "Печенька", ShapeProfile.SINE, 12, 6f),
    SUNNY_8("WAVY_8", "Солнце", ShapeProfile.SINE, 8, 8f),
    FLOWER_6("FLOWER_6", "Цветок", ShapeProfile.LOBES, 6, 10f),
    CLOVER_4("CLOVER_4", "Клевер", ShapeProfile.LOBES, 4, 12f),
    CIRCLE("CIRCLE", "Круг", ShapeProfile.CIRCLE, 12, 0f),
    SQUARE("SQUARE", "Квадрат", ShapeProfile.FIXED, 12, 6f),
    SLANTED("SLANTED", "Наклон", ShapeProfile.FIXED, 12, 6f),
    ARCH("ARCH", "Арка", ShapeProfile.FIXED, 12, 6f),
    SEMICIRCLE("SEMICIRCLE", "Полукруг", ShapeProfile.FIXED, 12, 6f),
    OVAL("OVAL", "Овал", ShapeProfile.FIXED, 12, 6f),
    PILL("PILL", "Таблетка", ShapeProfile.FIXED, 12, 6f),
    TRIANGLE("TRIANGLE", "Треугольник", ShapeProfile.FIXED, 12, 6f),
    ARROW("ARROW", "Стрелка", ShapeProfile.FIXED, 12, 6f),
    FAN("FAN", "Веер", ShapeProfile.FIXED, 12, 6f),
    DIAMOND("DIAMOND", "Ромб", ShapeProfile.FIXED, 12, 6f),
    CLAMSHELL("CLAMSHELL", "Ракушка", ShapeProfile.FIXED, 12, 6f),
    PENTAGON("PENTAGON", "Пятиугольник", ShapeProfile.FIXED, 12, 6f),
    GEM("GEM", "Самоцвет", ShapeProfile.FIXED, 12, 6f),
    VERY_SUNNY("VERY_SUNNY", "Яркое солнце", ShapeProfile.FIXED, 12, 6f),
    COOKIE_4("COOKIE_4", "Печенька 4", ShapeProfile.FIXED, 12, 6f),
    COOKIE_6("COOKIE_6", "Печенька 6", ShapeProfile.FIXED, 12, 6f),
    COOKIE_7("COOKIE_7", "Печенька 7", ShapeProfile.FIXED, 12, 6f),
    COOKIE_9("COOKIE_9", "Печенька 9", ShapeProfile.FIXED, 12, 6f),
    CLOVER_8("CLOVER_8", "Клевер 8", ShapeProfile.FIXED, 12, 6f),
    BURST("BURST", "Вспышка", ShapeProfile.FIXED, 12, 6f),
    SOFT_BURST("SOFT_BURST", "Мягкая вспышка", ShapeProfile.FIXED, 12, 6f),
    BOOM("BOOM", "Бум", ShapeProfile.FIXED, 12, 6f),
    SOFT_BOOM("SOFT_BOOM", "Мягкий бум", ShapeProfile.FIXED, 12, 6f),
    PUFFY("PUFFY", "Пышная", ShapeProfile.FIXED, 12, 6f),
    PUFFY_DIAMOND("PUFFY_DIAMOND", "Пышный ромб", ShapeProfile.FIXED, 12, 6f),
    GHOSTISH("GHOSTISH", "Привидение", ShapeProfile.FIXED, 12, 6f),
    PIXEL_CIRCLE("PIXEL_CIRCLE", "Пиксельный круг", ShapeProfile.FIXED, 12, 6f),
    PIXEL_TRIANGLE("PIXEL_TRIANGLE", "Пиксельный треугольник", ShapeProfile.FIXED, 12, 6f),
    BUN("BUN", "Булочка", ShapeProfile.FIXED, 12, 6f),
    HEART("HEART", "Сердце", ShapeProfile.FIXED, 12, 6f),
    // 11.2.36: more ready shapes, built in ShapeBank
    SQUIRCLE("SQUIRCLE", "Squircle", ShapeProfile.FIXED, 12, 6f),
    SQUARE_SOFT("SQUARE_SOFT", "Soft square", ShapeProfile.FIXED, 12, 6f),
    COOKIE_5("COOKIE_5", "Cookie 5", ShapeProfile.FIXED, 12, 6f),
    COOKIE_8("COOKIE_8", "Cookie 8", ShapeProfile.FIXED, 12, 6f),
    COOKIE_10("COOKIE_10", "Cookie 10", ShapeProfile.FIXED, 12, 6f),
    COOKIE_14("COOKIE_14", "Cookie 14", ShapeProfile.FIXED, 12, 6f),
    COOKIE_16("COOKIE_16", "Cookie 16", ShapeProfile.FIXED, 12, 6f),
    COOKIE_20("COOKIE_20", "Cookie 20", ShapeProfile.FIXED, 12, 6f),
    FLOWER_5("FLOWER_5", "Flower 5", ShapeProfile.FIXED, 12, 6f),
    FLOWER_7("FLOWER_7", "Flower 7", ShapeProfile.FIXED, 12, 6f),
    FLOWER_8("FLOWER_8", "Flower 8", ShapeProfile.FIXED, 12, 6f),
    FLOWER_10("FLOWER_10", "Flower 10", ShapeProfile.FIXED, 12, 6f),
    DAISY_12("DAISY_12", "Daisy", ShapeProfile.FIXED, 12, 6f),
    CLOVER_3("CLOVER_3", "Clover 3", ShapeProfile.FIXED, 12, 6f),
    CLOVER_5("CLOVER_5", "Clover 5", ShapeProfile.FIXED, 12, 6f),
    CLOVER_6("CLOVER_6", "Clover 6", ShapeProfile.FIXED, 12, 6f),
    STAR_5("STAR_5", "Star 5", ShapeProfile.FIXED, 12, 6f),
    STAR_5_SOFT("STAR_5_SOFT", "Soft star", ShapeProfile.FIXED, 12, 6f),
    STAR_6("STAR_6", "Star 6", ShapeProfile.FIXED, 12, 6f),
    STAR_7("STAR_7", "Star 7", ShapeProfile.FIXED, 12, 6f),
    STAR_8("STAR_8", "Star 8", ShapeProfile.FIXED, 12, 6f),
    STAR_10("STAR_10", "Star 10", ShapeProfile.FIXED, 12, 6f),
    STAR_12("STAR_12", "Star 12", ShapeProfile.FIXED, 12, 6f),
    STAR_16("STAR_16", "Star 16", ShapeProfile.FIXED, 12, 6f),
    SPARKLE_4("SPARKLE_4", "Sparkle 4", ShapeProfile.FIXED, 12, 6f),
    SPARKLE_6("SPARKLE_6", "Sparkle 6", ShapeProfile.FIXED, 12, 6f),
    SPARKLE_8("SPARKLE_8", "Sparkle 8", ShapeProfile.FIXED, 12, 6f),
    SHURIKEN("SHURIKEN", "Shuriken", ShapeProfile.FIXED, 12, 6f),
    BADGE_8("BADGE_8", "Badge 8", ShapeProfile.FIXED, 12, 6f),
    BADGE_10("BADGE_10", "Badge 10", ShapeProfile.FIXED, 12, 6f),
    BADGE_12("BADGE_12", "Badge 12", ShapeProfile.FIXED, 12, 6f),
    BADGE_16("BADGE_16", "Badge 16", ShapeProfile.FIXED, 12, 6f),
    BADGE_20("BADGE_20", "Badge 20", ShapeProfile.FIXED, 12, 6f),
    GEAR_6("GEAR_6", "Gear 6", ShapeProfile.FIXED, 12, 6f),
    GEAR_8("GEAR_8", "Gear 8", ShapeProfile.FIXED, 12, 6f),
    GEAR_10("GEAR_10", "Gear 10", ShapeProfile.FIXED, 12, 6f),
    GEAR_12("GEAR_12", "Gear 12", ShapeProfile.FIXED, 12, 6f),
    SAW_12("SAW_12", "Saw", ShapeProfile.FIXED, 12, 6f),
    COG_SOFT_8("COG_SOFT_8", "Soft cog", ShapeProfile.FIXED, 12, 6f),
    TRIANGLE_SOFT("TRIANGLE_SOFT", "Soft triangle", ShapeProfile.FIXED, 12, 6f),
    TRIANGLE_ROUND("TRIANGLE_ROUND", "Round triangle", ShapeProfile.FIXED, 12, 6f),
    TRIANGLE_DOWN("TRIANGLE_DOWN", "Triangle down", ShapeProfile.FIXED, 12, 6f),
    TILT_SQUARE("TILT_SQUARE", "Tilted square", ShapeProfile.FIXED, 12, 6f),
    PENTAGON_SOFT("PENTAGON_SOFT", "Soft pentagon", ShapeProfile.FIXED, 12, 6f),
    HEXAGON("HEXAGON", "Hexagon", ShapeProfile.FIXED, 12, 6f),
    HEXAGON_FLAT("HEXAGON_FLAT", "Flat hexagon", ShapeProfile.FIXED, 12, 6f),
    HEXAGON_SOFT("HEXAGON_SOFT", "Soft hexagon", ShapeProfile.FIXED, 12, 6f),
    HEPTAGON("HEPTAGON", "Heptagon", ShapeProfile.FIXED, 12, 6f),
    OCTAGON("OCTAGON", "Octagon", ShapeProfile.FIXED, 12, 6f),
    OCTAGON_SOFT("OCTAGON_SOFT", "Soft octagon", ShapeProfile.FIXED, 12, 6f),
    NONAGON("NONAGON", "Nonagon", ShapeProfile.FIXED, 12, 6f),
    DECAGON("DECAGON", "Decagon", ShapeProfile.FIXED, 12, 6f),
    DODECAGON("DODECAGON", "Dodecagon", ShapeProfile.FIXED, 12, 6f),
    PLUS("PLUS", "Plus", ShapeProfile.FIXED, 12, 6f),
    CROSS("CROSS", "Cross", ShapeProfile.FIXED, 12, 6f),
    DROP("DROP", "Drop", ShapeProfile.FIXED, 12, 6f),
    LEAF("LEAF", "Leaf", ShapeProfile.FIXED, 12, 6f),
    SHIELD("SHIELD", "Shield", ShapeProfile.FIXED, 12, 6f),
    HOUSE("HOUSE", "House", ShapeProfile.FIXED, 12, 6f),
    ARROWHEAD("ARROWHEAD", "Arrowhead", ShapeProfile.FIXED, 12, 6f),
    KITE("KITE", "Kite", ShapeProfile.FIXED, 12, 6f),
    TRAPEZOID("TRAPEZOID", "Trapezoid", ShapeProfile.FIXED, 12, 6f),
    BLOB_1("BLOB_1", "Blob 1", ShapeProfile.FIXED, 12, 6f),
    BLOB_2("BLOB_2", "Blob 2", ShapeProfile.FIXED, 12, 6f),
    BLOB_3("BLOB_3", "Blob 3", ShapeProfile.FIXED, 12, 6f),
    BLOB_4("BLOB_4", "Blob 4", ShapeProfile.FIXED, 12, 6f),
    BLOB_5("BLOB_5", "Blob 5", ShapeProfile.FIXED, 12, 6f),
    BLOB_6("BLOB_6", "Blob 6", ShapeProfile.FIXED, 12, 6f),
    BLOB_7("BLOB_7", "Blob 7", ShapeProfile.FIXED, 12, 6f),
    BLOB_8("BLOB_8", "Blob 8", ShapeProfile.FIXED, 12, 6f);

    /** Та же фигура из набора MaterialShapes. */
    @OptIn(ExperimentalMaterial3ExpressiveApi::class)
    val material: RoundedPolygon
        get() = when (this) {
            COOKIE_12 -> MaterialShapes.Cookie12Sided
            SUNNY_8 -> MaterialShapes.Sunny
            FLOWER_6 -> MaterialShapes.Flower
            CLOVER_4 -> MaterialShapes.Clover4Leaf
            CIRCLE -> MaterialShapes.Circle
            SQUARE -> MaterialShapes.Square
            SLANTED -> MaterialShapes.Slanted
            ARCH -> MaterialShapes.Arch
            SEMICIRCLE -> MaterialShapes.SemiCircle
            OVAL -> MaterialShapes.Oval
            PILL -> MaterialShapes.Pill
            TRIANGLE -> MaterialShapes.Triangle
            ARROW -> MaterialShapes.Arrow
            FAN -> MaterialShapes.Fan
            DIAMOND -> MaterialShapes.Diamond
            CLAMSHELL -> MaterialShapes.ClamShell
            PENTAGON -> MaterialShapes.Pentagon
            GEM -> MaterialShapes.Gem
            VERY_SUNNY -> MaterialShapes.VerySunny
            COOKIE_4 -> MaterialShapes.Cookie4Sided
            COOKIE_6 -> MaterialShapes.Cookie6Sided
            COOKIE_7 -> MaterialShapes.Cookie7Sided
            COOKIE_9 -> MaterialShapes.Cookie9Sided
            CLOVER_8 -> MaterialShapes.Clover8Leaf
            BURST -> MaterialShapes.Burst
            SOFT_BURST -> MaterialShapes.SoftBurst
            BOOM -> MaterialShapes.Boom
            SOFT_BOOM -> MaterialShapes.SoftBoom
            PUFFY -> MaterialShapes.Puffy
            PUFFY_DIAMOND -> MaterialShapes.PuffyDiamond
            GHOSTISH -> MaterialShapes.Ghostish
            PIXEL_CIRCLE -> MaterialShapes.PixelCircle
            PIXEL_TRIANGLE -> MaterialShapes.PixelTriangle
            BUN -> MaterialShapes.Bun
            HEART -> MaterialShapes.Heart
            else -> ShapeBank.build(this)
        }

    /** Можно ли менять число и глубину волн (у готовых форм и круга ползунки не нужны). */
    val tunable: Boolean get() = profile == ShapeProfile.SINE || profile == ShapeProfile.LOBES

    companion object {
        fun fromId(id: String): ExpressiveShapePreset = entries.firstOrNull { it.id == id } ?: COOKIE_12

        /** Компактные «круглые» формы для украшений: значки плагинов и плиток (полукруг, стрелка и т.п. там смотрятся плохо). */
        /** Shapes a letter bubble can take: the decorative ones and the roundish new ones. The rest become a rounded box. */
        val popupFriendly: Set<ExpressiveShapePreset> by lazy { decorative.toSet() + ShapeBank.letterFriendly }

        val decorative: List<ExpressiveShapePreset> = listOf(
            COOKIE_12, SUNNY_8, FLOWER_6, CLOVER_4, COOKIE_6, COOKIE_7, COOKIE_9, CLOVER_8,
            SOFT_BURST, VERY_SUNNY, PUFFY, GEM, PENTAGON, SQUARE
        )
    }
}

@Immutable
data class WavySpec(val profile: ShapeProfile, val waves: Int, val amplitude: Float, val preset: ExpressiveShapePreset? = null) {
    companion object {
        val Circle = WavySpec(ShapeProfile.CIRCLE, 12, 0f, ExpressiveShapePreset.CIRCLE)
        fun of(preset: ExpressiveShapePreset) = WavySpec(preset.profile, preset.defaultWaves, preset.defaultAmplitude / 100f, preset)
    }
}

/**
 * Сколько выразительных форм в интерфейсе (настройка «Формы» в первой настройке и в «Цвета и фон»):
 * FULL — везде, как задумано в Expressive; ACCENTS — только у главных кнопок (меню и микрофон
 * клавиатуры, главная карточка), остальное — круги и скругления; NONE — без волнистых форм.
 */
object ShapeAmount {
    const val FULL = "FULL"
    const val ACCENTS = "ACCENTS"
    const val NONE = "NONE"
}

/** Форма для главного акцента: исчезает только в режиме «без форм». */
fun WavySpec.accent(settings: KeyboardSettings): WavySpec = if (settings.shapeAmount == ShapeAmount.NONE) WavySpec.Circle else this

/** Форма для украшений (плитки, цвета, всплывающие буквы): только в режиме «много форм». */
fun WavySpec.decor(settings: KeyboardSettings): WavySpec = if (settings.shapeAmount == ShapeAmount.FULL) this else WavySpec.Circle

/** Нормализованная (0..1) фигура в виде android-пути — строится один раз на фигуру. */
private val unitPaths = ConcurrentHashMap<WavySpec, android.graphics.Path>()

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
private fun polygonFor(spec: WavySpec): RoundedPolygon {
    val preset = spec.preset
    if (spec.profile == ShapeProfile.CIRCLE) return MaterialShapes.Circle
    // готовые формы: волны и глубина на них не влияют
    if (spec.profile == ShapeProfile.FIXED) return (preset ?: ExpressiveShapePreset.CIRCLE).material
    if (preset != null && spec.waves == preset.defaultWaves && abs(spec.amplitude - preset.defaultAmplitude / 100f) < 0.001f) {
        return preset.material
    }
    val waves = spec.waves.coerceIn(3, 24)
    val amp = spec.amplitude.coerceIn(0f, 0.16f)
    return when (spec.profile) {
        // «печенька»: вершины-волны со скруглением, как Cookie9Sided / Cookie12Sided
        ShapeProfile.SINE -> RoundedPolygon.star(
            numVerticesPerRadius = waves, radius = 1f, innerRadius = (1f - amp * 2.2f).coerceIn(0.5f, 1f),
            rounding = CornerRounding(0.5f), innerRounding = CornerRounding(0.5f)
        )
        // «цветок» и «клевер»: круглые лепестки и острые впадины между ними
        else -> RoundedPolygon.star(
            numVerticesPerRadius = waves, radius = 1f, innerRadius = (1f - amp * 3.5f).coerceIn(0.35f, 0.95f),
            rounding = CornerRounding(1f), innerRounding = CornerRounding(0.15f)
        )
    }.normalized()
}

private fun isPresetDefault(spec: WavySpec): Boolean {
    val preset = spec.preset ?: return false
    return spec.waves == preset.defaultWaves && abs(spec.amplitude - preset.defaultAmplitude / 100f) < 0.001f
}

/**
 * Своя «печенька»/«солнце» (число или глубина волн изменены): синусоида по кругу, как до 11.1.10.
 * RoundedPolygon.star со скруглением 0.5 превращал глубокие волны в кляксу — звёздочки (5 волн, большая глубина)
 * стало не сделать; а при глубине 0 внутренний радиус равнялся внешнему, и star() ронял клавиатуру.
 */
private fun sinePath(spec: WavySpec, out: android.graphics.Path) {
    val waves = spec.waves.coerceIn(3, 24)
    val amp = spec.amplitude.coerceIn(0f, 0.16f)
    val steps = (waves * 20).coerceIn(120, 400)
    for (i in 0 until steps) {
        val t = i.toDouble() / steps * 2.0 * PI
        val k = 1f - amp + amp * cos(waves * t).toFloat()
        val a = t - PI / 2.0
        val x = 0.5f + 0.5f * k * cos(a).toFloat()
        val y = 0.5f + 0.5f * k * sin(a).toFloat()
        if (i == 0) out.moveTo(x, y) else out.lineTo(x, y)
    }
    out.close()
}

private fun unitPath(spec: WavySpec): android.graphics.Path = unitPaths.getOrPut(spec) {
    android.graphics.Path().also { p ->
        if (spec.profile == ShapeProfile.SINE && !isPresetDefault(spec)) sinePath(spec, p)
        else runCatching { polygonFor(spec).toPath(p) }.onFailure { p.reset(); p.addOval(0f, 0f, 1f, 1f, android.graphics.Path.Direction.CW) }
    }
}

private val shapeMatrix = ThreadLocal.withInitial { android.graphics.Matrix() }

fun buildWavyPath(spec: WavySpec, cx: Float, cy: Float, radius: Float, path: Path = Path()): Path {
    path.reset()
    val m = shapeMatrix.get()!!
    m.setScale(radius * 2f, radius * 2f)
    m.postTranslate(cx - radius, cy - radius)
    unitPath(spec).transform(m, path.asAndroidPath())
    return path
}

/** Форма как Shape для clip/background — из той же фигуры. */
class WavyShape(private val spec: WavySpec) : androidx.compose.ui.graphics.Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline =
        Outline.Generic(buildWavyPath(spec, size.width / 2f, size.height / 2f, min(size.width, size.height) / 2f))
}

/**
 * 12.2.1 beta 44: a wavy shape is drawn once into a white picture and then only tinted and turned. Drawing the dented path
 * itself on every frame was slow on weak GPUs. The colour is not part of the key, so a colour animation reuses the picture.
 */
private val wavyMasks = android.util.LruCache<Triple<WavySpec, Int, Int>, ImageBitmap>(24)

/** null for a circle (already cheap) and for sizes too large to keep as a picture: the caller draws the path then. */
private fun wavyMask(spec: WavySpec, size: Size): ImageBitmap? {
    if (spec.profile == ShapeProfile.CIRCLE) return null
    val w = size.width.roundToInt()
    val h = size.height.roundToInt()
    if (w !in 1..384 || h !in 1..384) return null
    val key = Triple(spec, w, h)
    wavyMasks.get(key)?.let { return it }
    val bitmap = android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888)
    val path = buildWavyPath(spec, w / 2f, h / 2f, min(w, h) / 2f)
    val paint = AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG).apply { color = android.graphics.Color.WHITE }
    android.graphics.Canvas(bitmap).drawPath(path.asAndroidPath(), paint)
    return bitmap.asImageBitmap().also { wavyMasks.put(key, it) }
}

/** Волнистый фон без clip/shadow: путь кэшируется по размеру, вращение читается только при отрисовке. */
fun Modifier.wavyBackground(spec: WavySpec, color: Color, rotation: () -> Float = { 0f }): Modifier =
    this.drawWithCache {
        val mask = wavyMask(spec, size)
        val path = if (mask == null) buildWavyPath(spec, size.width / 2f, size.height / 2f, min(size.width, size.height) / 2f) else null
        val tint = if (mask != null) ColorFilter.tint(color) else null
        onDrawBehind {
            rotate(rotation(), center) {
                if (mask != null) drawImage(mask, colorFilter = tint) else drawPath(path!!, color)
            }
        }
    }

// ============================================================================
// ПЛАВНОЕ ПРЕВРАЩЕНИЕ ФОРМ (12.2.0 beta 71)
// Любая форма из набора записывается как радиус контура на 240 равных углах. Две формы смешиваются
// по этим радиусам, поэтому «печенька» перетекает в «цветок» или в круг без рывков и без особых случаев.
// Подходит всем формам, у которых из центра виден весь контур (печеньки, цветы, клевер, солнце, круг).
// ============================================================================

private const val RADIAL_STEPS = 240
private val radialProfiles = HashMap<WavySpec, FloatArray>()

/** Радиус контура формы (в долях её размера, 0.5 = край квадрата 1×1) на RADIAL_STEPS углах. */
private fun radialProfile(spec: WavySpec): FloatArray = synchronized(radialProfiles) {
    radialProfiles.getOrPut(spec) {
        val measure = android.graphics.PathMeasure(unitPath(spec), true)
        val length = measure.length
        val sums = FloatArray(RADIAL_STEPS)
        val counts = IntArray(RADIAL_STEPS)
        val pos = FloatArray(2)
        val samples = RADIAL_STEPS * 6
        if (length > 0f) {
            for (i in 0 until samples) {
                if (!measure.getPosTan(length * i / samples, pos, null)) continue
                val dx = pos[0] - 0.5f
                val dy = pos[1] - 0.5f
                val angle = kotlin.math.atan2(dy, dx) + PI.toFloat()
                val bin = ((angle / (2f * PI.toFloat())) * RADIAL_STEPS).toInt().coerceIn(0, RADIAL_STEPS - 1)
                sums[bin] += kotlin.math.sqrt(dx * dx + dy * dy)
                counts[bin]++
            }
        }
        val out = FloatArray(RADIAL_STEPS) { if (counts[it] > 0) sums[it] / counts[it] else -1f }
        for (i in 0 until RADIAL_STEPS) {
            if (out[i] >= 0f) continue
            var k = 1
            while (k < RADIAL_STEPS) {
                val before = out[(i - k + RADIAL_STEPS) % RADIAL_STEPS]
                val after = out[(i + k) % RADIAL_STEPS]
                if (before >= 0f) { out[i] = before; break }
                if (after >= 0f) { out[i] = after; break }
                k++
            }
            if (out[i] < 0f) out[i] = 0.5f
        }
        out
    }
}

/** Форма «между» двумя формами: progress 0 = [from], 1 = [to]. Путь переиспользуется, чтобы не плодить объекты в каждом кадре. */
fun buildMorphPath(from: WavySpec, to: WavySpec, progress: Float, cx: Float, cy: Float, radius: Float, path: Path = Path()): Path {
    path.reset()
    val a = radialProfile(from)
    val b = radialProfile(to)
    val k = progress.coerceIn(0f, 1f)
    for (i in 0 until RADIAL_STEPS) {
        val r = (a[i] + (b[i] - a[i]) * k) * 2f * radius
        val angle = (i + 0.5f) / RADIAL_STEPS * 2f * PI.toFloat() - PI.toFloat()
        val x = cx + r * cos(angle)
        val y = cy + r * kotlin.math.sin(angle)
        if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
    }
    path.close()
    return path
}

/** Как wavyBackground, но форма читается из [progress] при каждой отрисовке: превращение идёт без перекомпоновки. */
fun Modifier.morphingBackground(
    from: WavySpec,
    to: WavySpec,
    progress: () -> Float,
    color: Color,
    rotation: () -> Float = { 0f }
): Modifier =
    this.drawWithCache {
        val path = Path()
        val radius = min(size.width, size.height) / 2f
        // at rest the shape is just [from]: use its picture, build the path only while it is morphing
        val resting = wavyMask(from, size)
        val tint = if (resting != null) ColorFilter.tint(color) else null
        onDrawBehind {
            val p = progress()
            if (resting != null && p <= 0.001f) {
                rotate(rotation(), center) { drawImage(resting, colorFilter = tint) }
            } else {
                buildMorphPath(from, to, p, size.width / 2f, size.height / 2f, radius, path)
                rotate(rotation(), center) { drawPath(path, color) }
            }
        }
    }
