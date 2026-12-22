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
import androidx.compose.foundation.LocalIndication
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

// ============================================================================
// 12.2.0 beta 103: the About page as one tall accent card with the icon, an update card, then grouped rows.
// Entrances run on one shared clock and every press is a spring read in a layer, so nothing loops while the page rests.
// ============================================================================

private const val RELEASE_URL = "https://github.com/PythonEather/my-keyboard/releases/tag/v"

private fun storeOpen(context: Context, url: String) {
    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
}

@Composable
internal fun AboutPage(onNavigate: (SettingsPage) -> Unit) {
    val context = LocalContext.current
    val cs = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    val version = remember {
        runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull() ?: "?"
    }
    val progress = Updater.progress
    val update = Updater.available
    // the update channel of this phone: Stable, or Beta when it is in the beta program (see Settings > Beta program)
    val channel = remember(version) { if (BetaPrefs.enrolled(context, UpdateLogic.isBeta(version))) "Beta" else "Stable" }
    val intro = rememberPageIntro(true)
    val languages = Languages.all.size

    Column(Modifier.fillMaxWidth().padding(top = 4.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        AboutHero(version, channel, languages, progress, Modifier.introReveal(intro, 0))

        // ---- the state of updates and the one button
        Column(
            Modifier.introReveal(intro, 1).fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(glassSurface(cs.surfaceBright))
                .animateContentSize(spring(dampingRatio = 0.75f, stiffness = 380f)).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            val updateError = if (progress == null) Updater.error else null
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                AboutIcon(if (update == null && Updater.upToDate) Icons.Rounded.Check else Icons.Rounded.SystemUpdate)
                Column(Modifier.weight(1f)) {
                    Text(
                        when {
                            progress != null -> tr("Скачиваю… {0}%", (progress * 100).toInt())
                            update != null -> tr("Доступна версия {0}", update.version)
                            Updater.checking -> tr("Проверяю…")
                            Updater.upToDate -> tr("У вас последняя версия")
                            else -> uiL("Updates", "Обновления")
                        },
                        style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.ExtraBold, color = cs.onSurface
                    )
                    Text(
                        when {
                            updateError != null -> updateError
                            Updater.noRelease -> tr("На GitHub пока нет релиза с APK")
                            else -> version
                        },
                        style = MaterialTheme.typography.bodyMedium, color = if (updateError != null) cs.error else cs.onSurfaceVariant
                    )
                }
            }
            val press = remember { MutableInteractionSource() }
            Button(
                onClick = {
                    val u = update
                    if (u != null) scope.launch { Updater.downloadAndInstall(context, u) } else scope.launch { Updater.check(context) }
                },
                enabled = progress == null && !Updater.checking,
                shape = CircleShape,
                interactionSource = press,
                modifier = Modifier.fillMaxWidth().height(56.dp).squish(press)
            ) {
                Text(
                    when {
                        update != null && Updater.stopped -> uiL("Resume ${update.version}", "Продолжить ${update.version}")
                        update != null -> tr("Обновить до {0}", update.version)
                        else -> tr("Проверить обновления")
                    },
                    style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold
                )
            }
            // while a file comes in: how much is stored, the speed, and Stop (what is stored is kept; the button above continues it)
            AnimatedVisibility(progress != null) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                    Column(Modifier.weight(1f)) { DownloadDetails() }
                    TextButton(onClick = { Updater.stop() }) { Text(uiL("Stop", "Стоп")) }
                }
            }
        }
        UpdateCard()

        AboutHeading(uiL("This version", "Эта версия"), Modifier.introReveal(intro, 2))
        var more by rememberSaveable { mutableStateOf(false) }
        AboutGroup(Modifier.introReveal(intro, 3)) {
            AboutRow(
                0, 2, uiL("What’s new", "Что нового"), uiL("Release notes on GitHub", "Заметки о версии на GitHub"),
                open = false
            ) { storeOpen(context, RELEASE_URL + version) }
            AboutRow(
                1, 2, uiL("About this app", "О приложении"),
                uiL(
                    "Material 3 Expressive keyboard with wallpaper colours, Lua and JavaScript plugins, and emoji",
                    "Клавиатура Material 3 Expressive: цвета из обоев, плагины на Lua и JavaScript и эмодзи"
                ),
                open = more,
                expanded = {
                    listOf(
                        Icons.Rounded.Palette to "Material You: цвета из обоев или из любого своего цвета",
                        Icons.Rounded.Extension to "Моды на JavaScript: свои панели, кнопки, клавиши, события и подсказки",
                        Icons.Rounded.Language to tr("Языков: {0} — с частотными словарями, пиньинем, каной, хангылем и Telex", languages),
                        Icons.Rounded.EmojiEmotions to "Все эмодзи Unicode 16 с поиском и встроенными стилями",
                        Icons.Rounded.Brush to "Свои иконки для любых кнопок и вкладок эмодзи",
                        Icons.Rounded.Swipe to "Курсор свайпом по пробелу, удаление слов свайпом по ⌫",
                        Icons.Rounded.SwapHoriz to "Режим одной руки",
                        Icons.Rounded.Translate to "Переводчик, GIF, буфер обмена, голосовой ввод",
                        Icons.Rounded.Spellcheck to "Подсказки и автоисправление, которые учатся вашим словам"
                    ).forEachIndexed { n, (icon, text) ->
                        Row(
                            Modifier.popIn(n).fillMaxWidth().padding(vertical = 6.dp),
                            horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically
                        ) {
                            val (bg, fg) = blobColors(n)
                            Box(Modifier.size(40.dp).wavyBackground(rememberBlobSpec(n, true), bg), contentAlignment = Alignment.Center) {
                                Icon(icon, null, tint = fg, modifier = Modifier.size(22.dp))
                            }
                            Text(tr(text), style = MaterialTheme.typography.bodyLarge, color = cs.onSurface, modifier = Modifier.weight(1f))
                        }
                    }
                }
            ) { more = !more }
        }

        AboutHeading(uiL("Updates", "Обновления"), Modifier.introReveal(intro, 4))
        AboutGroup(Modifier.introReveal(intro, 5)) {
            var auto by remember { mutableStateOf(Updater.autoEnabled(context)) }
            AboutRow(
                0, 2, tr("Проверять при запуске"), tr("Раз за запуск настроек, без фоновой работы"),
                checked = auto
            ) {
                auto = !auto
                Updater.setAuto(context, auto)
            }
            var fast by remember { mutableStateOf(Updater.segmentedEnabled(context)) }
            AboutRow(
                1, 2, uiL("Fast download", "Быстрая загрузка"),
                uiL("Uses several connections and resumes if stopped", "Несколько соединений; прерванная загрузка продолжается"),
                checked = fast
            ) {
                fast = !fast
                Updater.setSegmented(context, fast)
            }
        }

        AboutGroup(Modifier.introReveal(intro, 5)) {
            AboutRow(
                0, 1, uiL("Beta program", "Бета-программа"), uiL("Try test versions early, leave any time", "Ранние тестовые версии, выйти можно всегда"),
                icon = Icons.Rounded.Bolt, open = false
            ) { onNavigate(SettingsPage.BETA_PROGRAM) }
        }

        // ---- the last crash, only when there is one
        var crash by remember { mutableStateOf(CrashLog.read(context)) }
        crash?.let { report ->
            AboutHeading(tr("Последний сбой"), Modifier.introReveal(intro, 6))
            AboutGroup(Modifier.introReveal(intro, 6)) {
                AboutRow(
                    0, 2, tr("Скопировать отчёт о сбое"),
                    report.lineSequence().firstOrNull { it.contains("Exception") || it.contains("Error") }?.take(200) ?: report.take(200),
                    icon = Icons.Rounded.ContentCopy
                ) {
                    val cm = context.getSystemService(android.content.ClipboardManager::class.java)
                    cm?.setPrimaryClip(android.content.ClipData.newPlainText("crash", report))
                    Toast.makeText(context, tr("Скопировано"), Toast.LENGTH_SHORT).show()
                }
                AboutRow(1, 2, tr("Убрать отчёт"), null, icon = Icons.Rounded.Delete) {
                    CrashLog.clear(context)
                    crash = null
                }
            }
        }

        AboutHeading(uiL("Developer and credits", "Разработчик и авторы"), Modifier.introReveal(intro, 7))
        val licenses = listOf(
            "Twemoji © Twitter / jdecked — CC-BY 4.0",
            "Noto Emoji, Blobmoji © Google — Apache 2.0",
            "OpenMoji © HfG Schwäbisch Gmünd — CC BY-SA 4.0",
            "Emoji names: Unicode CLDR — Unicode License",
            "Pinyin: mozillazg/pinyin-data, phrase-pinyin-data — MIT; OpenCC — Apache 2.0",
            "Word frequencies: hermitdave/FrequencyWords, from OpenSubtitles (P. Lison & J. Tiedemann, opus.nlpl.eu) — word lists CC BY-SA 4.0, code MIT",
            "Russian word pairs: Google Books Ngram Viewer (v20200217) — CC BY 3.0",
            "Russian word pairs and triples: OpenSubtitles 2018 (OPUS, opus.nlpl.eu, P. Lison & J. Tiedemann); " +
                "Leipzig Corpora Collection (web 2019, news 2023, Wikipedia 2021) — CC BY 4.0",
            "Amharic word list: Leipzig Corpora Collection (Wikipedia 2021, community 2017) — CC BY 4.0",
            "English word pairs: Peter Norvig, count_1w / count_2w (from Google Web 1T)",
            "Nunito font — SIL OFL 1.1",
            "Jolt Physics © Jorrit Rouwe — MIT",
            "xatlas © Jonathan Young — MIT",
            "meshoptimizer © Arseny Kapoulkine — MIT",
            "Manifold © The Manifold Authors — Apache-2.0",
            "Recast Navigation © Mikko Mononen — zlib",
            "FastNoiseLite © Jordan Peck — MIT",
            "Lua © 1994-2026 Lua.org, PUC-Rio — MIT",
            "QuickJS © Fabrice Bellard, Charlie Gordon — MIT",
            "PocketLight engine © PythonEather — MIT"
        )
        var showLicenses by rememberSaveable { mutableStateOf(false) }
        AboutGroup(Modifier.introReveal(intro, 8)) {
            AboutRow(0, 4, "GitHub", "@PythonEather", icon = Icons.Rounded.Code) { storeOpen(context, "https://github.com/PythonEather") }
            AboutRow(1, 4, uiL("Telegram channel", "Канал в Telegram"), "@PythonEather", icon = Icons.Rounded.Forum) {
                storeOpen(context, "https://t.me/PythonEather")
            }
            AboutRow(
                2, 4, uiL("Based on Expressive Keyboard", "Основано на Expressive Keyboard"), uiL("by kotlalipopus (MIT)", "от kotlalipopus (MIT)"),
                icon = Icons.Rounded.Favorite
            ) { storeOpen(context, "https://github.com/kotlalipopus/Expressive-Keyboard") }
            AboutRow(
                3, 4, tr("Лицензии"), uiL("${licenses.size} open-source projects", "Открытые лицензии: ${licenses.size}"),
                icon = Icons.Rounded.MenuBook, open = showLicenses,
                expanded = { Text(licenses.joinToString("\n\n"), style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant) }
            ) { showLicenses = !showLicenses }
        }
    }
}

// ----------------------------------------------------------------------- building blocks

/** A small springy squish while [source] is pressed. Read in the layer, so a press does not recompose the content. */
@Composable
private fun Modifier.squish(source: MutableInteractionSource): Modifier {
    val pressed by source.collectIsPressedAsState()
    val scale = animateFloatAsState(if (pressed) 0.96f else 1f, spring(dampingRatio = 0.45f, stiffness = 500f), label = "squish")
    return graphicsLayer {
        scaleX = scale.value
        scaleY = scale.value
    }
}

/** The accent card: the icon drops in with a turn and spins when tapped, the chips pop in one after another. */
@Composable
private fun AboutHero(version: String, channel: String, languages: Int, progress: Float?, modifier: Modifier) {
    val cs = MaterialTheme.colorScheme
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val enter = remember { Animatable(0f) }
    val spin = remember { Animatable(0f) }
    LaunchedEffect(Unit) { enter.animateTo(1f, spring(dampingRatio = 0.5f, stiffness = 180f)) }
    Column(
        modifier.fillMaxWidth().clip(RoundedCornerShape(40.dp)).background(cs.primary).padding(horizontal = 16.dp, vertical = 28.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            Modifier.graphicsLayer {
                val t = enter.value
                scaleX = 0.5f + 0.5f * t
                scaleY = 0.5f + 0.5f * t
                rotationZ = (1f - t) * -90f
            }.clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {
                scope.launch { spin.animateTo(spin.targetValue + 120f, spring(dampingRatio = 0.4f, stiffness = 160f)) }
            }
        ) {
            AppIconWithProgress(124.dp, progress) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    // only the shape turns on a tap, the keyboard glyph stays upright
                    Box(Modifier.fillMaxSize().graphicsLayer { rotationZ = spin.value }.wavyBackground(rememberBlobSpec(2, true), cs.primaryContainer))
                    Icon(Icons.Rounded.Keyboard, null, tint = cs.onPrimaryContainer, modifier = Modifier.fillMaxSize(0.5f))
                }
            }
        }
        Spacer(Modifier.height(16.dp))
        Text(
            "Expressive\nKeyboard Pro", style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.Black,
            color = cs.onPrimary, textAlign = TextAlign.Center
        )
        Text(
            "by PythonEather", style = MaterialTheme.typography.titleSmall, color = cs.onPrimary,
            modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable { storeOpen(context, "https://github.com/PythonEather") }.padding(6.dp)
        )
        Spacer(Modifier.height(12.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(version, channel, uiL("$languages languages", "Языков: $languages")).forEachIndexed { n, text ->
                Text(
                    text, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, color = cs.onPrimaryContainer,
                    modifier = Modifier.popIn(n + 3).clip(RoundedCornerShape(12.dp)).background(cs.primaryContainer)
                        .padding(horizontal = 14.dp, vertical = 8.dp)
                )
            }
        }
    }
}

@Composable
private fun AboutHeading(text: String, modifier: Modifier) {
    Text(
        text, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.ExtraBold, color = MaterialTheme.colorScheme.onSurface,
        modifier = modifier.padding(start = 8.dp, top = 16.dp)
    )
}

@Composable
private fun AboutGroup(modifier: Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(3.dp), content = content)
}

@Composable
private fun AboutIcon(icon: ImageVector) {
    val cs = MaterialTheme.colorScheme
    Box(Modifier.size(44.dp).clip(RoundedCornerShape(16.dp)).background(cs.secondaryContainer), contentAlignment = Alignment.Center) {
        Icon(icon, null, tint = cs.onSecondaryContainer, modifier = Modifier.size(22.dp))
    }
}

/**
 * One row of a group: big corners at the ends of the group, small ones inside it. It ends in a switch when [checked] is given,
 * else in an arrow (when [open] is given) that turns down while [expanded] is shown under the row.
 */
@Composable
private fun AboutRow(
    index: Int,
    count: Int,
    title: String,
    subtitle: String?,
    icon: ImageVector? = null,
    checked: Boolean? = null,
    open: Boolean? = null,
    expanded: (@Composable ColumnScope.() -> Unit)? = null,
    onClick: () -> Unit
) {
    val cs = MaterialTheme.colorScheme
    val press = remember { MutableInteractionSource() }
    val top = if (index == 0) 28.dp else 6.dp
    val bottom = if (index == count - 1) 28.dp else 6.dp
    val turn = animateFloatAsState(if (open == true && expanded != null) 90f else 0f, spring(dampingRatio = 0.55f, stiffness = 400f), label = "rowArrow")
    Column(
        Modifier.fillMaxWidth().squish(press)
            .clip(RoundedCornerShape(topStart = top, topEnd = top, bottomStart = bottom, bottomEnd = bottom))
            .background(glassSurface(cs.surfaceBright))
            .animateContentSize(spring(dampingRatio = 0.75f, stiffness = 380f))
    ) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 72.dp)
                .clickable(interactionSource = press, indication = LocalIndication.current, onClick = onClick)
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            if (icon != null) AboutIcon(icon)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = cs.onSurface)
                if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant)
            }
            if (checked != null) {
                Switch(checked = checked, onCheckedChange = { onClick() })
            } else if (open != null) {
                Icon(
                    Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = cs.onSurfaceVariant,
                    modifier = Modifier.graphicsLayer { rotationZ = turn.value }
                )
            }
        }
        if (open == true && expanded != null) {
            Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 16.dp), content = expanded)
        }
    }
}
