package com.expressive.keyboard

import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.roundToInt

// ============================================================================
// АНИМАЦИИ
// Нажатие клавиши описывается одной «формулой»: на сколько клавиша сжимается по ширине и высоте,
// сдвигается, поворачивается и тускнеет, и насколько упруго возвращается. Готовые анимации — такие же
// формулы, свои пользователь собирает ползунками. Отдельно — скорость всех анимаций, всплывающая
// подсказка над клавишей и переходы между панелями.
// ============================================================================

data class PressAnim(
    val id: String,
    val title: String,
    val scaleX: Float = 0.94f,
    val scaleY: Float = 0.94f,
    /** Сдвиг по вертикали, dp: плюс — вниз (вдавливание), минус — вверх (подпрыгивание). */
    val lift: Float = 0f,
    val rotate: Float = 0f,
    val alpha: Float = 1f,
    /** Упругость возврата: 0.2 — долго качается, 1 — без колебаний. */
    val damping: Float = 0.5f,
    /** Скорость возврата (жёсткость пружины). */
    val stiffness: Float = 600f,
    val custom: Boolean = false
) {
    fun toJson(): JSONObject = JSONObject()
        .put("id", id).put("title", title).put("sx", scaleX.toDouble()).put("sy", scaleY.toDouble())
        .put("lift", lift.toDouble()).put("rot", rotate.toDouble()).put("alpha", alpha.toDouble())
        .put("damping", damping.toDouble()).put("stiffness", stiffness.toDouble())

    companion object {
        fun fromJson(o: JSONObject) = PressAnim(
            id = o.optString("id"), title = o.optString("title", "Custom"),
            scaleX = o.optDouble("sx", 0.94).toFloat().coerceIn(0.5f, 1.5f),
            scaleY = o.optDouble("sy", 0.94).toFloat().coerceIn(0.5f, 1.5f),
            lift = o.optDouble("lift", 0.0).toFloat().coerceIn(-16f, 16f),
            rotate = o.optDouble("rot", 0.0).toFloat().coerceIn(-45f, 45f),
            alpha = o.optDouble("alpha", 1.0).toFloat().coerceIn(0.1f, 1f),
            damping = o.optDouble("damping", 0.5).toFloat().coerceIn(0.15f, 1f),
            stiffness = o.optDouble("stiffness", 600.0).toFloat().coerceIn(100f, 3000f),
            custom = true
        )
    }
}

object Anims {
    val presets = listOf(
        // возврат короткий: каждый кадр анимации — перерисовка всей клавиатуры, долгие покачивания грели телефон
        // beta 67: every spring now lets go with a little rebound (a soft settle instead of a dead stop); the order of the first four and
        // the last one must stay, the themes pick presets by place
        PressAnim("scale", "Сжатие", 0.94f, 0.94f, damping = 0.66f, stiffness = 1250f),
        PressAnim("jelly", "Желе", 1.07f, 0.93f, damping = 0.4f, stiffness = 1000f),
        PressAnim("bounce", "Пружина", 1.07f, 1.07f, damping = 0.48f, stiffness = 1050f),
        PressAnim("sink", "Вдавливание", 0.98f, 0.98f, lift = 2.5f, damping = 0.72f, stiffness = 1250f),
        PressAnim("pop", "Прыжок", 1.1f, 1.1f, lift = -5f, damping = 0.44f, stiffness = 900f),
        PressAnim("squish", "Расплющивание", 1.12f, 0.82f, lift = 2f, damping = 0.42f, stiffness = 900f),
        PressAnim("tilt", "Наклон", 0.95f, 0.95f, rotate = -6f, damping = 0.5f, stiffness = 950f),
        PressAnim("fade", "Затухание", 0.97f, 0.97f, alpha = 0.5f, damping = 1f, stiffness = 1200f),
        // beta 67: three new ones. Silk: a soft, deep press with a gentle settle. Rubber: squashes wide and flat, then wobbles back.
        // Float: the key rises under the finger a little instead of sinking.
        PressAnim("silk", "Silk", 0.955f, 0.94f, lift = 1f, damping = 0.6f, stiffness = 1150f),
        PressAnim("rubber", "Rubber", 1.09f, 0.88f, lift = 1.5f, damping = 0.36f, stiffness = 850f),
        PressAnim("float", "Float", 1.05f, 1.05f, lift = -3f, damping = 0.52f, stiffness = 900f),
        PressAnim("none", "Без анимации", 1f, 1f, damping = 1f, stiffness = 1500f)
    )

    /** Анимация из темы — та же формула, что у готовых. */
    fun fromEffect(e: PressEffect?, pressScale: Float?): PressAnim = when (e) {
        PressEffect.JELLY -> presets[1]
        PressEffect.BOUNCE -> presets[2].let { if (pressScale != null) it.copy(scaleX = pressScale, scaleY = pressScale) else it }
        PressEffect.SINK -> presets[3]
        PressEffect.NONE -> presets.last()
        else -> presets[0].let { if (pressScale != null) it.copy(scaleX = pressScale, scaleY = pressScale) else it }
    }

    @Volatile private var parsedRaw = ""
    @Volatile private var parsed: List<PressAnim> = emptyList()

    fun custom(settings: KeyboardSettings): List<PressAnim> {
        val raw = settings.customAnims
        if (raw != parsedRaw) {
            parsed = runCatching {
                val a = JSONArray(raw.ifBlank { "[]" })
                (0 until a.length()).map { PressAnim.fromJson(a.getJSONObject(it)) }
            }.getOrDefault(emptyList())
            parsedRaw = raw
        }
        return parsed
    }

    fun all(settings: KeyboardSettings): List<PressAnim> = cached(settings)

    /** Готовый список и карта id → анимация: forKey вызывается для каждой клавиши, а список собирался заново. */
    @Volatile private var allRaw = ""
    @Volatile private var allCached: List<PressAnim> = presets
    @Volatile private var byId: Map<String, PressAnim> = presets.associateBy { it.id }

    private fun cached(settings: KeyboardSettings): List<PressAnim> {
        val raw = settings.customAnims
        if (raw != allRaw) {
            val list = presets + custom(settings)
            val map = HashMap<String, PressAnim>(list.size * 2)
            // при совпадении id побеждает первый, как и раньше в firstOrNull
            list.forEach { map.putIfAbsent(it.id, it) }
            byId = map
            allCached = list
            allRaw = raw
        }
        return allCached
    }

    /** Анимация нажатия для клавиши: выбранная в настройках или из темы. */
    fun forKey(settings: KeyboardSettings, style: KeyStyle?): PressAnim {
        cached(settings)
        val id = settings.animPress
        if (id != "THEME") byId[id]?.let { return it }
        return fromEffect(style?.press, style?.pressScale)
    }

    fun saveCustom(context: android.content.Context, settings: KeyboardSettings, anim: PressAnim?, removeId: String? = null) {
        val list = custom(settings).filter { it.id != (anim?.id ?: removeId) }.toMutableList()
        if (anim != null) list += anim.copy(custom = true)
        val a = JSONArray()
        list.forEach { a.put(it.toJson()) }
        KeyboardPrefs.edit(context) {
            putString("custom_anims", a.toString())
            if (anim != null) putString("anim_press", anim.id)
            else if (settings.animPress == removeId) putString("anim_press", "THEME")
        }
    }

    private const val FILE_FORMAT = "expressive-keyboard-animations"
    private val POPUP_STYLES = setOf("POP", "ZOOM", "SLIDE", "FADE", "NONE")

    /**
     * An animation pack as a shareable JSON file (version 2): your custom press animations plus the chosen press and
     * popup animation, the speed, and the panel and keyboard-open transitions. Version 1 files (only "animations") still import.
     */
    fun exportJson(settings: KeyboardSettings): String {
        val a = JSONArray()
        custom(settings).forEach { a.put(it.toJson()) }
        val panel = if (settings.panelAnimations) Transitions.panel(settings) else TransitionAnim.preset("NONE")
        return JSONObject()
            .put("format", FILE_FORMAT).put("version", 2)
            .put("animations", a)
            .put("press", settings.animPress)
            .put("popup", settings.animPopup)
            .put("speed", settings.animSpeed.toDouble())
            .put("panel", panel.toJson())
            .put("open", Transitions.open(settings).toJson())
            .toString(2)
    }

    /**
     * Imports a pack: a file made by exportJson, a bare array of animations, or a single animation object.
     * Presets keep their ids: an imported animation with a preset id gets a new one. Same custom id replaces the old animation.
     * A version 2 pack also applies its press, popup, speed, panel and open settings.
     * Returns how many animations and settings were added or updated.
     */
    fun importJson(context: Context, settings: KeyboardSettings, raw: String): Result<Int> = runCatching {
        val text = raw.removePrefix("\uFEFF").trim()
        val top: JSONObject? = if (text.startsWith("[")) null else JSONObject(text)
        val isPack = top != null && listOf("panel", "open", "popup", "press", "speed").any { top.has(it) }
        val arr: JSONArray = when {
            top == null -> JSONArray(text)
            top.has("animations") -> top.getJSONArray("animations")
            top.has("sx") || top.has("sy") || top.has("title") -> JSONArray().put(top)
            isPack -> JSONArray()
            else -> throw IllegalArgumentException("No animations found in this file")
        }
        require(arr.length() <= 100) { "Expected between 1 and 100 animations" }
        require(arr.length() > 0 || isPack) { "Expected between 1 and 100 animations" }
        val presetIds = presets.map { it.id }.toSet()
        val list = custom(settings).toMutableList()
        val stamp = System.currentTimeMillis()
        var added = 0
        // старый id из файла → id, под которым анимация сохранилась (у готовых он меняется)
        val idMap = HashMap<String, String>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val a = PressAnim.fromJson(o)
            val id = if (a.id.isBlank() || a.id in presetIds) "custom.$stamp.$i" else a.id
            if (a.id.isNotBlank()) idMap[a.id] = id
            list.removeAll { it.id == id }
            list += a.copy(id = id, title = a.title.take(24).ifBlank { "My animation" }, custom = true)
            added++
        }
        require(added > 0 || isPack) { "No animations found in this file" }
        val out = JSONArray()
        list.forEach { out.put(it.toJson()) }
        val known = presetIds + list.map { it.id } + "THEME"
        val press = top?.optString("press", "")?.takeIf { it.isNotBlank() }?.let { idMap[it] ?: it }?.takeIf { it in known }
        val popup = top?.optString("popup", "")?.uppercase()?.takeIf { it in POPUP_STYLES }
        val speed = top?.takeIf { it.has("speed") }?.optDouble("speed", 1.0)?.toFloat()?.coerceIn(0.5f, 2f)
        val panel = top?.optJSONObject("panel")?.let { TransitionAnim.fromJson(it) }
        val open = top?.optJSONObject("open")?.let { TransitionAnim.fromJson(it) }
        var applied = 0
        KeyboardPrefs.edit(context) {
            putString("custom_anims", out.toString())
            if (press != null) { putString("anim_press", press); applied++ }
            if (popup != null) { putString("anim_popup", popup); applied++ }
            if (speed != null) { putFloat("anim_speed", speed); applied++ }
            if (panel != null) {
                putString("anim_panel", panel.style)
                putString("anim_panel_cfg", panel.toJson().toString())
                putBoolean("panel_animations", panel.style != "NONE")
                applied++
            }
            if (open != null) {
                putString("anim_open", open.style)
                putString("anim_open_cfg", open.toJson().toString())
                applied++
            }
        }
        added + applied
    }

    /** a — прогресс нажатия (может «перелетать» за 1 и уходить ниже 0 у упругих анимаций). */
    fun apply(scope: androidx.compose.ui.graphics.GraphicsLayerScope, anim: PressAnim, a: Float, strength: Float) {
        val k = a * strength
        scope.scaleX = 1f + (anim.scaleX - 1f) * k
        scope.scaleY = 1f + (anim.scaleY - 1f) * k
        if (anim.lift != 0f) scope.translationY = anim.lift * scope.density * k
        if (anim.rotate != 0f) scope.rotationZ = anim.rotate * k
        if (anim.alpha < 1f) scope.alpha = (1f - (1f - anim.alpha) * k.coerceIn(0f, 1f)).coerceIn(0f, 1f)
    }
}

/**
 * Переход панели или появление клавиатуры: одна «формула» и для готовых вариантов, и для своих.
 * style: SCALE | SLIDE | FADE | IOS | HYPEROS3 | NONE. Длительности — в миллисекундах при скорости ×1.
 */
data class TransitionAnim(
    val style: String = "SCALE",
    /** Сколько длится проявление. */
    val enterMs: Int = 160,
    /** Сколько длится исчезновение уходящей панели. */
    val exitMs: Int = 100,
    /** С какого размера начинается увеличение (SCALE). */
    val scaleFrom: Float = 0.94f,
    /** Откуда выезжает новое: доля высоты, плюс — снизу, минус — сверху (SLIDE). */
    val slideIn: Float = 0.2f,
    /** Куда уезжает старое: доля высоты (SLIDE). */
    val slideOut: Float = -0.125f,
    /** Упругость: 0.2 — долго качается, 1 — без колебаний. */
    val damping: Float = 0.75f,
    /** Скорость пружины. */
    val stiffness: Float = 500f
) {
    fun toJson(): JSONObject = JSONObject()
        .put("style", style).put("enterMs", enterMs).put("exitMs", exitMs)
        .put("scaleFrom", scaleFrom.toDouble()).put("slideIn", slideIn.toDouble()).put("slideOut", slideOut.toDouble())
        .put("damping", damping.toDouble()).put("stiffness", stiffness.toDouble())

    companion object {
        val STYLES: Set<String> = setOf("SCALE", "SLIDE", "FADE", "IOS", "HYPEROS3", "NONE") + Flair.IDS

        /** Готовый вариант. Для панелей значения те же, что были до настройки переходов. */
        fun preset(style: String, open: Boolean = false): TransitionAnim = when (style) {
            "SLIDE" -> if (open) TransitionAnim("SLIDE", slideIn = 0.3f, damping = 0.85f, stiffness = 500f)
                else TransitionAnim("SLIDE", damping = 0.85f, stiffness = 600f)
            "FADE" -> if (open) TransitionAnim("FADE", enterMs = 180) else TransitionAnim("FADE", exitMs = 110)
            "NONE" -> TransitionAnim("NONE")
            // beta 88: iOS-like: no overshoot (a critically damped spring), the new picture rises a little and the old one fades quickly; on open the keyboard rises from the bottom
            "IOS" -> if (open) TransitionAnim("IOS", enterMs = 140, slideIn = 0.5f, damping = 1f, stiffness = 380f)
                else TransitionAnim("IOS", enterMs = 200, exitMs = 120, slideIn = 0.06f, slideOut = -0.02f, damping = 1f, stiffness = 420f)
            // beta 88: HyperOS 3-like: a lively spring with a small overshoot, grows from the bottom edge while it rises a little
            "HYPEROS3" -> if (open) TransitionAnim("HYPEROS3", enterMs = 200, scaleFrom = 0.88f, slideIn = 0.1f, damping = 0.72f, stiffness = 340f)
                else TransitionAnim("HYPEROS3", enterMs = 220, exitMs = 120, scaleFrom = 0.92f, slideIn = 0.03f, damping = 0.78f, stiffness = 380f)
            // beta 90: the 30 Flair styles bring their own spring
            in Flair.IDS -> Flair.preset(style)
            else -> if (open) TransitionAnim("SCALE", scaleFrom = 0.9f, damping = 0.7f, stiffness = 400f) else TransitionAnim("SCALE")
        }

        fun fromJson(o: JSONObject): TransitionAnim {
            val st = o.optString("style", "SCALE").uppercase().takeIf { it in STYLES } ?: "SCALE"
            val b = preset(st)
            return TransitionAnim(
                style = st,
                enterMs = o.optInt("enterMs", b.enterMs).coerceIn(0, 1500),
                exitMs = o.optInt("exitMs", b.exitMs).coerceIn(0, 1500),
                scaleFrom = o.optDouble("scaleFrom", b.scaleFrom.toDouble()).toFloat().coerceIn(0.5f, 1.5f),
                slideIn = o.optDouble("slideIn", b.slideIn.toDouble()).toFloat().coerceIn(-1f, 1f),
                slideOut = o.optDouble("slideOut", b.slideOut.toDouble()).toFloat().coerceIn(-1f, 1f),
                damping = o.optDouble("damping", b.damping.toDouble()).toFloat().coerceIn(0.15f, 1f),
                stiffness = o.optDouble("stiffness", b.stiffness.toDouble()).toFloat().coerceIn(100f, 3000f)
            )
        }
    }
}

object Transitions {
    private fun parse(raw: String, style: String, open: Boolean): TransitionAnim {
        val fallback = TransitionAnim.preset(style.takeIf { it in TransitionAnim.STYLES } ?: "SCALE", open)
        if (raw.isBlank()) return fallback
        return runCatching { TransitionAnim.fromJson(JSONObject(raw)) }.getOrDefault(fallback)
    }

    /** Переход между клавиатурой, эмодзи и панелями. */
    fun panel(s: KeyboardSettings): TransitionAnim = parse(s.animPanelCfg, s.animPanel, false)

    /** Появление клавиатуры при открытии окна. По умолчанию выключено. */
    fun open(s: KeyboardSettings): TransitionAnim = parse(s.animOpenCfg, s.animOpen, true)

    fun enter(a: TransitionAnim, k: Float): EnterTransition {
        val fade = fadeIn(tween((a.enterMs / k).toInt()))
        return when (a.style) {
            "SLIDE" -> slideInVertically(spring(dampingRatio = a.damping, stiffness = a.stiffness * k * k)) { (it * a.slideIn).toInt() } + fade
            "FADE" -> fade
            "IOS" -> slideInVertically(spring(dampingRatio = a.damping, stiffness = a.stiffness * k * k)) { (it * a.slideIn).toInt() } + fade
            "HYPEROS3" -> scaleIn(spring(dampingRatio = a.damping, stiffness = a.stiffness * k * k), initialScale = a.scaleFrom, transformOrigin = TransformOrigin(0.5f, 1f)) +
                slideInVertically(spring(dampingRatio = a.damping, stiffness = a.stiffness * k * k)) { (it * a.slideIn).toInt() } + fade
            "NONE" -> EnterTransition.None
            else -> fade + scaleIn(spring(dampingRatio = a.damping, stiffness = a.stiffness * k * k), initialScale = a.scaleFrom)
        }
    }

    fun exit(a: TransitionAnim, k: Float): ExitTransition {
        val fade = fadeOut(tween((a.exitMs / k).toInt()))
        return when (a.style) {
            "SLIDE" -> slideOutVertically(spring(dampingRatio = 1f, stiffness = 900f * k * k)) { (it * a.slideOut).toInt() } + fade
            "IOS" -> slideOutVertically(spring(dampingRatio = 1f, stiffness = 900f * k * k)) { (it * a.slideOut).toInt() } + fade
            "HYPEROS3" -> scaleOut(spring(dampingRatio = 1f, stiffness = 900f * k * k), targetScale = 1f - (1f - a.scaleFrom) * 0.5f, transformOrigin = TransformOrigin(0.5f, 1f)) + fade
            "NONE" -> ExitTransition.None
            else -> fade
        }
    }

    fun spec(a: TransitionAnim, k: Float): ContentTransform = enter(a, k) togetherWith exit(a, k)
}

/**
 * beta 88: how the app's own screens (the settings pages) change. DEFAULT is the way it always was.
 * IOS: the new page slides in from the right over the old one, which moves a third of the way and stays solid; going back reverses it with the leaving page on top.
 * HYPEROS3: a lively spring, the new page grows in with a small overshoot while the old one shrinks a little and fades.
 */
object AppTransitions {
    val STYLES = setOf("DEFAULT", "IOS", "HYPEROS3")

    fun norm(style: String): String = style.takeIf { it in STYLES } ?: "DEFAULT"

    /** A change between two settings pages on a narrow screen. forward: going deeper, false: going back. */
    fun page(style: String, forward: Boolean): ContentTransform = when (style) {
        "IOS" -> {
            val move = spring<IntOffset>(dampingRatio = 1f, stiffness = 320f)
            if (forward) ContentTransform(
                slideInHorizontally(move) { it },
                slideOutHorizontally(move) { -(it * 3) / 10 }
            ) else ContentTransform(
                slideInHorizontally(move) { -(it * 3) / 10 },
                slideOutHorizontally(move) { it },
                targetContentZIndex = -1f
            )
        }
        "HYPEROS3" -> {
            val move = spring<IntOffset>(dampingRatio = 0.8f, stiffness = 330f)
            val grow = spring<Float>(dampingRatio = 0.8f, stiffness = 330f)
            if (forward) ContentTransform(
                slideInHorizontally(move) { it / 4 } + scaleIn(grow, initialScale = 0.94f) + fadeIn(tween(200)),
                scaleOut(grow, targetScale = 0.94f) + fadeOut(tween(160))
            ) else ContentTransform(
                scaleIn(grow, initialScale = 0.94f) + fadeIn(tween(200)),
                slideOutHorizontally(move) { it / 4 } + fadeOut(tween(180)),
                targetContentZIndex = -1f
            )
        }
        else -> {
            val enterSpring = spring<IntOffset>(dampingRatio = 0.85f, stiffness = 380f)
            if (forward) {
                (slideInHorizontally(enterSpring) { it / 3 } + fadeIn(tween(220))) togetherWith
                    (slideOutHorizontally(enterSpring) { -it / 6 } + fadeOut(tween(160)))
            } else {
                (slideInHorizontally(enterSpring) { -it / 6 } + fadeIn(tween(220))) togetherWith
                    (slideOutHorizontally(enterSpring) { it / 3 } + fadeOut(tween(160)))
            }
        }
    }

    /** A change of the right-hand pane on a wide screen (two panes). */
    fun detail(style: String): ContentTransform = when (style) {
        "IOS" -> fadeIn(tween(240)) togetherWith fadeOut(tween(120))
        "HYPEROS3" -> (fadeIn(tween(200)) + scaleIn(spring(dampingRatio = 0.8f, stiffness = 330f), initialScale = 0.94f)) togetherWith fadeOut(tween(120))
        else -> (fadeIn(tween(220)) + scaleIn(spring(dampingRatio = 0.85f, stiffness = 380f), 0.96f)) togetherWith fadeOut(tween(120))
    }
}

// ----------------------------------------------------------------------- экран настроек

/** Клавиша-образец: нажмите — проиграется анимация. */
@Composable
internal fun AnimSample(
    anim: PressAnim, speed: Float, strength: Float, selected: Boolean, label: String,
    autoPlayKey: Any? = null, onClick: (() -> Unit)? = null
) {
    val cs = MaterialTheme.colorScheme
    val a = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    // the editor passes the animation itself as the key: every change plays the key once, a moment after the last change
    LaunchedEffect(autoPlayKey) {
        if (autoPlayKey != null) {
            delay(260)
            a.snapTo(0.6f)
            a.animateTo(1f, spring(dampingRatio = 1f, stiffness = 3500f * speed * speed))
            delay(140)
            a.animateTo(0f, spring(dampingRatio = anim.damping, stiffness = anim.stiffness * speed * speed))
        }
    }
    Column(
        Modifier.width(92.dp).clip(RoundedCornerShape(20.dp))
            .background(if (selected) cs.primaryContainer else cs.surfaceContainerHigh)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Box(
            Modifier.size(48.dp)
                .graphicsLayer { Anims.apply(this, anim, a.value, strength) }
                .clip(RoundedCornerShape(14.dp))
                .background(if (selected) cs.primary else cs.secondaryContainer)
                .pointerInput(anim, speed) {
                    awaitEachGesture {
                        awaitFirstDown()
                        scope.launch(start = CoroutineStart.UNDISPATCHED) {
                            a.snapTo(0.6f)
                            a.animateTo(1f, spring(dampingRatio = 1f, stiffness = 3500f * speed * speed))
                        }
                        while (true) {
                            val ev = awaitPointerEvent()
                            if (ev.changes.none { it.pressed }) break
                        }
                        scope.launch { a.animateTo(0f, spring(dampingRatio = anim.damping, stiffness = anim.stiffness * speed * speed)) }
                        onClick?.invoke()
                    }
                },
            contentAlignment = Alignment.Center
        ) {
            Text("A", color = if (selected) cs.onPrimary else cs.onSecondaryContainer, fontWeight = FontWeight.Bold, fontSize = 20.sp)
        }
        Text(
            tr(label), style = MaterialTheme.typography.labelMedium, color = if (selected) cs.onPrimaryContainer else cs.onSurfaceVariant,
            maxLines = 2, textAlign = androidx.compose.ui.text.style.TextAlign.Center, modifier = Modifier.padding(horizontal = 4.dp)
        )
    }
}

@Composable
internal fun AnimationsPage(settings: KeyboardSettings) {
    val context = LocalContext.current
    val ioScope = rememberCoroutineScope()
    MotionBlurCard()
    var editing by remember { mutableStateOf<PressAnim?>(null) }
    // какой переход правят: панели или открытие клавиатуры
    var editingTransition by remember { mutableStateOf<String?>(null) }
    var flairFor by remember { mutableStateOf<String?>(null) }
    val speed = settings.animSpeed
    fun reportImport(r: Result<Int>) {
        r.onSuccess { n -> Toast.makeText(context, tr("Импортировано: {0}", n), Toast.LENGTH_SHORT).show() }
            .onFailure { Toast.makeText(context, tr("Import failed: {0}", it.message ?: ""), Toast.LENGTH_LONG).show() }
    }
    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) ioScope.launch {
            val r = withContext(Dispatchers.IO) {
                runCatching {
                    val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: error("cannot open file")
                    require(bytes.size <= 1024 * 1024) { "File is larger than 1 MB" }
                    Anims.importJson(context, settings, String(bytes, Charsets.UTF_8)).getOrThrow()
                }
            }
            reportImport(r)
        }
    }
    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri: Uri? ->
        if (uri != null) ioScope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    val text = Anims.exportJson(settings)
                    context.contentResolver.openOutputStream(uri, "wt")?.use { it.write(text.toByteArray(Charsets.UTF_8)) } ?: error("cannot open file")
                }.isSuccess
            }
            Toast.makeText(context, if (ok) tr("Animations exported") else tr("Export failed"), Toast.LENGTH_SHORT).show()
        }
    }
    // the live Preview card sits above the scrolling part (see SettingsPageScaffold)
    if (!LocalNewLook.current) InfoCard(Icons.Rounded.Animation, "Нажмите на любую клавишу-образец, чтобы увидеть анимацию. «Как в теме» — у каждой темы своя анимация нажатия.")
    SettingsSection("Нажатие клавиши") {
        GroupItem {
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                val themeAnim = Anims.fromEffect(PluginRepository.activeSkin(settings)?.styleFor(KeyType.CHARACTER, "a")?.press, null)
                AnimSample(themeAnim, speed, settings.pressAnimation.coerceAtLeast(0.3f), settings.animPress == "THEME", "Как в теме") {
                    KeyboardPrefs.edit(context) { putString("anim_press", "THEME") }
                }
                Anims.all(settings).forEach { anim ->
                    AnimSample(anim, speed, settings.pressAnimation.coerceAtLeast(0.3f), settings.animPress == anim.id, anim.title) {
                        KeyboardPrefs.edit(context) { putString("anim_press", anim.id) }
                    }
                }
            }
        }
        GridTiles(2, listOf(
            sliderCell("Сила анимации нажатия", settings.pressAnimation, 0f..2f,
                { if (it < 0.05f) tr("Выкл") else "${(it * 100).roundToInt()}%" },
                { v -> KeyboardPrefs.edit(context) { putFloat("press_animation", if (v < 0.05f) 0f else v) } }),
            sliderCell("Подсветка нажатой клавиши", settings.pressHighlight, 0f..1f,
                { if (it < 0.05f) tr("Выкл") else "${(it * 100).roundToInt()}%" },
                { v -> KeyboardPrefs.edit(context) { putFloat("press_highlight", if (v < 0.05f) 0f else v) } }),
            sliderCell("Скорость анимаций", settings.animSpeed, 0.5f..2f,
                { String.format("×%.1f", it) },
                { v -> KeyboardPrefs.edit(context) { putFloat("anim_speed", v) } })
        ))
    }
    SettingsSection("Цветная волна на кнопках") {
        ToggleCard(
            Icons.Rounded.Animation, "Цветная волна",
            "Нажали ?123, эмодзи, язык, Shift, Enter или кнопку на панели — по ней пробегает цветная волна",
            settings.buttonWash
        ) { KeyboardPrefs.edit(context) { putBoolean("button_wash", it) } }
        if (settings.buttonWash) {
            WaveStrip(settings.buttonWashStrength)
            GridTiles(2, listOf(
                sliderCell("Скорость волны", settings.buttonWashSpeed, 0.5f..2.5f,
                    { String.format("×%.1f", it) },
                    { v -> KeyboardPrefs.edit(context) { putFloat("button_wash_speed", v) } }),
                sliderCell("Яркость волны", settings.buttonWashStrength, 0.1f..1f,
                    { "${(it * 100).roundToInt()}%" },
                    { v -> KeyboardPrefs.edit(context) { putFloat("button_wash_strength", v) } })
            ))
        }
    }
    SettingsSection("Соседние клавиши") {
        ToggleCard(
            Icons.Rounded.Animation, "Отодвигать соседей",
            "Нажатая клавиша отодвигает соседей и они пружинят назад, как желе. Только рисунок: зоны нажатия не двигаются",
            settings.keyPush
        ) { KeyboardPrefs.edit(context) { putBoolean("key_push", it) } }
        if (settings.keyPush) {
            NeighbourCard(settings.keyPushMode) { v -> KeyboardPrefs.edit(context) { putString("key_push_mode", v) } }
            GridTiles(2, listOf(
                sliderCell("Сила отталкивания", settings.keyPushStrength, 1f..14f,
                    { "${it.roundToInt()} dp" },
                    { v -> KeyboardPrefs.edit(context) { putFloat("key_push_strength", v) } }),
                sliderCell("Сколько рядов клавиш двигается", settings.keyPushRings, 1f..4f,
                    { String.format("%.1f", it) },
                    { v -> KeyboardPrefs.edit(context) { putFloat("key_push_rings", v) } }),
                sliderCell("Сплющивание соседей", settings.keyPushSquash, 0f..0.3f,
                    { if (it < 0.01f) tr("Выкл") else "${(it / 0.3f * 100).roundToInt()}%" },
                    { v -> KeyboardPrefs.edit(context) { putFloat("key_push_squash", v) } }),
                sliderCell("Скорость отталкивания", settings.keyPushSpeed, 0.5f..2f,
                    { String.format("×%.1f", it) },
                    { v -> KeyboardPrefs.edit(context) { putFloat("key_push_speed", v) } }),
                sliderCell("Желейность отскока", 1f - settings.keyPushBounce, 0f..0.85f,
                    { "${(it / 0.85f * 100).roundToInt()}%" },
                    { v -> KeyboardPrefs.edit(context) { putFloat("key_push_bounce", 1f - v) } })
            ))
        }
    }
    SettingsSection("Свои анимации") {
        Anims.custom(settings).forEach { anim ->
            ActionCard(Icons.Rounded.AutoAwesome, anim.title, animSummary(anim), onClick = { editing = anim }, trailing = {
                RowPillButton("Del", MaterialTheme.colorScheme.error) { Anims.saveCustom(context, settings, null, anim.id) }
            })
        }
        CreateCard(Icons.Rounded.Add, "Создать анимацию", "Сжатие, сдвиг, поворот, прозрачность и упругость — ползунками") {
            editing = PressAnim("custom.${System.currentTimeMillis()}", tr("Моя анимация"), custom = true)
        }
    }
    SettingsSection("Поделиться анимациями") {
        ShareTile(Icons.Rounded.FileOpen, "Импорт набора анимаций", "Из .json-файла: нажатия, подсказка, переходы панелей и открытие клавиатуры. Подойдёт и набор от друга") {
            importLauncher.launch(arrayOf("application/json", "text/plain", "application/octet-stream", "*/*"))
        }
        ShareTile(Icons.Rounded.ContentPaste, "Импорт из буфера обмена", "Сначала скопируйте JSON набора, потом нажмите") {
            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            val text = cm.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(context)?.toString().orEmpty()
            if (text.isBlank()) Toast.makeText(context, tr("Буфер обмена пуст"), Toast.LENGTH_SHORT).show()
            else reportImport(Anims.importJson(context, settings, text))
        }
        ActionCard(
            Icons.Rounded.Upload, "Экспорт набора анимаций", "Сохранить свои анимации, переходы и выбранные настройки в .json-файл, чтобы поделиться",
            onClick = { exportLauncher.launch("expressive-keyboard-animations.json") }, trailing = {}
        )
    }
    SettingsSection("Подсказка над клавишей") {
        OptionGridCard(
            "Как появляется",
            listOf(
                TileOption("POP", "Пружина", TileGlyph.PLAIN), TileOption("ZOOM", "Из точки", TileGlyph.SMALL), TileOption("SLIDE", "Выезжает", TileGlyph.LOW),
                TileOption("FADE", "Проявление", TileGlyph.LIGHT), TileOption("NONE", "Сразу", TileGlyph.DASHED)
            ),
            settings.animPopup
        ) { v -> KeyboardPrefs.edit(context) { putString("anim_popup", v) } }
    }
    SettingsSection("Панели") {
        OptionGridCard(
            "Переход между клавиатурой, эмодзи и панелями",
            listOf(
                TileOption("SCALE", "Увеличение", TileGlyph.SMALL), TileOption("SLIDE", "Сдвиг", TileGlyph.LOW), TileOption("FADE", "Проявление", TileGlyph.LIGHT),
                TileOption("IOS", "iOS", TileGlyph.PLAIN), TileOption("HYPEROS3", "HyperOS 3", TileGlyph.TILT), TileOption("NONE", "Без анимации", TileGlyph.DASHED)
            ),
            if (settings.panelAnimations) settings.animPanel else "NONE"
        ) { v ->
            KeyboardPrefs.edit(context) {
                putString("anim_panel", v)
                // готовый вариант сбрасывает свою настройку
                putString("anim_panel_cfg", "")
                putBoolean("panel_animations", v != "NONE")
            }
        }
        ActionCard(Icons.Rounded.Tune, "Настроить переход панелей", "Время, размер, сдвиг и упругость — ползунками, с показом", onClick = {
            if (Flair.has(settings.animPanel)) flairFor = "panel" else editingTransition = "panel"
        })
        ActionCard(
            Icons.Rounded.AutoAwesome, "Новые стили анимации (30)",
            Flair.get(settings.animPanel)?.let { tr("Сейчас: {0}", it.name) } ?: tr("Плавные, пружинные и 3D, с показом"),
            onClick = { flairFor = "panel" }
        )
        SliderCard(
            Icons.Rounded.Layers, "Плавная смена букв и цифр", settings.pageSwitchAnim, 0f..1f,
            { if (it < 0.05f) tr("Выкл") else "${(it * 100).roundToInt()}%" },
            { v -> KeyboardPrefs.edit(context) { putFloat("page_switch_anim", if (v < 0.05f) 0f else v) } }
        )
    }
    SettingsSection("Открытие клавиатуры") {
        OptionGridCard(
            "Как появляется клавиатура",
            listOf(
                TileOption("NONE", "Без анимации", TileGlyph.DASHED), TileOption("FADE", "Проявление", TileGlyph.LIGHT), TileOption("SCALE", "Увеличение", TileGlyph.SMALL),
                TileOption("SLIDE", "Снизу", TileGlyph.LOW), TileOption("IOS", "iOS", TileGlyph.PLAIN), TileOption("HYPEROS3", "HyperOS 3", TileGlyph.TILT)
            ),
            settings.animOpen
        ) { v ->
            KeyboardPrefs.edit(context) {
                putString("anim_open", v)
                putString("anim_open_cfg", "")
            }
        }
        ActionCard(Icons.Rounded.Tune, "Настроить открытие", "Анимация играет при каждом появлении клавиатуры. Закрытие система показывает сама", onClick = {
            if (Flair.has(settings.animOpen)) flairFor = "open" else editingTransition = "open"
        })
        ActionCard(
            Icons.Rounded.AutoAwesome, "Новые стили анимации (30)",
            Flair.get(settings.animOpen)?.let { tr("Сейчас: {0}", it.name) } ?: tr("Плавные, пружинные и 3D, с показом"),
            onClick = { flairFor = "open" }
        )
    }
    SettingsSection("Экраны приложения") {
        OptionGridCard(
            "Переход между страницами настроек",
            listOf(TileOption("DEFAULT", "Обычный", TileGlyph.LOW), TileOption("IOS", "iOS", TileGlyph.PLAIN), TileOption("HYPEROS3", "HyperOS 3", TileGlyph.TILT)),
            AppTransitions.norm(settings.animApp)
        ) { v -> KeyboardPrefs.edit(context) { putString("anim_app", v) } }
    }
    editingTransition?.let { which ->
        val isOpen = which == "open"
        val current = if (isOpen) Transitions.open(settings) else Transitions.panel(settings)
        TransitionEditorDialog(
            title = if (isOpen) "Открытие клавиатуры" else "Переход панелей",
            initial = if (current.style == "NONE") TransitionAnim.preset("SCALE", isOpen) else current,
            withExit = !isOpen,
            speed = settings.animSpeed,
            onDismiss = { editingTransition = null }
        ) { a ->
            KeyboardPrefs.edit(context) {
                if (isOpen) {
                    putString("anim_open", a.style)
                    putString("anim_open_cfg", a.toJson().toString())
                } else {
                    putString("anim_panel", a.style)
                    putString("anim_panel_cfg", a.toJson().toString())
                    putBoolean("panel_animations", true)
                }
            }
            editingTransition = null
        }
    }
    flairFor?.let { which ->
        val isOpen = which == "open"
        FlairPickerDialog(
            title = if (isOpen) "Открытие клавиатуры" else "Переход панелей",
            initial = if (isOpen) Transitions.open(settings) else Transitions.panel(settings),
            withExit = !isOpen,
            speed = settings.animSpeed,
            onDismiss = { flairFor = null }
        ) { a ->
            KeyboardPrefs.edit(context) {
                if (isOpen) {
                    putString("anim_open", a.style)
                    putString("anim_open_cfg", a.toJson().toString())
                } else {
                    putString("anim_panel", a.style)
                    putString("anim_panel_cfg", a.toJson().toString())
                    putBoolean("panel_animations", true)
                }
            }
            flairFor = null
        }
    }
    editing?.let { a -> AnimEditorDialog(a, settings, onDismiss = { editing = null }) { Anims.saveCustom(context, settings, it); editing = null } }
}

private fun animSummary(a: PressAnim): String = buildList {
    if (a.scaleX != 1f || a.scaleY != 1f) add(tr("размер {0}×{1}", "%.2f".format(a.scaleX), "%.2f".format(a.scaleY)))
    if (a.lift != 0f) add(tr("сдвиг {0} dp", a.lift.roundToInt()))
    if (a.rotate != 0f) add(tr("поворот {0}°", a.rotate.roundToInt()))
    if (a.alpha < 1f) add(tr("прозрачность {0}%", ((1f - a.alpha) * 100).roundToInt()))
}.joinToString(" · ").ifEmpty { tr("без изменений") }

@Composable
private fun AnimEditorDialog(initial: PressAnim, settings: KeyboardSettings, onDismiss: () -> Unit, onSave: (PressAnim) -> Unit) {
    var a by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(tr("Своя анимация")) },
        text = {
            Column {
              // the key stays on top while the sliders scroll, and it plays itself after every change
              Box(Modifier.fillMaxWidth().padding(bottom = 8.dp), contentAlignment = Alignment.Center) {
                  AnimSample(a, settings.animSpeed, 1f, true, "Нажмите", autoPlayKey = a)
              }
              Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedTextField(
                    value = a.title, onValueChange = { a = a.copy(title = it.take(24)) }, singleLine = true,
                    label = { Text(tr("Название")) }, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()
                )
                AnimSlider("Ширина", a.scaleX, 0.6f..1.4f, { "%.2f".format(it) }) { a = a.copy(scaleX = it) }
                AnimSlider("Высота", a.scaleY, 0.6f..1.4f, { "%.2f".format(it) }) { a = a.copy(scaleY = it) }
                AnimSlider("Сдвиг вниз / вверх", a.lift, -12f..12f, { "${it.roundToInt()} dp" }) { a = a.copy(lift = it) }
                AnimSlider("Поворот", a.rotate, -30f..30f, { "${it.roundToInt()}°" }) { a = a.copy(rotate = it) }
                AnimSlider("Видимость", a.alpha, 0.2f..1f, { "${(it * 100).roundToInt()}%" }) { a = a.copy(alpha = it) }
                AnimSlider("Упругость (меньше — дольше качается)", a.damping, 0.15f..1f, { "%.2f".format(it) }) { a = a.copy(damping = it) }
                AnimSlider("Скорость возврата", a.stiffness, 150f..2000f, { "${it.roundToInt()}" }) { a = a.copy(stiffness = it) }
              }
            }
        },
        confirmButton = { Button(onClick = { onSave(a.copy(title = a.title.ifBlank { tr("Моя анимация") })) }) { Text(tr("Сохранить")) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr("Отмена")) } }
    )
}

/** Редактор перехода: стиль, время, размер, сдвиг и упругость, а над ними — показ с нынешними значениями. */
@Composable
private fun TransitionEditorDialog(
    title: String,
    initial: TransitionAnim,
    withExit: Boolean,
    speed: Float,
    onDismiss: () -> Unit,
    onSave: (TransitionAnim) -> Unit
) {
    var a by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(tr(title)) },
        text = {
            Column {
              // the preview stays on top while the sliders scroll, and it replays itself after every change
              TransitionPreview(a, speed, withExit)
              Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("SCALE" to "Увеличение", "SLIDE" to "Сдвиг", "FADE" to "Проявление", "IOS" to "iOS", "HYPEROS3" to "HyperOS 3").forEach { (id, label) ->
                        FilterChip(
                            selected = a.style == id,
                            // iOS and HyperOS 3 bring their own spring values, so they start from their own preset
                            onClick = { a = if (id == "IOS" || id == "HYPEROS3") TransitionAnim.preset(id, !withExit) else a.copy(style = id) },
                            label = { Text(tr(label)) }
                        )
                    }
                }
                AnimSlider("Проявление, мс", a.enterMs.toFloat(), 0f..800f, { "${it.roundToInt()} ms" }) { a = a.copy(enterMs = it.roundToInt()) }
                if (withExit) AnimSlider("Исчезновение, мс", a.exitMs.toFloat(), 0f..800f, { "${it.roundToInt()} ms" }) { a = a.copy(exitMs = it.roundToInt()) }
                if (a.style == "SCALE" || a.style == "HYPEROS3") AnimSlider("Начальный размер", a.scaleFrom, 0.6f..1f, { "%.2f".format(it) }) { a = a.copy(scaleFrom = it) }
                if (a.style == "SLIDE" || a.style == "IOS" || a.style == "HYPEROS3") {
                    AnimSlider("Откуда выезжает (доля высоты)", a.slideIn, -0.5f..0.5f, { "${(it * 100).roundToInt()}%" }) { a = a.copy(slideIn = it) }
                    if (withExit && a.style != "HYPEROS3") AnimSlider("Куда уезжает старое", a.slideOut, -0.5f..0.5f, { "${(it * 100).roundToInt()}%" }) { a = a.copy(slideOut = it) }
                }
                if (a.style != "FADE") {
                    AnimSlider("Упругость (меньше — дольше качается)", a.damping, 0.15f..1f, { "%.2f".format(it) }) { a = a.copy(damping = it) }
                    AnimSlider("Скорость пружины", a.stiffness, 150f..2000f, { "${it.roundToInt()}" }) { a = a.copy(stiffness = it) }
                }
              }
            }
        },
        confirmButton = { Button(onClick = { onSave(a) }) { Text(tr("Сохранить")) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr("Отмена")) } }
    )
}

/** Образец перехода: плашка появляется и уходит по текущим значениям; повтор — по кнопке. */
@Composable
private fun TransitionPreview(a: TransitionAnim, speed: Float, withExit: Boolean) {
    val cs = MaterialTheme.colorScheme
    var shown by remember { mutableStateOf(true) }
    val scope = rememberCoroutineScope()
    // plays on open and again a moment after every change of the values; a change in the middle never leaves the box empty
    LaunchedEffect(a, speed) {
        try {
            delay(350)
            shown = false
            delay((if (withExit) a.exitMs / speed else 120f).toLong() + 250L)
        } finally {
            shown = true
        }
    }
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier.fillMaxWidth().height(84.dp).clip(RoundedCornerShape(16.dp)).background(cs.surfaceContainerHigh),
            contentAlignment = Alignment.Center
        ) {
            androidx.compose.animation.AnimatedVisibility(shown, enter = Transitions.enter(a, speed), exit = Transitions.exit(a, speed)) {
                Box(
                    Modifier.width(200.dp).height(52.dp).clip(RoundedCornerShape(14.dp)).background(cs.primary),
                    contentAlignment = Alignment.Center
                ) {
                    Text("q w e r t y", color = cs.onPrimary, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                }
            }
        }
        TextButton(onClick = {
            scope.launch {
                shown = false
                delay((if (withExit) a.exitMs / speed else 120f).toLong() + 250L)
                shown = true
            }
        }) { Text(tr("Показать")) }
    }
}

@Composable
private fun AnimSlider(title: String, value: Float, range: ClosedFloatingPointRange<Float>, format: (Float) -> String, onChange: (Float) -> Unit) {
    Column {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(tr(title), Modifier.weight(1f), style = MaterialTheme.typography.labelLarge)
            Text(format(value), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary, maxLines = 1)
        }
        SettingsSlider(value = value, onValueChange = onChange, valueRange = range)
    }
}
