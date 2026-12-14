package com.expressive.keyboard

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

/*
 * 12.2.0 beta 25, PocketLight MCP: the AI team card of the MCP page (see McpTeam.kt).
 *
 * The user makes up to four slots, accepts or rejects the AI that connects to each one, and decides by switches what each slot may do.
 * A permission belongs to one slot at a time: turning it on for a second slot asks whether to take it from the first. Below the slots
 * the page shows the board (tasks and the newest notes) and has a note box, so the user can send a note to one slot or to all.
 */
private val TEAM_CARD = Color(0xFF121218)
private val TEAM_ITEM = Color(0xFF1A1A22)
private val TEAM_BLUE = Color(0xFF8CB4F0)
private val TEAM_MUTED = Color(0xFFA1A1AA)
private val TEAM_OK = Color(0xFF86D9A0)
private val TEAM_BAD = Color(0xFFFF8A80)

private fun teamCopy(context: Context, label: String, text: String) {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
    cm?.setPrimaryClip(ClipData.newPlainText(label, text))
    Toast.makeText(context, uiL("Copied", "Скопировано"), Toast.LENGTH_SHORT).show()
}

/** Every change the user makes to the team is one line in the console (never a token). */
private fun teamLog(what: String, output: String) = McpRuntime.console.info("team", what, output)

/** "12 min ago" for the page; "never" when the AI has not called yet. */
private fun seenText(at: Long): String {
    if (at <= 0L) return uiL("never", "никогда")
    val s = ((McpTeam.clock() - at) / 1000).coerceAtLeast(0)
    return if (s < 120) uiL("${s}s ago", "$s с назад") else uiL("${s / 60} min ago", "${s / 60} мин назад")
}

private fun permLabel(p: String): String = when (p) {
    McpTeam.SCRIPTS -> uiL("Write scripts (.lua, .js)", "Писать скрипты (.lua, .js)")
    McpTeam.SCENES -> uiL("Write scenes and maps", "Писать сцены и карты")
    McpTeam.ASSETS -> uiL("Models, textures, shaders, sounds", "Модели, текстуры, шейдеры, звуки")
    else -> uiL("Play, stop, undo, switch on and off", "Запуск, остановка, отмена, включение")
}

@Composable
internal fun McpTeamCard() {
    val context = LocalContext.current
    remember { McpRuntime.attachTeam(context); true }
    var tick by remember { mutableIntStateOf(0) }
    var askName by remember { mutableStateOf(false) }
    var newName by remember { mutableStateOf("") }
    var takeFor by remember { mutableStateOf<Pair<String, String>?>(null) }
    var removeId by remember { mutableStateOf<String?>(null) }
    var noteTo by remember { mutableStateOf("all") }
    var noteText by remember { mutableStateOf("") }
    var reassignFor by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(1000)
            tick++
        }
    }
    val slots = remember(tick) { McpTeam.all() }
    val tasks = remember(tick) { McpTeam.taskList() }
    val notes = remember(tick) { McpTeam.recentNotes(8) }

    Column(
        Modifier.fillMaxWidth().background(TEAM_CARD, RoundedCornerShape(12.dp)).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text(uiL("AI team", "Команда ИИ"), color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Medium)
        Text(
            uiL(
                "Give each AI its own slot link instead of the main link. You accept an AI when it connects, and it can only do what its switches allow. A permission belongs to one slot at a time. The main link above keeps full access.",
                "Дайте каждому ИИ свою ссылку слота вместо основной. Вы принимаете ИИ при подключении, и он делает только то, что разрешают переключатели. Каждое разрешение у одного слота. Основная ссылка выше сохраняет полный доступ."
            ),
            color = TEAM_MUTED, fontSize = 12.sp
        )
        for (s in slots) {
            TeamSlot(s, onChange = { tick++ }, onTake = { id, perm -> takeFor = Pair(id, perm) }, onRemove = { removeId = it })
        }
        if (slots.size < McpTeam.MAX_SLOTS) {
            Button(onClick = { newName = ""; askName = true }) { Text(uiL("Add AI slot", "Добавить слот ИИ"), fontSize = 13.sp) }
        }

        Text(uiL("Board", "Доска"), color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Medium)
        if (tasks.isEmpty() && notes.isEmpty()) {
            Text(uiL("No tasks or notes yet. The AIs use the tools team_board, post_note, read_notes and claim_task.", "Задач и заметок пока нет. ИИ используют инструменты team_board, post_note, read_notes и claim_task."), color = TEAM_MUTED, fontSize = 12.sp)
        }
        for (t in tasks.takeLast(10)) {
            TeamTask(
                t,
                onRelease = { McpTeam.release(t.title); teamLog("task released", t.title); tick++ },
                onReassign = { reassignFor = t.title }
            )
        }
        Text(
            uiL(
                "A job with no update for this long is stale, and another AI may take it over:",
                "Задача без обновлений так долго считается зависшей, и другой ИИ может её забрать:"
            ),
            color = TEAM_MUTED, fontSize = 12.sp
        )
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for (m in listOf(5, 10, 20, 30)) {
                if (McpTeam.staleSeconds == m * 60) Button(onClick = {}) { Text("$m min", fontSize = 12.sp) }
                else OutlinedButton(onClick = { McpTeam.setStale(m * 60); teamLog("stale time", "$m min"); tick++ }) { Text("$m min", fontSize = 12.sp) }
            }
        }
        for (n in notes) {
            Text("${n.from} → ${n.to}: ${n.text}", color = TEAM_MUTED, fontSize = 12.sp)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(uiL("To", "Кому"), color = TEAM_MUTED, fontSize = 12.sp)
            for (r in listOf("all") + slots.map { it.id }) {
                if (r == noteTo) Button(onClick = { noteTo = r }) { Text(r, fontSize = 12.sp) }
                else OutlinedButton(onClick = { noteTo = r }) { Text(r, fontSize = 12.sp) }
            }
        }
        OutlinedTextField(
            value = noteText, onValueChange = { noteText = it.take(500) },
            label = { Text(uiL("Note from you", "Заметка от вас")) }, modifier = Modifier.fillMaxWidth()
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = {
                if (noteText.isNotBlank()) {
                    runCatching { McpTeam.post("boss", noteTo, noteText) }
                    noteText = ""
                    tick++
                }
            }) { Text(uiL("Send note", "Отправить"), fontSize = 13.sp) }
            TextButton(onClick = { McpTeam.clearBoard(); tick++ }) { Text(uiL("Clear board", "Очистить доску"), fontSize = 13.sp) }
        }
    }

    if (askName) {
        AlertDialog(
            onDismissRequest = { askName = false },
            title = { Text(uiL("New AI slot", "Новый слот ИИ")) },
            text = {
                OutlinedTextField(
                    value = newName, onValueChange = { newName = it.take(24) }, singleLine = true,
                    label = { Text(uiL("Name, for example Claude", "Имя, например Claude")) }
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    McpTeam.create(newName)?.let { teamLog("slot added", it.label) }
                    McpRuntime.teamChanged(context)
                    askName = false
                    tick++
                }) { Text(uiL("Add", "Добавить")) }
            },
            dismissButton = { TextButton(onClick = { askName = false }) { Text(uiL("Cancel", "Отмена")) } }
        )
    }
    takeFor?.let { pair ->
        val holder = McpTeam.holder(pair.second) ?: "?"
        AlertDialog(
            onDismissRequest = { takeFor = null },
            title = { Text(uiL("Take the permission?", "Забрать разрешение?")) },
            text = { Text(uiL("Slot $holder holds it now. It loses it, and slot ${pair.first} gets it.", "Сейчас оно у слота $holder. Он его потеряет, а слот ${pair.first} получит.")) },
            confirmButton = {
                TextButton(onClick = {
                    McpTeam.grant(pair.first, pair.second, true)
                    teamLog("permission taken", "${pair.second} now belongs to slot ${pair.first}")
                    takeFor = null
                    tick++
                }) { Text(uiL("Take it", "Забрать")) }
            },
            dismissButton = { TextButton(onClick = { takeFor = null }) { Text(uiL("Cancel", "Отмена")) } }
        )
    }
    reassignFor?.let { title ->
        AlertDialog(
            onDismissRequest = { reassignFor = null },
            title = { Text(uiL("Give \"$title\" to", "Отдать \"$title\"")) },
            text = {
                if (slots.isEmpty()) Text(uiL("There are no slots yet.", "Слотов пока нет."))
                else Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (s in slots) {
                        OutlinedButton(onClick = {
                            McpTeam.reassign(title, s.id)
                            teamLog("task reassigned", "$title to slot ${s.id}")
                            reassignFor = null
                            tick++
                        }) { Text(s.id) }
                    }
                }
            },
            confirmButton = {},
            dismissButton = { TextButton(onClick = { reassignFor = null }) { Text(uiL("Cancel", "Отмена")) } }
        )
    }
    removeId?.let { id ->
        AlertDialog(
            onDismissRequest = { removeId = null },
            title = { Text(uiL("Remove slot $id?", "Удалить слот $id?")) },
            text = { Text(uiL("Its link stops working at once and its permissions are free again.", "Его ссылка перестанет работать сразу, а разрешения освободятся.")) },
            confirmButton = {
                TextButton(onClick = {
                    McpTeam.remove(id)
                    teamLog("slot removed", id)
                    McpRuntime.teamChanged(context)
                    removeId = null
                    tick++
                }) { Text(uiL("Remove", "Удалить")) }
            },
            dismissButton = { TextButton(onClick = { removeId = null }) { Text(uiL("Cancel", "Отмена")) } }
        )
    }
}

@Composable
private fun TeamSlot(s: McpSlotInfo, onChange: () -> Unit, onTake: (String, String) -> Unit, onRemove: (String) -> Unit) {
    val context = LocalContext.current
    Column(
        Modifier.fillMaxWidth().background(TEAM_ITEM, RoundedCornerShape(10.dp)).padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        val status: String
        val statusColor: Color
        when {
            s.paused -> { status = uiL("Paused", "Приостановлен"); statusColor = TEAM_MUTED }
            s.state == McpTeam.PENDING -> {
                status = uiL("Wants to join", "Хочет подключиться") + (if (s.client.isEmpty()) "" else " · ${s.client}")
                statusColor = TEAM_BLUE
            }
            s.state == McpTeam.ACCEPTED -> { status = uiL("Accepted", "Принят"); statusColor = TEAM_OK }
            else -> { status = uiL("Waiting for an AI to connect", "Ждёт подключения ИИ"); statusColor = TEAM_MUTED }
        }
        Text(s.label, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Medium)
        Text(status, color = statusColor, fontSize = 12.sp)
        val silent = s.state == McpTeam.ACCEPTED && !s.paused && s.lastSeen > 0L && McpTeam.clock() - s.lastSeen > McpTeam.staleSeconds * 1000L
        Text(
            uiL("Last seen: ", "Был в сети: ") + seenText(s.lastSeen) + (if (silent) "  " + uiL("(silent, maybe out of usage)", "(молчит, возможно кончился лимит)") else ""),
            color = if (silent) TEAM_BAD else TEAM_MUTED, fontSize = 11.sp
        )
        if (s.state == McpTeam.PENDING) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { McpTeam.accept(s.id); teamLog("slot accepted", s.label); onChange() }) { Text(uiL("Accept", "Принять"), fontSize = 13.sp) }
                OutlinedButton(onClick = {
                    McpTeam.reject(s.id)
                    teamLog("slot rejected", s.label)
                    McpRuntime.teamChanged(context)
                    onChange()
                }) { Text(uiL("Reject", "Отклонить"), fontSize = 13.sp) }
            }
        }
        for (p in McpTeam.PERMISSIONS) {
            val holder = McpTeam.holder(p)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    permLabel(p) + (if (holder != null && holder != s.id) "  ($holder)" else ""),
                    color = Color.White, fontSize = 13.sp, modifier = Modifier.weight(1f)
                )
                Switch(checked = p in s.perms, onCheckedChange = { on ->
                    if (on) {
                        val blocked = McpTeam.grant(s.id, p, false)
                        if (blocked != null) onTake(s.id, p) else { teamLog("permission on", "$p for slot ${s.id}"); onChange() }
                    } else {
                        McpTeam.revoke(s.id, p)
                        teamLog("permission off", "$p for slot ${s.id}")
                        onChange()
                    }
                })
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(uiL("Pause this slot", "Приостановить слот"), color = Color.White, fontSize = 13.sp, modifier = Modifier.weight(1f))
            Switch(checked = s.paused, onCheckedChange = { McpTeam.setPaused(s.id, it); teamLog(if (it) "slot paused" else "slot resumed", s.label); onChange() })
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { teamCopy(context, "PocketLight slot link", McpRuntime.slotLink(s)) }) { Text(uiL("Copy link", "Ссылка"), fontSize = 12.sp) }
            if (McpRuntime.relayWanted(context)) {
                OutlinedButton(onClick = { teamCopy(context, "PocketLight slot public link", McpRuntime.slotPublicLink(s)) }) { Text(uiL("Public link", "Публичная"), fontSize = 12.sp) }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = {
                McpTeam.newToken(s.id)
                teamLog("slot new token", s.label)
                McpRuntime.teamChanged(context)
                onChange()
            }) { Text(uiL("New token", "Новый токен"), fontSize = 12.sp) }
            TextButton(onClick = { onRemove(s.id) }) { Text(uiL("Remove", "Удалить"), fontSize = 12.sp) }
        }
    }
}

@Composable
private fun TeamTask(t: McpTaskInfo, onRelease: () -> Unit, onReassign: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            "• ${t.title}: ${t.status}" + (if (t.owner.isNotEmpty()) " (${t.owner})" else "") +
                (if (t.stale) "  " + uiL("STALE", "ЗАВИСЛА") else "") + "  · " + seenText(t.at),
            color = if (t.stale) TEAM_BAD else if (t.status == "done") TEAM_OK else Color.White, fontSize = 12.sp
        )
        if (t.status != "done") {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (t.owner.isNotEmpty()) TextButton(onClick = onRelease) { Text(uiL("Release", "Освободить"), fontSize = 12.sp) }
                TextButton(onClick = onReassign) { Text(uiL("Reassign", "Передать"), fontSize = 12.sp) }
            }
        }
    }
}
