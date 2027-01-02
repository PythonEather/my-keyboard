@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class,
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.foundation.ExperimentalFoundationApi::class,
    androidx.compose.ui.text.ExperimentalTextApi::class
)

package com.expressive.keyboard

import dynamiccolor.DynamicScheme
import hct.Hct
import scheme.SchemeExpressive
import scheme.SchemeFidelity
import scheme.SchemeMonochrome
import scheme.SchemeNeutral
import scheme.SchemeTonalSpot
import scheme.SchemeVibrant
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

// ============================================================================
// 4. ТЕМА MONET (MATERIAL YOU)
// ============================================================================

internal val DarkFallback = darkColorScheme(
    primary = Color(0xFFD0BCFF), onPrimary = Color(0xFF381E72),
    primaryContainer = Color(0xFF4F378B), onPrimaryContainer = Color(0xFFEADDFF),
    secondary = Color(0xFFCCC2DC), onSecondary = Color(0xFF332D41),
    secondaryContainer = Color(0xFF4A4458), onSecondaryContainer = Color(0xFFE8DEF8),
    tertiary = Color(0xFFEFB8C8), onTertiary = Color(0xFF492532),
    tertiaryContainer = Color(0xFF633B48), onTertiaryContainer = Color(0xFFFFD8E4),
    surfaceBright = Color(0xFF3B383E), surfaceDim = Color(0xFF141218),
    surfaceContainerLowest = Color(0xFF0F0D13), surfaceContainerLow = Color(0xFF1D1B20),
    surfaceContainer = Color(0xFF211F26), surfaceContainerHigh = Color(0xFF2B2930),
    surfaceContainerHighest = Color(0xFF36343B),
    onSurface = Color(0xFFE6E0E9), onSurfaceVariant = Color(0xFFCAC4D0), outlineVariant = Color(0xFF49454F)
)

internal val LightFallback = lightColorScheme(
    primary = Color(0xFF6750A4), onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFEADDFF), onPrimaryContainer = Color(0xFF21005D),
    secondary = Color(0xFF625B71), onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFE8DEF8), onSecondaryContainer = Color(0xFF1D192B),
    tertiary = Color(0xFF7D5260), onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFFFD8E4), onTertiaryContainer = Color(0xFF31111D),
    surfaceBright = Color(0xFFFEF7FF), surfaceDim = Color(0xFFDED8E1),
    surfaceContainerLowest = Color(0xFFFFFFFF), surfaceContainerLow = Color(0xFFF7F2FA),
    surfaceContainer = Color(0xFFF3EDF7), surfaceContainerHigh = Color(0xFFECE6F0),
    surfaceContainerHighest = Color(0xFFE6E0E9),
    onSurface = Color(0xFF1D1B20), onSurfaceVariant = Color(0xFF49454F), outlineVariant = Color(0xFFCAC4D0)
)

private fun classicTone(h: Float, s: Float, l: Float): Color =
    Color.hsl(((h % 360f) + 360f) % 360f, s.coerceIn(0f, 1f), l.coerceIn(0f, 1f))

/** Custom colour maths from before 12.2.1 beta 37, used by "Classic colours". */
private fun classicSeedColorScheme(seed: Color, dark: Boolean): ColorScheme {
    val hsl = FloatArray(3)
    androidx.core.graphics.ColorUtils.colorToHSL(seed.toArgb(), hsl)
    val h = hsl[0]
    val s = hsl[1].coerceIn(0.25f, 0.9f)
    val th = h + 60f
    val n = 0.10f
    return if (!dark) lightColorScheme(
        primary = classicTone(h, s, 0.40f), onPrimary = Color.White,
        primaryContainer = classicTone(h, s * 0.95f, 0.88f), onPrimaryContainer = classicTone(h, s, 0.12f),
        inversePrimary = classicTone(h, s, 0.80f),
        secondary = classicTone(h, s * 0.3f, 0.40f), onSecondary = Color.White,
        secondaryContainer = classicTone(h, s * 0.45f, 0.88f), onSecondaryContainer = classicTone(h, s * 0.4f, 0.12f),
        tertiary = classicTone(th, s * 0.55f, 0.40f), onTertiary = Color.White,
        tertiaryContainer = classicTone(th, s * 0.6f, 0.88f), onTertiaryContainer = classicTone(th, s * 0.6f, 0.12f),
        background = classicTone(h, n, 0.975f), onBackground = classicTone(h, n, 0.11f),
        surface = classicTone(h, n, 0.975f), onSurface = classicTone(h, n, 0.11f),
        surfaceVariant = classicTone(h, n * 1.6f, 0.90f), onSurfaceVariant = classicTone(h, n * 1.6f, 0.30f),
        surfaceTint = classicTone(h, s, 0.40f),
        inverseSurface = classicTone(h, n, 0.19f), inverseOnSurface = classicTone(h, n, 0.95f),
        outline = classicTone(h, n, 0.50f), outlineVariant = classicTone(h, n, 0.80f),
        surfaceBright = classicTone(h, n, 0.985f), surfaceDim = classicTone(h, n, 0.86f),
        surfaceContainerLowest = Color.White, surfaceContainerLow = classicTone(h, n * 1.4f, 0.955f),
        surfaceContainer = classicTone(h, n * 1.6f, 0.935f), surfaceContainerHigh = classicTone(h, n * 1.6f, 0.915f),
        surfaceContainerHighest = classicTone(h, n * 1.6f, 0.895f)
    ) else darkColorScheme(
        primary = classicTone(h, s * 0.85f, 0.80f), onPrimary = classicTone(h, s, 0.20f),
        primaryContainer = classicTone(h, s * 0.8f, 0.30f), onPrimaryContainer = classicTone(h, s * 0.9f, 0.90f),
        inversePrimary = classicTone(h, s, 0.40f),
        secondary = classicTone(h, s * 0.3f, 0.80f), onSecondary = classicTone(h, s * 0.3f, 0.20f),
        secondaryContainer = classicTone(h, s * 0.3f, 0.28f), onSecondaryContainer = classicTone(h, s * 0.35f, 0.90f),
        tertiary = classicTone(th, s * 0.5f, 0.80f), onTertiary = classicTone(th, s * 0.5f, 0.20f),
        tertiaryContainer = classicTone(th, s * 0.45f, 0.30f), onTertiaryContainer = classicTone(th, s * 0.5f, 0.90f),
        background = classicTone(h, n, 0.065f), onBackground = classicTone(h, n, 0.90f),
        surface = classicTone(h, n, 0.065f), onSurface = classicTone(h, n, 0.90f),
        surfaceVariant = classicTone(h, n * 1.5f, 0.28f), onSurfaceVariant = classicTone(h, n * 1.5f, 0.80f),
        surfaceTint = classicTone(h, s * 0.85f, 0.80f),
        inverseSurface = classicTone(h, n, 0.90f), inverseOnSurface = classicTone(h, n, 0.19f),
        outline = classicTone(h, n, 0.58f), outlineVariant = classicTone(h, n, 0.30f),
        surfaceBright = classicTone(h, n, 0.235f), surfaceDim = classicTone(h, n, 0.065f),
        surfaceContainerLowest = classicTone(h, n, 0.04f), surfaceContainerLow = classicTone(h, n * 1.3f, 0.10f),
        surfaceContainer = classicTone(h, n * 1.4f, 0.12f), surfaceContainerHigh = classicTone(h, n * 1.4f, 0.165f),
        surfaceContainerHighest = classicTone(h, n * 1.4f, 0.21f)
    )
}

/** A real Material 3 scheme (HCT, Google's material-color-utilities) from one seed colour. */
fun seedColorScheme(seed: Color, dark: Boolean, style: String = "TONAL_SPOT", contrast: String = "STANDARD"): ColorScheme {
    // 12.3.0 beta 57: the same input always gives the same colours, so each one is worked out once per process
    val key = "${seed.toArgb()}|$dark|$style|$contrast"
    seedSchemes[key]?.let { return it }
    val made = buildSeedColorScheme(seed, dark, style, contrast)
    if (seedSchemes.size >= 32) seedSchemes.clear()
    seedSchemes[key] = made
    return made
}

private val seedSchemes = java.util.concurrent.ConcurrentHashMap<String, ColorScheme>()

private fun buildSeedColorScheme(seed: Color, dark: Boolean, style: String, contrast: String): ColorScheme {
    val hct = Hct.fromInt(seed.toArgb())
    val level = when (contrast) { "MEDIUM" -> 0.5; "HIGH" -> 1.0; else -> 0.0 }
    val s: DynamicScheme = when (style) {
        "VIBRANT" -> SchemeVibrant(hct, dark, level)
        "EXPRESSIVE" -> SchemeExpressive(hct, dark, level)
        "NEUTRAL" -> SchemeNeutral(hct, dark, level)
        "MONOCHROME" -> SchemeMonochrome(hct, dark, level)
        "FIDELITY" -> SchemeFidelity(hct, dark, level)
        else -> SchemeTonalSpot(hct, dark, level)
    }
    return (if (dark) darkColorScheme() else lightColorScheme()).copy(
        primary = Color(s.primary),
        onPrimary = Color(s.onPrimary),
        primaryContainer = Color(s.primaryContainer),
        onPrimaryContainer = Color(s.onPrimaryContainer),
        inversePrimary = Color(s.inversePrimary),
        secondary = Color(s.secondary),
        onSecondary = Color(s.onSecondary),
        secondaryContainer = Color(s.secondaryContainer),
        onSecondaryContainer = Color(s.onSecondaryContainer),
        tertiary = Color(s.tertiary),
        onTertiary = Color(s.onTertiary),
        tertiaryContainer = Color(s.tertiaryContainer),
        onTertiaryContainer = Color(s.onTertiaryContainer),
        background = Color(s.background),
        onBackground = Color(s.onBackground),
        surface = Color(s.surface),
        onSurface = Color(s.onSurface),
        surfaceVariant = Color(s.surfaceVariant),
        onSurfaceVariant = Color(s.onSurfaceVariant),
        surfaceTint = Color(s.surfaceTint),
        inverseSurface = Color(s.inverseSurface),
        inverseOnSurface = Color(s.inverseOnSurface),
        error = Color(s.error),
        onError = Color(s.onError),
        errorContainer = Color(s.errorContainer),
        onErrorContainer = Color(s.onErrorContainer),
        outline = Color(s.outline),
        outlineVariant = Color(s.outlineVariant),
        scrim = Color(s.scrim),
        surfaceBright = Color(s.surfaceBright),
        surfaceDim = Color(s.surfaceDim),
        surfaceContainer = Color(s.surfaceContainer),
        surfaceContainerHigh = Color(s.surfaceContainerHigh),
        surfaceContainerHighest = Color(s.surfaceContainerHighest),
        surfaceContainerLow = Color(s.surfaceContainerLow),
        surfaceContainerLowest = Color(s.surfaceContainerLowest),
    )
}

fun resolveColorScheme(context: Context, dark: Boolean, amoled: Boolean, settings: KeyboardSettings = KeyboardSettings()): ColorScheme {
    val style = settings.paletteStyle
    val contrast = settings.contrastLevel
    // nothing changed by the user: Android 12+ keeps the exact system colours
    val untouched = style == "TONAL_SPOT" && contrast == "STANDARD" && settings.wallpaperColor == 0
    val base = when {
        // Off: the plain basic colours, with no wallpaper, palette style or contrast
        settings.colorSource == "OFF" -> if (dark) DarkFallback else LightFallback
        // Classic: the colours exactly as they were before 12.2.1 beta 37
        settings.classicColors -> when {
            settings.colorSource == "SEED" -> classicSeedColorScheme(Color(settings.seedColor), dark)
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ->
                if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
            dark -> DarkFallback
            else -> LightFallback
        }
        settings.colorSource == "SEED" -> seedColorScheme(Color(settings.seedColor), dark, style, contrast)
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && untouched ->
            if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        else -> {
            val choices = WallpaperSeeds.choices(context)
            val seed = choices.getOrNull(settings.wallpaperColor) ?: choices.firstOrNull()
            when {
                seed != null -> seedColorScheme(Color(seed), dark, style, contrast)
                untouched -> if (dark) DarkFallback else LightFallback
                else -> seedColorScheme(Color(0xFF6750A4), dark, style, contrast)
            }
        }
    }
    return if (!amoled) base else base.copy(
        background = Color.Black,
        surface = Color.Black,
        surfaceContainerLowest = Color.Black,
        surfaceContainerLow = Color(0xFF08080A),
        surfaceContainer = Color.Black,
        surfaceContainerHigh = Color(0xFF1A1A20),
        surfaceContainerHighest = Color(0xFF24242C),
        surfaceBright = Color(0xFF26262E)
    )
}

internal fun typographyWith(f: FontFamily): Typography {
    val t = Typography()
    // material3 1.6: styles that are not passed (the *Emphasized ones) now keep the default font, so the family is given here and fills them in
    return Typography(
        fontFamily = f,
        displayLarge = t.displayLarge.copy(fontFamily = f),
        displayMedium = t.displayMedium.copy(fontFamily = f),
        displaySmall = t.displaySmall.copy(fontFamily = f),
        headlineLarge = t.headlineLarge.copy(fontFamily = f, fontWeight = FontWeight.ExtraBold),
        headlineMedium = t.headlineMedium.copy(fontFamily = f, fontWeight = FontWeight.ExtraBold),
        headlineSmall = t.headlineSmall.copy(fontFamily = f, fontWeight = FontWeight.Bold),
        titleLarge = t.titleLarge.copy(fontFamily = f, fontWeight = FontWeight.Bold),
        titleMedium = t.titleMedium.copy(fontFamily = f, fontWeight = FontWeight.Bold),
        titleSmall = t.titleSmall.copy(fontFamily = f, fontWeight = FontWeight.Bold),
        bodyLarge = t.bodyLarge.copy(fontFamily = f),
        bodyMedium = t.bodyMedium.copy(fontFamily = f),
        bodySmall = t.bodySmall.copy(fontFamily = f),
        labelLarge = t.labelLarge.copy(fontFamily = f, fontWeight = FontWeight.Bold),
        labelMedium = t.labelMedium.copy(fontFamily = f, fontWeight = FontWeight.Bold),
        labelSmall = t.labelSmall.copy(fontFamily = f)
    )
}

val LocalKeyWeight = staticCompositionLocalOf { FontWeight.Bold }

@Composable
fun ExpressiveTheme(settings: KeyboardSettings, appUi: Boolean = false, content: @Composable () -> Unit) {
    val context = LocalContext.current
    val systemDark = isSystemInDarkTheme()
    val dark = when (settings.themeMode) {
        "DARK", "AMOLED" -> true
        "LIGHT" -> false
        else -> systemDark
    }
    val configuration = LocalConfiguration.current
    val scheme = remember(dark, settings.themeMode, settings.colorSource, settings.classicColors, settings.seedColor, settings.paletteStyle,
        settings.contrastLevel, settings.wallpaperColor, WallpaperSeeds.version, configuration) {
        resolveColorScheme(context, dark, settings.themeMode == "AMOLED", settings)
    }
    val font = remember(settings.fontStyle, settings.customFontVersion) { FontRepository.resolve(context, settings) }
    // экран настроек не берёт свой/моно/serif шрифт клавиатуры: с ним заголовки и кнопки расползаются
    val uiFont = remember(font, appUi, settings.fontStyle) {
        if (appUi && settings.fontStyle != "ROUNDED" && settings.fontStyle != "SYSTEM") FontRepository.resolve(context, KeyboardSettings()) else font
    }
    val typography = remember(uiFont) { typographyWith(uiFont) }
    CompositionLocalProvider(LocalKeyFont provides font, LocalKeyWeight provides FontWeight(settings.fontWeight)) {
        // настоящая тема M3 Expressive: пружинные анимации MotionScheme.expressive() у всех компонентов material3
        MaterialExpressiveTheme(colorScheme = scheme, motionScheme = MotionScheme.expressive(), typography = typography, content = content)
    }
}
