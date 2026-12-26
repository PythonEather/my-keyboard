package com.expressive.keyboard

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.SwitchDefaults
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector

/*
 * 12.1.0 beta 70, PocketLight MCP: the MCP page (PocketLight start screen, sidebar item "AI (MCP)").
 *
 * The switch starts OFF. While it is on, the app listens on 127.0.0.1 and an AI assistant on this phone can call the read-only tools with the
 * link. Copy link and Copy token put the secret on the clipboard (the page itself only shows the link with the token hidden); New token
 * kills the old link at once. The console shows every call with its result, and Copy console copies all of it.
 */
/* 12.2.1 beta 24: Material 3 Expressive look. Colors come from the app theme, so the page follows light, dark and Material You. */
private val MCP_BLUE: Color @Composable get() = MaterialTheme.colorScheme.tertiary
private val MCP_MUTED: Color @Composable get() = MaterialTheme.colorScheme.onSurfaceVariant
private val MCP_BAD: Color @Composable get() = MaterialTheme.colorScheme.error
private val MCP_OK: Color @Composable get() = MaterialTheme.colorScheme.primary

@Composable
private fun McpCard(content: @Composable ColumnScope.() -> Unit) {
    Surface(shape = RoundedCornerShape(28.dp), color = MaterialTheme.colorScheme.surfaceContainerLow, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp), content = content)
    }
}

@Composable
private fun McpHead(icon: ImageVector, title: String, about: String?, aboutColor: Color = MCP_MUTED, trailing: (@Composable () -> Unit)? = null) {
    val cs = MaterialTheme.colorScheme
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(Modifier.size(46.dp).clip(RoundedCornerShape(16.dp)).background(cs.primaryContainer), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = cs.onPrimaryContainer)
        }
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            if (about != null) Text(about, style = MaterialTheme.typography.bodySmall, color = aboutColor)
        }
        if (trailing != null) trailing()
    }
}

/** One switch row. The card turns to the container color while it is on, with a spring. */
@Composable
private fun McpSwitchRow(icon: ImageVector, title: String, about: String, checked: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    val cs = MaterialTheme.colorScheme
    val back by animateColorAsState(if (checked) cs.secondaryContainer else cs.surfaceContainerHigh, spring(stiffness = 500f), label = "mcpRow")
    val corner by animateDpAsState(if (checked) 32.dp else 20.dp, spring(dampingRatio = 0.55f, stiffness = 500f), label = "mcpCorner")
    Surface(shape = RoundedCornerShape(corner), color = back, modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Icon(icon, null)
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                Text(about, style = MaterialTheme.typography.bodySmall, color = MCP_MUTED)
            }
            Switch(
                checked = checked, enabled = enabled, onCheckedChange = onChange,
                thumbContent = if (checked) { { Icon(Icons.Rounded.Check, null, Modifier.size(SwitchDefaults.IconSize)) } } else null
            )
        }
    }
}

private fun copyText(context: Context, label: String, text: String) {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
    cm?.setPrimaryClip(ClipData.newPlainText(label, text))
}

@Composable
internal fun McpPanel(logs: Boolean) {
    val context = LocalContext.current
    var tick by remember { mutableIntStateOf(0) }
    var askNewToken by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(1000)
            tick++
        }
    }
    val on = McpRuntime.on
    val token = McpRuntime.token(context)
    val shownLink = "http://127.0.0.1:${if (McpRuntime.port > 0) McpRuntime.port else McpServer.DEFAULT_PORT}/" + "•".repeat(8) + "/mcp"
    val lines = remember(tick, McpRuntime.console.revision) { McpRuntime.console.snapshot() }

    Column(
        Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (!logs) {
        McpCard {
            McpHead(
                Icons.Rounded.Dns, uiL("MCP server", "MCP-сервер"),
                if (on) uiL("On · ${McpRuntime.address}:${McpRuntime.port} · this phone only", "Включён · ${McpRuntime.address}:${McpRuntime.port} · только этот телефон") else uiL("Off", "Выключен"),
                if (on) MCP_OK else MCP_MUTED
            ) {
                Switch(
                    checked = on, onCheckedChange = { McpRuntime.setOn(context, it) },
                    thumbContent = if (on) { { Icon(Icons.Rounded.Check, null, Modifier.size(SwitchDefaults.IconSize)) } } else null
                )
            }
            Text(
                uiL(
                    "While this is on, an AI app with a link can read your projects and themes. It can change them only while Write is on. Anyone with the link has the same access, so keep it private.",
                    "Пока это включено, ИИ-приложение со ссылкой может читать ваши проекты и темы. Изменять их можно, только когда включена запись. У кого есть ссылка, у того тот же доступ."
                ),
                style = MaterialTheme.typography.bodySmall, color = MCP_MUTED
            )
            var askWrite by remember { mutableStateOf(false) }
            McpSwitchRow(
                Icons.Rounded.Edit, uiL("Write", "Запись"),
                if (McpRuntime.writeOn) uiL("The AI can change projects and themes.", "ИИ может менять проекты и темы.")
                else uiL("Off: the AI can only look. Turns off again when the app restarts.", "Выключено: ИИ может только смотреть. Выключается при перезапуске приложения."),
                McpRuntime.writeOn, enabled = on
            ) { if (it) askWrite = true else McpRuntime.writeOn = false }
            if (askWrite) AlertDialog(
                onDismissRequest = { askWrite = false },
                title = { Text(uiL("Allow changes?", "Разрешить изменения?")) },
                text = { Text(uiL("Anyone with a link can then change your scripts, which run inside your keyboard.", "Любой, у кого есть ссылка, сможет менять ваши скрипты, которые работают внутри клавиатуры.")) },
                confirmButton = { TextButton(onClick = { McpRuntime.writeOn = true; askWrite = false }) { Text(uiL("Allow", "Разрешить")) } },
                dismissButton = { TextButton(onClick = { askWrite = false }) { Text(uiL("Cancel", "Отмена")) } }
            )
            // 12.2.0 beta 28: play_project and stop_project without the Studio on screen
            LaunchedEffect(Unit) { McpRuntime.loadBackgroundPlay(context) }
            McpSwitchRow(
                Icons.Rounded.PlayArrow, uiL("Play in the background", "Запуск в фоне"),
                uiL("Play and stop with no Studio on screen: up to 30 s, nothing is drawn. Needs Write.", "Запуск и остановка без Studio на экране: до 30 с, без картинки. Нужна запись."),
                McpRuntime.backgroundPlay
            ) { McpRuntime.setBackgroundPlay(context, it) }
            McpRuntime.error?.let { Text(it, color = MCP_BAD, style = MaterialTheme.typography.bodySmall) }
            if (on) {
                val check = remember(tick) { McpRuntime.selfCheck }
                Text(
                    when {
                        check == null -> uiL("Self-check: running…", "Самопроверка: идёт…")
                        check == "ok" -> uiL("Self-check: reachable on this phone", "Самопроверка: доступен на этом телефоне")
                        else -> uiL("Self-check failed: ", "Самопроверка не прошла: ") + check
                    },
                    color = if (check == null || check == "ok") MCP_MUTED else MCP_BAD, style = MaterialTheme.typography.labelMedium
                )
            }
        }

        McpCard {
            var relayOn by remember { mutableStateOf(McpRuntime.relayWanted(context)) }
            val state = McpRuntime.relayState
            McpHead(
                Icons.Rounded.Public, uiL("Public link (relay)", "Публичная ссылка (ретранслятор)"),
                when (state) {
                    McpRelay.CONNECTED -> uiL("Connected", "Подключено")
                    McpRelay.CONNECTING -> uiL("Connecting…", "Подключение…")
                    McpRelay.REPLACED_STATE -> uiL("Replaced by another connection", "Заменено другим подключением")
                    else -> if (relayOn) uiL("Waiting for the MCP server", "Ожидает MCP-сервер") else uiL("Off", "Выключено")
                },
                if (state == McpRelay.CONNECTED) MCP_OK else MCP_MUTED
            ) {
                Switch(checked = relayOn, onCheckedChange = { relayOn = it; McpRuntime.setRelay(context, it) })
            }
            Text(
                uiL(
                    "Cloud AI apps such as ChatGPT or claude.ai need this link, they cannot reach 127.0.0.1. Traffic goes through the PocketLight relay on Cloudflare.",
                    "Облачным ИИ (ChatGPT, claude.ai) нужна эта ссылка: адрес 127.0.0.1 им недоступен. Данные идут через ретранслятор PocketLight в Cloudflare."
                ),
                style = MaterialTheme.typography.bodySmall, color = MCP_MUTED
            )
            if (relayOn) Button(onClick = {
                copyText(context, "PocketLight public link", McpRuntime.publicLink(context))
                Toast.makeText(context, uiL("Public link copied", "Публичная ссылка скопирована"), Toast.LENGTH_SHORT).show()
            }, modifier = Modifier.fillMaxWidth().height(52.dp)) { Text(uiL("Copy public link", "Копировать публичную ссылку")) }
        }

        McpCard {
            McpHead(Icons.Rounded.Link, uiL("Link on this phone", "Ссылка на этом телефоне"), null)
            Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surfaceContainerHighest, modifier = Modifier.fillMaxWidth()) {
                Text(shownLink, color = MCP_BLUE, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace, modifier = Modifier.padding(12.dp))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = {
                    copyText(context, "PocketLight MCP link", McpRuntime.link(context))
                    Toast.makeText(context, uiL("Link copied", "Ссылка скопирована"), Toast.LENGTH_SHORT).show()
                }, modifier = Modifier.weight(1f)) { Text(uiL("Copy link", "Ссылка")) }
                FilledTonalButton(onClick = {
                    copyText(context, "PocketLight MCP token", token)
                    Toast.makeText(context, uiL("Token copied", "Токен скопирован"), Toast.LENGTH_SHORT).show()
                }, modifier = Modifier.weight(1f)) { Text(uiL("Copy token", "Токен")) }
            }
            OutlinedButton(onClick = { askNewToken = true }, modifier = Modifier.fillMaxWidth()) { Text(uiL("New token", "Новый токен")) }
        }

        } else {
        McpTeamCard()

        // 12.2.0 beta 84: what the AI does, one readable line per call (the raw console is further down)
        McpCard {
            var changesOnly by remember { mutableStateOf(true) }
            val ago = McpActivity.secondsSinceLastCall(lines, System.currentTimeMillis())
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(uiL("Live: what the AI does", "Живое: что делает ИИ"), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text(
                        when {
                            ago == null -> uiL("No AI has called yet", "ИИ пока не вызывал инструменты")
                            ago < 10L -> uiL("Working now: last call $ago s ago", "Работает: последний вызов $ago с назад")
                            else -> uiL("Idle: last call $ago s ago", "Ожидает: последний вызов $ago с назад")
                        },
                        color = if (ago != null && ago < 10L) MCP_OK else MCP_MUTED, fontSize = 12.sp
                    )
                }
                Text(uiL("Changes only", "Только изменения"), color = MCP_MUTED, fontSize = 12.sp)
                Switch(checked = changesOnly, onCheckedChange = { changesOnly = it }, modifier = Modifier.padding(start = 8.dp))
            }
            val feed = McpActivity.feed(lines, 25, changesOnly)
            if (feed.isEmpty()) {
                Text(uiL("Nothing yet. Every file an AI writes shows up here as it happens, and an open Studio shows the change at once.", "Пока ничего. Каждый файл, который пишет ИИ, появляется здесь сразу, а открытая Studio показывает изменение тут же."), color = MCP_MUTED, fontSize = 12.sp)
            }
            for (l in feed) {
                Text(
                    McpActivity.time(l.at) + "  " + McpActivity.describe(l),
                    color = if (!l.ok) MCP_BAD else if (l.change) MCP_BLUE else MCP_MUTED,
                    fontSize = 11.sp, fontFamily = FontFamily.Monospace, lineHeight = 15.sp
                )
            }
        }

        McpCard {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(uiL("Console", "Консоль") + " (${lines.size})", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                TextButton(onClick = {
                    copyText(context, "PocketLight MCP console", McpRuntime.console.text())
                    Toast.makeText(context, uiL("Console copied", "Консоль скопирована"), Toast.LENGTH_SHORT).show()
                }) { Text(uiL("Copy console", "Копировать"), fontSize = 13.sp) }
                TextButton(onClick = { McpRuntime.console.clear() }) { Text(uiL("Clear", "Очистить"), fontSize = 13.sp) }
            }
            if (lines.isEmpty()) {
                Text(uiL("No calls yet. Every call from an AI app shows up here with its time, result and, for a failure, the error code and a hint.", "Вызовов пока нет. Каждый вызов от ИИ-приложения появится здесь со временем, результатом и, при ошибке, кодом и подсказкой."), color = MCP_MUTED, fontSize = 13.sp)
            }
            for (line in lines.takeLast(60).reversed()) {
                Text(
                    McpConsole.format(line), color = if (line.ok) MCP_MUTED else MCP_BAD,
                    fontSize = 11.sp, fontFamily = FontFamily.Monospace, lineHeight = 15.sp
                )
            }
        }
        }
    }

    if (askNewToken) {
        AlertDialog(
            onDismissRequest = { askNewToken = false },
            title = { Text(uiL("Make a new token?", "Создать новый токен?")) },
            text = { Text(uiL("The old link stops working at once. An AI app that uses it needs the new link.", "Старая ссылка перестанет работать сразу. ИИ-приложению понадобится новая ссылка.")) },
            confirmButton = { TextButton(onClick = { McpRuntime.newToken(context); askNewToken = false }) { Text(uiL("New token", "Новый токен")) } },
            dismissButton = { TextButton(onClick = { askNewToken = false }) { Text(uiL("Cancel", "Отмена")) } }
        )
    }
}
