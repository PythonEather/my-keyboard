@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.expressive.keyboard

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

internal class HubText(private val en: String, private val ru: String, private val es: String) {
    val text: String get() = when (I18n.lang) { "ru" -> ru; "es" -> es; else -> en }
}

/** One row of the main menu. Its pages share a switcher at the top of each of them. */
internal class HubFamily(val title: HubText, val hint: HubText, val pages: List<SettingsPage>, val tabs: List<HubText> = emptyList())

internal class HubSection(val title: String, val families: List<HubFamily>)

private fun t(en: String, ru: String, es: String) = HubText(en, ru, es)

internal val HUB: List<HubSection> = listOf(
    HubSection("Внешний вид", listOf(
        HubFamily(t("Look", "Вид", "Aspecto"),
            t("Themes, colors, animations", "Темы, цвета, анимации", "Temas, colores, animaciones"),
            listOf(SettingsPage.THEMES, SettingsPage.COLORS, SettingsPage.ANIMATIONS),
            listOf(t("Themes", "Темы", "Temas"), t("Colors", "Цвета", "Colores"), t("Motion", "Анимации", "Animación"))),
        HubFamily(t("Keyboard", "Клавиатура", "Teclado"),
            t("Size, keys, key places", "Размер, клавиши, места", "Tamaño, teclas, posiciones"),
            listOf(SettingsPage.SIZE, SettingsPage.KEYS, SettingsPage.LAYOUT),
            listOf(t("Size", "Размер", "Tamaño"), t("Keys", "Клавиши", "Teclas"), t("Places", "Места", "Posiciones")))
    )),
    HubSection("Ввод", listOf(
        HubFamily(t("Typing", "Набор", "Escritura"),
            t("Languages, autocorrect, swipe", "Языки, исправление, свайп", "Idiomas, corrector, deslizar"),
            listOf(SettingsPage.TYPING, SettingsPage.LANGUAGES, SettingsPage.GESTURES),
            listOf(t("Fixes", "Правка", "Corrector"), t("Languages", "Языки", "Idiomas"), t("Gestures", "Жесты", "Gestos")))
    )),
    HubSection("Инструменты", listOf(
        HubFamily(t("Tools", "Инструменты", "Herramientas"),
            t("Toolbar, clipboard, sound", "Панель, буфер, звук", "Barra, portapapeles, sonido"),
            listOf(SettingsPage.TOOLBAR, SettingsPage.CLIPBOARD, SettingsPage.FEEDBACK),
            listOf(t("Toolbar", "Панель", "Barra"), t("Clipboard", "Буфер", "Copiado"), t("Sound", "Звук", "Sonido"))),
        HubFamily(t("Plugins & mods", "Плагины и моды", "Plugins y mods"),
            t("Scripts, panels, games", "Скрипты, панели, игры", "Scripts, paneles, juegos"),
            listOf(SettingsPage.PLUGINS))
    )),
    HubSection("Приложение", listOf(
        HubFamily(t("System", "Система", "Sistema"),
            t("Backup, battery, AI connect", "Копия, батарея, ИИ", "Copia, batería, IA"),
            listOf(SettingsPage.BACKUP, SettingsPage.POWER, SettingsPage.MCP),
            listOf(t("Backup", "Копия", "Copia"), t("Battery", "Батарея", "Batería"), t("MCP", "MCP", "MCP"))),
        HubFamily(t("Diagnostics", "Диагностика", "Diagnóstico"),
            t("Timings, memory, logs", "Замеры, память, журналы", "Tiempos, memoria, registros"),
            listOf(SettingsPage.DIAGNOSTICS)),
        HubFamily(t("About", "О приложении", "Acerca de"),
            t("Version and updates", "Версия и обновления", "Versión y actualizaciones"),
            listOf(SettingsPage.ABOUT))
    ))
)

/** The family with a switcher that [page] belongs to, or null. */
internal fun hubFamilyOf(page: SettingsPage): HubFamily? =
    HUB.firstNotNullOfOrNull { s -> s.families.firstOrNull { it.tabs.isNotEmpty() && page in it.pages } }

internal fun isHubForward(from: SettingsPage, to: SettingsPage): Boolean {
    val f = hubFamilyOf(from) ?: return false
    return to in f.pages && f.pages.indexOf(to) > f.pages.indexOf(from)
}

/** Connected button group that moves between the pages of one family. */
@Composable
internal fun HubSwitcher(page: SettingsPage, family: HubFamily, onNavigate: (SettingsPage) -> Unit) {
    val cs = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        family.pages.forEachIndexed { i, p ->
            val on = p == page
            val spec = spring<Dp>(dampingRatio = 0.65f, stiffness = 700f)
            val start by animateDpAsState(if (on || i == 0) 24.dp else 8.dp, spec, label = "hubStart")
            val end by animateDpAsState(if (on || i == family.pages.lastIndex) 24.dp else 8.dp, spec, label = "hubEnd")
            val bg by animateColorAsState(if (on) cs.primary else cs.surfaceContainerHighest, label = "hubBg")
            Box(
                Modifier.weight(1f).heightIn(min = 48.dp)
                    .clip(RoundedCornerShape(topStart = start, bottomStart = start, topEnd = end, bottomEnd = end))
                    .background(bg)
                    .selectable(selected = on, role = Role.Tab) { if (!on) onNavigate(p) }
                    .padding(horizontal = 8.dp, vertical = 8.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    family.tabs[i].text, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold,
                    color = if (on) cs.onPrimary else cs.onSurface, textAlign = TextAlign.Center,
                    maxLines = 2, overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

/** One row of a connected group: big outer corners, small inner ones, rounder while pressed. */
@Composable
internal fun HubRow(
    family: HubFamily, target: SettingsPage, first: Boolean, last: Boolean, index: Int,
    expressive: Boolean, selected: Boolean, modifier: Modifier, onClick: () -> Unit
) {
    val cs = MaterialTheme.colorScheme
    val source = remember { MutableInteractionSource() }
    val pressed = source.collectIsPressedAsState()
    val spec = spring<Dp>(dampingRatio = 0.65f, stiffness = 700f)
    val top by animateDpAsState(if (pressed.value || first) 28.dp else 8.dp, spec, label = "hubTop")
    val bottom by animateDpAsState(if (pressed.value || last) 28.dp else 8.dp, spec, label = "hubBottom")
    val shape = RoundedCornerShape(topStart = top, topEnd = top, bottomStart = bottom, bottomEnd = bottom)
    val outline = rememberMenuOutline()
    val blob = rememberBlobSpec(index, expressive)
    val (bg, fg) = vividColors(index)
    Row(
        modifier.fillMaxWidth().clip(shape)
            .background(if (selected) cs.secondaryContainer else glassSurface(cs.surfaceBright))
            .then(if (outline != Color.Unspecified) Modifier.border(BorderStroke(1.5.dp, outline), shape) else Modifier)
            .clickable(interactionSource = source, indication = LocalIndication.current, onClick = onClick)
            .heightIn(min = 88.dp).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Box(Modifier.size(56.dp).wavyBackground(blob, bg), contentAlignment = Alignment.Center) {
            MotionIcon(target.icon, fg, target.motion(), Modifier.size(24.dp), id = index, active = { pressed.value })
        }
        Column(Modifier.weight(1f)) {
            val main = if (selected) cs.onSecondaryContainer else cs.onSurface
            Text(family.title.text, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = main)
            Text(family.hint.text, style = MaterialTheme.typography.bodyMedium, color = main.copy(alpha = 0.75f))
        }
        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = cs.onSurfaceVariant)
    }
}
