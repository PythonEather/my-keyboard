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

/*
 * 12.1.0 beta 70, PocketLight MCP: the MCP page (PocketLight start screen, sidebar item "AI (MCP)").
 *
 * The switch starts OFF. While it is on, the app listens on 127.0.0.1 and an AI assistant on this phone can call the read-only tools with the
 * link. Copy link and Copy token put the secret on the clipboard (the page itself only shows the link with the token hidden); New token
 * kills the old link at once. The console shows every call with its result, and Copy console copies all of it.
 */
private val MCP_CARD = Color(0xFF121218)
private val MCP_BLUE = Color(0xFF8CB4F0)
private val MCP_MUTED = Color(0xFFA1A1AA)
private val MCP_BAD = Color(0xFFFF8A80)
private val MCP_OK = Color(0xFF86D9A0)

private fun copyText(context: Context, label: String, text: String) {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
    cm?.setPrimaryClip(ClipData.newPlainText(label, text))
}

@Composable
internal fun McpPanel() {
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
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(uiL("AI assistant access (MCP)", "Доступ для ИИ-ассистента (MCP)"), color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
        Text(
            uiL(
                "While this is on, an AI app that has a link below can read your projects: the file list, scripts, scenes, logs and syntax check. It can change them only while Write is on. Anyone who has the link has the same access, so keep it private.",
                "Пока это включено, ИИ-приложение, у которого есть ссылка ниже, может читать ваши проекты: список файлов, скрипты, сцены, логи и проверку синтаксиса. Изменять их можно, только когда включена запись. У кого есть ссылка, у того тот же доступ, поэтому не показывайте её другим."
            ),
            color = MCP_MUTED, fontSize = 13.sp
        )

        Row(
            Modifier.fillMaxWidth().background(MCP_CARD, RoundedCornerShape(12.dp)).padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Text(uiL("MCP server", "MCP-сервер"), color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                Text(
                    if (on) uiL("On · ${McpRuntime.address}:${McpRuntime.port} · this phone only", "Включён · ${McpRuntime.address}:${McpRuntime.port} · только этот телефон") else uiL("Off", "Выключен"),
                    color = if (on) MCP_OK else MCP_MUTED, fontSize = 13.sp
                )
            }
            Switch(checked = on, onCheckedChange = { McpRuntime.setOn(context, it) })
        }
        var askWrite by remember { mutableStateOf(false) }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(uiL("Write (the AI can change projects)", "Запись (ИИ может изменять проекты)"), color = Color.White, fontSize = 14.sp, modifier = Modifier.weight(1f))
            Switch(checked = McpRuntime.writeOn, enabled = on, onCheckedChange = { if (it) askWrite = true else McpRuntime.writeOn = false })
        }
        if (askWrite) AlertDialog(
            onDismissRequest = { askWrite = false },
            title = { Text(uiL("Allow changes?", "Разрешить изменения?")) },
            text = { Text(uiL("Anyone with a link can then change your scripts, which run inside your keyboard.", "Любой, у кого есть ссылка, сможет менять ваши скрипты, которые работают внутри клавиатуры.")) },
            confirmButton = { TextButton(onClick = { McpRuntime.writeOn = true; askWrite = false }) { Text(uiL("Allow", "Разрешить")) } },
            dismissButton = { TextButton(onClick = { askWrite = false }) { Text(uiL("Cancel", "Отмена")) } }
        )
        // 12.2.0 beta 28: play_project and stop_project without the Studio on screen
        LaunchedEffect(Unit) { McpRuntime.loadBackgroundPlay(context) }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(uiL("Play in the background", "Запуск в фоне"), color = Color.White, fontSize = 14.sp)
                Text(
                    uiL("play_project and stop_project work with no Studio on screen: up to 30 s, nothing is drawn. Still needs Write.", "play_project и stop_project работают без Studio на экране: до 30 с, картинка не рисуется. Нужна запись."),
                    color = MCP_MUTED, fontSize = 12.sp
                )
            }
            Switch(checked = McpRuntime.backgroundPlay, onCheckedChange = { McpRuntime.setBackgroundPlay(context, it) })
        }
        McpRuntime.error?.let { Text(it, color = MCP_BAD, fontSize = 13.sp) }
        if (on) {
            val check = remember(tick) { McpRuntime.selfCheck }
            Text(
                when {
                    check == null -> uiL("Self-check: running…", "Самопроверка: идёт…")
                    check == "ok" -> uiL("Self-check: reachable on this phone", "Самопроверка: доступен на этом телефоне")
                    else -> uiL("Self-check failed: ", "Самопроверка не прошла: ") + check
                },
                color = if (check == null || check == "ok") MCP_MUTED else MCP_BAD, fontSize = 12.sp
            )
        }

        Column(
            Modifier.fillMaxWidth().background(MCP_CARD, RoundedCornerShape(12.dp)).padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            var relayOn by remember { mutableStateOf(McpRuntime.relayWanted(context)) }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(uiL("Public link (relay)", "Публичная ссылка (ретранслятор)"), color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                    val s = McpRuntime.relayState
                    Text(
                        when (s) {
                            McpRelay.CONNECTED -> uiL("Connected", "Подключено")
                            McpRelay.CONNECTING -> uiL("Connecting…", "Подключение…")
                            McpRelay.REPLACED_STATE -> uiL("Replaced by another connection", "Заменено другим подключением")
                            else -> if (relayOn) uiL("Waiting for the MCP server", "Ожидает MCP-сервер") else uiL("Off", "Выключено")
                        },
                        color = if (s == McpRelay.CONNECTED) MCP_OK else MCP_MUTED, fontSize = 13.sp
                    )
                }
                Switch(checked = relayOn, onCheckedChange = { relayOn = it; McpRuntime.setRelay(context, it) })
            }
            Text(uiL("What the AI app reads goes through the PocketLight relay on Cloudflare. Anyone with the link can read your projects, and change them while Write is on.", "Данные, которые читает ИИ-приложение, идут через ретранслятор PocketLight в Cloudflare. Любой, у кого есть ссылка, может читать ваши проекты."), color = MCP_MUTED, fontSize = 12.sp)
            if (relayOn) Button(onClick = {
                copyText(context, "PocketLight public link", McpRuntime.publicLink(context))
                Toast.makeText(context, uiL("Public link copied", "Публичная ссылка скопирована"), Toast.LENGTH_SHORT).show()
            }) { Text(uiL("Copy public link", "Копировать публичную ссылку"), fontSize = 13.sp) }
        }

        Column(
            Modifier.fillMaxWidth().background(MCP_CARD, RoundedCornerShape(12.dp)).padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(uiL("Link", "Ссылка"), color = MCP_MUTED, fontSize = 12.sp)
            Text(shownLink, color = MCP_BLUE, fontSize = 13.sp, fontFamily = FontFamily.Monospace)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = {
                    copyText(context, "PocketLight MCP link", McpRuntime.link(context))
                    Toast.makeText(context, uiL("Link copied", "Ссылка скопирована"), Toast.LENGTH_SHORT).show()
                }) { Text(uiL("Copy link", "Копировать ссылку"), fontSize = 13.sp) }
                OutlinedButton(onClick = {
                    copyText(context, "PocketLight MCP token", token)
                    Toast.makeText(context, uiL("Token copied", "Токен скопирован"), Toast.LENGTH_SHORT).show()
                }) { Text(uiL("Copy token", "Копировать токен"), fontSize = 13.sp) }
            }
            OutlinedButton(onClick = { askNewToken = true }) { Text(uiL("New token", "Новый токен"), fontSize = 13.sp) }
        }

        McpTeamCard()

        // 12.2.0 beta 84: what the AI does, one readable line per call (the raw console is further down)
        Column(
            Modifier.fillMaxWidth().background(MCP_CARD, RoundedCornerShape(12.dp)).padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            var changesOnly by remember { mutableStateOf(true) }
            val ago = McpActivity.secondsSinceLastCall(lines, System.currentTimeMillis())
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(uiL("Live: what the AI does", "Живое: что делает ИИ"), color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Medium)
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

        Column(
            Modifier.fillMaxWidth().background(MCP_CARD, RoundedCornerShape(12.dp)).padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(uiL("Console", "Консоль") + " (${lines.size})", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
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
        Spacer(Modifier.height(24.dp))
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
