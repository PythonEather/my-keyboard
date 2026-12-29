package com.expressive.keyboard

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import kotlin.math.roundToInt

// Страницы «Новое» и «Энергосбережение».

/** Размер клавиатуры в альбомной: и в «Клавишах», и в «Новом». */
@Composable
internal fun LandscapeScaleItem(settings: KeyboardSettings) {
    val context = LocalContext.current
    SliderItem(
        icon = Icons.Rounded.ScreenRotation, title = "Размер клавиатуры в альбомной",
        value = settings.landscapeScale, range = 0.7f..1.8f,
        format = { "${(it * 100).roundToInt()}%" },
        onCommit = { v -> KeyboardPrefs.edit(context) { putFloat("landscape_scale", v) } }
    )
}

@Composable
private fun EcoWhenItem(settings: KeyboardSettings) {
    val context = LocalContext.current
    LaunchedEffect(Unit) { PowerState.update(context) }
    val on = when (settings.ecoWhen) {
        "ALWAYS" -> true
        "NEVER" -> false
        else -> PowerState.saver
    }
    ChoiceItem(
        Icons.Rounded.BatterySaver, "Когда включать", if (on) "Сейчас включено" else "Сейчас выключено",
        listOf("SYSTEM" to "Вместе с системой", "ALWAYS" to "Всегда", "NEVER" to "Никогда"), settings.ecoWhen
    ) { v -> KeyboardPrefs.edit(context) { putString("eco_when", v) } }
}

@Composable
private fun SimpleModeSection() {
    val context = LocalContext.current
    var on by remember { mutableStateOf(KeyboardPrefs.prefs(context).getBoolean(SimpleMode.ON, false)) }
    var material by remember { mutableStateOf(KeyboardPrefs.prefs(context).getBoolean(SimpleMode.MATERIAL, false)) }
    var apps by remember { mutableStateOf(SimpleMode.apps(context)) }
    var picking by remember { mutableStateOf(false) }
    fun save(next: Set<String>) {
        apps = next
        KeyboardPrefs.edit(context) { putString(SimpleMode.APPS, next.joinToString(",")) }
    }
    SettingsSection("Simple mode for games") {
        ToggleItem(
            Icons.Rounded.SportsEsports, "Simple mode",
            "In landscape, in the apps you choose: no theme, animations, effects or plugin scripts. Suggestions, autocorrect and clipboard stay on", on
        ) { v ->
            on = v
            KeyboardPrefs.edit(context) { putBoolean(SimpleMode.ON, v) }
        }
        if (on) {
            ToggleItem(Icons.Rounded.Palette, "Material You colours", "Use the system colours instead of your own while simple mode is on", material) { v ->
                material = v
                KeyboardPrefs.edit(context) { putBoolean(SimpleMode.MATERIAL, v) }
            }
            for (pkg in apps.sorted()) {
                ActionItem(Icons.Rounded.Apps, appLabel(context, pkg), "Tap to remove", onClick = { save(apps - pkg) })
            }
            ActionItem(Icons.Rounded.Add, "Add an app or game", null, onClick = { picking = true })
        }
    }
    if (picking) AppPickerDialog(onDismiss = { picking = false }) { pkg ->
        picking = false
        save(apps + pkg)
    }
}

@Composable
internal fun PowerPage(settings: KeyboardSettings) {
    val context = LocalContext.current
    fun set(key: String, v: Boolean) = KeyboardPrefs.edit(context) { putBoolean(key, v) }
    SettingsSection(null) { EcoWhenItem(settings) }
    SimpleModeSection()
    SettingsSection("Что выключается") {
        ToggleItem(Icons.Rounded.BlurOn, "Размытие и жидкое стекло", "Заметнее всего на заряде: размытие приложения и линзы на клавишах", settings.ecoBlur) { set("eco_blur", it) }
        ToggleItem(Icons.Rounded.Animation, "Анимация нажатия клавиш", null, settings.ecoPress) { set("eco_press", it) }
        ToggleItem(Icons.Rounded.Animation, "Анимация панелей", null, settings.ecoPanels) { set("eco_panels", it) }
        ToggleItem(Icons.Rounded.Gesture, "След при свайп-наборе", null, settings.ecoTrail) { set("eco_trail", it) }
        ToggleItem(Icons.Rounded.TouchApp, "Всплывающая буква при нажатии", null, settings.ecoPreview) { set("eco_preview", it) }
        ToggleItem(Icons.Rounded.Vibration, "Вибрация", null, settings.ecoHaptics) { set("eco_haptics", it) }
        ToggleItem(Icons.Rounded.VolumeUp, "Звук нажатия клавиш", null, settings.ecoSound) { set("eco_sound", it) }
        ToggleItem(Icons.Rounded.Spellcheck, "Подсказки слов", null, settings.ecoSuggestions) { set("eco_suggestions", it) }
    }
}
