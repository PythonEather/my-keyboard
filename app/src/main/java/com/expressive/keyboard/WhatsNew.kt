package com.expressive.keyboard

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

private class NewItem(val icon: ImageVector, val title: String, val body: String, val page: SettingsPage?)

// 12.2.1 beta 48: What's new as big playful cards. A tap on a card opens the place where the feature lives.
@Composable
internal fun WhatsNewPage(onNavigate: (SettingsPage) -> Unit) {
    val items = listOf(
        NewItem(Icons.Rounded.OpenWith, uiL("Edit on the real keyboard", "Правка прямо на клавиатуре"),
            uiL("Move and resize keys and toolbar buttons right where you type.", "Двигайте и меняйте размер клавиш и кнопок там, где печатаете."), SettingsPage.TOOLBAR),
        NewItem(Icons.Rounded.SmartButton, uiL("New toolbar buttons", "Новые кнопки панели"),
            uiL("Voice typing, undo, redo and resize.", "Голосовой ввод, отмена, повтор и размер."), SettingsPage.TOOLBAR),
        NewItem(Icons.Rounded.Keyboard, uiL("Popups and button stack", "Всплывающие буквы и стопка кнопок"),
            uiL("30 moving long-press popup styles, plus a second button on the top bar.", "30 подвижных стилей всплывающей буквы и вторая кнопка на верхней панели."), SettingsPage.KEYS),
        NewItem(Icons.Rounded.AutoAwesome, uiL("Soft light glass", "Стекло с мягким светом"),
            uiL("Keys pick up the colours behind them.", "Клавиши подхватывают цвета позади них."), SettingsPage.THEMES),
        NewItem(Icons.Rounded.BlurOn, uiL("Video blur and frosted keys", "Размытие видео и матовые клавиши"),
            uiL("Real time blur over your video wallpaper.", "Размытие видеообоев в реальном времени."), SettingsPage.COLORS),
        NewItem(Icons.Rounded.Palette, uiL("Material You on Android 8-11", "Material You на Android 8-11"),
            uiL("Wallpaper colours, new palette styles, or Classic colours.", "Цвета обоев, новые палитры или классические цвета."), SettingsPage.COLORS),
        NewItem(Icons.Rounded.Gesture, uiL("Smarter swipe typing", "Умнее свайп-набор"),
            uiL("A neural net now puts the found words in order.", "Найденные слова теперь упорядочивает нейросеть."), SettingsPage.GESTURES),
        NewItem(Icons.Rounded.Mic, uiL("New voice look", "Новый вид голосового ввода"),
            uiL("A glass bar with soft lights. Your keyboard stays on screen.", "Стеклянная полоса с мягким светом. Клавиатура остаётся на экране."), null)
    )
    val context = androidx.compose.ui.platform.LocalContext.current
    remember { NewDots.load(context) }
    val clock = rememberPageIntro(true)
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        NewHero(Modifier.introReveal(clock, 0))
        items.forEachIndexed { n, item ->
            NewCard(item, n, Modifier.introReveal(clock, n + 1)) { item.page?.let(onNavigate) }
        }
    }
}

@Composable
private fun NewHero(modifier: Modifier) {
    val cs = MaterialTheme.colorScheme
    val spec = rememberBlobSpec(2, true)
    val spin = remember { Animatable(-180f) }
    var taps by remember { mutableStateOf(0) }
    LaunchedEffect(taps) { spin.animateTo(taps * 360f, spring(dampingRatio = 0.55f, stiffness = 60f)) }
    ExpressivePress(cs.primary, 40.dp, 24.dp, modifier.fillMaxWidth(), { taps++ }) { rot ->
        Row(Modifier.fillMaxWidth().padding(22.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(BuildConfig.VERSION_NAME.substringBefore('-'), style = MaterialTheme.typography.labelLarge, color = cs.onPrimary)
                Text(uiL("Keyboard glow-up", "Клавиатура похорошела"), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.ExtraBold, color = cs.onPrimary)
                Text(uiL("Tap a card to try it", "Нажмите карточку, чтобы попробовать"), style = MaterialTheme.typography.bodyMedium, color = cs.onPrimary)
            }
            Box(Modifier.size(72.dp).wavyBackground(spec, cs.onPrimary) { spin.value + rot() }, contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.NewReleases, null, Modifier.size(34.dp), tint = cs.primary)
            }
        }
    }
}

@Composable
private fun NewCard(item: NewItem, index: Int, modifier: Modifier, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val spec = rememberBlobSpec(index, true)
    val (bg, fg) = blobColors(index)
    ExpressivePress(glassSurface(cs.surfaceBright), 32.dp, 18.dp, modifier.fillMaxWidth(), onClick, outline = rememberMenuOutline()) { rot ->
        Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Box(Modifier.size(52.dp).wavyBackground(spec, bg, rot), contentAlignment = Alignment.Center) {
                Icon(item.icon, null, Modifier.size(26.dp), tint = fg)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                if (item.page != null && NewDots.has(item.page)) {
                    Text(
                        uiL("NEW", "НОВОЕ"),
                        Modifier.clip(CircleShape).background(cs.error).padding(horizontal = 8.dp, vertical = 1.dp),
                        style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.ExtraBold, color = cs.onError
                    )
                }
                Text(item.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = cs.onSurface)
                Text(item.body, style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant)
            }
            if (item.page != null) Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = cs.onSurfaceVariant)
        }
    }
}
