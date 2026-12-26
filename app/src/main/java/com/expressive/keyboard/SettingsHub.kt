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
        HubFamily(t("Themes & colors", "Темы и цвета", "Temas y colores"),
            t("Light or dark, background, effects", "Светлая и тёмная, фон, эффекты", "Claro u oscuro, fondo, efectos"),
            listOf(SettingsPage.THEMES, SettingsPage.COLORS),
            listOf(t("Themes", "Темы", "Temas"), t("Colors", "Цвета", "Colores"))),
        HubFamily(t("Size & keys", "Размер и клавиши", "Tamaño y teclas"),
            t("Height, floating mode, font, key places", "Высота, плавающий режим, шрифт, места клавиш", "Altura, modo flotante, fuente, posición"),
            listOf(SettingsPage.SIZE, SettingsPage.KEYS, SettingsPage.LAYOUT),
            listOf(t("Size", "Размер", "Tamaño"), t("Keys", "Клавиши", "Teclas"), t("Key places", "Места", "Posiciones"))),
        HubFamily(t("Animations", "Анимации", "Animaciones"),
            t("Key press, speed, panels", "Нажатие, скорость, панели", "Pulsación, velocidad, paneles"),
            listOf(SettingsPage.ANIMATIONS))
    )),
    HubSection("Ввод", listOf(
        HubFamily(t("Languages & words", "Языки и слова", "Idiomas y palabras"),
            t("Layouts, dictionaries, your words", "Раскладки, словари, свои слова", "Distribuciones, diccionarios, tus palabras"),
            listOf(SettingsPage.LANGUAGES)),
        HubFamily(t("Typing & gestures", "Набор и жесты", "Escritura y gestos"),
            t("Autocorrect, AI fix, swipe typing", "Автоисправление, ИИ, свайп-набор", "Autocorrector, IA, escritura deslizante"),
            listOf(SettingsPage.TYPING, SettingsPage.GESTURES),
            listOf(t("Typing", "Набор", "Escritura"), t("Gestures", "Жесты", "Gestos"))),
        HubFamily(t("Sound & vibration", "Звук и вибрация", "Sonido y vibración"),
            t("Key sounds and haptics", "Звуки и отклик клавиш", "Sonidos y respuesta táctil"),
            listOf(SettingsPage.FEEDBACK))
    )),
    HubSection("Инструменты", listOf(
        HubFamily(t("Toolbar & clipboard", "Панель и буфер", "Barra y portapapeles"),
            t("Buttons, emoji, icons, history", "Кнопки, эмодзи, иконки, история", "Botones, emoji, iconos, historial"),
            listOf(SettingsPage.TOOLBAR, SettingsPage.CLIPBOARD),
            listOf(t("Toolbar", "Панель", "Barra"), t("Clipboard", "Буфер", "Portapapeles"))),
        HubFamily(t("Plugins & mods", "Плагины и моды", "Plugins y mods"),
            t("Scripts, panels, games", "Скрипты, панели, игры", "Scripts, paneles, juegos"),
            listOf(SettingsPage.PLUGINS)),
        HubFamily(t("MCP", "MCP", "MCP"),
            t("Connect AI assistants", "Подключение ИИ-помощников", "Conecta asistentes de IA"),
            listOf(SettingsPage.MCP))
    )),
    HubSection("Приложение", listOf(
        HubFamily(t("Backup & battery", "Копия и батарея", "Copia y batería"),
            t("Export, reset, power saving", "Экспорт, сброс, энергосбережение", "Exportar, restablecer, ahorro"),
            listOf(SettingsPage.BACKUP, SettingsPage.POWER),
            listOf(t("Backup", "Копия", "Copia"), t("Battery", "Батарея", "Batería"))),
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
    val (bg, fg) = blobColors(index)
    Row(
        modifier.fillMaxWidth().clip(shape)
            .background(if (selected) cs.secondaryContainer else glassSurface(cs.surfaceBright))
            .then(if (outline != Color.Unspecified) Modifier.border(BorderStroke(1.5.dp, outline), shape) else Modifier)
            .clickable(interactionSource = source, indication = LocalIndication.current, onClick = onClick)
            .heightIn(min = 76.dp).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Box(Modifier.size(48.dp).wavyBackground(blob, bg), contentAlignment = Alignment.Center) {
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
