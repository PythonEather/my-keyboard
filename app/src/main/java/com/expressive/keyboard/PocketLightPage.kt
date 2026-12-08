package com.expressive.keyboard

import android.provider.Settings
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * 12.1.0 beta 33: the "PocketLight coming soon" page, opened from the PocketLight button on Plugins and mods. Pure AMOLED black, glowing white
 * orbs that drift behind the logo (drawn in the draw phase only, so the page does not recompose while they move), and a full description of
 * what PocketLight is: a game engine that runs inside the keyboard and does not compile an APK.
 */
private val PL_BLUE = Color(0xFF8CB4F0)
private val PL_BLUE_BG = Color(0xFF0E1A2B)
private val PL_CARD = Color(0xFF0F0F12)
private val PL_BORDER = Color(0xFF26262B)
private val PL_MUTED = Color(0xFFA1A1AA)

private class PlOrb(val x: Float, val y: Float, val radiusDp: Float, val phase: Float)

private val PL_ORBS = listOf(
    PlOrb(0.10f, 0.18f, 34f, 0.00f), PlOrb(0.24f, 0.72f, 22f, 0.15f), PlOrb(0.78f, 0.14f, 30f, 0.30f),
    PlOrb(0.90f, 0.62f, 42f, 0.45f), PlOrb(0.52f, 0.06f, 16f, 0.60f), PlOrb(0.14f, 0.46f, 14f, 0.75f),
    PlOrb(0.68f, 0.86f, 20f, 0.90f), PlOrb(0.40f, 0.92f, 28f, 0.35f), PlOrb(0.94f, 0.30f, 16f, 0.55f)
)

private class PlCard(val title: String, val body: String)
private class PlGroup(val label: String, val cards: List<PlCard>)

@Composable
internal fun PocketLightPage(onClose: () -> Unit, onOpenStudio: () -> Unit) {
    Dialog(
        onDismissRequest = onClose,
        properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnBackPress = true, dismissOnClickOutside = false, decorFitsSystemWindows = false)
    ) {
        // the page is black in every theme: light status bar icons would vanish on it
        val dialogView = LocalView.current
        SideEffect {
            val w = (dialogView.parent as? DialogWindowProvider)?.window
            if (w != null) {
                val c = WindowCompat.getInsetsController(w, dialogView)
                c.isAppearanceLightStatusBars = false
                c.isAppearanceLightNavigationBars = false
            }
        }
        Surface(Modifier.fillMaxSize(), color = Color.Black) {
            Column(Modifier.fillMaxSize().systemBarsPadding()) {
                IconButton(
                    onClick = onClose,
                    modifier = Modifier.padding(start = 12.dp, top = 8.dp).size(44.dp).background(PL_CARD, CircleShape).border(1.dp, PL_BORDER, CircleShape)
                ) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, uiL("Back", "Назад"), tint = Color.White)
                }
                PocketLightBody(onClose, onOpenStudio, Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun PocketLightBody(onClose: () -> Unit, onOpenStudio: () -> Unit, modifier: Modifier) {
    val steps = listOf(
        uiL("Write the game in Lua or in JavaScript (QuickJS).", "Напишите игру на Lua или на JavaScript (QuickJS)."),
        uiL("Put 3D models (.glb), GLSL shaders and sounds into the plugin zip as separate files.", "Положите 3D-модели (.glb), GLSL-шейдеры и звуки в zip плагина отдельными файлами."),
        uiL("Build and update it in Plugin Studio. No compiling, no APK, no export.", "Соберите и обновляйте её в Plugin Studio. Без компиляции, без APK, без экспорта."),
        uiL("Open it from Plugins and mods. It starts full screen in its own game screen.", "Откройте её в «Плагины и моды». Она запускается на весь экран в собственном игровом экране.")
    )
    val groups = listOf(
        PlGroup(
            uiL("3D GRAPHICS", "3D-ГРАФИКА"), listOf(
                PlCard(uiL("3D scene", "3D-сцена"), uiL("Meshes, models and cameras in a real 3D world. Many copies of one object are drawn together in a single instanced draw, so crowds and forests stay cheap.", "Меши, модели и камеры в настоящем 3D-мире. Много копий одного объекта рисуются вместе одним инстансным вызовом, поэтому толпы и леса обходятся дёшево.")),
                PlCard(uiL("Light and shadow", "Свет и тень"), uiL("Up to 4 lights, plus sun shadows with a fast single-read mode for weak phones.", "До 4 источников света и тени от солнца с быстрым режимом (одно чтение) для слабых телефонов.")),
                PlCard(uiL("Models and animation", "Модели и анимация"), uiL(".glb models with skeleton animation for characters, plus your own GLSL shader layers.", "Модели .glb со скелетной анимацией для персонажей и собственные слои GLSL-шейдеров.")),
                PlCard(uiL("HUD and overlay", "HUD и оверлей"), uiL("Menus, health bars and text drawn on top of the world by the engine.", "Меню, полоски здоровья и текст поверх мира рисует сам движок."))
            )
        ),
        PlGroup(
            uiL("SPEED ON CHEAP PHONES", "СКОРОСТЬ НА ДЕШЁВЫХ ТЕЛЕФОНАХ"), listOf(
                PlCard(uiL("Adaptive resolution", "Адаптивное разрешение"), uiL("The engine lowers the picture size when frames run slow and raises it again when they recover.", "Движок уменьшает размер картинки, когда кадры идут медленно, и снова увеличивает, когда всё восстановилось.")),
                PlCard(uiL("Sharp upscaling", "Чёткое растягивание"), uiL("A smaller picture is stretched to the screen with sharpening, so it stays clear.", "Меньшая картинка растягивается на экран с повышением резкости и остаётся чёткой.")),
                PlCard(uiL("Own game screen", "Свой игровой экран"), uiL("A heavy game runs in its own full-screen screen, not inside the keyboard, so the keyboard stays light.", "Тяжёлая игра работает в собственном полноэкранном экране, а не внутри клавиатуры, поэтому клавиатура остаётся лёгкой.")),
                PlCard(uiL("Landscape on any phone", "Ландшафт на любом телефоне"), uiL("The screen stays upright while the picture is turned in the last drawing step, with controls and touch mapped to match.", "Экран остаётся вертикальным, а картинка поворачивается на последнем шаге рисования; управление и касания пересчитываются."))
            )
        ),
        PlGroup(
            uiL("GAME LOGIC", "ЛОГИКА ИГРЫ"), listOf(
                PlCard(uiL("Two languages", "Два языка"), uiL("Lua and QuickJS (JavaScript). Both talk to the same engine functions.", "Lua и QuickJS (JavaScript). Оба обращаются к одним и тем же функциям движка.")),
                PlCard(uiL("Timers and frames", "Таймеры и кадры"), uiL("Run code every frame or on timers. Scripts call the engine for scene, overlay, audio and physics.", "Код выполняется каждый кадр или по таймерам. Скрипты вызывают движок для сцены, оверлея, звука и физики.")),
                PlCard(uiL("Physics", "Физика"), uiL("Built-in physics worlds that the game creates and steps. A world is prepared ahead of time so games start without waiting.", "Встроенные физические миры, которые игра создаёт и просчитывает. Мир готовится заранее, поэтому игры стартуют без ожидания.")),
                PlCard(uiL("Audio", "Звук"), uiL("Built-in sound effects and music, played by the engine.", "Встроенные звуковые эффекты и музыка, их воспроизводит движок."))
            )
        ),
        PlGroup(
            uiL("TOOLS", "ИНСТРУМЕНТЫ"), listOf(
                PlCard(uiL("Plugin Studio", "Plugin Studio"), uiL("Zip plugins with Build plugin and Update plugin. Maps, entities and models stay as separate files.", "Zip-плагины с кнопками Build plugin и Update plugin. Карты, сущности и модели остаются отдельными файлами.")),
                PlCard(uiL("Built-in profiler", "Встроенный профайлер"), uiL("Diagnostics shows slow frames and their cause, time per script function, engine call times and graphics timings, so you can find what makes a game slow.", "Диагностика показывает медленные кадры и их причину, время по функциям скрипта, время вызовов движка и графики, чтобы найти, что тормозит игру."))
            )
        )
    )
    Column(
        modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        PocketLightHero()
        Text(
            uiL("A game engine inside your keyboard", "Игровой движок внутри клавиатуры"),
            color = Color.White, fontSize = 30.sp, lineHeight = 34.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth()
        )
        Text(
            uiL(
                "PocketLight is a game engine for low-poly 3D games, built into Expressive Keyboard Pro and made to run well even on cheap phones. It does what an engine does: draws the 3D world, runs the game logic, simulates physics, plays sound and handles touch. The one thing it does not do is compile an APK.",
                "PocketLight — игровой движок для low-poly 3D-игр, встроенный в Expressive Keyboard Pro и рассчитанный на работу даже на дешёвых телефонах. Он делает всё, что делает движок: рисует 3D-мир, исполняет логику игры, считает физику, играет звук и обрабатывает касания. Единственное, чего он не делает, — не собирает APK."
            ),
            color = PL_MUTED, fontSize = 15.sp, lineHeight = 23.sp, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth()
        )
        PlLabel(uiL("WHAT IT IS, AND WHAT IT IS NOT", "ЧТО ЭТО И ЧЕМ ОНО НЕ ЯВЛЯЕТСЯ"))
        PlInfo(
            PlCard(
                uiL("A real-time 3D engine", "3D-движок реального времени"),
                uiL("Scene, lights, shadows, models, physics, audio, HUD and tools, tuned for low-end hardware.", "Сцена, свет, тени, модели, физика, звук, HUD и инструменты, настроенные для слабого железа.")
            )
        )
        PlInfo(
            PlCard(
                uiL("Not an APK builder", "Не сборщик APK"),
                uiL("You never compile or export an app. A game is a plugin (a zip) that the engine loads and runs, so you install a game the same way you install a plugin.", "Приложение не нужно компилировать или экспортировать. Игра — это плагин (zip), который движок загружает и запускает, поэтому игру ставят так же, как плагин.")
            )
        )
        PlLabel(uiL("HOW A GAME IS MADE", "КАК ДЕЛАЕТСЯ ИГРА"))
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(PL_CARD).border(1.dp, PL_BORDER, RoundedCornerShape(24.dp)).padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            steps.forEachIndexed { i, t ->
                Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.Top) {
                    Box(Modifier.size(32.dp).border(1.dp, PL_BLUE, CircleShape), contentAlignment = Alignment.Center) {
                        Text("${i + 1}", color = PL_BLUE, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    }
                    Text(t, color = Color.White, fontSize = 15.sp, lineHeight = 22.sp, modifier = Modifier.weight(1f).padding(top = 4.dp))
                }
            }
        }
        groups.forEach { g ->
            PlLabel(g.label)
            g.cards.forEach { PlInfo(it) }
        }
        PlLabel(uiL("STATUS", "СТАТУС"))
        PlInfo(
            PlCard(
                uiL("In development", "В разработке"),
                uiL("Early parts of PocketLight are already in the beta builds. This page is where PocketLight will open once it is ready.", "Первые части PocketLight уже есть в бета-сборках. Здесь будет открываться PocketLight, когда он будет готов.")
            )
        )
        // 12.1.0 beta 47: Plugin Studio from PocketLight, in landscape, behind an alpha warning (PluginsPage shows the warning)
        Button(
            onClick = onOpenStudio,
            modifier = Modifier.fillMaxWidth().height(52.dp),
            shape = RoundedCornerShape(26.dp),
            colors = ButtonDefaults.buttonColors(containerColor = PL_BLUE, contentColor = Color.Black)
        ) {
            Text(uiL("Open Studio (alpha)", "Открыть Studio (альфа)"), fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
        }
        OutlinedButton(
            onClick = onClose,
            modifier = Modifier.fillMaxWidth().height(52.dp),
            shape = RoundedCornerShape(26.dp),
            border = BorderStroke(1.dp, PL_BLUE),
            colors = ButtonDefaults.outlinedButtonColors(contentColor = PL_BLUE)
        ) {
            Text(uiL("Back to Plugins and mods", "Назад к плагинам и модам"), fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
        }
        Spacer(Modifier.height(16.dp))
    }
}

/** The logo with the coming soon chip, over glowing white orbs that drift slowly. The orbs are read in the draw phase only. */
@Composable
private fun PocketLightHero() {
    val context = LocalContext.current
    // animations turned off in the system settings: the orbs stand still
    val still = remember { runCatching { Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f }.getOrDefault(false) }
    val t = rememberInfiniteTransition(label = "plOrbs").animateFloat(
        initialValue = 0f, targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(16000, easing = LinearEasing), RepeatMode.Restart), label = "plOrbT"
    )
    Box(Modifier.fillMaxWidth().height(300.dp).clipToBounds(), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val tt = if (still) 0.3f else t.value
            PL_ORBS.forEach { o ->
                val a = (tt + o.phase) * 2f * PI.toFloat()
                val cx = size.width * o.x + cos(a) * 12.dp.toPx()
                val cy = size.height * o.y + sin(a) * 26.dp.toPx()
                val pulse = 0.55f + 0.45f * sin(a * 2f)
                val r = o.radiusDp.dp.toPx()
                drawCircle(
                    brush = Brush.radialGradient(
                        listOf(Color.White.copy(alpha = 0.95f * pulse), Color.White.copy(alpha = 0.35f * pulse), Color.Transparent),
                        center = Offset(cx, cy), radius = r
                    ),
                    radius = r, center = Offset(cx, cy)
                )
            }
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Image(
                painterResource(R.drawable.pocketlight_logo), "PocketLight",
                modifier = Modifier.width(210.dp), contentScale = ContentScale.FillWidth
            )
            Row(
                Modifier.clip(RoundedCornerShape(18.dp)).background(PL_BLUE_BG).border(1.dp, PL_BLUE, RoundedCornerShape(18.dp)).padding(horizontal = 14.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box(Modifier.size(8.dp).background(PL_BLUE, CircleShape))
                Text(uiL("COMING SOON", "СКОРО"), color = PL_BLUE, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.5.sp)
            }
        }
    }
}

@Composable
private fun PlLabel(text: String) {
    Text(text, color = PL_BLUE, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.8.sp, modifier = Modifier.padding(top = 6.dp))
}

@Composable
private fun PlInfo(card: PlCard) {
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(PL_CARD).border(1.dp, PL_BORDER, RoundedCornerShape(24.dp)).padding(horizontal = 18.dp, vertical = 16.dp)
    ) {
        Text(card.title, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
        Text(card.body, color = PL_MUTED, fontSize = 14.sp, lineHeight = 21.sp, modifier = Modifier.padding(top = 6.dp))
    }
}

/**
 * 12.1.0 beta 47: keeps the screen in landscape while this is in the composition and puts the old direction back when it leaves. Used for
 * Plugin Studio opened from PocketLight. MainActivity handles the turn itself (configChanges), so the open Studio is not rebuilt by it.
 */
@Composable
internal fun LandscapeWhileOpen() {
    val context = LocalContext.current
    DisposableEffect(Unit) {
        var c: android.content.Context? = context
        while (c is android.content.ContextWrapper && c !is android.app.Activity) c = c.baseContext
        val act = c as? android.app.Activity
        val before = act?.requestedOrientation
        act?.requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        onDispose { if (act != null && before != null) act.requestedOrientation = before }
    }
}
