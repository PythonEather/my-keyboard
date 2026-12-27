@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class,
    androidx.compose.foundation.ExperimentalFoundationApi::class,
    androidx.compose.foundation.layout.ExperimentalLayoutApi::class,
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
import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.*
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.*
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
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
import androidx.compose.ui.text.input.ImeAction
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
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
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
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState

// ============================================================================
// 12.1.0 beta 92: the Themes page, rebuilt from the concept.
//   Pinned strip "Now wearing" (a small keyboard, the theme name, colour dots, a round Try typing button)
//   Themes tab: filter chips, a swipeable hero carousel, brightness, accent colours, liquid glass
//   Custom tab: edit card, From scratch / Import, a shelf of saved themes, Save, three steps
//   Auto tab:   one card for day and night, one card for the theme of each app
// All settings, saved looks and rules are the same ones as before; only the screens are new.
// ============================================================================

private class TrTheme(val title: String, val subtitle: String, val skinId: String, val group: Int)

private class TrMenuItem(val label: String, val icon: ImageVector, val onClick: () -> Unit)

private val TrAccentChoices: List<Int> =
    listOf(0xFFF76B15, 0xFF30A46C, 0xFF0090FF, 0xFF8E4EC6, 0xFFE2B714, 0xFF1C1B1F).map { it.toInt() }

private val TrBlobColors: List<Color> =
    listOf(Color(0xFFBDD3A0), Color(0xFFEBA98A), Color(0xFFDDBD8B), Color(0xFFCFC4EE), Color(0xFFA9D3D8))

/** 1 Material, 2 Brands, 3 Glass; 4 is "More" (themes from plugins and your own). */
private fun trGroup(d: DesignStyle): Int = when (d) {
    DesignStyle.EXPRESSIVE, DesignStyle.MATERIAL, DesignStyle.CLASSIC -> 1
    DesignStyle.SAMSUNG, DesignStyle.NOTHING, DesignStyle.MINECRAFT -> 2
    DesignStyle.GLASS, DesignStyle.NEON, DesignStyle.NEUMORPH -> 3
    else -> 4
}

// ------------------------------------------------------------------------------------------------ small parts

@Composable
private fun Modifier.trCard(color: Color = MaterialTheme.colorScheme.surfaceBright, radius: Dp = 28.dp): Modifier =
    this.clip(RoundedCornerShape(radius)).background(glassSurface(color))

/** Lets a horizontal shelf run out to the screen edges (the page keeps 16 dp on each side). */
private fun Modifier.trBleed(): Modifier = this.layout { measurable, constraints ->
    val bleed = 16.dp.roundToPx()
    val w = constraints.maxWidth + bleed * 2
    val placeable = measurable.measure(constraints.copy(minWidth = w, maxWidth = w))
    layout(constraints.maxWidth, placeable.height) { placeable.place(-bleed, 0) }
}

@Composable
private fun TrLabel(text: String, modifier: Modifier = Modifier) {
    Text(
        text.uppercase(), modifier.padding(start = 6.dp), style = MaterialTheme.typography.labelLarge,
        fontWeight = FontWeight.ExtraBold, color = MaterialTheme.colorScheme.primary, letterSpacing = 1.2.sp, maxLines = 1
    )
}

/** A row of choices in one rounded track; the open one is a filled pill. */
@Composable
private fun TrSegments(
    options: List<Pair<String, String>>, selected: String, modifier: Modifier = Modifier,
    track: Color = MaterialTheme.colorScheme.surfaceBright, onSelect: (String) -> Unit
) {
    val cs = MaterialTheme.colorScheme
    Row(
        modifier.fillMaxWidth().trCard(track, 30.dp).padding(5.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        options.forEach { (id, label) ->
            val on = id == selected
            val bg by animateColorAsState(if (on) cs.primaryContainer else Color.Transparent, label = "trSegBg")
            val fg by animateColorAsState(if (on) cs.onPrimaryContainer else cs.onSurfaceVariant, label = "trSegFg")
            Box(
                Modifier.weight(1f).height(44.dp).clip(CircleShape).background(bg).clickable { onSelect(id) },
                contentAlignment = Alignment.Center
            ) {
                Text(
                    label, color = fg, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold,
                    maxLines = 1, overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun TrChip(label: String, selected: Boolean, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val bg by animateColorAsState(if (selected) cs.primary else glassSurface(cs.surfaceBright), label = "trChipBg")
    val fg by animateColorAsState(if (selected) cs.onPrimary else cs.onSurface, label = "trChipFg")
    Box(Modifier.clip(CircleShape).background(bg).clickable(onClick = onClick).padding(horizontal = 18.dp, vertical = 11.dp)) {
        Text(label, color = fg, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.ExtraBold, maxLines = 1)
    }
}

@Composable
private fun TrDot(color: Color, outline: Boolean = false) {
    Box(
        Modifier.size(14.dp).clip(CircleShape).background(color)
            .then(if (outline) Modifier.border(1.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape) else Modifier)
    )
}

/** A small picture of the keyboard in a saved look. A name that is empty or "my normal theme" shows the theme you wear now. */
@Composable
internal fun LookThumb(name: String?, settings: KeyboardSettings, modifier: Modifier) {
    val context = LocalContext.current
    val shown = remember(name, settings) {
        if (name.isNullOrEmpty() || name == AutoLookRules.BASE) settings
        else LookStore.values(context, name)?.let { v -> runCatching { KeyboardPrefs.settingsWith(context, v) }.getOrNull() } ?: settings
    }
    BakedSkinPreview(shown.skinPlugin, PluginRepository.skinPlugin(shown), shown, keyboardIsDark(shown), modifier)
}

// ------------------------------------------------------------------------------------------------ pinned strip

/** Pinned under the tabs of the Themes page: what the keyboard wears now. The round button opens a box to type in. */
@Composable
internal fun NowWearingStrip(settings: KeyboardSettings, modifier: Modifier = Modifier) {
    val cs = MaterialTheme.colorScheme
    val dark = keyboardIsDark(settings)
    val plugin = PluginRepository.skinPlugin(settings)
    val palette = rememberKeyPalette(settings)
    var typing by rememberSaveable { mutableStateOf(false) }
    val design = DesignStyle.entries.firstOrNull { it.skin == settings.skinPlugin }
    val name = when {
        design != null -> tr(design.title)
        plugin != null -> tr(plugin.name)
        else -> tr(DesignStyle.fromId(settings.designStyle).title)
    }
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            Modifier.fillMaxWidth().trCard(radius = 30.dp).padding(10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            BakedSkinPreview(settings.skinPlugin, plugin, settings, dark, Modifier.size(width = 92.dp, height = 58.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    uiL("NOW WEARING", "ВЫБРАНА СЕЙЧАС"), style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold,
                    color = cs.onSurfaceVariant, letterSpacing = 1.sp, maxLines = 1
                )
                Text(
                    name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.ExtraBold,
                    maxLines = 1, overflow = TextOverflow.Ellipsis
                )
                Row(Modifier.padding(top = 2.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    TrDot(palette.accent)
                    TrDot(palette.func)
                    TrDot(palette.onLetter)
                    TrDot(palette.background, outline = true)
                }
            }
            Box(
                Modifier.size(52.dp).clip(CircleShape).background(if (typing) cs.primaryContainer else cs.primary)
                    .clickable { typing = !typing },
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Rounded.Keyboard, uiL("Try typing", "Печатать"), tint = if (typing) cs.onPrimaryContainer else cs.onPrimary)
            }
        }
        AnimatedVisibility(visible = typing) {
            Box(Modifier.fillMaxWidth().trCard()) {
                val base = plugin?.skin
                if (plugin != null && base != null) {
                    val skin = remember(plugin, settings.skinOptions, settings.userAccent, settings.colorAccentText, settings.keyOpacity, dark) {
                        runCatching { ThemeOptions.build(plugin, base, ThemeOptions.values(settings, plugin.id), settings, dark) }.getOrNull()
                    }
                    SkinMiniPreview(skin, settings, Modifier.fillMaxWidth().height(170.dp).padding(12.dp), interactive = true)
                } else {
                    LiveKeyboardPreview(settings, Modifier.padding(12.dp))
                }
            }
        }
    }
}

// ------------------------------------------------------------------------------------------------ Themes tab

@Composable
private fun TrThemeCard(
    t: TrTheme, selected: Boolean, plugin: KeyboardPlugin?, settings: KeyboardSettings, dark: Boolean, width: Dp, onClick: () -> Unit
) {
    val cs = MaterialTheme.colorScheme
    val corner by animateDpAsState(if (selected) 32.dp else 24.dp, spring(dampingRatio = 0.6f, stiffness = 500f), label = "trCardCorner")
    val bg by animateColorAsState(if (selected) cs.primaryContainer else glassSurface(cs.surfaceBright), label = "trCardBg")
    val outline = cs.primary
    // the corner and the colour are read while drawing, so the card with its keyboard picture is not rebuilt on every frame
    Column(
        Modifier.width(width).roundedLayer { corner }
            .drawBehind {
                drawRect(bg)
                if (selected) {
                    val w = 3.dp.toPx()
                    drawRoundRect(outline, Offset(w / 2, w / 2), Size(size.width - w, size.height - w), CornerRadius(corner.toPx() - w / 2), style = Stroke(w))
                }
            }
            .clickable(onClick = onClick).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        BakedSkinPreview(t.skinId, plugin, settings, dark, Modifier.fillMaxWidth().height(112.dp))
        Text(
            t.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.ExtraBold,
            color = if (selected) cs.onPrimaryContainer else cs.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis
        )
        Text(
            t.subtitle, style = MaterialTheme.typography.bodyMedium,
            color = if (selected) cs.onPrimaryContainer.copy(alpha = 0.8f) else cs.onSurfaceVariant,
            maxLines = 2, minLines = 2, overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
internal fun ThemesGalleryTab(settings: KeyboardSettings, onNavigate: (SettingsPage) -> Unit) {
    val context = LocalContext.current
    val cs = MaterialTheme.colorScheme
    val dark = keyboardIsDark(settings)
    val plugins = PluginRepository.plugins
    val designSkins = DesignStyle.entries.map { it.skin }.toSet()
    val extra = plugins.filter { it.skin != null && it.id !in designSkins }
    var filter by rememberSaveable { mutableStateOf(0) }
    LaunchedEffect(extra.isEmpty()) { if (extra.isEmpty() && filter == 4) filter = 0 }
    val all = DesignStyle.entries.map { TrTheme(tr(it.title), tr(it.subtitle), it.skin, trGroup(it)) } +
        extra.map { TrTheme(tr(it.name), if (it.builtIn) "" else uiL("Your theme", "Своя тема"), it.id, 4) }
    val shown = if (filter == 0) all else all.filter { it.group == filter }
    val listState = rememberLazyListState()
    val cardWidth = (LocalConfiguration.current.screenWidthDp * 0.74f).coerceIn(230f, 320f).dp
    // the carousel opens on the theme you wear now
    LaunchedEffect(filter) {
        val i = shown.indexOfFirst { it.skinId == settings.skinPlugin }
        listState.scrollToItem(if (i >= 0) i else 0)
    }
    val current = PluginRepository.skinPlugin(settings)

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TrChip(uiL("All", "Все"), filter == 0) { filter = 0 }
            TrChip(uiL("Material", "Material"), filter == 1) { filter = 1 }
            TrChip(uiL("Brands", "Бренды"), filter == 2) { filter = 2 }
            TrChip(uiL("Glass", "Стекло"), filter == 3) { filter = 3 }
            if (extra.isNotEmpty()) TrChip(uiL("More", "Ещё"), filter == 4) { filter = 4 }
        }

        LazyRow(
            Modifier.fillMaxWidth().trBleed(),
            state = listState,
            flingBehavior = rememberSnapFlingBehavior(listState),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            contentPadding = PaddingValues(horizontal = 16.dp)
        ) {
            items(shown, key = { it.skinId }) { t ->
                val plugin = plugins.firstOrNull { it.id == t.skinId }
                TrThemeCard(t, settings.skinPlugin == t.skinId, plugin, settings, dark, cardWidth) {
                    val d = DesignStyle.entries.firstOrNull { it.skin == t.skinId }
                    if (d != null) d.apply(context) else ThemeEditor.apply(context, t.skinId)
                }
            }
        }

        val dots = shown.size.coerceAtMost(10)
        if (dots > 1) {
            val cur by remember(dots, listState) {
                derivedStateOf { if (listState.canScrollForward) listState.firstVisibleItemIndex else dots - 1 }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                repeat(dots) { i ->
                    val on = i == cur.coerceIn(0, dots - 1)
                    val w by animateDpAsState(if (on) 22.dp else 8.dp, label = "trDotW")
                    Box(
                        Modifier.padding(horizontal = 3.dp).size(width = w, height = 8.dp).clip(CircleShape)
                            .background(if (on) cs.primary else cs.outlineVariant)
                    )
                }
            }
        }

        TrLabel(uiL("Brightness", "Яркость"))
        TrSegments(
            listOf(
                "SYSTEM" to uiL("Auto", "Авто"), "LIGHT" to uiL("Light", "Светлая"),
                "DARK" to uiL("Dark", "Тёмная"), "AMOLED" to "AMOLED"
            ),
            settings.themeMode
        ) { m -> KeyboardPrefs.edit(context) { putString("theme_mode", m) } }

        Column(Modifier.fillMaxWidth().trCard().padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            TrLabel(uiL("Accent & key colors", "Акцент и цвета клавиш"), Modifier.padding(start = 0.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                TrAccentChoices.forEach { c ->
                    ColorDot(Color(c), settings.colorAccent == c, 40.dp) { KeyboardPrefs.edit(context) { putInt("color_accent", c) } }
                }
                Box(
                    Modifier.size(40.dp).clip(CircleShape).border(2.dp, cs.outline, CircleShape).clickable { onNavigate(SettingsPage.COLORS) },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Rounded.ColorLens, uiL("More colors", "Другие цвета"), Modifier.size(20.dp), tint = cs.onSurfaceVariant)
                }
            }
        }

        Column(Modifier.fillMaxWidth().trCard().padding(horizontal = 16.dp, vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Box(Modifier.size(52.dp).clip(CircleShape).background(cs.secondaryContainer), contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.BlurOn, null, tint = cs.onSecondaryContainer)
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(uiL("Liquid Glass", "Жидкое стекло"), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.ExtraBold)
                    val hint = when {
                        !settings.canUseLiquidGlass -> uiL("Needs a background picture", "Нужна картинка на фоне")
                        !settings.staticGlassOnly -> uiL("Glass lenses on any theme", "Стеклянные линзы на любой теме")
                        else -> uiL("Bevel glass on any theme (GPU)", "Стекло с преломлением на любой теме (GPU)")
                    }
                    Box(Modifier.clip(CircleShape).background(cs.secondaryContainer.copy(alpha = 0.6f)).padding(horizontal = 12.dp, vertical = 5.dp)) {
                        Text(hint, style = MaterialTheme.typography.labelMedium, color = cs.onSecondaryContainer, maxLines = 2)
                    }
                }
                Switch(checked = settings.liquidGlass, onCheckedChange = { KeyboardPrefs.edit(context) { putBoolean("liquid_glass", it) } })
            }
            // beta 8: only shown while Liquid Glass is on
            if (settings.liquidGlass && settings.canUseLiquidGlass) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    Column(Modifier.weight(1f).padding(start = 66.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(uiL("Flat glass", "Плоское стекло"), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        Text(
                            uiL("Keeps the blur and tint, drops the shine, lens, grain, shadows and bright rim", "Остаются размытие и оттенок, без блика, линзы, зерна, теней и яркого ободка"),
                            style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant
                        )
                    }
                    Switch(checked = settings.flatGlass, onCheckedChange = { KeyboardPrefs.edit(context) { putBoolean("flat_glass", it); if (it) putBoolean("soft_light_glass", false) } })
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    Column(Modifier.weight(1f).padding(start = 66.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(uiL("Soft light glass", "Стекло с мягким светом"), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        Text(
                            uiL("HyperOS style: soft light from the top, lit edges and a gentle inner glow", "В стиле HyperOS: мягкий свет сверху, подсвеченные края и лёгкое свечение внутри"),
                            style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant
                        )
                    }
                    Switch(checked = settings.softLight, onCheckedChange = { KeyboardPrefs.edit(context) { putBoolean("soft_light_glass", it); if (it) putBoolean("flat_glass", false) } })
                }
            }
            // 12.2.1 beta 17: shown for glass themes too, not only with Liquid Glass on
            if (settings.staticGlassOnly) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    Column(Modifier.weight(1f).padding(start = 66.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(uiL("Static blur", "Статичное размытие"), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        Text(
                            uiL("The old glass: blurred picture, no GPU bevel. Lightest", "Прежнее стекло: размытая картинка без преломления на GPU. Самое лёгкое"),
                            style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant
                        )
                    }
                    Switch(checked = !settings.blurCfg.gpuGlass, onCheckedChange = { KeyboardPrefs.edit(context) { putBoolean("gpu_glass", !it) } })
                }
            }
            if (!settings.staticGlassOnly) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    Column(Modifier.weight(1f).padding(start = 66.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(uiL("Merge keys", "Слияние клавиш"), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        Text(
                            uiL("A pressed glass key melts into its neighbours", "Нажатая стеклянная клавиша сливается с соседними"),
                            style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant
                        )
                    }
                    Switch(checked = settings.glassMerge, onCheckedChange = { KeyboardPrefs.edit(context) { putBoolean("glass_merge", it) } })
                }
            }
        }

        // the options of the theme you wear (its own sliders and the ones every theme has)
        if (current?.skin != null) ThemeOptionsSections(current, settings, dark)
    }
}

// ------------------------------------------------------------------------------------------------ Custom tab

@Composable
private fun TrTile(icon: ImageVector, label: String, blob: Color, onBlob: Color, modifier: Modifier, onClick: () -> Unit) {
    Row(
        modifier.trCard().clickable(onClick = onClick).padding(14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box(Modifier.size(46.dp).clip(CircleShape).background(blob), contentAlignment = Alignment.Center) { Icon(icon, null, tint = onBlob) }
        Text(label, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.ExtraBold, maxLines = 2)
    }
}

/** A card on a shelf: a picture, a name, one line under it and a small menu in the corner. */
@Composable
private fun TrShelfCard(
    selected: Boolean, title: String, subtitle: String, menu: List<TrMenuItem>, onClick: () -> Unit, thumb: @Composable () -> Unit
) {
    val cs = MaterialTheme.colorScheme
    var open by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(26.dp)
    Box(
        Modifier.width(158.dp).clip(shape)
            .background(if (selected) cs.primaryContainer else glassSurface(cs.surfaceBright))
            .then(if (selected) Modifier.border(3.dp, cs.primary, shape) else Modifier)
            .clickable(onClick = onClick)
    ) {
        Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            thumb()
            Text(
                title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.ExtraBold,
                color = if (selected) cs.onPrimaryContainer else cs.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis
            )
            Text(
                subtitle, style = MaterialTheme.typography.bodySmall,
                color = if (selected) cs.onPrimaryContainer.copy(alpha = 0.8f) else cs.onSurfaceVariant,
                maxLines = 1, overflow = TextOverflow.Ellipsis
            )
        }
        if (menu.isNotEmpty()) {
            Box(Modifier.align(Alignment.TopEnd).padding(14.dp)) {
                Box(
                    Modifier.size(30.dp).clip(CircleShape).background(cs.surface.copy(alpha = 0.75f)).clickable { open = true },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Rounded.MoreVert, uiL("More", "Ещё"), Modifier.size(18.dp), tint = cs.onSurfaceVariant)
                }
                DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                    menu.forEach { m ->
                        DropdownMenuItem(
                            text = { Text(m.label) },
                            leadingIcon = { Icon(m.icon, null) },
                            onClick = {
                                open = false
                                m.onClick()
                            }
                        )
                    }
                }
            }
        }
    }
}

/** The last slot on the shelf, with a dashed outline. */
@Composable
private fun TrNewSlot(label: String, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val line = cs.outline
    Column(
        Modifier.width(118.dp).height(142.dp).clip(RoundedCornerShape(26.dp))
            .drawBehind {
                drawRoundRect(
                    color = line,
                    cornerRadius = CornerRadius(26.dp.toPx()),
                    style = Stroke(width = 2.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(18f, 12f)))
                )
            }
            .clickable(onClick = onClick).padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(Icons.Rounded.Add, null, Modifier.size(30.dp), tint = cs.onSurfaceVariant)
        Text(
            label, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, color = cs.onSurfaceVariant,
            maxLines = 2, textAlign = TextAlign.Center
        )
    }
}

@Composable
private fun TrStep(n: Int, title: String, text: String, blob: Color, onBlob: Color, modifier: Modifier) {
    Column(modifier.fillMaxHeight().trCard().padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(Modifier.size(40.dp).clip(CircleShape).background(blob), contentAlignment = Alignment.Center) {
            Text(n.toString(), color = onBlob, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.ExtraBold)
        }
        Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.ExtraBold)
        Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
internal fun ThemesCustomTab(
    settings: KeyboardSettings, onNavigate: (SettingsPage) -> Unit, onImport: () -> Unit, onDeleteSkin: (KeyboardPlugin) -> Unit
) {
    val context = LocalContext.current
    val cs = MaterialTheme.colorScheme
    val dark = keyboardIsDark(settings)
    val plugins = PluginRepository.plugins
    val current = PluginRepository.skinPlugin(settings)
    val palette = rememberKeyPalette(settings)
    var tick by remember { mutableIntStateOf(0) }
    val looks = remember(tick) { LookStore.names(context) }
    val rules = remember(tick) { AppLooks.map(context) }
    var naming by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf<String?>(null) }
    val userSkins = plugins.filter { it.skin != null && !it.builtIn }

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        TrLabel(uiL("Start a theme", "Создать тему"))
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(36.dp)).background(cs.primary)
                .clickable {
                    ThemeEditor.start(ThemeEditor.draftFrom(current, settings, palette, dark), ThemeEditor.copyOptions(current, settings))
                    onNavigate(SettingsPage.THEME_EDITOR)
                }
                .padding(horizontal = 18.dp, vertical = 20.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Box(Modifier.size(58.dp).clip(CircleShape).background(cs.primaryContainer), contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.Edit, null, tint = cs.onPrimaryContainer)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    uiL("Edit your current theme", "Изменить текущую тему"), style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.ExtraBold, color = cs.onPrimary
                )
                Text(
                    uiL("Background, key groups, shape, shadows, font", "Фон, группы клавиш, форма, тени, шрифт"),
                    style = MaterialTheme.typography.bodyMedium, color = cs.onPrimary.copy(alpha = 0.9f)
                )
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            TrTile(Icons.Rounded.Add, uiL("From scratch", "С нуля"), cs.tertiaryContainer, cs.onTertiaryContainer, Modifier.weight(1f)) {
                ThemeEditor.start(ThemeEditor.blank())
                onNavigate(SettingsPage.THEME_EDITOR)
            }
            TrTile(Icons.Rounded.FileDownload, uiL("Import .json", "Импорт .json"), cs.secondaryContainer, cs.onSecondaryContainer, Modifier.weight(1f)) {
                onImport()
            }
        }

        TrLabel(uiL("Your themes", "Ваши темы"))
        LazyRow(
            Modifier.fillMaxWidth().trBleed(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            contentPadding = PaddingValues(horizontal = 16.dp)
        ) {
            items(looks, key = { it }) { name ->
                val selected = remember(name, settings) {
                    val v = LookStore.values(context, name)
                    v != null && runCatching { KeyboardPrefs.settingsWith(context, v) == settings }.getOrDefault(false)
                }
                val usage = remember(name, rules, settings.dayLook, settings.nightLook) {
                    val parts = ArrayList<String>()
                    for ((pkg, look) in rules) if (look == name) parts.add(appLabel(context, pkg))
                    if (settings.dayLook == name) parts.add(uiL("Day", "День"))
                    if (settings.nightLook == name) parts.add(uiL("Night", "Ночь"))
                    if (parts.isEmpty()) uiL("Tap to wear", "Нажмите, чтобы надеть") else parts.take(2).joinToString(", ")
                }
                TrShelfCard(
                    selected = selected, title = name, subtitle = usage,
                    menu = listOf(TrMenuItem(uiL("Delete", "Удалить"), Icons.Rounded.DeleteOutline) { confirmDelete = name }),
                    onClick = {
                        LookStore.applyNow(context, name)
                        Toast.makeText(context, tr("Applied: {0}", name), Toast.LENGTH_SHORT).show()
                    }
                ) { LookThumb(name, settings, Modifier.fillMaxWidth().height(72.dp)) }
            }
            item { TrNewSlot(uiL("Save current", "Сохранить текущую")) { naming = true } }
        }

        Row(
            Modifier.fillMaxWidth().trCard().padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Box(Modifier.size(52.dp).clip(CircleShape).background(cs.tertiaryContainer), contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.Save, null, tint = cs.onTertiaryContainer)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(uiL("Save what you wear now", "Сохранить текущую тему"), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.ExtraBold)
                Text(
                    uiL("Set it up in Themes and Colors first", "Сначала настройте её в «Темах» и «Цветах»"),
                    style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant
                )
            }
            FilledTonalButton(onClick = { naming = true }) { Text(uiL("Save", "Сохранить"), maxLines = 1) }
        }

        if (userSkins.isNotEmpty()) {
            TrLabel(uiL("Your skins", "Ваши оформления"))
            LazyRow(
                Modifier.fillMaxWidth().trBleed(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                contentPadding = PaddingValues(horizontal = 16.dp)
            ) {
                items(userSkins, key = { it.id }) { p ->
                    val worn = settings.skinPlugin == p.id
                    TrShelfCard(
                        selected = worn, title = tr(p.name),
                        subtitle = if (worn) tr("Применена") else tr("Нажмите, чтобы применить"),
                        menu = listOf(
                            TrMenuItem(uiL("Edit", "Изменить"), Icons.Rounded.Edit) {
                                val json = ThemeEditor.load(context, p)
                                if (json != null) {
                                    ThemeEditor.start(json)
                                    onNavigate(SettingsPage.THEME_EDITOR)
                                }
                            },
                            TrMenuItem(uiL("Share", "Поделиться"), Icons.Rounded.Share) { ThemeEditor.share(context, p) },
                            TrMenuItem(uiL("Delete", "Удалить"), Icons.Rounded.DeleteOutline) { onDeleteSkin(p) }
                        ),
                        onClick = { ThemeEditor.apply(context, p.id) }
                    ) { BakedSkinPreview(p.id, p, settings, dark, Modifier.fillMaxWidth().height(72.dp)) }
                }
            }
        }

        TrLabel(uiL("How it works", "Как это работает"))
        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Max), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            TrStep(1, uiL("Make", "Создать"), uiL("Build a theme", "Соберите тему"), cs.tertiaryContainer, cs.onTertiaryContainer, Modifier.weight(1f))
            TrStep(2, uiL("Save", "Сохранить"), uiL("Give it a name", "Дайте имя"), cs.secondaryContainer, cs.onSecondaryContainer, Modifier.weight(1f))
            TrStep(3, uiL("Assign", "Назначить"), uiL("Per app, day or night", "Для приложения, дня или ночи"), cs.primaryContainer, cs.onPrimaryContainer, Modifier.weight(1f))
        }
    }

    if (naming) NameDialog("Name this theme", { naming = false }) { name ->
        naming = false
        if (LookStore.save(context, name)) {
            tick++
            Toast.makeText(context, tr("Saved: {0}. Use it in Themes by app and time", LookStore.clean(name)), Toast.LENGTH_LONG).show()
        } else {
            Toast.makeText(context, tr("Could not save: empty name or too many looks"), Toast.LENGTH_LONG).show()
        }
    }
    confirmDelete?.let { n ->
        AlertDialog(
            onDismissRequest = { confirmDelete = null },
            title = { Text(tr("Удалить «{0}»?", n)) },
            text = { Text(tr("Apps and day or night themes that use this look go back to your normal theme.")) },
            confirmButton = {
                Button(onClick = { LookStore.delete(context, n); confirmDelete = null; tick++ }) { Text(tr("Удалить")) }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = null }) { Text(tr("Отмена")) } }
        )
    }
}

// ------------------------------------------------------------------------------------------------ Auto tab

@Composable
private fun TrDayNightTile(night: Boolean, look: String, settings: KeyboardSettings, modifier: Modifier, onClick: () -> Unit) {
    val bg = if (night) Color(0xFF2A1D14) else Color(0xFFFFF0D6)
    val fg = if (night) Color(0xFFF6EDE6) else Color(0xFF2A1D14)
    Column(
        modifier.clip(RoundedCornerShape(26.dp)).background(bg).clickable(onClick = onClick).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(
                Modifier.size(30.dp).clip(CircleShape).background(if (night) Color(0xFFE8D2CA) else Color(0xFFF3A93C)),
                contentAlignment = Alignment.Center
            ) {
                Icon(if (night) Icons.Rounded.DarkMode else Icons.Rounded.LightMode, null, Modifier.size(18.dp), tint = Color(0xFF2A1D14))
            }
            Text(
                if (night) uiL("NIGHT", "НОЧЬ") else uiL("DAY", "ДЕНЬ"), style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.ExtraBold, color = fg, letterSpacing = 1.sp
            )
        }
        LookThumb(look, settings, Modifier.fillMaxWidth().height(58.dp))
        Text(
            lookName(look), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.ExtraBold, color = fg,
            maxLines = 2, overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun TrAppRow(label: String, look: String, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val blob = TrBlobColors[(label.hashCode() and 0x7fffffff) % TrBlobColors.size]
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).clickable(onClick = onClick).padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Box(Modifier.size(52.dp).clip(CircleShape).background(blob), contentAlignment = Alignment.Center) {
            Text(label.take(1).uppercase(), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.ExtraBold, color = Color(0xFF2A1D14))
        }
        Text(
            label, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.ExtraBold,
            maxLines = 1, overflow = TextOverflow.Ellipsis
        )
        Row(
            Modifier.clip(CircleShape).background(cs.surfaceContainerHigh).padding(horizontal = 14.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(Modifier.size(10.dp).clip(CircleShape).background(cs.primary))
            Text(
                look, Modifier.widthIn(max = 110.dp), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold,
                maxLines = 1, overflow = TextOverflow.Ellipsis
            )
        }
        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = cs.onSurfaceVariant)
    }
}

/** Themes by app and by time of day: one card for each, and the rule that an app's own theme wins. */
@Composable
internal fun AutoThemesPage(settings: KeyboardSettings) {
    val context = LocalContext.current
    val cs = MaterialTheme.colorScheme
    var tick by remember { mutableIntStateOf(0) }
    val looks = remember(tick) { LookStore.names(context) }
    val rules = remember(tick) { AppLooks.map(context) }
    val labels = remember(rules) { rules.keys.associateWith { appLabel(context, it) } }
    var addingApp by remember { mutableStateOf(false) }
    var ruleApp by remember { mutableStateOf<String?>(null) }
    var pickDay by remember { mutableStateOf(false) }
    var pickNight by remember { mutableStateOf(false) }
    fun putB(k: String, v: Boolean) = KeyboardPrefs.edit(context) { putBoolean(k, v) }

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Column(Modifier.fillMaxWidth().trCard(radius = 32.dp).padding(18.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    uiL("Day and night", "День и ночь"), Modifier.weight(1f), style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.ExtraBold
                )
                Switch(checked = settings.dayNight, onCheckedChange = { putB("day_night", it) })
            }
            if (settings.dayNight) {
                TrSegments(
                    listOf(
                        "TIMES" to uiL("By time", "По времени"), "SUNSET" to uiL("By sunset", "По закату"),
                        "SYSTEM" to uiL("System", "Система")
                    ),
                    settings.dayNightMode, track = cs.surfaceContainerHigh
                ) { m -> KeyboardPrefs.edit(context) { putString("day_night_mode", m) } }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    TrDayNightTile(false, settings.dayLook, settings, Modifier.weight(1f)) { pickDay = true }
                    TrDayNightTile(true, settings.nightLook, settings, Modifier.weight(1f)) { pickNight = true }
                }
                if (looks.isEmpty()) {
                    Text(
                        uiL(
                            "No saved themes yet. Open the Custom tab and press Save first.",
                            "Сохранённых тем пока нет. Откройте вкладку «Свои» и нажмите «Сохранить»."
                        ),
                        style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant
                    )
                }
            }
        }

        if (settings.dayNight && settings.dayNightMode != "SYSTEM") {
            SettingsSection(null) {
                SliderItem(
                    Icons.Rounded.LightMode, if (settings.dayNightMode == "SUNSET") "Day starts (if sunset is unknown)" else "Day starts",
                    settings.dayStartMin.toFloat(), 0f..1425f, { hhmm(it.roundToInt()) },
                    { v -> KeyboardPrefs.edit(context) { putInt("day_start_min", (v / 15f).roundToInt() * 15) } }, steps = 94
                )
                SliderItem(
                    Icons.Rounded.DarkMode, if (settings.dayNightMode == "SUNSET") "Night starts (if sunset is unknown)" else "Night starts",
                    settings.nightStartMin.toFloat(), 0f..1425f, { hhmm(it.roundToInt()) },
                    { v -> KeyboardPrefs.edit(context) { putInt("night_start_min", (v / 15f).roundToInt() * 15) } }, steps = 94
                )
                if (settings.dayNightMode == "SUNSET") {
                    var ll by remember { mutableStateOf(settings.sunLatLon) }
                    val parsed = SunTimes.parseLatLon(ll)
                    GroupItem {
                        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(tr("Your place: latitude and longitude, for example 7.2, 124.2"), style = MaterialTheme.typography.bodyMedium)
                            OutlinedTextField(
                                value = ll,
                                onValueChange = {
                                    ll = it.take(30)
                                    KeyboardPrefs.edit(context) { putString("sun_lat_lon", ll) }
                                },
                                singleLine = true, isError = ll.isNotBlank() && parsed == null,
                                placeholder = { Text("7.2, 124.2") }, modifier = Modifier.fillMaxWidth()
                            )
                            val day = if (parsed != null) AutoLook.sunToday(settings.copy(sunLatLon = ll)) else null
                            Text(
                                if (day != null) tr("Today: sunrise {0}, sunset {1}", hhmm(day.sunrise), hhmm(day.sunset))
                                else tr("The numbers stay on this phone. Without them the times above are used."),
                                style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }

        Column(Modifier.fillMaxWidth().trCard(radius = 32.dp).padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    uiL("Theme for each app", "Тема для каждого приложения"), Modifier.weight(1f),
                    style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.ExtraBold
                )
                Switch(checked = settings.perAppThemes, onCheckedChange = { putB("per_app_themes", it) })
            }
            if (settings.perAppThemes) {
                for ((pkg, look) in rules) {
                    TrAppRow(labels[pkg] ?: pkg, lookName(look)) { ruleApp = pkg }
                }
                Box(
                    Modifier.fillMaxWidth().height(56.dp).clip(CircleShape).border(2.dp, cs.outlineVariant, CircleShape)
                        .clickable { addingApp = true },
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        "+ " + uiL("Add an app", "Добавить приложение"), style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold, color = cs.onSurfaceVariant
                    )
                }
            }
        }

        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.size(36.dp).clip(CircleShape).background(cs.primaryContainer), contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.Info, null, Modifier.size(18.dp), tint = cs.onPrimaryContainer)
            }
            Text(
                uiL("A theme you set for an app wins over day and night.", "Тема, выбранная для приложения, важнее дня и ночи."),
                style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant
            )
        }
    }

    if (addingApp) AppPickerDialog({ addingApp = false }) { pkg ->
        addingApp = false
        ruleApp = pkg
    }
    ruleApp?.let { pkg ->
        LookPickerDialog(
            appLabel(context, pkg), looks, allowBase = true, allowNone = pkg in rules, noneLabel = "Remove the rule",
            onDismiss = { ruleApp = null }
        ) { picked ->
            AppLooks.set(context, pkg, picked)
            ruleApp = null
            tick++
        }
    }
    if (pickDay) LookPickerDialog("Day theme", looks, allowBase = true, allowNone = false, noneLabel = "", onDismiss = { pickDay = false }) {
        KeyboardPrefs.edit(context) { putString("day_look", it ?: "") }
        pickDay = false
    }
    if (pickNight) LookPickerDialog("Night theme", looks, allowBase = true, allowNone = false, noneLabel = "", onDismiss = { pickNight = false }) {
        KeyboardPrefs.edit(context) { putString("night_look", it ?: "") }
        pickNight = false
    }
}
