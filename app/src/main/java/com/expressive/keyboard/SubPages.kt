package com.expressive.keyboard

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

// ============================================================================
// 12.2.1 beta 33: a section is a page of its own. The card stays where it was (so its state stays alive)
// and the content is drawn on a full screen above, with its own title, Back button and scroll.
// ============================================================================

internal class SubPage {
    var title by mutableStateOf("")
    var content by mutableStateOf<@Composable () -> Unit>({})
    var locals by mutableStateOf<CompositionLocalContext?>(null)
    var closing by mutableStateOf(false)
}

internal class SubPageHost {
    val stack = mutableStateListOf<SubPage>()
    fun open(page: SubPage) {
        page.closing = false
        if (page !in stack) stack.add(page)
    }
    fun remove(page: SubPage) { stack.remove(page) }
    fun closeAll() = stack.clear()
}

internal val LocalSubPageHost = staticCompositionLocalOf<SubPageHost?> { null }

/** Something a screen wants at the top of each of its sub pages (the theme editor: day/night and the preview). */
internal val LocalSubPageTop = compositionLocalOf<(@Composable () -> Unit)?> { null }

@Composable
internal fun SubPageLayer(content: @Composable () -> Unit) {
    val host = remember { SubPageHost() }
    CompositionLocalProvider(LocalSubPageHost provides host) {
        Box(Modifier.fillMaxSize()) {
            content()
            host.stack.forEach { page -> key(page) { SubPageScreen(host, page) } }
        }
    }
}

/** Shows [card] in place; calling open() shows [content] as its own page. */
@Composable
internal fun SubPageEntry(
    host: SubPageHost, title: String, content: @Composable () -> Unit,
    autoOpen: Boolean = false, card: @Composable (open: () -> Unit) -> Unit
) {
    val page = remember { SubPage() }
    val locals = currentCompositionLocalContext
    SideEffect {
        page.title = title
        page.content = content
        page.locals = locals
    }
    DisposableEffect(host, page) { onDispose { host.remove(page) } }
    LaunchedEffect(autoOpen) { if (autoOpen) host.open(page) }
    card { host.open(page) }
}

@Composable
private fun SubPageScreen(host: SubPageHost, page: SubPage) {
    val slide = remember { Animatable(1f) }
    LaunchedEffect(page.closing) {
        slide.animateTo(if (page.closing) 1f else 0f, spring(dampingRatio = 1f, stiffness = Spring.StiffnessMediumLow))
        if (page.closing) host.remove(page)
    }
    BackHandler(enabled = !page.closing) { page.closing = true }
    val locals = page.locals ?: return
    CompositionLocalProvider(locals) {
        val cs = MaterialTheme.colorScheme
        CompositionLocalProvider(LocalContentColor provides cs.onSurface) {
            Column(
                Modifier.fillMaxSize()
                    .graphicsLayer { translationX = slide.value * size.width }
                    .background(cs.surfaceContainer)
                    .pointerInput(Unit) { detectTapGestures { } }
                    .safeDrawingPadding()
            ) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    FilledTonalIconButton(onClick = { page.closing = true }) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, uiL("Back", "Назад"))
                    }
                    Text(page.title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.ExtraBold)
                }
                Column(
                    Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    LocalSubPageTop.current?.invoke()
                    page.content()
                    Spacer(Modifier.height(32.dp))
                }
            }
        }
    }
}

/** The row that leads to a sub page. */
@Composable
internal fun NavCard(title: String, subtitle: String?, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Surface(onClick = onClick, shape = RoundedCornerShape(28.dp), color = cs.surfaceBright, modifier = Modifier.fillMaxWidth()) {
        Row(
            Modifier.padding(horizontal = 20.dp, vertical = 18.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = cs.onSurface)
                if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
            }
            Icon(Icons.Rounded.ChevronRight, null, tint = cs.onSurfaceVariant)
        }
    }
}
