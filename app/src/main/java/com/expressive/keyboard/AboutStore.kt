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
// 12.1.0 alpha 35: the About page laid out like the page of an app in Google Play: a big icon with the name and the author in the
// accent colour, a row of three numbers, one wide install button, then sections whose title has a round arrow, rows with an icon,
// and chips. Everything settles in on one shared clock; every animated value is read in a layer or draw lambda.
// ============================================================================

private const val RELEASE_URL = "https://github.com/PythonEather/my-keyboard/releases/tag/v"

private fun storeOpen(context: Context, url: String) {
    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
}

@Composable
internal fun AboutPage() {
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

    Column(Modifier.fillMaxWidth().padding(top = 4.dp), verticalArrangement = Arrangement.spacedBy(26.dp)) {
        // ---- the app: icon, name, author
        Row(
            Modifier.fillMaxWidth().introReveal(intro, 0),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            AppIconWithProgress(96.dp, progress) { StoreAppIcon() }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text("Expressive Keyboard Pro", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.ExtraBold, color = cs.onSurface)
                Text(
                    "PythonEather", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = cs.primary,
                    modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable { storeOpen(context, "https://github.com/PythonEather") }
                )
                Text("Material 3 Expressive", style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant)
            }
        }

        // ---- three numbers with thin dividers
        Row(Modifier.fillMaxWidth().introReveal(intro, 1), verticalAlignment = Alignment.CenterVertically) {
            StoreStat(version, tr("Версия"), Modifier.weight(1.3f))
            StoreStatDivider()
            StoreStat(languages.toString(), tr("Языков"), Modifier.weight(1f))
            StoreStatDivider()
            StoreStat(channel, uiL("Channel", "Канал"), Modifier.weight(1f))
        }

        // ---- the wide button, the status line under it, the download details
        Column(Modifier.fillMaxWidth().introReveal(intro, 2), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(
                onClick = {
                    val u = update
                    if (u != null) scope.launch { Updater.downloadAndInstall(context, u) } else scope.launch { Updater.check(context) }
                },
                enabled = progress == null && !Updater.checking,
                shape = CircleShape,
                modifier = Modifier.fillMaxWidth().height(54.dp)
            ) {
                Text(
                    when {
                        progress != null -> tr("Скачиваю… {0}%", (progress * 100).toInt())
                        update != null && Updater.stopped -> uiL("Resume ${update.version}", "Продолжить ${update.version}")
                        update != null -> tr("Обновить до {0}", update.version)
                        Updater.checking -> tr("Проверяю…")
                        else -> tr("Проверить обновления")
                    },
                    style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold
                )
            }
            val updateError = if (progress == null) Updater.error else null
            val updateStatus: String? = when {
                progress != null || Updater.checking -> null
                updateError != null -> updateError
                update != null -> tr("Доступна версия {0}", update.version)
                Updater.upToDate -> tr("У вас последняя версия")
                Updater.noRelease -> tr("На GitHub пока нет релиза с APK")
                else -> null
            }
            if (updateStatus != null) {
                Text(
                    updateStatus, style = MaterialTheme.typography.bodyMedium, color = if (updateError != null) cs.error else cs.onSurfaceVariant,
                    textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth()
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
        PageChunk {
            UpdateCard()
        }

        // ---- What's new
        PageChunk {
            StoreSection(
                uiL("What’s new", "Что нового"), Modifier.introReveal(intro, 3),
                onArrow = { storeOpen(context, RELEASE_URL + version) }
            ) {
                Text(uiL("Version $version", "Версия $version"), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = cs.onSurface)
                Text(
                    uiL("Tap the arrow to read the notes of this version on GitHub.", "Нажмите на стрелку, чтобы прочитать заметки этой версии на GitHub."),
                    style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant
                )
            }
        }

        // ---- About this app: a short text and chips; the arrow opens everything it can do
        PageChunk {
            var more by rememberSaveable { mutableStateOf(false) }
            val turn = animateFloatAsState(if (more) 90f else 0f, spring(dampingRatio = 0.7f, stiffness = 400f), label = "aboutArrow")
            StoreSection(
                uiL("About this app", "О приложении"), Modifier.introReveal(intro, 4).animateContentSize(spring(dampingRatio = 0.85f, stiffness = 380f)),
                onArrow = { more = !more }, arrowTurn = { turn.value }
            ) {
                Text(
                    uiL(
                        "A keyboard in Material 3 Expressive: colours from your wallpaper, plugins in Lua and JavaScript, and $languages languages.",
                        "Клавиатура в Material 3 Expressive: цвета из обоев, плагины на Lua и JavaScript и $languages языков."
                    ),
                    style = MaterialTheme.typography.bodyLarge, color = cs.onSurface
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    StoreChip("Material You")
                    StoreChip(uiL("Plugins", "Плагины"))
                    StoreChip(uiL("$languages languages", "Языков: $languages"))
                    StoreChip(uiL("Emoji", "Эмодзи"))
                }
                if (more) {
                    Spacer(Modifier.height(4.dp))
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
                        Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                            val (bg, fg) = blobColors(n)
                            Box(Modifier.size(40.dp).wavyBackground(rememberBlobSpec(n, true), bg), contentAlignment = Alignment.Center) {
                                Icon(icon, null, tint = fg, modifier = Modifier.size(22.dp))
                            }
                            Text(tr(text), style = MaterialTheme.typography.bodyLarge, color = cs.onSurface, modifier = Modifier.weight(1f))
                        }
                    }
                }
            }
        }

        // ---- Updates
        PageChunk {
            StoreSection(uiL("Updates", "Обновления"), Modifier.introReveal(intro, 5)) {
                StoreCard {
                    var auto by remember { mutableStateOf(Updater.autoEnabled(context)) }
                    StoreSwitchRow(Icons.Rounded.Autorenew, tr("Проверять при запуске"), tr("Раз за запуск настроек, без фоновой работы"), auto) { v ->
                        auto = v
                        Updater.setAuto(context, v)
                    }
                    var fast by remember { mutableStateOf(Updater.segmentedEnabled(context)) }
                    StoreSwitchRow(
                        Icons.Rounded.Bolt, uiL("Fast download", "Быстрая загрузка"),
                        uiL("Several connections for one file; a stopped or broken download continues where it was", "Несколько соединений для одного файла; прерванная загрузка продолжается с того же места"),
                        fast
                    ) { v ->
                        fast = v
                        Updater.setSegmented(context, v)
                    }
                }
            }
        }

        // ---- the last crash, only when there is one
        PageChunk {
            var crash by remember { mutableStateOf(CrashLog.read(context)) }
            crash?.let { report ->
                StoreSection(tr("Последний сбой"), Modifier.introReveal(intro, 6)) {
                    StoreCard {
                        Text(
                            report.lineSequence().firstOrNull { it.contains("Exception") || it.contains("Error") }?.take(200) ?: report.take(200),
                            style = MaterialTheme.typography.bodyMedium, color = cs.onSurface, modifier = Modifier.padding(16.dp)
                        )
                        StoreRow(Icons.Rounded.ContentCopy, tr("Скопировать отчёт о сбое"), tr("Отправьте его автору — по нему можно найти причину")) {
                            val cm = context.getSystemService(android.content.ClipboardManager::class.java)
                            cm?.setPrimaryClip(android.content.ClipData.newPlainText("crash", report))
                            Toast.makeText(context, tr("Скопировано"), Toast.LENGTH_SHORT).show()
                        }
                        StoreRow(Icons.Rounded.Delete, tr("Убрать отчёт"), null) {
                            CrashLog.clear(context)
                            crash = null
                        }
                    }
                }
            }
        }

        // ---- Developer contact, like in Google Play
        PageChunk {
            StoreSection(uiL("Developer contact", "Связь с разработчиком"), Modifier.introReveal(intro, 7)) {
                StoreCard {
                    StoreRow(Icons.Rounded.Code, "GitHub", "@PythonEather") { storeOpen(context, "https://github.com/PythonEather") }
                    StoreRow(Icons.Rounded.Forum, uiL("Telegram channel", "Канал в Telegram"), "@PythonEather") { storeOpen(context, "https://t.me/PythonEather") }
                    StoreRow(
                        Icons.Rounded.Favorite, uiL("Based on Expressive Keyboard", "Основано на Expressive Keyboard"), uiL("by kotlalipopus (MIT)", "от kotlalipopus (MIT)")
                    ) { storeOpen(context, "https://github.com/kotlalipopus/Expressive-Keyboard") }
                }
            }
        }

        // ---- Licenses, folded
        PageChunk {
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
            StoreFold(
                Icons.Rounded.MenuBook, tr("Лицензии"), uiL("Open-source licenses, ${licenses.size} projects", "Открытые лицензии: ${licenses.size}"),
                Modifier.introReveal(intro, 8)
            ) {
                Text(licenses.joinToString("\n\n"), style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
            }
        }
    }
}

// ----------------------------------------------------------------------- building blocks

/** The app icon: a rounded square with a soft gradient and the keyboard glyph, like an icon in the store. */
@Composable
private fun StoreAppIcon() {
    val cs = MaterialTheme.colorScheme
    Box(
        Modifier.fillMaxSize().clip(RoundedCornerShape(27))
            .background(Brush.linearGradient(listOf(cs.primary, androidx.compose.ui.graphics.lerp(cs.primary, cs.tertiary, 0.6f)))),
        contentAlignment = Alignment.Center
    ) {
        Icon(Icons.Rounded.Keyboard, null, tint = cs.onPrimary, modifier = Modifier.fillMaxSize(0.5f))
    }
}

@Composable
private fun StoreStat(value: String, label: String, modifier: Modifier = Modifier) {
    val cs = MaterialTheme.colorScheme
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(value, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = cs.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(label, style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant, maxLines = 1)
    }
}

@Composable
private fun StoreStatDivider() {
    Box(Modifier.width(1.dp).height(32.dp).background(MaterialTheme.colorScheme.outlineVariant))
}

/**
 * A section of the page: a bold title with a round arrow on the right (when [onArrow] is given) and the content under it.
 * [arrowTurn] is read in the layer of the arrow, so turning it does not recompose the section.
 */
@Composable
private fun StoreSection(
    title: String,
    modifier: Modifier = Modifier,
    onArrow: (() -> Unit)? = null,
    arrowTurn: () -> Float = { 0f },
    content: @Composable ColumnScope.() -> Unit
) {
    val cs = MaterialTheme.colorScheme
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.ExtraBold, color = cs.onSurface)
            if (onArrow != null) {
                Box(
                    Modifier.size(40.dp).clip(CircleShape).background(cs.secondaryContainer).clickable(onClick = onArrow),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        Icons.AutoMirrored.Rounded.ArrowForward, null, tint = cs.onSecondaryContainer,
                        modifier = Modifier.size(22.dp).graphicsLayer { rotationZ = arrowTurn() }
                    )
                }
            }
        }
        content()
    }
}

@Composable
private fun StoreChip(text: String) {
    val cs = MaterialTheme.colorScheme
    Text(
        text, style = MaterialTheme.typography.labelLarge, color = cs.onSurfaceVariant,
        modifier = Modifier.clip(CircleShape).border(1.dp, cs.outlineVariant, CircleShape).padding(horizontal = 14.dp, vertical = 8.dp)
    )
}

/** A soft rounded card that holds a few rows. */
@Composable
private fun StoreCard(content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(32.dp)).background(glassSurface(MaterialTheme.colorScheme.surfaceBright)).padding(vertical = 6.dp),
        content = content
    )
}

@Composable
private fun StoreRow(icon: ImageVector, title: String, subtitle: String?, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 18.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Box(Modifier.size(44.dp).clip(CircleShape).background(cs.secondaryContainer), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = cs.onSecondaryContainer, modifier = Modifier.size(22.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = cs.onSurface)
            if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant)
        }
    }
}

@Composable
private fun StoreSwitchRow(icon: ImageVector, title: String, subtitle: String?, checked: Boolean, onChange: (Boolean) -> Unit) {
    val cs = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().clickable { onChange(!checked) }.padding(horizontal = 18.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Box(Modifier.size(44.dp).clip(CircleShape).background(cs.secondaryContainer), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = cs.onSecondaryContainer, modifier = Modifier.size(22.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = cs.onSurface)
            if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant)
        }
        Switch(
            checked = checked, onCheckedChange = onChange,
            thumbContent = if (checked) {
                { Icon(Icons.Rounded.Check, null, modifier = Modifier.size(SwitchDefaults.IconSize)) }
            } else null
        )
    }
}

/** A row that folds a long block away: icon, name and a short line, an arrow that turns when it opens. */
@Composable
private fun StoreFold(icon: ImageVector, title: String, subtitle: String?, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    val cs = MaterialTheme.colorScheme
    var open by rememberSaveable(title) { mutableStateOf(false) }
    val turn = animateFloatAsState(if (open) 90f else 0f, spring(dampingRatio = 0.7f, stiffness = 400f), label = "foldTurn")
    Column(
        modifier.fillMaxWidth().animateContentSize(spring(dampingRatio = 0.85f, stiffness = 380f))
            .clip(RoundedCornerShape(32.dp)).background(glassSurface(cs.surfaceBright))
    ) {
        Row(
            Modifier.fillMaxWidth().clickable { open = !open }.padding(horizontal = 18.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Box(Modifier.size(44.dp).clip(CircleShape).background(cs.secondaryContainer), contentAlignment = Alignment.Center) {
                Icon(icon, null, tint = cs.onSecondaryContainer, modifier = Modifier.size(22.dp))
            }
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium, color = cs.onSurface)
                if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
            }
            Icon(
                Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = cs.onSurfaceVariant,
                modifier = Modifier.graphicsLayer { rotationZ = turn.value }
            )
        }
        if (open) Column(Modifier.fillMaxWidth().padding(start = 18.dp, end = 18.dp, bottom = 18.dp), content = content)
    }
}
