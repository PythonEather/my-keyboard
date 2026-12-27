@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.foundation.ExperimentalFoundationApi::class,
    androidx.compose.ui.text.ExperimentalTextApi::class,
    androidx.compose.ui.ExperimentalComposeUiApi::class
)

package com.expressive.keyboard

import androidx.compose.ui.graphics.Path
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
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
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.ui.zIndex
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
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
import androidx.compose.ui.composed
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
import kotlinx.coroutines.CoroutineStart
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
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

// ============================================================================
// КЛАВИША И ВСПЛЫВАЮЩИЕ БУКВЫ
// ============================================================================

@Stable
class CoordsHolder {
    var coords: LayoutCoordinates? = null

    /** beta 9: read while a glass key draws, so the key is drawn again when it gets its place (else it keeps a wrong, dark cut). */
    val moved = androidx.compose.runtime.mutableIntStateOf(0)
    private var atRoot = Offset.Unspecified

    fun place(c: LayoutCoordinates) {
        coords = c
        val at = c.positionInRoot()
        if (at != atRoot) { atRoot = at; moved.intValue++ }
    }

    /**
     * 12.1.0 beta 86: the centre and half size of the cell in the root, kept at layout time for the key effects (Key push, Shockwave) that
     * need them in every key's layer block on every frame of an effect. A profile showed positionInRoot() in them (2% of the main thread).
     * NaN: not kept (the effects are off); the effects then ask the coordinates themselves, as before.
     */
    @JvmField var rootX = Float.NaN
    @JvmField var rootY = Float.NaN
    @JvmField var halfW = 0f
    @JvmField var halfH = 0f

    fun keep(c: LayoutCoordinates) {
        if (KeyPush.enabled || Shockwave.enabled) {
            val p = c.positionInRoot()
            halfW = c.size.width / 2f
            halfH = c.size.height / 2f
            rootX = p.x + halfW
            rootY = p.y + halfH
        } else rootX = Float.NaN
    }
}

@Immutable
data class PopupState(
    val owner: Any,
    val anchorX: Float,
    val anchorTop: Float,
    val primary: String,
    val variants: List<String>,
    val selected: Int,
    val expanded: Boolean
)

/**
 * Где стоят варианты буквы: левый край ряда и шаг ячейки (в пикселях слоя клавиатуры). Одно и то же и для
 * рисования, и для выбора пальцем: раньше выбор шёл шагами 44dp от места касания, а ряд прижимался к краю экрана
 * ячейками по 50dp — у крайних клавиш («a», «p») часть вариантов была недосягаема.
 */
internal fun popupRow(n: Int, anchorX: Float, layerWidth: Float, density: Float): Pair<Float, Float> {
    val margin = 4f * density
    val slot = min(50f * density, (layerWidth - 2f * margin) / max(1, n))
    val width = n * slot
    val left = (anchorX - width / 2f).coerceIn(margin, max(margin, layerWidth - width - margin))
    return left to slot
}

/** Состояние всплывашки читает ТОЛЬКО слой всплывашки — клавиатура при нажатии не перекомпонуется. */
@Stable
class PopupController {
    var state by mutableStateOf<PopupState?>(null)
        private set

    fun show(s: PopupState) {
        state = s
    }

    fun select(owner: Any, index: Int) {
        val c = state ?: return
        if (c.owner === owner && c.selected != index) state = c.copy(selected = index)
    }

    fun clear(owner: Any) {
        if (state?.owner === owner) state = null
    }
}

/** Когда началось прошлое нажатие буквы: при быстром наборе свайп вверх и скольжение требуют большего движения. */
private var lastKeyDownMs = 0L

/** Чем закончилось касание буквы до выбора варианта. */
internal enum class KeyGesture { RELEASED, CANCELED, HOLD, SLIDE, GLIDE, SWIPE_UP }

internal suspend fun AwaitPointerEventScope.awaitPressEnd(id: PointerId): Boolean {
    while (true) {
        val change = awaitPointerEvent().changes.firstOrNull { it.id == id } ?: return false
        if (!change.pressed) return true
    }
}

internal val VARIANT_KEY = KeyModel("")
internal const val DELETE_WORD = "\u0000word"

internal fun hintFor(label: String, variants: List<String>): String? {
    if (variants.size <= 1) return null
    // 12.2.0 beta 75: the digits hold more symbols now, but the swipe up still types the same one as before
    KeyVariantsCatalog.digitHint(label)?.let { if (it in variants) return it }
    return variants.firstOrNull { it.length == 1 && it[0].isDigit() }
        ?: variants.firstOrNull { !it.equals(label, ignoreCase = true) }
}

/** Положение клавиши относительно фона клавиатуры — нужно стеклу, чтобы «видеть», что под ним. */
internal fun keyPosIn(holder: CoordsHolder, backdrop: Backdrop?): Offset? {
    // beta 9: these two reads subscribe the drawing to changes of place
    holder.moved.intValue
    backdrop?.placed?.intValue
    val k = holder.coords ?: return null
    val r = backdrop?.coords ?: return null
    return r.safePositionOf(k)
}

/**
 * 12.1.0 alpha 26: the latest values the gesture code of one key reads (the key, its label, the settings, the actions ...).
 * They used to be sixteen rememberUpdatedState calls: sixteen snapshot states per key, over a thousand for a whole key grid, made
 * while the grid is built. Nothing reads them while drawing or composing (only the pointer input and the release code do, when a
 * finger is on the key), so a plain object that is written on every composition holds the same values for far less work.
 */
private class KeyLive {
    lateinit var key: KeyModel
    var label: String = ""
    var output: String = ""
    var variants: List<String> = emptyList()
    lateinit var settings: KeyboardSettings
    lateinit var actions: KeyboardActions
    var glide = false
    var liveUpper: () -> Boolean = { false }
    var variantsFor: (Boolean) -> List<String> = { emptyList() }
    var upper = false
    var upHint: String? = null
    var translatorSpace = false
    var editorEnter = false
    var gx = 0
    // beta 48: the colour the key has at rest, for the panel that grows out of it
    var morphColor: Color = Color.Unspecified
    var gy = 0
    lateinit var pressAnim: PressAnim
    var speed2 = 1f
    // null for a key that does not play the wash; read when a finger lands, so a key that changes type in its place is right
    var wash: Animatable<Float, AnimationVector1D>? = null
}

@Composable
internal fun KeyView(
    key: KeyModel,
    label: String,
    upper: Boolean,
    shift: ShiftState,
    enterAction: Int,
    settings: KeyboardSettings,
    palette: KeyPalette,
    font: FontFamily,
    popup: PopupController,
    layer: CoordsHolder,
    glide: GlideController,
    actions: KeyboardActions,
    glideEnabled: Boolean,
    numberRow: Boolean,
    modifier: Modifier,
    /** Символ по удержанию в режиме «как в Gboard» (null — обычные варианты). */
    holdSymbol: String? = null,
    translatorSpace: Boolean = false,
    editorEnter: Boolean = false,
    liveUpper: () -> Boolean = { upper },
    /** Промежутки между клавишами (по горизонтали и между рядами): касание в половине промежутка — тоже эта клавиша. */
    gapX: Dp = 0.dp,
    gapY: Dp = 0.dp,
    /** 12.1.0 alpha 10: the list of active plugins is read once by the key grid and handed down, so no key subscribes to it on its own. */
    activePlugins: List<KeyboardPlugin>
) {
    DeepProfile.composed(DeepProfile.KEY_VIEW)
    val pluginState = activePlugins
    // с рядом цифр цифра под буквой верхнего ряда лишняя — она и так на виду
    // свои символы при удержании (настройка) важнее и режима «как в Gboard», и правила про цифры
    val userSet = remember(key.label, settings.keyVariants) { UserVariants.has(key.label) }
    val noDigits = !userSet && settings.showNumberRow && !numberRow && key.type == KeyType.CHARACTER && key.label.firstOrNull()?.isLetter() == true
    val hold = holdSymbol?.takeUnless { userSet || (noDigits && it.length == 1 && it[0].isDigit()) }
    fun variantsFor(keyUpper: Boolean): List<String> =
        if (hold == null) key.variants(keyUpper).let { v -> if (noDigits) v.filterNot { it.length == 1 && it[0].isDigit() } else v }
        else {
            // символ — по умолчанию (в середине), рядом только варианты самой буквы (ё, ъ, буквы с ударением)
            val letters = key.variants(keyUpper).filter { v -> v.length == 1 && v[0].isLetter() && !v.equals(key.label, ignoreCase = true) }
            val mid = (letters.size + 1) / 2
            letters.take(mid) + hold + letters.drop(mid)
        }
    val variants = remember(key, upper, pluginState, hold, noDigits, settings.keyVariants) {
        variantsFor(upper)
    }
    val output = remember(key, upper) { key.text(upper) }
    val holder = remember { CoordsHolder() }
    // область касания: клавиша вместе с половинами промежутков вокруг (раньше касание между клавишами терялось)
    val cell = remember { CoordsHolder() }
    val gx = with(LocalDensity.current) { gapX.roundToPx() }
    val gy = with(LocalDensity.current) { gapY.roundToPx() }
    // анимация считается законченной чуть раньше (порог 0.03): меньше кадров на каждое нажатие
    val anim = remember { Animatable(0f, 0.03f) }
    // внешний вид клавиши перерисовывается только при заметном изменении нажатия: «желейные» колебания после
    // отпускания двигают лишь масштаб слоя (дёшево), а не перерисовывают стекло и тени каждый кадр
    val drawP by remember { derivedStateOf { (anim.value.coerceIn(0f, 1f) * 8f).roundToInt() / 8f } }
    var pressed by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    // wash: colour wave across ?123, emoji, language, Shift and Enter when tapped
    // 12.1.0 alpha 26: only the keys that play the sweep hold its animation (letters used to make one each)
    val washKey = key.type in ButtonWash.keyTypes
    val wash = if (washKey) remember { Animatable(0f) } else null
    val washColor = if (key.type == KeyType.ENTER || key.type == KeyType.SHIFT && shift != ShiftState.OFF) palette.onAccent else palette.accent
    val skin = LocalSkin.current
    val backdrop = LocalBackdrop.current
    // без подложки плашки нет у обычных клавиш; Enter и включённый Shift остаются акцентными
    val pictured = KeyArt.has(key)
    val plate = settings.keyBackground && !pictured
    val accentKey = !pictured && (key.type == KeyType.ENTER || (key.type == KeyType.SHIFT && shift != ShiftState.OFF))
    val colors = remember(key.type, key.tint, shift, palette, plate, pictured) {
        val c = keyColors(key.type, shift, palette)
        val tint = key.tint
        when {
            // свой цвет клавиши из своего макета важнее и темы, и режима «без подложки»
            tint != null -> {
                val own = Color(tint)
                val onOwn = if (own.luminance() > 0.55f) Color.Black else Color.White
                KeyColors(own, onOwn, lerp(own, onOwn, 0.25f), onOwn)
            }
            !plate && !accentKey -> c.copy(bg = Color.Transparent)
            else -> c
        }
    }
    val style = remember(skin, key.type, key.label, key.tint, shift, colors, plate, pictured) {
        val st = skin?.styleFor(key.type, key.label)
        // включённый Shift заливается акцентом, иначе в стекле и контурах его состояние не видно
        val merged = if (st != null && key.type == KeyType.SHIFT && shift != ShiftState.OFF) {
            st.copy(
                fill = SkinFill.Solid(if (st.material == SkinMaterial.GLASS) colors.bg.copy(alpha = 0.85f) else colors.bg),
                text = colors.fg, textGlow = null
            )
        } else if (st != null && key.tint != null) {
            // свой цвет клавиши: заливка и подпись — его
            st.copy(fill = SkinFill.Solid(colors.bg), text = colors.fg, textGlow = null)
        } else st
        if (merged != null && !plate && !accentKey && key.tint == null) merged.withoutPlate() else merged
    }
    val skinCache = remember { SkinKeyCache() }
    // слияние с соседними клавишами: только у стекла, и только пока идёт анимация нажатия
    val merges = settings.glassMerge && style?.material == SkinMaterial.GLASS && Build.VERSION.SDK_INT >= 33
    if (merges) {
        LaunchedEffect(holder) { snapshotFlow { anim.value }.collect { GlassMerge.update(holder, it) } }
        DisposableEffect(holder) { onDispose { GlassMerge.remove(holder) } }
    }
    val isChar = key.type == KeyType.CHARACTER
    // 12.2.1 beta 18: over a sharp video this key's body is frosted by the video thread
    val frost = LocalFrostKeys.current && (plate || accentKey)
    if (frost) DisposableEffect(holder) { onDispose { FrostKeys.remove(holder) } }
    val upHint = if (isChar && key.dirs == null) remember(label, variants, hold, userSet) {
        hold ?: (if (userSet) UserVariants.primary(key.label) else null) ?: hintFor(label, variants)
    } else null
    val fr = keyShapeFractions(key.type, key.shape)
    val glowOn = settings.keyGlow && KeyGlow.applies(settings.keyGlowKeys, key.type)
    // 12.0.0 beta 6: on a layout the glow is flat and takes the accent colour, unless the user picked a glow colour
    val layoutLook = skin?.adaptive == true
    val glowColor = remember(settings.keyGlowColor, layoutLook, palette.accent) {
        if (layoutLook && settings.keyGlowColor == KeyGlow.DEFAULT_COLOR) palette.accent else Color(settings.keyGlowColor)
    }
    // "PHOTO" style: glowing keys report where they are, the others take their light
    val spillOn = settings.keyGlow && settings.keyGlowStyle == "PHOTO" && settings.keyGlowSpill > 0f &&
        !glowOn && key.type != KeyType.SPACER && !layoutLook
    val glowSource = glowOn && settings.keyGlowStyle == "PHOTO"
    // 12.1.0 alpha 26: the path is made only for a key that draws a glow
    val glowPath = if (glowOn || spillOn) remember { Path() } else null
    var glowAt by remember { mutableStateOf<Offset?>(null) }
    // 12.2.1 beta 6: the glow of a resting key is kept as a picture (see GlowCache)
    val glowCache = if (glowOn || spillOn) remember { GlowCache() } else null
    // 12.1.0 alpha 26: the key's coordinates holder is its id, and the clean-up exists only for a key that is a glow source
    val glowId: Any = holder
    if (glowSource) DisposableEffect(Unit) { onDispose { GlowSources.rects.remove(glowId) } }
    val capPx = with(LocalDensity.current) { settings.cornerRadiusDp.dp.toPx() }
    val border = settings.showKeyBorders
    val flatKeys = BetaPrefs.flatKeys
    val borderColor = palette.outline
    // в энергосбережении pressAnimation = 0: только смена цвета
    val press = settings.pressAnimation
    // анимация нажатия: выбранная в настройках «Анимации» или из темы
    val pressAnim = remember(settings.animPress, settings.customAnims, style?.press, style?.pressScale) { Anims.forKey(settings, style) }
    val speed2 = settings.animSpeed * settings.animSpeed
    // 12.1.0 alpha 26: the latest values the gesture code reads, in one plain object (see KeyLive) instead of sixteen snapshot states
    val live = remember { KeyLive() }
    live.key = key
    live.label = label
    live.output = output
    live.variants = variants
    live.settings = settings
    live.actions = actions
    live.glide = glideEnabled
    live.liveUpper = liveUpper
    live.variantsFor = ::variantsFor
    live.upper = upper
    live.upHint = upHint
    live.translatorSpace = translatorSpace
    live.editorEnter = editorEnter
    live.gx = gx
    live.morphColor = if (colors.bg == Color.Transparent) palette.background else colors.bg
    live.gy = gy
    live.pressAnim = pressAnim
    live.speed2 = speed2
    live.wash = wash
    val weight = LocalKeyWeight.current
    val hint = if (isChar && settings.showHints && !numberRow && style?.hideHint != true) upHint else null

    // клавиша видна модам: kb.keys(), kb.pressKey()
    val handle = remember(key, label) {
        KeyHandle(key, label, holder) {
            scope.launch {
                anim.snapTo(0f)
                anim.animateTo(1f, spring(dampingRatio = 0.85f, stiffness = 1800f))
                anim.animateTo(0f, spring(dampingRatio = 0.5f, stiffness = 600f))
            }
        }
    }
    DisposableEffect(handle) {
        KeyboardGeometry.register(handle)
        onDispose { KeyboardGeometry.unregister(handle) }
    }

    // буквы регистрируются для печати свайпом
    if (isChar && label.length == 1 && label[0].isLetter()) {
        DisposableEffect(label, glide) {
            val l = label.lowercase()
            glide.register(l, holder)
            onDispose { glide.unregister(l, holder) }
        }
    }

    fun anchor(): Offset? {
        val k = holder.coords ?: return null
        val l = layer.coords ?: return null
        val p = l.safePositionOf(k) ?: return null
        return Offset(p.x + k.size.width / 2f, p.y)
    }

    /** Левый верхний угол области касания в координатах клавиатуры. */
    fun origin(): Offset? {
        val k = cell.coords ?: return null
        val l = layer.coords ?: return null
        return l.safePositionOf(k)
    }

    Box(
        modifier = modifier
            .layout { m, c ->
                if (!c.hasBoundedWidth || !c.hasBoundedHeight || (gx == 0 && gy == 0)) {
                    val pl = m.measure(c)
                    return@layout layout(pl.width, pl.height) { pl.place(0, 0) }
                }
                val pl = m.measure(Constraints.fixed(c.maxWidth + gx, c.maxHeight + gy))
                layout(c.maxWidth, c.maxHeight) { pl.place(-gx / 2, -gy / 2) }
            }
            .onGloballyPositioned { cell.coords = it; cell.keep(it) }
            .pointerInput(Unit) {
                val slop = 12.dp.toPx()
                val step = 44.dp.toPx()
                val swipe = 56.dp.toPx()
                val cursorStep = 14.dp.toPx()
                val lineStep = 26.dp.toPx()
                val wordStep = 36.dp.toPx()
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val id = down.id
                    val k = live.key
                    val act = live.actions
                    Rollover.press(holder, null)
                    // сначала отклик (вибрация, звук), потом всё остальное
                    act.keyDown(k)
                    pressed = true
                    // beta 46: the emoji panel grows out of this key and goes back into it
                    if (k.type == KeyType.STICKERS) PanelMorph.note(ActivePanel.EMOJI, cell.coords, live.gx / 2f, live.gy / 2f, 0.35f, live.morphColor)
                    KeyPush.press(cell.coords, scope)
                    // ?123, the symbols page, emoji and language swap the keys under the ring: the ring and the key ripple
                    // would run over that rebuild and drop frames when these are tapped quickly, so they only get the wash
                    if (k.type != KeyType.MODE_SYMBOLS && k.type != KeyType.SYMBOLS_PAGE && k.type != KeyType.STICKERS && k.type != KeyType.GLOBE) {
                        Shockwave.press(cell.coords, scope)
                    }
                    live.wash?.let { if (k.type in ButtonWash.keyTypes) ButtonWash.play(it, scope) }
                    // размер самой клавиши — без половин промежутков вокруг
                    val inset = Offset(live.gx / 2f, live.gy / 2f)
                    val iw = max(1f, size.width - live.gx.toFloat())
                    val ih = max(1f, size.height - live.gy.toFloat())
                    skinCache.touch = down.position - inset
                    // beta 67: the slow "charge" of a key that waits for a hold (started below); it stops the moment the finger leaves
                    var chargeJob: Job? = null
                    // клавиша гаснет досрочно: палец уже жмёт следующую
                    val releaseEarly = {
                        chargeJob?.cancel()
                        pressed = false
                        popup.clear(holder)
                        scope.launch { anim.animateTo(0f, spring(dampingRatio = 1f, stiffness = 1500f * live.speed2)) }
                    }
                    // нажатие видно в ближайшем же кадре: без запуска корутины «на потом» и без разгона пружины с нуля
                    if (live.settings.pressAnimation <= 0f) scope.launch(start = CoroutineStart.UNDISPATCHED) { anim.snapTo(1f) }
                    else scope.launch(start = CoroutineStart.UNDISPATCHED) {
                        // beta 67: the key starts a third of the way in, so the finger gets an answer in the very first frame, and then settles in
                        // with a soft spring. It used to jump to 60% and stop dead, which looked like a click and not like a press
                        anim.snapTo(max(anim.value, PRESS_IN_START))
                        anim.animateTo(1f, spring(dampingRatio = 0.86f, stiffness = PRESS_IN_STIFFNESS * live.speed2))
                    }
                    try {
                        // beta 69: a 4D key (four swipes) has its own short gesture and leaves the typing keys' hold and glide alone
                        if (k.dirs != null) {
                            fourDGesture(k, live.liveUpper(), act, holder, id, down, slop * 1.3f) { releaseEarly() }
                        } else when (k.type) {
                            KeyType.ENTER -> {
                                if (live.editorEnter && (live.settings.enterHoldSend || live.settings.enterHoldNewline)) {
                                    val released = withTimeoutOrNull(live.settings.enterHoldMs.toLong()) { awaitPressEnd(id) }
                                    if (released == true) act.commitKey(k, live.output)
                                    else if (released == null) {
                                        HoldEnterLog.last = "the hold reached ${live.settings.enterHoldMs.toLong()} ms"
                                        act.holdEnter()
                                        awaitPressEnd(id)
                                    }
                                } else if (awaitPressEnd(id)) act.commitKey(k, live.output)
                            }
                            KeyType.BACKSPACE -> {
                                // со свайпом по ⌫ первый символ стирается по отпусканию (или когда удержание
                                // переходит в автоповтор): иначе свайп сначала откусывал последнюю букву слова
                                val deferFirst = live.settings.backspaceSwipe
                                var deleted = !deferFirst
                                if (!deferFirst) act.commitKey(k, "")
                                var deadline = SystemClock.uptimeMillis() + 420L
                                var wordMode = false
                                var rolled = false
                                var lastX = down.position.x
                                // свайп влево сначала выделяет слова (вправо — отпускает их обратно), а стирает
                                // только по отпусканию: случайный мазок больше не съедает текст
                                var words = 0
                                var released = false
                                if (deferFirst) Rollover.press(holder) {
                                    if (!deleted) act.commitKey(k, "")
                                    deleted = true
                                    rolled = true
                                    releaseEarly()
                                }
                                try {
                                    while (true) {
                                        val left = deadline - SystemClock.uptimeMillis()
                                        val ev = when {
                                            rolled || wordMode -> awaitPointerEvent()
                                            left > 0 -> withTimeoutOrNull(left) { awaitPointerEvent() }
                                            else -> null
                                        }
                                        if (ev == null) {
                                            if (rolled) continue
                                            if (!wordMode) {
                                                if (deleted) act.keyTick()
                                                act.commitKey(k, "")
                                                deleted = true
                                            }
                                            deadline = SystemClock.uptimeMillis() + 55L
                                            continue
                                        }
                                        val ch = ev.changes.firstOrNull { it.id == id } ?: break
                                        if (!ch.pressed) {
                                            released = true
                                            break
                                        }
                                        if (rolled) continue
                                        if (!wordMode && live.settings.backspaceSwipe && down.position.x - ch.position.x > slop * 2) {
                                            wordMode = true
                                            Rollover.done(holder)
                                            lastX = ch.position.x
                                            words = 1
                                            act.keyTick()
                                            act.backspaceSelect(words)
                                        }
                                        if (wordMode) {
                                            val n = floor((lastX - ch.position.x) / wordStep + 1f).toInt().coerceAtLeast(0)
                                            if (n != words) {
                                                words = n
                                                act.keyTick()
                                                act.backspaceSelect(words)
                                            }
                                        }
                                    }
                                } finally {
                                    if (wordMode) act.backspaceSelectDone(released && words > 0)
                                    else if (released && !deleted) act.commitKey(k, "")
                                }
                            }
                            KeyType.SHIFT -> {
                                // Shift — в момент касания, как в Gboard: при быстром наборе палец уже жмёт букву,
                                // пока Shift ещё не отпущен, и раньше заглавная терялась
                                act.commitKey(k, live.output)
                                while (true) {
                                    val ch = awaitPointerEvent().changes.firstOrNull { it.id == id } ?: break
                                    if (!ch.pressed) break
                                }
                            }
                            KeyType.SPACE -> {
                                val inTranslator = live.translatorSpace
                                val mode = if (inTranslator) "CURSOR" else live.settings.spaceSwipe
                                var swiped = false
                                var picker = false
                                var rolled = false
                                var lastX = down.position.x
                                var cursorMode = false
                                var langIntent = false
                                // ось жеста: 0 — ещё не ясна, 1 — по горизонтали, 2 — по вертикали
                                var axis = 0
                                var vLast = down.position.y
                                var vLangDone = false
                                // скорость курсора из настроек: чем она больше, тем короче путь пальца до одного шага
                                val cStep = cursorStep / live.settings.spaceCursorSpeed
                                val lStep = lineStep / live.settings.spaceLineSpeed
                                Rollover.press(holder) {
                                    if (!swiped && !picker && !rolled) {
                                        rolled = true
                                        act.commitKey(k, " ")
                                        releaseEarly()
                                    }
                                }
                                // удержание пробела без движения — выбор клавиатуры
                                val lpAt = when {
                                    inTranslator -> down.uptimeMillis + BOTH_HOLD_MS
                                    live.settings.spaceLongAction != "OFF" -> down.uptimeMillis + 550L
                                    else -> Long.MAX_VALUE
                                }
                                while (true) {
                                    val waiting = !swiped && !picker && !rolled && lpAt != Long.MAX_VALUE
                                    val ev = if (waiting) {
                                        val left = lpAt - SystemClock.uptimeMillis()
                                        if (left > 0) withTimeoutOrNull(left) { awaitPointerEvent() } else null
                                    } else awaitPointerEvent()
                                    if (ev == null) {
                                        if (rolled) continue
                                        Rollover.done(holder)
                                        act.keyTick()
                                        if (inTranslator) swiped = true
                                        else {
                                            picker = true
                                            act.spaceHold()
                                        }
                                        continue
                                    }
                                    val ch = ev.changes.firstOrNull { it.id == id } ?: break
                                    if (!ch.pressed) {
                                        if (!swiped && !picker && !rolled) act.commitKey(k, " ")
                                        break
                                    }
                                    if (picker || rolled) continue
                                    val dx = ch.position.x - down.position.x
                                    val dy = ch.position.y - down.position.y
                                    val vMode = live.settings.spaceSwipeVertical
                                    if (vMode != "OFF" && !inTranslator) {
                                        if (axis == 0 && !swiped && max(abs(dx), abs(dy)) > slop) {
                                            axis = if (abs(dy) > abs(dx) * 1.3f) 2 else 1
                                            if (axis == 2) {
                                                swiped = true
                                                Rollover.done(holder)
                                                vLast = ch.position.y
                                            }
                                        }
                                        if (axis == 2) {
                                            if (vMode == "CURSOR") {
                                                while (ch.position.y - vLast > lStep) {
                                                    vLast += lStep
                                                    act.spaceCursorLine(1)
                                                }
                                                while (vLast - ch.position.y > lStep) {
                                                    vLast -= lStep
                                                    act.spaceCursorLine(-1)
                                                }
                                            } else if (vMode == "LANGUAGE" && !vLangDone && abs(dy) > swipe) {
                                                vLangDone = true
                                                act.spaceSwipeLanguage(if (dy > 0) 1 else -1)
                                            }
                                            continue
                                        }
                                    }
                                    when (mode) {
                                        // быстрый свайп — язык; задержал палец и повёл — курсор (без ожидания удержания
                                        // для смены языка: решает, сколько палец простоял до начала движения)
                                        "BOTH" -> {
                                            if (!swiped && !cursorMode && abs(dx) > slop &&
                                                ch.uptimeMillis - down.uptimeMillis >= BOTH_HOLD_MS && !langIntent
                                            ) {
                                                cursorMode = true
                                                swiped = true
                                                Rollover.done(holder)
                                                act.keyTick()
                                                lastX = ch.position.x
                                            } else if (!swiped && abs(dx) > slop) langIntent = true
                                            if (cursorMode) {
                                                while (ch.position.x - lastX > cStep) {
                                                    lastX += cStep
                                                    act.spaceCursor(1)
                                                }
                                                while (lastX - ch.position.x > cStep) {
                                                    lastX -= cStep
                                                    act.spaceCursor(-1)
                                                }
                                            } else if (!swiped && langIntent && abs(dx) > swipe) {
                                                swiped = true
                                                Rollover.done(holder)
                                                act.swipeSpace(if (dx > 0) 1 else -1)
                                            }
                                        }
                                        "LANGUAGE" -> if (!swiped && abs(dx) > swipe) {
                                            swiped = true
                                            Rollover.done(holder)
                                            act.swipeSpace(if (dx > 0) 1 else -1)
                                        }
                                        "CURSOR" -> {
                                            if (!swiped && abs(dx) > slop) {
                                                swiped = true
                                                Rollover.done(holder)
                                            }
                                            if (swiped) {
                                                while (ch.position.x - lastX > cStep) {
                                                    lastX += cStep
                                                    act.spaceCursor(1)
                                                }
                                                while (lastX - ch.position.x > cStep) {
                                                    lastX -= cStep
                                                    act.spaceCursor(-1)
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                            else -> {
                                val letterKey = k.type == KeyType.CHARACTER
                                val keyUpper = letterKey && live.liveUpper()
                                val caseChanged = keyUpper != live.upper
                                val vars = if (caseChanged) live.variantsFor(keyUpper) else live.variants
                                val lbl = if (caseChanged) k.shownLabel(keyUpper) else live.label
                                val out = if (caseChanged) k.text(keyUpper) else live.output
                                val glideOn = letterKey && live.glide && lbl.length == 1 && lbl[0].isLetter()
                                // мгновенный ввод: буква/цифра уходит в поле в момент касания
                                val instant = letterKey && live.settings.instantInput && out.length in 1..2 && out.all { it.isLetterOrDigit() }
                                val upSymbol = if (letterKey && live.settings.swipeUpHint) {
                                    if (caseChanged) hintFor(lbl, vars) else live.upHint
                                } else null
                                val a0 = anchor()
                                // точка касания внутри клавиши (-0.5…0.5) — автоисправление учитывает, куда попал палец
                                var touchX = (down.position.x - inset.x) / iw - 0.5f
                                var touchY = (down.position.y - inset.y) / ih - 0.5f
                                // динамические зоны: у границы клавиш — буква, с которой слово вероятнее продолжится
                                var tapOut = out
                                var shownLabel = lbl
                                var shownAnchor = a0
                                if (letterKey && live.settings.dynamicZones && out == lbl && lbl.length == 1 && lbl[0].isLetter()) {
                                    val o0 = origin()
                                    val lc = layer.coords
                                    val hit = if (o0 != null && lc != null) DynamicZones.resolve(lbl[0].lowercaseChar(), o0 + down.position, glide, lc) else null
                                    if (hit != null) {
                                        tapOut = if (lbl[0].isUpperCase()) hit.label.uppercase() else hit.label.toString()
                                        shownLabel = tapOut
                                        shownAnchor = Offset(hit.center.x, hit.center.y - ih / 2f)
                                        touchX = hit.touch.dx
                                        touchY = hit.touch.dy
                                    }
                                }
                                if (letterKey && live.settings.keyPreview && shownAnchor != null) {
                                    popup.show(PopupState(holder, shownAnchor.x, shownAnchor.y, shownLabel, if (shownLabel == lbl) vars else listOf(shownLabel), 0, false))
                                }
                                var rolled = false
                                Rollover.press(holder) {
                                    if (!rolled) {
                                        rolled = true
                                        if (!instant) {
                                            act.keyTouch(touchX, touchY)
                                            act.commitKey(k, tapOut)
                                        }
                                        releaseEarly()
                                    }
                                }
                                if (instant) {
                                    act.keyTouch(touchX, touchY)
                                    act.commitKey(k, tapOut)
                                }
                                val glideStart = max(slop * 1.5f, iw * 0.75f)
                                val sensitivity = live.settings.flickSensitivity
                                // быстрый набор: палец не успевает «прицелиться» и чиркает вверх или вбок —
                                // тогда вместо буквы вылезали символы-подсказки (* # …). Просим жест подлиннее
                                val fastTyping = down.uptimeMillis - lastKeyDownMs < 260L
                                lastKeyDownMs = down.uptimeMillis
                                val fastMul = if (fastTyping) 1.8f else 1f
                                val upDist = max(15.dp.toPx(), ih * (0.95f - 0.50f * sensitivity)) * fastMul
                                val slideDist = max((28f - 12f * sensitivity).dp.toPx(), iw * 0.5f) * fastMul
                                // удержание кнопки языка может делать своё действие (настройка), а не открывать список языков
                                val globeAction = k.type == KeyType.GLOBE && live.settings.globeLongPress != "LANGUAGES"
                                val holdable = vars.size > 1 || (vars.size == 1 && vars[0] != out)
                                var holdAt = if ((holdable && !globeAction) || (globeAction && live.settings.globeLongPress != "OFF")) {
                                    down.uptimeMillis + live.settings.longPressMs.toLong()
                                } else Long.MAX_VALUE
                                // beta 67: while the finger waits for the hold, the key sinks a little deeper, like a spring-loaded button being
                                // charged. A normal release springs back from that deeper point; the hold lets the charge go with a bounce
                                if (holdAt != Long.MAX_VALUE && live.settings.pressAnimation > 0f) {
                                    val waitMs = live.settings.longPressMs.toInt()
                                    chargeJob = scope.launch {
                                        delay(HOLD_CHARGE_AFTER_MS)
                                        anim.animateTo(
                                            1f + HOLD_CHARGE,
                                            tween((waitMs - HOLD_CHARGE_AFTER_MS.toInt()).coerceAtLeast(80), easing = LinearOutSlowInEasing)
                                        )
                                    }
                                }
                                fun letGoCharge() {
                                    chargeJob?.cancel()
                                    chargeJob = null
                                    if (live.settings.pressAnimation > 0f) {
                                        scope.launch { anim.animateTo(1f, spring(dampingRatio = 0.42f, stiffness = 900f * live.speed2)) }
                                    }
                                }
                                var gesture = KeyGesture.CANCELED
                                var last = down.position
                                var lastT = down.uptimeMillis
                                // куда «перепрыгнул» палец: на старых экранах отпускание пальца иногда теряется, и
                                // следующее нажатие приходит тем же касанием — скачком через клавиатуру. Это два
                                // нажатия, а не росчерк: раньше из него угадывалось слово, и «При» становилось
                                // «При Привет»
                                var jumpTo: Offset? = null
                                while (true) {
                                    val ev = if (holdAt == Long.MAX_VALUE) awaitPointerEvent() else {
                                        val left = holdAt - SystemClock.uptimeMillis()
                                        if (left > 0) withTimeoutOrNull(left) { awaitPointerEvent() } else null
                                    }
                                    if (ev == null) {
                                        gesture = KeyGesture.HOLD
                                        break
                                    }
                                    val ch = ev.changes.firstOrNull { it.id == id } ?: break
                                    val d = ch.position - down.position
                                    val prev = last
                                    last = ch.position
                                    lastT = ch.uptimeMillis
                                    if (letterKey && !rolled && ch.pressed && (prev - down.position).getDistance() < glideStart) {
                                        var from = prev
                                        var jump = 0f
                                        for (h in ch.historical) {
                                            jump = max(jump, (h.position - from).getDistance())
                                            from = h.position
                                        }
                                        jump = max(jump, (ch.position - from).getDistance())
                                        if (jump > iw * 1.3f) {
                                            jumpTo = ch.position
                                            gesture = KeyGesture.RELEASED
                                            break
                                        }
                                    }
                                    // клавишу уже «перекатили» — она сработала, ждём только отпускания
                                    if (rolled) {
                                        if (!ch.pressed) break
                                        holdAt = Long.MAX_VALUE
                                        continue
                                    }
                                    if (!ch.pressed) {
                                        gesture = if (upSymbol != null && d.y < -upDist && abs(d.x) < -d.y * 0.7f) {
                                            KeyGesture.SWIPE_UP
                                        } else KeyGesture.RELEASED
                                        break
                                    }
                                    if (glideOn && d.getDistance() > glideStart) {
                                        gesture = KeyGesture.GLIDE
                                        break
                                    }
                                    if (!glideOn && !globeAction && vars.size > 1 &&
                                        ch.uptimeMillis - down.uptimeMillis >= 90L &&
                                        abs(d.x) > slideDist && abs(d.x) > abs(d.y) * 1.35f
                                    ) {
                                        gesture = KeyGesture.SLIDE
                                        break
                                    }
                                    if (letterKey && d.getDistance() > max(slop, ih * 0.35f)) holdAt = Long.MAX_VALUE
                                }
                                Rollover.done(holder)
                                if (rolled) {
                                    // удержание после «перекатывания» не открывает варианты — ждём отпускания
                                    if (gesture == KeyGesture.HOLD) while (true) {
                                        val ch = awaitPointerEvent().changes.firstOrNull { it.id == id } ?: break
                                        if (!ch.pressed) break
                                    }
                                    gesture = KeyGesture.CANCELED
                                }
                                when (gesture) {
                                    KeyGesture.RELEASED -> {
                                        if (!instant) {
                                            act.keyTouch(touchX, touchY)
                                            act.commitKey(k, tapOut)
                                        }
                                        jumpTo?.let { p ->
                                            popup.clear(holder)
                                            val o = origin()
                                            val next = if (o != null) KeyboardGeometry.charKeyNear(o + p) else null
                                            if (next != null) {
                                                act.keyDown(next.key)
                                                act.keyTouch(0f, 0f)
                                                act.commitKey(next.key, next.key.text(live.liveUpper()))
                                                next.pulse()
                                            }
                                            // второй палец ещё на экране — его движения и отпускание ничего не вводят
                                            while (true) {
                                                val c2 = awaitPointerEvent().changes.firstOrNull { it.id == id } ?: break
                                                if (!c2.pressed) break
                                            }
                                        }
                                    }
                                    KeyGesture.CANCELED -> Unit
                                    KeyGesture.SWIPE_UP -> {
                                        val sym = upSymbol ?: tapOut
                                        act.keyTick()
                                        if (instant) act.replaceLast(tapOut, sym) else act.commitKey(k, sym)
                                    }
                                    KeyGesture.HOLD, KeyGesture.SLIDE -> if (globeAction) {
                                        letGoCharge()
                                        act.keyTick()
                                        act.globeHold()
                                        // дождаться отпускания, чтобы оно не сработало как нажатие
                                        while (true) {
                                            val ch = awaitPointerEvent().changes.firstOrNull { it.id == id } ?: break
                                            if (!ch.pressed) break
                                        }
                                    } else {
                                        val def = vars.size / 2
                                        var sel = def
                                        val a = anchor() ?: a0
                                        if (a != null) popup.show(PopupState(holder, a.x, a.y, lbl, vars, sel, true))
                                        letGoCharge()
                                        act.keyTick()
                                        // выбор — по ячейке под пальцем: так достаются все варианты, даже когда ряд
                                        // упёрся в край экрана и стоит не над клавишей
                                        val row = a?.let { an -> layer.coords?.let { popupRow(vars.size, an.x, it.size.width.toFloat(), density) } }
                                        var moved = false
                                        while (true) {
                                            val ch = awaitPointerEvent().changes.firstOrNull { it.id == id } ?: break
                                            if (!ch.pressed) {
                                                val chosen = vars.getOrElse(sel) { out }
                                                if (instant) {
                                                    if (chosen != tapOut) act.replaceLast(tapOut, chosen)
                                                } else {
                                                    act.commitKey(if (k.type == KeyType.CHARACTER || k.type == KeyType.GLOBE) k else VARIANT_KEY, chosen)
                                                }
                                                break
                                            }
                                            if (!moved && abs(ch.position.x - down.position.x) > slop / 2f) moved = true
                                            val o = origin()
                                            val idx = if (row != null && o != null) {
                                                val x = o.x + ch.position.x
                                                val w = layer.coords?.size?.width?.toFloat() ?: Float.MAX_VALUE
                                                // у самого края экрана палец не дотягивается до крайней ячейки
                                                // (рамка экрана, жесты навигации): край — значит крайний вариант
                                                if (!moved) sel
                                                else if (x >= w - row.second * 0.6f) vars.lastIndex
                                                else if (x <= row.second * 0.6f) 0
                                                else ((x - row.first) / row.second).toInt().coerceIn(0, vars.lastIndex)
                                            } else (def + ((ch.position.x - down.position.x) / step).roundToInt()).coerceIn(0, vars.lastIndex)
                                            if (idx != sel) {
                                                sel = idx
                                                popup.select(holder, idx)
                                                act.keyTick()
                                            }
                                        }
                                    }
                                    KeyGesture.GLIDE -> {
                                        // свайп начался: первая клавиша отпускается сразу, а не после росчерка —
                                        // иначе она весь свайп оставалась «нажатой» (растянутой, с подсказкой)
                                        releaseEarly()
                                        // буква мгновенного ввода остаётся, пока не ясно, что это слово свайпом:
                                        // раньше она стиралась в начале свайпа — буквы пропадали и появлялись
                                        val o = origin() ?: Offset.Zero
                                        glide.trail.clear()
                                        glide.trail.add(o + down.position)
                                        glide.trail.add(o + last)
                                        act.keyTick()
                                        var released = false
                                        while (true) {
                                            val ch = awaitPointerEvent().changes.firstOrNull { it.id == id } ?: break
                                            // промежуточные точки между кадрами: без них быстрый росчерк срезал углы
                                            for (h in ch.historical) glide.trail.add(o + h.position)
                                            glide.trail.add(o + ch.position)
                                            if (!ch.pressed) {
                                                released = true
                                                break
                                            }
                                            ch.consume()
                                            lastT = ch.uptimeMillis
                                        }
                                        val pts = glide.trail.toList()
                                        glide.trail.clear()
                                        if (released && pts.size >= 2) {
                                            val net = pts.last() - pts.first()
                                            var len = 0f
                                            for (i in 1 until pts.size) len += (pts[i] - pts[i - 1]).getDistance()
                                            val snap = layer.coords?.let { glide.snapshot(it) }
                                            if (upSymbol != null && net.y < -upDist && abs(net.x) < abs(net.y) * 0.7f && len < iw * 2.2f) {
                                                if (instant) act.replaceLast(tapOut, upSymbol) else act.commitKey(k, upSymbol)
                                            } else if (snap == null || len < iw * 1.25f || !looksLikeGlide(pts, snap.first, iw, lastT - down.uptimeMillis)) {
                                                // короткий или слишком быстрый мазок при быстром наборе — это нажатие, а не слово:
                                                // раньше палец, чуть съехавший с «п» на «а», вставлял «пап» и «папа»
                                                if (!instant) {
                                                    act.keyTouch(touchX, touchY)
                                                    act.commitKey(k, tapOut)
                                                }
                                            } else {
                                                act.commitGlide(pts, snap.first, snap.second, if (instant) tapOut else null)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    } finally {
                        chargeJob?.cancel()
                        Rollover.done(holder)
                        pressed = false
                        KeyPush.release(scope)
                        popup.clear(holder)
                        if (k.type == KeyType.CHARACTER) glide.trail.clear()
                        act.keyUp()
                        val pa = live.pressAnim
                        if (live.settings.pressAnimation <= 0f) scope.launch { anim.snapTo(0f) }
                        else scope.launch { anim.animateTo(0f, spring(dampingRatio = pa.damping, stiffness = pa.stiffness * live.speed2)) }
                    }
                }
            },
        contentAlignment = Alignment.Center
    ) {
    Box(
        modifier = Modifier.fillMaxSize()
            .padding(horizontal = gapX / 2, vertical = gapY / 2)
            .onGloballyPositioned { holder.place(it) }
            .then(if (frost) Modifier.onGloballyPositioned {
                val m = min(it.size.width, it.size.height).toFloat()
                var rest = fr.first * m
                if (isChar && key.shape == null) rest = min(rest, capPx)
                FrostKeys.put(holder, it, rest)
            } else Modifier)
            .then(if (glowSource || spillOn) Modifier.onGloballyPositioned {
                val at = it.positionInRoot()
                if (glowSource) {
                    val r = Rect(at.x, at.y, at.x + it.size.width, at.y + it.size.height)
                    if (GlowSources.rects[glowId] != r) GlowSources.rects[glowId] = r
                } else glowAt = at
            } else Modifier)
            .graphicsLayer {
                Anims.apply(this, pressAnim, anim.value.coerceIn(-0.6f, 1.3f), press)
                applyKeyFx(KeyboardGeometry.nameOf(key, label), key.type == KeyType.CHARACTER)
                KeyPush.apply(this, cell)
                Shockwave.apply(this, cell)
                TiltParallax.apply(this)
            }
            // тени и свечение — снаружи кэшируемого слоя (иначе обрежутся по краю клавиши)
            .drawBehind {
                val st = style ?: return@drawBehind
                if (frost && FrostKeys.live) return@drawBehind
                val m = min(size.width, size.height)
                var rest = fr.first * m
                if (isChar && key.shape == null) rest = min(rest, capPx)
                drawSkinKey(st, colors, drawP, rest, fr.second * m, skinCache, backdrop, SKIN_SHADOW) { keyPosIn(holder, backdrop) }
            }
            // сама клавиша оформления — в отдельном слое-текстуре: неизменившиеся клавиши не перерисовываются каждый кадр
            .then(if (style != null && !flatKeys) Modifier.graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen } else Modifier)
            .drawBehind {
                val p = drawP
                val m = min(size.width, size.height)
                var rest = fr.first * m
                if (isChar && key.shape == null) rest = min(rest, capPx)
                val st = style
                if (frost && FrostKeys.live) {
                    // only a light tint: the frost behind it comes from the video
                    val r = lerpF(rest, fr.second * m, p)
                    val tint = lerp(colors.bg, colors.activeBg, p * PressFx.highlight)
                    drawRoundRect(color = tint.copy(alpha = tint.alpha * if (accentKey) 0.7f else 0.32f), cornerRadius = CornerRadius(r, r))
                } else if (st != null) {
                    drawSkinKey(st, colors, p, rest, fr.second * m, skinCache, backdrop, SKIN_BODY) { keyPosIn(holder, backdrop) }
                } else {
                    val r = lerpF(rest, fr.second * m, p)
                    val cr = CornerRadius(r, r)
                    drawRoundRect(color = lerp(colors.bg, colors.activeBg, p * PressFx.highlight), cornerRadius = cr)
                    if (border) drawRoundRect(color = borderColor, cornerRadius = cr, style = Stroke(1.dp.toPx()))
                }
                // themed keys get their soft light in drawSkinKey
                if ((st == null || (frost && FrostKeys.live)) && (plate || accentKey) && backdrop?.softLight == true) {
                    val r = lerpF(rest, fr.second * m, p).coerceIn(0f, m / 2f)
                    drawSoftLight(Path().apply { addRoundRect(RoundRect(Rect(Offset.Zero, size), CornerRadius(r, r))) }, backdrop, keyPosIn(holder, backdrop))
                }
            }
            // wash: the sweep lies over the key body and under the label
            .then(if (wash != null) Modifier.drawBehind {
                val w = wash.value
                if (w > 0f) drawWash(w, washColor, fr.first * min(size.width, size.height))
            } else Modifier)
            // key glow: drawn on the same outline as the key body, so it follows the theme's size and shape
            .then(if (glowOn || spillOn) Modifier.drawBehind {
                val m = min(size.width, size.height)
                var rest = fr.first * m
                if (isChar && key.shape == null) rest = min(rest, capPx)
                val o = keyOutline(style, drawP, rest, fr.second * m)
                val path = glowPath ?: return@drawBehind
                val cache = glowCache ?: return@drawBehind
                if (glowOn) {
                    // pressed or with its own size and place: drawn live, as before
                    if (abs(drawP) < 0.005f && settings.keyGlowSync) {
                        val look = listOf(size, o.rect, o.radius, o.shape, glowColor, layoutLook, settings.keyGlowStyle, settings.keyGlowStrength, settings.keyGlowWidth)
                        drawCachedGlow(cache, look, 1f) { drawKeyGlow(o, settings, glowColor, 0f, path, layoutLook) }
                    } else drawKeyGlow(o, settings, glowColor, drawP, path, layoutLook)
                } else glowAt?.let { at ->
                    val lights = GlowSources.rects.values.toList()
                    if (lights.isNotEmpty()) {
                        // the light does not need the key's press shape, so it is not redrawn while a finger moves the key
                        val rest0 = keyOutline(style, 0f, rest, fr.second * m)
                        val look = listOf(size, at, rest0.rect, rest0.radius, rest0.shape, glowColor, settings.keyGlowSpill, settings.keyGlowStrength, settings.keyGlowSpread, lights)
                        drawCachedGlow(cache, look, 0.5f) { drawGlowSpill(rest0, settings, glowColor, at, path) }
                    }
                }
            } else Modifier),
        contentAlignment = Alignment.Center
    ) {
        val st = style
        val themeFg = pressedLabelColor(st, colors, pressed && PressFx.highlight > 0.5f)
        // on a solid coloured key the label is white, or black on a light colour
        val fg = if (glowSource) (if (glowColor.luminance() > 0.55f) Color.Black else Color.White) else themeFg
        val scale = st?.fontScale ?: 1f
        val custom = st?.label
        val dens = LocalDensity.current.density
        val textStyle = remember(st, dens) {
            TextStyle(
                fontStyle = if (st?.italic == true) FontStyle.Italic else null,
                // жёсткая тень без размытия (Minecraft) или мягкое свечение
                shadow = st?.textShadow?.takeIf { it.alpha > 0.01f }?.let { Shadow(it, Offset(1.6f * dens, 1.6f * dens), 0f) }
                    ?: st?.textGlow?.let { Shadow(it, Offset.Zero, 18f) }
            )
        }
        val w = st?.fontWeight?.let { FontWeight(it) } ?: weight
        // буквы из точек, как на точечной матрице: текст рисуется в слой и вырезается сеткой точек
        val labelFx = (if (st?.labelEffect == LabelEffect.DOTS) Modifier.dotMatrix() else Modifier)
            .then(if (ModFx.labelActive) Modifier.modLabel(KeyboardGeometry.nameOf(key, label), key.type == KeyType.CHARACTER) else Modifier)
        when {
            custom != null && key.type != KeyType.CHARACTER -> Text(
                custom, color = fg, fontFamily = font, fontWeight = w, fontSize = (16f * scale).sp, maxLines = 1,
                softWrap = false, style = textStyle, modifier = labelFx
            )
            key.type == KeyType.SHIFT -> if (shift == ShiftState.CAPS_LOCK) {
                SlotIcon("caps", fg, (22f * scale).dp, pressed) { GlyphIcon(Glyph.CAPS, fg, (22f * scale).dp) }
            } else SlotIcon("shift", fg, (22f * scale).dp, pressed) { GlyphIcon(Glyph.SHIFT, fg, (22f * scale).dp) }
            key.type == KeyType.BACKSPACE -> SlotIcon("backspace", fg, (22f * scale).dp, pressed) { GlyphIcon(Glyph.BACKSPACE, fg, (22f * scale).dp) }
            key.type == KeyType.GLOBE -> SlotIcon("globe", fg, (24f * scale).dp, pressed) { GlyphIcon(Glyph.GLOBE, fg, (24f * scale).dp) }
            key.type == KeyType.STICKERS -> SlotIcon("emoji_key", fg, (26f * scale * settings.emojiKeyIconScale).dp, pressed) { GlyphIcon(Glyph.EMOJI, fg, (26f * scale * settings.emojiKeyIconScale).dp) }
            key.type == KeyType.ENTER -> when (enterAction) {
                EditorInfo.IME_ACTION_SEARCH -> SlotIcon("search", fg, (26f * scale).dp, pressed) { Icon(Icons.Rounded.Search, null, tint = fg, modifier = Modifier.size((26f * scale).dp)) }
                EditorInfo.IME_ACTION_SEND -> SlotIcon("send", fg, (24f * scale).dp, pressed) { Icon(Icons.AutoMirrored.Rounded.Send, null, tint = fg, modifier = Modifier.size((24f * scale).dp)) }
                EditorInfo.IME_ACTION_DONE -> SlotIcon("done", fg, (28f * scale).dp, pressed) { Icon(Icons.Rounded.Check, null, tint = fg, modifier = Modifier.size((28f * scale).dp)) }
                ENTER_NEWLINE -> SlotIcon("enter", fg, (24f * scale).dp, pressed) { GlyphIcon(Glyph.RETURN, fg, (24f * scale).dp) }
                else -> SlotIcon("go", fg, (24f * scale).dp, pressed) { GlyphIcon(Glyph.ARROW, fg, (24f * scale).dp) }
            }
            key.type == KeyType.SPACE -> Text(
                label, color = fg.copy(alpha = 0.72f), fontSize = (13f * scale).sp, fontWeight = w,
                fontFamily = font, maxLines = 1, style = textStyle, modifier = labelFx
            )
            key.type == KeyType.SPACER -> Unit
            else -> Text(
                text = if (custom != null && !upper) custom else if (custom != null) custom.uppercase() else label,
                color = fg,
                fontFamily = font,
                fontWeight = w,
                fontSize = when {
                    key.type == KeyType.MODE_SYMBOLS || key.type == KeyType.SYMBOLS_PAGE -> (15f * scale).sp
                    // цифры верхнего ряда — того же размера, что буквы: раньше были заметно мельче,
                    // а «Размер букв» масштабировал их от другого основания
                    else -> ((settings.keyHeightDp * 0.4f).coerceIn(14f, 25f) * settings.keyLabelScale * scale).sp
                },
                maxLines = 1,
                softWrap = false,
                textAlign = TextAlign.Center,
                style = textStyle,
                modifier = labelFx
            )
        }
        key.dirs?.let { FourDHints(it, fg, font) }
        if (hint != null) {
            // у скруглённой клавиши угол «съедает» подсказку: отступ растёт вместе со скруглением,
            // иначе «@» у правого верхнего края вылезает за плашку
            val hintPad = 2.dp + (settings.cornerRadiusDp * 0.25f).dp
            Text(
                hint,
                // в самом углу клавиши, как в Gboard: подальше от буквы, чтобы не сливался с ней
                modifier = Modifier.align(Alignment.TopEnd).padding(top = hintPad, end = hintPad),
                color = fg.copy(alpha = 0.5f),
                fontFamily = font,
                fontWeight = FontWeight.Bold,
                fontSize = 9.sp,
                lineHeight = 9.sp,
                maxLines = 1
            )
        }
    }
    }
}

/** beta 69: what a 4D key does for an item: types it, or runs the command (items that start with "@key/"). */
private fun fourDFire(act: KeyboardActions, item: String, upper: Boolean) {
    if (item.isEmpty()) return
    if (item.startsWith(FullLayouts.BUILTIN)) {
        act.commitKey(KeyModel(item.removePrefix(FullLayouts.BUILTIN), action = item), "")
    } else {
        act.commitKey(KeyModel(item), if (upper) item.uppercase() else item)
    }
}

/**
 * beta 69: the gesture of a 4D key. A tap does the tap item (none on a key without a tap); a swipe of [minDist] or more does the item of its
 * direction (left, up, right, down) when the finger goes up. A tick tells the finger the moment a swipe reaches an item. A key that is rolled
 * over by the next finger does its tap at once, like the other keys.
 */
private suspend fun AwaitPointerEventScope.fourDGesture(
    key: KeyModel, upper: Boolean, act: KeyboardActions, holder: Any, id: PointerId,
    down: PointerInputChange, minDist: Float, releaseEarly: () -> Unit
) {
    val dirs = key.dirs ?: return
    val tapItem = if (key.dirsNoTap) "" else (key.action ?: key.output ?: key.label)
    var fired = false
    Rollover.press(holder) {
        if (!fired) {
            fired = true
            fourDFire(act, tapItem, upper)
            releaseEarly()
        }
    }
    var dir = -1
    while (true) {
        val ch = awaitPointerEvent().changes.firstOrNull { it.id == id } ?: break
        val d = ch.position - down.position
        val now = if (d.getDistance() < minDist) -1 else if (abs(d.x) >= abs(d.y)) (if (d.x < 0f) 0 else 2) else (if (d.y < 0f) 1 else 3)
        if (now != dir) {
            dir = now
            if (!fired && now >= 0 && dirs.getOrElse(now) { "" }.isNotEmpty()) act.keyTick()
        }
        if (!ch.pressed) {
            if (!fired) {
                fired = true
                fourDFire(act, if (dir >= 0) dirs.getOrElse(dir) { "" } else tapItem, upper)
            }
            break
        }
        if (dir >= 0) ch.consume()
    }
    Rollover.done(holder)
}

/** beta 69: the four small marks of a 4D key at its left, top, right and bottom edge. */
@Composable
private fun BoxScope.FourDHints(dirs: List<String>, color: Color, font: FontFamily) {
    val c = color.copy(alpha = 0.55f)
    val places = listOf(Alignment.CenterStart, Alignment.TopCenter, Alignment.CenterEnd, Alignment.BottomCenter)
    for (i in 0 until 4) {
        val t = FullLayouts.hintLabel(dirs.getOrElse(i) { "" })
        if (t.isEmpty()) continue
        Text(
            t,
            modifier = Modifier.align(places[i]).padding(horizontal = 3.dp, vertical = 1.dp),
            color = c, fontFamily = font, fontWeight = FontWeight.Bold,
            fontSize = 8.sp, lineHeight = 8.sp, maxLines = 1, softWrap = false
        )
    }
}

/**
 * Цвет подписи клавиши. Нажатая клавиша темы со своим фоном нажатия сохраняет свой цвет текста: раньше подпись
 * перекрашивалась в «текст на акценте» (обычно белый), а фон нажатия у многих тем светлый — буква на время
 * нажатия пропадала (Liquid Glass, Классика, Неоморфизм).
 */
internal fun pressedLabelColor(st: KeyStyle?, colors: KeyColors, pressed: Boolean): Color = when {
    !pressed -> st?.text ?: colors.fg
    st == null -> colors.activeFg
    st.pressedText != null -> st.pressedText
    // фон нажатия задан темой — текст прежний; у контура и «без фона» подсветка полупрозрачная — тоже прежний;
    // иначе клавиша заливается акцентом, текст под него
    st.pressedFill != null || st.material == SkinMaterial.OUTLINE || st.material == SkinMaterial.NONE -> st.text ?: colors.fg
    else -> colors.activeFg
}

/** Подпись из точек: содержимое рисуется в отдельный слой и остаётся только там, где точки сетки. */
internal fun Modifier.dotMatrix(cell: Dp = 2.3.dp): Modifier = this
    .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
    .drawWithContent {
        drawContent()
        drawRect(PatternTiles.dotMask(cell.toPx()), blendMode = BlendMode.DstIn)
    }

/** Слой всплывающих «печенек»: один Canvas, без shadow/border, не перехватывает касания. */
@Composable
internal fun BoxScope.PopupLayer(popup: PopupController, palette: KeyPalette, font: FontFamily, spec: WavySpec, animStyle: String = "POP", speed: Float = 1f, popupStyle: String = "SHAPE") {
    // один измеритель текста на все подсказки: не создаётся заново на каждое нажатие
    val measurer = rememberTextMeasurer(cacheSize = 32)
    val s = popup.state ?: return
    key(s.owner) { PopupBubbles(s, palette, font, spec, animStyle, speed, measurer, popupStyle) }
}

@Composable
internal fun BoxScope.PopupBubbles(
    s: PopupState, palette: KeyPalette, font: FontFamily, spec: WavySpec, animStyle: String = "POP", speed: Float = 1f,
    measurer: TextMeasurer = rememberTextMeasurer(),
    popupStyle: String = "SHAPE"
) {
    val skinPopup = LocalSkin.current?.popup
    val glass = skinPopup?.material == SkinMaterial.GLASS
    val baseFill = skinPopup?.fill?.primary ?: if (glass) Color.White.copy(alpha = 0.2f) else palette.accentSoft
    val selFill = skinPopup?.pressedFill?.primary ?: palette.accent
    val baseText = skinPopup?.text ?: palette.onAccentSoft
    val selText = skinPopup?.pressedText ?: palette.onAccent
    // без волнистых форм всплывающая буква — скруглённый прямоугольник, как в M3
    val boxRadius = skinPopup?.radius ?: when {
        popupStyle == "BOX" || popupStyle == "PANEL" -> 14f
        popupStyle == "CIRCLE" -> null
        spec.profile == ShapeProfile.CIRCLE -> 16f
        // полукруг, стрелка и т.п. для буквы не годятся
        spec.profile == ShapeProfile.FIXED && spec.preset !in ExpressiveShapePreset.popupFriendly -> 16f
        else -> null
    }
    val shapeSpec = if (popupStyle == "CIRCLE") WavySpec.Circle else spec
    // одна панель со всеми символами (как в Gboard) вместо отдельной фигуры на каждый
    val panel = popupStyle == "PANEL" && skinPopup?.radius == null
    // beta 9: a morph style replaces the bubble's shape, also over the theme's own popup corners
    val morph = PopupMorphs.of(popupStyle)
    val play = remember(s.expanded) { Animatable(if (animStyle == "NONE") 1f else 0f) }
    LaunchedEffect(s.expanded, morph) {
        if (morph != null && animStyle != "NONE") play.animateTo(1f, spring(dampingRatio = 0.45f, stiffness = 420f * speed * speed))
    }
    val popupBorder = skinPopup?.border?.primary
    // 12.2.1 beta 6: static glass for the preview and the held-key variants
    val backdrop = LocalBackdrop.current
    val canvasHolder = remember { CoordsHolder() }
    val cut = backdrop.glassReady()
    val glassPaint = remember { GlassPaint() }
    // over a frosted video the popup shows a blurred still of it
    val videoFrost = LocalFrostKeys.current
    val still = remember(s.expanded) { if (videoFrost && FrostKeys.live) FrostKeys.snap else null }
    val style = remember(font) { TextStyle(fontFamily = font, fontWeight = FontWeight.ExtraBold, fontSize = 24.sp) }
    val items = if (s.expanded) s.variants else listOf(s.primary)
    val layouts = remember(items, style) { items.map { measurer.measure(AnnotatedString(it), style = style) } }
    // beta 67: when the variants open, the highlight is already on the selected bubble (it used to start at the first one and slide across)
    val selAnim = remember(s.expanded) { Animatable(if (s.expanded) s.selected.toFloat() else 0f) }
    LaunchedEffect(s.expanded, s.selected) {
        if (s.expanded) selAnim.animateTo(s.selected.toFloat(), spring(dampingRatio = 0.7f, stiffness = 700f))
    }
    // beta 67: a held key opens its variants like a fan: they come out of the selected bubble and spread to their places with one spring.
    // 0 = all on the selected bubble, 1 = in place. The preview bubble of a plain press is always at 1.
    val spread = remember(s.expanded) { Animatable(if (s.expanded && animStyle != "NONE") 0f else 1f) }
    LaunchedEffect(s.expanded) {
        if (s.expanded && animStyle != "NONE") spread.animateTo(1f, spring(dampingRatio = 0.72f, stiffness = 620f * speed * speed))
    }
    // появление: пружина, из точки, выезд снизу, проявление или сразу
    val appear = remember { Animatable(if (animStyle == "NONE") 1f else if (animStyle == "ZOOM") 0.1f else if (animStyle == "POP") 0.5f else 0f) }
    LaunchedEffect(Unit) {
        val k = speed * speed
        when (animStyle) {
            "NONE" -> Unit
            "ZOOM" -> appear.animateTo(1f, spring(dampingRatio = 0.6f, stiffness = 1300f * k))
            "SLIDE", "FADE" -> appear.animateTo(1f, spring(dampingRatio = 1f, stiffness = 1600f * k))
            else -> appear.animateTo(1f, spring(dampingRatio = 0.56f, stiffness = 1400f * k))
        }
    }
    val path = remember { Path() }
    val neck = remember { Path() }
    val keyWidth = ((s.owner as? CoordsHolder)?.coords?.size?.width ?: 0).toFloat()
    Canvas(Modifier.matchParentSize().onGloballyPositioned { canvasHolder.coords = it }.graphicsLayer {
        when (animStyle) {
            "SLIDE" -> {
                translationY = (1f - appear.value) * 14.dp.toPx()
                alpha = appear.value.coerceIn(0f, 1f)
            }
            "FADE" -> alpha = appear.value.coerceIn(0f, 1f)
        }
    }) {
        val selPos = selAnim.value
        val n = layouts.size
        val origin = if (cut) keyPosIn(canvasHolder, backdrop) else null
        val softOrigin = if (backdrop?.softLight == true) keyPosIn(canvasHolder, backdrop) else null
        val onVideo = if (still != null) canvasHolder.coords?.takeIf { it.isAttached }?.let { FrostKeys.local(it) } else null
        fun body(shape: Path, color: Color, strength: Float = 0.68f) {
            if (still != null && onVideo != null) {
                clipPath(shape) {
                    drawImage(
                        still.image,
                        dstOffset = IntOffset(-onVideo.x.roundToInt(), -onVideo.y.roundToInt()),
                        dstSize = IntSize(still.viewW, still.viewH),
                        filterQuality = FilterQuality.Low
                    )
                }
                drawPath(shape, color.copy(alpha = color.alpha * strength))
            } else if (drawGlassCut(shape, backdrop, origin, color.copy(alpha = color.alpha * strength), glassPaint)) {
                return
            } else drawPath(shape, color)
            if (backdrop?.softLight == true) drawSoftLight(shape, backdrop, softOrigin)
        }
        val (rowLeft, slot) = popupRow(n, s.anchorX, size.width, density)
        // много вариантов — ячейки уже, и кружки уменьшаются вместе с ними
        val fit = (slot / 50.dp.toPx()).coerceAtMost(1f)
        val baseR = 22.dp.toPx() * fit
        val selR = 29.dp.toPx() * fit
        val ring = 2.5.dp.toPx()
        val margin = 4.dp.toPx()
        val width = if (n == 1) selR * 2f else n * slot
        val left = if (n == 1) (s.anchorX - width / 2f).coerceIn(margin, max(margin, size.width - width - margin)) else rowLeft
        val baseCy = max(s.anchorTop - 4.dp.toPx() - selR, selR + margin)
        val emph = { i: Int -> if (n == 1) 1f else (1f - abs(i - selPos)).coerceIn(0f, 1f) }
        val sc = if (animStyle == "SLIDE" || animStyle == "FADE") 1f else appear.value
        // beta 67: the fan. The bubbles of a held key all follow the same spring, the far ones start later and travel further, and they
        // all end at exactly 1, so nothing is left off its place when the spring stops
        val fan = animStyle != "SLIDE" && animStyle != "FADE" && animStyle != "NONE"
        val unfold = spread.value
        val selI = s.selected.coerceIn(0, max(0, n - 1))
        val cxSel = if (n > 1) left + slot * (selI + 0.5f) else 0f
        // жидкое стекло: подсказка «вытекает» из клавиши каплей — перемычка с вогнутыми боками
        if (glass && n == 1 && keyWidth > 0f) {
            val r = selR * sc
            val cx = left + width / 2f
            val top = baseCy - 4.dp.toPx() + r * 0.55f
            val bottom = s.anchorTop + 8.dp.toPx()
            if (bottom > top) {
                val hwTop = r * 0.62f
                val hwBot = keyWidth * 0.36f
                val mid = (top + bottom) / 2f
                neck.reset()
                neck.moveTo(cx - hwTop, top)
                neck.cubicTo(cx - hwTop * 0.45f, mid, s.anchorX - hwBot * 0.55f, mid, s.anchorX - hwBot, bottom)
                neck.lineTo(s.anchorX + hwBot, bottom)
                neck.cubicTo(s.anchorX + hwBot * 0.55f, mid, cx + hwTop * 0.45f, mid, cx + hwTop, top)
                neck.close()
                body(neck, baseFill)
                drawPath(neck, Brush.horizontalGradient(
                    0f to Color.White.copy(alpha = 0.35f), 0.25f to Color.Transparent, 0.75f to Color.Transparent, 1f to Color.White.copy(alpha = 0.25f),
                    startX = cx - hwTop, endX = cx + hwTop
                ))
            }
        }
        if (panel && n > 1) {
            val h = selR * 2f
            val top = baseCy - selR
            val rr = 16.dp.toPx()
            path.reset()
            path.addRoundRect(RoundRect(Rect(left, top, left + width, top + h), CornerRadius(rr, rr)))
            if (!glass && !cut) {
                drawPath(path, palette.background, style = Stroke(ring * 2f))
                translate(top = 1.5.dp.toPx()) { drawPath(path, Color.Black.copy(alpha = 0.18f)) }
            }
            body(path, baseFill)
            if (popupBorder != null) drawPath(path, popupBorder, style = Stroke(1.2.dp.toPx()))
            // выбранная ячейка — плашка, плавно переезжающая за пальцем
            val inset = 3.dp.toPx()
            val sx = left + slot * selPos
            path.reset()
            path.addRoundRect(RoundRect(Rect(sx + inset, top + inset, sx + slot - inset, top + h - inset), CornerRadius(rr - inset, rr - inset)))
            drawPath(path, if (cut) selFill.copy(alpha = selFill.alpha * 0.85f) else selFill)
            for (i in 0 until n) {
                val e = emph(i)
                val cx = left + slot * (i + 0.5f)
                val lay = layouts[i]
                scale(scale = (fit * 0.85f).coerceAtMost(1f), pivot = Offset(cx, baseCy)) {
                    drawText(lay, color = lerp(baseText, selText, e), topLeft = Offset(cx - lay.size.width / 2f, baseCy - lay.size.height / 2f))
                }
            }
            return@Canvas
        }
        for (i in (0 until n).sortedBy { emph(it) }) {
            val e = emph(i)
            val far = if (n > 1) abs(i - selI) / (n - 1).toFloat() else 0f
            val p = if (!fan || n == 1 || i == selI || unfold == 1f) 1f
                else if (unfold <= 0f) 0f
                else Math.pow(unfold.toDouble(), (1f + far).toDouble()).toFloat()
            val grow = if (p == 1f) 1f else 0.35f + 0.65f * p
            val r = lerpF(baseR, selR, e) * sc * grow
            val cx = if (n == 1) left + width / 2f else cxSel + (left + slot * (i + 0.5f) - cxSel) * p
            // the preview bubble rises out of the key while it grows (sc < 1), and a fanned bubble rises a little as it spreads
            val cy = baseCy - e * 4.dp.toPx() + (1f - sc) * selR * 0.9f + (1f - p.coerceIn(0f, 1f)) * 6.dp.toPx()
            if (morph != null) {
                morph.build(path, cx, cy, r, play.value, e)
            } else if (boxRadius != null) {
                path.reset()
                val hw = r * 0.82f
                val rr = min(boxRadius.dp.toPx(), hw)
                path.addRoundRect(RoundRect(Rect(cx - hw, cy - r, cx + hw, cy + r), CornerRadius(rr, rr)))
            } else buildWavyPath(shapeSpec, cx, cy, r, path)
            if (!glass && !cut) drawPath(path, palette.background, style = Stroke(ring * 2f))
            if (morph == null && boxRadius != null && !glass && !cut) {
                // мягкая тень под прямоугольной подсказкой
                translate(top = 1.5.dp.toPx()) { drawPath(path, Color.Black.copy(alpha = 0.18f)) }
            }
            body(path, lerp(baseFill, selFill, e), 0.68f + 0.2f * e)
            if (glass) drawPath(path, Color.White.copy(alpha = 0.55f), style = Stroke(1.2.dp.toPx()))
            else if (popupBorder != null) drawPath(path, popupBorder, style = Stroke(1.2.dp.toPx()))
            val lay = layouts[i]
            scale(scale = r / selR, pivot = Offset(cx, cy)) {
                drawText(
                    lay,
                    color = lerp(baseText, selText, e),
                    topLeft = Offset(cx - lay.size.width / 2f, cy - lay.size.height / 2f)
                )
            }
        }
    }
}

/** Режим пробела «свайп — язык, удержание — курсор»: сколько палец должен простоять, чтобы двигать курсор. */
private const val BOTH_HOLD_MS = 250L

// beta 67: the press feel. The key starts PRESS_IN_START of the way in and settles with a spring of PRESS_IN_STIFFNESS. A key that waits
// for a hold waits HOLD_CHARGE_AFTER_MS, then sinks HOLD_CHARGE deeper (of the press) until the hold fires.
private const val PRESS_IN_START = 0.32f
private const val PRESS_IN_STIFFNESS = 2400f
private const val HOLD_CHARGE = 0.14f
private const val HOLD_CHARGE_AFTER_MS = 110L
