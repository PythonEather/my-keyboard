package com.expressive.keyboard

import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private data class GuardRow(
    val id: String, val name: String, val open: Boolean, val merge: String?, val restore: String?, val copies: Int, val scripts: Int
)

private class GuardAsk(val title: String, val text: String, val yes: String, val run: () -> Unit)

private const val EDIT_LIMIT = 60_000

/** AI (MCP) page: the workspaces, the requests of an AI and Pocket Guard. */
@Composable
internal fun PocketGuardCard() {
    val context = LocalContext.current
    val spaces = remember { GuardDesk.workspaces(context) }
    val guard = remember { GuardDesk.guard(context) }
    var tick by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(2000)
            tick++
        }
    }
    var ask by remember { mutableStateOf<GuardAsk?>(null) }
    var filesOf by remember { mutableStateOf<String?>(null) }
    var scriptsOf by remember { mutableStateOf<String?>(null) }
    var copiesOf by remember { mutableStateOf<String?>(null) }
    var adding by remember { mutableStateOf(false) }
    val mine = PluginRepository.plugins.filter { !it.builtIn && !TestCopy.isOne(it.id) }
    val rows = remember(tick, mine) {
        mine.map {
            GuardRow(
                it.id, it.name, spaces.has(it.id),
                spaces.pending(it.id, Workspaces.MERGE)?.optString("why"),
                spaces.pending(it.id, Workspaces.RESTORE)?.optString("why"),
                guard.copies(it.id).size, spaces.tools(it.id).size
            )
        }.filter { it.open || it.restore != null || it.copies > 0 || it.scripts > 0 }
    }
    val cut = remember(tick) { McpGate.blockedList() }
    fun say(text: String) {
        Toast.makeText(context, text, Toast.LENGTH_LONG).show()
        tick++
    }

    Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(24.dp)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(uiL("Workspaces and Pocket Guard", "Рабочие копии и Pocket Guard"), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Text(
                uiL(
                    "An AI changes a copy of your game. Only you can merge it. Turn Write off to stop an AI.",
                    "ИИ меняет копию игры. Объединить её можете только вы. Выключите запись, чтобы остановить ИИ."
                ),
                style = MaterialTheme.typography.bodySmall
            )
            for ((who, why) in cut) {
                Text(uiL("AI cut off", "ИИ отключён") + " (" + who + "): " + why, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                Button(onClick = { McpGate.release(who); tick++ }) { Text(uiL("Let it back", "Вернуть")) }
            }
            for (row in rows) {
                Text(row.name, fontWeight = FontWeight.Bold)
                row.merge?.let { Text(uiL("AI asks to merge: ", "ИИ просит объединить: ") + it, style = MaterialTheme.typography.bodySmall) }
                if (row.merge != null) {
                    TextButton(onClick = { spaces.answered(row.id, Workspaces.MERGE); tick++ }) { Text(uiL("Deny merge", "Отклонить")) }
                }
                row.restore?.let { why ->
                    Text(uiL("AI asks to restore an old version: ", "ИИ просит вернуть старую версию: ") + why, style = MaterialTheme.typography.bodySmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = {
                            val copies = guard.copies(row.id)
                            val copy = copies.firstOrNull { it.works } ?: copies.firstOrNull()
                            if (copy == null) { say(uiL("There is no old version.", "Старой версии нет.")) }
                            else { ask = GuardAsk(
                                uiL("Restore?", "Вернуть?"),
                                uiL("The version from ", "Версия от ") + stamp(copy.at) + uiL(" comes back. The current one is kept first.", " вернётся. Текущая сначала сохранится."),
                                uiL("Accept", "Принять")
                            ) { say(GuardDesk.restore(context, row.id, copy)) } }
                        }) { Text(uiL("Accept", "Принять")) }
                        OutlinedButton(onClick = { spaces.answered(row.id, Workspaces.RESTORE); tick++ }) { Text(uiL("Deny", "Отклонить")) }
                    }
                }
                if (row.open) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Button(onClick = {
                            val now = GuardDesk.installed(context, row.id)
                            val changed = now != null && spaces.changedSince(row.id, now)
                            ask = GuardAsk(
                                uiL("Merge?", "Объединить?"),
                                if (changed) uiL("Your game changed after this copy was made. Merging overwrites that change.", "Игра изменилась после создания копии. Объединение перезапишет это изменение.")
                                else uiL("The workspace replaces the game. The old version goes to Pocket Guard.", "Копия заменит игру. Старая версия попадёт в Pocket Guard."),
                                uiL("Merge", "Объединить")
                            ) { say(GuardDesk.merge(context, row.id)) }
                        }) { Text(uiL("Merge", "Объединить")) }
                        OutlinedButton(onClick = { say(GuardDesk.testCopy(context, row.id)) }) { Text(uiL("Test copy", "Тест копии")) }
                        OutlinedButton(onClick = { filesOf = row.id }) { Text(uiL("Files", "Файлы")) }
                        TextButton(onClick = {
                            ask = GuardAsk(
                                uiL("Throw away?", "Удалить копию?"),
                                uiL("The changes in the workspace are lost. Your game stays.", "Изменения в копии пропадут. Игра останется."),
                                uiL("Throw away", "Удалить")
                            ) { spaces.discard(row.id); GuardDesk.removeTest(context, row.id); tick++ }
                        }) { Text(uiL("Throw away", "Удалить")) }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { say(GuardDesk.worksNow(context, row.id)) }) { Text(uiL("This works", "Это работает")) }
                    if (row.copies > 0) TextButton(onClick = { copiesOf = row.id }) { Text(uiL("Old versions", "Старые версии") + " (" + row.copies + ")") }
                }
                if (row.scripts > 0) TextButton(onClick = { scriptsOf = row.id }) { Text(uiL("Helper scripts", "Скрипты") + " (" + row.scripts + ")") }
            }
            OutlinedButton(onClick = { adding = true }, modifier = Modifier.fillMaxWidth()) { Text(uiL("New workspace", "Новая копия")) }
        }
    }

    ask?.let { a ->
        AlertDialog(
            onDismissRequest = { ask = null },
            title = { Text(a.title) },
            text = { Text(a.text) },
            confirmButton = { TextButton(onClick = { ask = null; a.run() }) { Text(a.yes) } },
            dismissButton = { TextButton(onClick = { ask = null }) { Text(uiL("Cancel", "Отмена")) } }
        )
    }
    if (adding) {
        GuardList(uiL("New workspace of", "Новая копия для"), { adding = false }) {
            for (p in mine) if (!spaces.has(p.id)) TextButton(onClick = {
                GuardDesk.installed(context, p.id)?.let { spaces.open(p.id, it) }
                adding = false
                tick++
            }) { Text(p.name) }
        }
    }
    copiesOf?.let { id ->
        GuardList(uiL("Old versions", "Старые версии"), { copiesOf = null }) {
            for (copy in guard.copies(id)) TextButton(onClick = {
                copiesOf = null
                ask = GuardAsk(
                    uiL("Restore?", "Вернуть?"),
                    uiL("The current version is kept first.", "Текущая версия сначала сохранится."),
                    uiL("Restore", "Вернуть")
                ) { say(GuardDesk.restore(context, id, copy)) }
            }) { Text(stamp(copy.at) + if (copy.works) uiL(" (works)", " (работает)") else "") }
        }
    }
    scriptsOf?.let { id ->
        var name by remember(id) { mutableStateOf<String?>(null) }
        GuardList(name ?: uiL("Helper scripts", "Скрипты"), { scriptsOf = null }) {
            val picked = name
            if (picked == null) for (n in spaces.tools(id)) TextButton(onClick = { name = n }) { Text(n) }
            else Text(spaces.tool(id, picked).orEmpty().take(EDIT_LIMIT), fontFamily = FontFamily.Monospace, fontSize = 11.sp)
        }
    }
    filesOf?.let { id -> WorkspaceFiles(spaces, id) { filesOf = null; tick++ } }
}

private fun stamp(at: Long): String = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date(at))

@Composable
private fun GuardList(title: String, onClose: () -> Unit, content: @Composable () -> Unit) {
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(title) },
        text = { Column(Modifier.heightIn(max = 400.dp).verticalScroll(rememberScrollState())) { content() } },
        confirmButton = { TextButton(onClick = onClose) { Text(uiL("Close", "Закрыть")) } }
    )
}

/** The text files of a workspace. plugin.json is only shown. */
@Composable
private fun WorkspaceFiles(spaces: Workspaces, id: String, onClose: () -> Unit) {
    val context = LocalContext.current
    var path by remember(id) { mutableStateOf<String?>(null) }
    var text by remember(id) { mutableStateOf("") }
    val stored = remember(id, path) { spaces.text(id) }
    val picked = path
    if (stored == null) {
        GuardList(uiL("No workspace", "Копии нет"), onClose) {}
    } else if (picked == null) {
        val files = remember(stored) { runCatching { PluginPackage.list(stored).filter { it.kind != PluginPackage.Kind.BINARY } }.getOrDefault(emptyList()) }
        GuardList(uiL("Workspace files", "Файлы копии"), onClose) {
            for (f in files) TextButton(onClick = {
                text = PluginPackage.read(stored, f.path).orEmpty()
                path = f.path
            }) { Text(f.path) }
        }
    } else {
        val length = remember(stored, picked) { PluginPackage.read(stored, picked).orEmpty().length }
        val editable = picked != "plugin.json" && length <= EDIT_LIMIT
        AlertDialog(
            onDismissRequest = { path = null },
            title = { Text(picked) },
            text = {
                TextField(
                    value = text.take(EDIT_LIMIT), onValueChange = { if (editable) text = it }, readOnly = !editable,
                    textStyle = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 11.sp),
                    modifier = Modifier.fillMaxWidth().heightIn(max = 360.dp)
                )
            },
            confirmButton = {
                if (editable) TextButton(onClick = {
                    val bad = when {
                        (picked.endsWith(".lua") || picked.endsWith(".js")) && NativeSyntax.available() -> SyntaxCheck.check(text, picked.endsWith(".lua"))?.toString()
                        picked.endsWith(".json") -> runCatching { if (text.trim().startsWith("[")) JSONArray(text) else JSONObject(text) }.exceptionOrNull()?.message
                        else -> null
                    }
                    val failed = bad ?: runCatching { spaces.save(id, PluginPackage.write(stored, picked, text)) }.exceptionOrNull()?.message
                    if (failed != null) Toast.makeText(context, failed, Toast.LENGTH_LONG).show() else path = null
                }) { Text(uiL("Save", "Сохранить")) }
            },
            dismissButton = { TextButton(onClick = { path = null }) { Text(uiL("Back", "Назад")) } }
        )
    }
}
