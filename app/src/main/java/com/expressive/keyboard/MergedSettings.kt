@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package com.expressive.keyboard

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.first

/** True on the merged pages: solid, high contrast rows. */
internal val LocalPremium = compositionLocalOf { false }

/** The three scrolling pages of the floating bar. */
private val MERGED = listOf(
    listOf(SettingsPage.THEMES, SettingsPage.COLORS, SettingsPage.ANIMATIONS),
    listOf(SettingsPage.SIZE, SettingsPage.KEYS, SettingsPage.LAYOUT, SettingsPage.TOOLBAR, SettingsPage.FEEDBACK),
    listOf(SettingsPage.TYPING, SettingsPage.LANGUAGES, SettingsPage.GESTURES, SettingsPage.CLIPBOARD)
)
private val SYSTEM = listOf(SettingsPage.BACKUP, SettingsPage.POWER, SettingsPage.MCP)

internal fun isMerged(page: SettingsPage): Boolean = page in SYSTEM || MERGED.any { page in it }

internal fun mergedKey(page: SettingsPage): String? =
    if (page in SYSTEM) "SYSTEM" else if (MERGED.any { page in it }) "MERGED" else null

/** Settings only: solid surfaces and strong text. The accent colour stays the user's. */
@Composable
private fun PremiumTheme(content: @Composable () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val dark = cs.surface.luminance() < 0.5f
    val scheme = if (dark) cs.copy(
        surfaceContainer = if (cs.background == Color.Black) Color.Black else Color(0xFF0C0D11),
        surfaceBright = Color(0xFF1B1D24),
        surfaceContainerHigh = Color(0xFF22252E),
        surfaceContainerHighest = Color(0xFF2A2D38),
        onSurface = Color(0xFFF5F5F9),
        onSurfaceVariant = Color(0xFFC8CAD6)
    ) else cs.copy(
        surfaceContainer = Color(0xFFEDEEF3),
        surfaceBright = Color.White,
        surfaceContainerHigh = Color(0xFFE6E8EF),
        surfaceContainerHighest = Color(0xFFDDDFE8),
        onSurface = Color(0xFF101117),
        onSurfaceVariant = Color(0xFF41445A)
    )
    MaterialExpressiveTheme(colorScheme = scheme, motionScheme = MotionScheme.expressive(), typography = MaterialTheme.typography, content = content)
}

@Composable
internal fun MergedSettingsScreen(page: SettingsPage, settings: KeyboardSettings, showBack: Boolean, onNavigate: (SettingsPage) -> Unit) {
    val system = page in SYSTEM
    val tab = if (system) 0 else MERGED.indexOfFirst { page in it }.coerceAtLeast(0)
    val groups = if (system) listOf(SYSTEM) else MERGED
    val names = if (system) listOf(uiL("System", "Система"))
        else listOf(uiL("Look", "Вид"), uiL("Keyboard", "Клавиатура"), uiL("Typing", "Набор"))
    val icons = listOf(Icons.Rounded.Palette, Icons.Rounded.Keyboard, Icons.Rounded.Spellcheck)
    val scrolls = List(3) { rememberScrollState() }
    // a tab is built on its first visit and then stays, so switching back does not rebuild it
    val visited = remember { BooleanArray(3) }
    visited[tab] = true
    val tops = remember { mutableStateMapOf<SettingsPage, Int>() }
    LaunchedEffect(page) {
        if (page != groups[tab].first()) {
            snapshotFlow { tops[groups[tab].last()] }.first { it != null }
            tops[page]?.let { scrolls[tab].animateScrollTo(it) }
        }
    }
    var tryOpen by rememberSaveable { mutableStateOf(false) }
    var testText by rememberSaveable { mutableStateOf("") }
    val tryFocus = remember { FocusRequester() }
    val context = LocalContext.current
    val cardTint = remember { readCardTint(context) }
    val expressive = DesignStyle.keepsExpressiveSettings(settings.designStyle) && settings.shapeAmount == ShapeAmount.FULL

    PremiumTheme {
        val cs = MaterialTheme.colorScheme
        CompositionLocalProvider(
            LocalPremium provides true, LocalSettingsGlass provides false, LocalCleanSettings provides true,
            LocalNewLook provides true, LocalFlatSections provides true, LocalWavySliders provides true,
            LocalSubpageLook provides SubpageLook(expressive), LocalCardTint provides cardTint,
            LocalContentColor provides cs.onSurface
        ) {
            Box(Modifier.fillMaxSize().background(cs.surfaceContainer)) {
                Column(Modifier.fillMaxSize().statusBarsPadding()) {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        if (showBack) FilledTonalIconButton(onClick = { onNavigate(SettingsPage.HOME) }) {
                            Icon(Icons.AutoMirrored.Rounded.ArrowBack, uiL("Back", "Назад"))
                        }
                        Text(names[tab], style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.ExtraBold)
                    }
                    if (tryOpen) {
                        LaunchedEffect(Unit) { withFrameNanos { }; runCatching { tryFocus.requestFocus() } }
                        PillField(
                            testText, { testText = it }, uiL("Try the keyboard here", "Проверьте клавиатуру здесь"), Icons.Rounded.Keyboard,
                            Modifier.padding(horizontal = 16.dp, vertical = 4.dp).focusRequester(tryFocus),
                            singleLine = false,
                            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences)
                        )
                    }
                    Box(Modifier.weight(1f)) {
                        groups.forEachIndexed { i, parts ->
                            if (visited[i]) key(i) {
                                // one part per frame, so the first visit does not stall
                                var built by remember { mutableIntStateOf(1) }
                                LaunchedEffect(Unit) { while (built < parts.size) { withFrameNanos { }; built++ } }
                                Column(
                                    Modifier.collapsedIf(i != tab).fillMaxSize().verticalScroll(scrolls[i]).padding(horizontal = 16.dp),
                                    verticalArrangement = Arrangement.spacedBy(20.dp)
                                ) {
                                    parts.take(built).forEachIndexed { n, p ->
                                        Column(
                                            Modifier.onPlaced { tops[p] = it.positionInParent().y.toInt() },
                                            verticalArrangement = Arrangement.spacedBy(14.dp)
                                        ) {
                                            PartTitle(p, n)
                                            MergedPart(p, settings, onNavigate)
                                        }
                                    }
                                    Spacer(Modifier.navigationBarsPadding().height(120.dp))
                                }
                            }
                        }
                    }
                }
                if (!system && !keyboardUp()) FloatingFrame(
                    PageTabsInfo(names.mapIndexed { i, n -> PageTab(n, icons[i], emptyList()) }, tab, emptyList()),
                    { onNavigate(MERGED[it].first()) }, Modifier.align(Alignment.BottomCenter), { tryOpen = !tryOpen }
                )
            }
        }
    }
}

/** A big heading with its own shape, so you always know where you are. */
@Composable
private fun PartTitle(page: SettingsPage, index: Int) {
    val (bg, fg) = vividColors(index)
    Row(
        Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Box(Modifier.size(48.dp).wavyBackground(rememberBlobSpec(index, true), bg), contentAlignment = Alignment.Center) {
            Icon(page.icon, null, Modifier.size(24.dp), tint = fg)
        }
        Text(tr(page.title), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.ExtraBold)
    }
}

@Composable
private fun MergedPart(page: SettingsPage, settings: KeyboardSettings, onNavigate: (SettingsPage) -> Unit) {
    when (page) {
        SettingsPage.THEMES -> { ThemesPage(settings, onNavigate); AutoThemesPage(settings) }
        SettingsPage.COLORS -> { PreviewDock(settings); ColorsPage(settings); EffectsTab(settings) }
        SettingsPage.ANIMATIONS -> { AnimLivePreview(settings, Modifier); AnimationsPage(settings) }
        SettingsPage.SIZE -> { PreviewDock(settings); KeyboardSizePage(settings); LayoutProfilesPage() }
        SettingsPage.KEYS -> KeysPage(settings, onNavigate)
        SettingsPage.LAYOUT -> LayoutEditorPage(settings)
        SettingsPage.TOOLBAR -> { ToolbarPage(settings); IconsPage(settings) }
        SettingsPage.FEEDBACK -> FeedbackPage(settings)
        SettingsPage.TYPING -> { TypingPage(settings, SettingsPage.TYPING); TypingStatsPage(settings) }
        SettingsPage.LANGUAGES -> { LanguagesPage(settings); MyWordsPage(settings) }
        SettingsPage.GESTURES -> TypingPage(settings, SettingsPage.GESTURES)
        SettingsPage.CLIPBOARD -> { TypingPage(settings, SettingsPage.CLIPBOARD); SnippetsSection(); PastingTypingSection() }
        SettingsPage.BACKUP -> BackupPage()
        SettingsPage.POWER -> PowerPage(settings)
        SettingsPage.MCP -> McpHubPage()
        else -> Unit
    }
}
