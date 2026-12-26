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
// 12.1.0 alpha 35: Plugins in Material 3 Expressive. A foldable "how it works" card, big install tiles that squish and spring their
// corners when pressed, a folded list of the other ways to add a plugin, and plugin groups with a count. The plugin card itself is
// PluginCard in SettingsPlugins.kt (it sits on PluginCardShell below). Every animated value is read inside layer or draw lambdas.
// ============================================================================

/** One of the less common ways to add a plugin (a row in the folded list). */
internal class PluginMoreItem(val icon: ImageVector, val title: String, val subtitle: String, val onClick: () -> Unit)

/** The long help text: how to install, how to use, how to make your own. It is folded away until the card is tapped. */
@Composable
internal fun PluginHowCard(text: String, modifier: Modifier = Modifier) {
    val cs = MaterialTheme.colorScheme
    val host = LocalSubPageHost.current
    if (host != null) {
        val label = uiL("How plugins work", "Как работают плагины")
        SubPageEntry(host, label, { Text(tr(text), style = MaterialTheme.typography.bodyLarge) }) { openPage ->
            NavCard(label, uiL("Install, use and make your own", "Установка, использование и свои моды"), openPage)
        }
        return
    }
    var open by rememberSaveable { mutableStateOf(false) }
    val turn = animateFloatAsState(if (open) 180f else 0f, spring(dampingRatio = 0.7f, stiffness = 400f), label = "howTurn")
    val spec = rememberBlobSpec(4, true)
    Column(
        modifier.fillMaxWidth().animateContentSize(spring(dampingRatio = 0.85f, stiffness = 380f))
            .clip(RoundedCornerShape(36.dp)).background(glassSurface(cs.primaryContainer))
            .clickable { open = !open }.padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Box(Modifier.size(56.dp).wavyBackground(spec, cs.primary), contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.Extension, null, tint = cs.onPrimary, modifier = Modifier.size(28.dp))
            }
            Column(Modifier.weight(1f)) {
                Text(uiL("How plugins work", "Как работают плагины"), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = cs.onPrimaryContainer)
                Text(
                    uiL("Install, use and make your own", "Установка, использование и свои моды"),
                    style = MaterialTheme.typography.bodyMedium, color = cs.onPrimaryContainer.copy(alpha = 0.8f)
                )
            }
            Icon(Icons.Rounded.ExpandMore, null, tint = cs.onPrimaryContainer, modifier = Modifier.graphicsLayer { rotationZ = turn.value })
        }
        if (open) Text(tr(text), style = MaterialTheme.typography.bodyMedium, color = cs.onPrimaryContainer)
    }
}

/** The three main ways to add a plugin as big tiles: from a file (wide), from a link, a new one in Studio. */
@Composable
internal fun PluginInstallTiles(onImport: () -> Unit, onLink: () -> Unit, onStudio: () -> Unit, modifier: Modifier = Modifier, onPocketLight: (() -> Unit)? = null) {
    val cs = MaterialTheme.colorScheme
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        PluginTile(
            Icons.Rounded.FileOpen, tr("Импорт из файла"), ".js · .zip · .json", cs.primary, cs.onPrimary, cs.primaryContainer, cs.onPrimaryContainer,
            3, Modifier.fillMaxWidth(), onImport
        )
        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            PluginTile(
                Icons.Rounded.Link, uiL("From a link", "По ссылке"), "https://", cs.tertiaryContainer, cs.onTertiaryContainer, cs.tertiary, cs.onTertiary,
                5, Modifier.weight(1f).fillMaxHeight(), onLink
            )
            PluginTile(
                Icons.Rounded.Add, uiL("New in Studio", "Новый в Studio"), "Lua · QuickJS", cs.secondaryContainer, cs.onSecondaryContainer, cs.secondary, cs.onSecondary,
                1, Modifier.weight(1f).fillMaxHeight(), onStudio
            )
        }
        // 12.1.0 beta 79: the PocketLight button launches PocketLight (the intro, then the Studio start screen). Dark on purpose: the intro behind it is pure black.
        if (onPocketLight != null) PocketLightTile(onPocketLight)
    }
}

/** The PocketLight button under the add tiles: a black pill with a blue blob, the same press feel as the tiles above it. */
@Composable
internal fun PocketLightTile(onClick: () -> Unit) {
    val ink = Color(0xFF0B0B0D)
    val blue = Color(0xFF8CB4F0)
    val spec = rememberBlobSpec(4, true)
    ExpressivePress(ink, 40.dp, 20.dp, Modifier.fillMaxWidth(), onClick) { rot ->
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 16.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Box(Modifier.size(50.dp).wavyBackground(spec, blue, rot), contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.ViewInAr, null, tint = ink, modifier = Modifier.size(26.dp))
            }
            Column(Modifier.weight(1f)) {
                Text("PocketLight", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = Color.White, maxLines = 1)
                Text(
                    uiL("Game engine · Launch", "Игровой движок · Запуск"),
                    style = MaterialTheme.typography.bodySmall, color = Color(0xFFA1A1AA), maxLines = 1, overflow = TextOverflow.Ellipsis
                )
            }
            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = blue, modifier = Modifier.size(22.dp))
        }
    }
}

@Composable
private fun PluginTile(
    icon: ImageVector, title: String, subtitle: String, container: Color, onContainer: Color, blob: Color, onBlob: Color,
    blobIndex: Int, modifier: Modifier, onClick: () -> Unit
) {
    val spec = rememberBlobSpec(blobIndex, true)
    ExpressivePress(container, 40.dp, 20.dp, modifier, onClick) { rot ->
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 18.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Box(Modifier.size(50.dp).wavyBackground(spec, blob, rot), contentAlignment = Alignment.Center) {
                Icon(icon, null, tint = onBlob, modifier = Modifier.size(26.dp))
            }
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = onContainer, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = onContainer.copy(alpha = 0.78f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/** The less common ways to add a plugin, folded into one row until it is tapped. */
@Composable
internal fun PluginMoreWays(items: List<PluginMoreItem>, modifier: Modifier = Modifier) {
    val cs = MaterialTheme.colorScheme
    val host = LocalSubPageHost.current
    if (host != null) {
        val label = uiL("More ways to add", "Другие способы")
        SubPageEntry(host, label, { items.forEach { NavCard(tr(it.title), tr(it.subtitle), it.onClick) } }) { openPage ->
            NavCard(label, uiL("Clipboard, examples to start from", "Буфер обмена, примеры для старта"), openPage)
        }
        return
    }
    var open by rememberSaveable { mutableStateOf(false) }
    val turn = animateFloatAsState(if (open) 180f else 0f, spring(dampingRatio = 0.7f, stiffness = 400f), label = "moreTurn")
    Column(
        modifier.fillMaxWidth().animateContentSize(spring(dampingRatio = 0.85f, stiffness = 380f))
            .clip(RoundedCornerShape(32.dp)).background(glassSurface(cs.surfaceBright))
    ) {
        Row(
            Modifier.fillMaxWidth().clickable { open = !open }.padding(horizontal = 18.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Box(Modifier.size(44.dp).clip(CircleShape).background(cs.secondaryContainer), contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.MoreHoriz, null, tint = cs.onSecondaryContainer, modifier = Modifier.size(22.dp))
            }
            Column(Modifier.weight(1f)) {
                Text(uiL("More ways to add", "Другие способы"), style = MaterialTheme.typography.titleMedium, color = cs.onSurface)
                Text(uiL("Clipboard, examples to start from", "Буфер обмена, примеры для старта"), style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
            }
            Icon(Icons.Rounded.ExpandMore, null, tint = cs.onSurfaceVariant, modifier = Modifier.graphicsLayer { rotationZ = turn.value })
        }
        if (open) Column(Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
            items.forEach { it ->
                Row(
                    Modifier.fillMaxWidth().clickable(onClick = it.onClick).padding(horizontal = 18.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    Box(Modifier.size(40.dp).clip(CircleShape).background(cs.surfaceContainerHighest), contentAlignment = Alignment.Center) {
                        Icon(it.icon, null, tint = cs.onSurfaceVariant, modifier = Modifier.size(20.dp))
                    }
                    Column(Modifier.weight(1f)) {
                        Text(tr(it.title), style = MaterialTheme.typography.titleSmall, color = cs.onSurface)
                        Text(tr(it.subtitle), style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

/** A group title with the number of plugins in it. */
@Composable
internal fun PluginGroupTitle(title: String, count: Int, modifier: Modifier = Modifier, trailing: (@Composable () -> Unit)? = null) {
    val cs = MaterialTheme.colorScheme
    Row(modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(tr(title), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.ExtraBold, color = cs.onSurface)
        Text(
            count.toString(), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, color = cs.onPrimaryContainer,
            modifier = Modifier.clip(CircleShape).background(cs.primaryContainer).padding(horizontal = 12.dp, vertical = 4.dp)
        )
        Spacer(Modifier.weight(1f))
        if (trailing != null) trailing()
    }
}

/** A group of plugin cards that can be folded (the long built-in list starts folded). */
@Composable
internal fun PluginFoldGroup(title: String, count: Int, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    val cs = MaterialTheme.colorScheme
    val host = LocalSubPageHost.current
    if (host != null) {
        val label = tr(title)
        SubPageEntry(host, label, { Column(verticalArrangement = Arrangement.spacedBy(10.dp), content = content) }) { openPage ->
            NavCard(label, count.toString(), openPage)
        }
        return
    }
    var open by rememberSaveable(title) { mutableStateOf(false) }
    val turn = animateFloatAsState(if (open) 180f else 0f, spring(dampingRatio = 0.7f, stiffness = 400f), label = "groupTurn")
    Column(modifier.fillMaxWidth().animateContentSize(spring(dampingRatio = 0.85f, stiffness = 380f)), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Box(Modifier.clip(RoundedCornerShape(24.dp)).clickable { open = !open }) {
            PluginGroupTitle(title, count) {
                Box(Modifier.size(36.dp).clip(CircleShape).background(cs.secondaryContainer), contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.ExpandMore, null, tint = cs.onSecondaryContainer, modifier = Modifier.graphicsLayer { rotationZ = turn.value })
                }
            }
        }
        if (open) content()
    }
}

/**
 * The body of a plugin card: a big soft shape that squishes when pressed. A plugin that is on sits on the card colour, one that is
 * off is a little darker, so the state is readable at a glance.
 */
@Composable
internal fun PluginCardShell(enabled: Boolean, onClick: () -> Unit, content: @Composable () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val (first, last) = LocalRowCorners.current
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val round = pressed || enabled
    val top by animateDpAsState(if (round || first) 24.dp else 6.dp, spring(dampingRatio = 0.6f, stiffness = 500f), label = "rowTop")
    val bottom by animateDpAsState(if (round || last) 24.dp else 6.dp, spring(dampingRatio = 0.6f, stiffness = 500f), label = "rowBottom")
    Box(
        Modifier.fillMaxWidth()
            .clip(RoundedCornerShape(top, top, bottom, bottom))
            .background(cs.surfaceBright)
            .clickable(interactionSource = interaction, indication = LocalIndication.current, onClick = onClick)
            .animateContentSize(spring(dampingRatio = 0.85f, stiffness = 380f))
    ) { content() }
}
