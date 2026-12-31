package com.expressive.keyboard

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private class AiState(val differs: Boolean, val overwrites: Boolean, val why: String?, val agent: String)

/**
 * The strip under the Studio's top bar while an AI has a workspace copy of the project: Test, Merge, Discard,
 * and the popup when the AI asks to merge. In the test copy it also brings in each new AI version.
 */
@Composable
internal fun StudioAiBar(
    id: String, testing: Boolean, dirty: Boolean, savedKey: Int,
    onTest: (String) -> Unit, onDone: () -> Unit
) {
    val context = LocalContext.current
    val app = context.applicationContext
    val scope = rememberCoroutineScope()
    var state by remember { mutableStateOf<AiState?>(null) }
    var note by remember { mutableStateOf<String?>(null) }
    var sure by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }

    LaunchedEffect(id, savedKey) {
        var seen = -1L
        var differs = false
        var overwrites = false
        while (true) {
            val next = withContext(Dispatchers.IO) {
                runCatching {
                    val spaces = GuardDesk.workspaces(app)
                    val stamp = spaces.stamp(id)
                    // the projects are read again only when the workspace was written
                    if (stamp != seen) {
                        seen = stamp
                        val work = spaces.text(id)
                        val now = GuardDesk.installed(app, id)
                        differs = work != null && now != null && work.trim() != now.trim()
                        overwrites = differs && spaces.changedSince(id, now.orEmpty())
                    }
                    // in the test copy: a new AI version comes in once the file has been quiet for two seconds
                    if (testing && stamp != 0L && stamp != GuardDesk.testStamps[id] && System.currentTimeMillis() - stamp > 2000L) {
                        note = GuardDesk.testRun(app, id)
                    }
                    val ask = spaces.pending(id, Workspaces.MERGE)
                    AiState(differs, overwrites, ask?.optString("why"), ask?.optString("agent").orEmpty())
                }.getOrNull()
            }
            state = next
            delay(1000)
        }
    }

    val s = state ?: return
    if (!testing && !s.differs && s.why == null) return

    fun test() {
        if (busy) return
        if (dirty) { note = uiL("Save or undo your changes first.", "Сначала сохраните или отмените свои изменения."); return }
        busy = true
        scope.launch {
            val problem = withContext(Dispatchers.IO) { GuardDesk.testRun(app, id) }
            busy = false
            note = problem
            if (problem == null) onTest(TestCopy.idOf(id))
        }
    }
    val mayMerge = testing || !dirty
    // on the main thread: a merge removes the test copy, and the Studio must move back to the project in the same frame
    fun merge() {
        val said = GuardDesk.merge(app, id)
        GuardDesk.toast(app, said)
        if (said.startsWith("Merged")) { state = null; if (testing) onDone() } else note = said
    }
    fun discard() {
        if (!sure) { sure = true; return }
        GuardDesk.workspaces(app).discard(id)
        GuardDesk.removeTest(app, id)
        sure = false
        state = null
        if (testing) onDone()
    }
    val discardText = if (sure) uiL("Tap again", "Нажмите ещё раз") else uiL("Discard", "Удалить")

    Row(
        Modifier.fillMaxWidth().background(Color(0xFF4B2E83)).padding(horizontal = 8.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Text(
            note ?: if (testing) uiL("Testing AI version. Your edits here are thrown away.", "Проверка версии ИИ. Ваши правки здесь не сохраняются.")
            else uiL("AI changes are waiting", "Есть изменения от ИИ"),
            Modifier.weight(1f), color = Color.White, fontSize = 12.sp, maxLines = 2
        )
        if (!testing) GlassPill(uiL("Test", "Проверить"), Modifier.height(30.dp), color = GlassGreen, enabled = !busy) { test() }
        if (s.differs) GlassPill(uiL("Merge", "Объединить"), Modifier.height(30.dp), color = GlassBlue, enabled = mayMerge) { merge() }
        if (s.differs) GlassPill(discardText, Modifier.height(30.dp), color = GlassRed) { discard() }
        if (testing) GlassPill(uiL("Exit test", "Выйти"), Modifier.height(30.dp)) { onDone() }
    }

    val why = s.why ?: return
    fun later() {
        GuardDesk.workspaces(app).answered(id, Workspaces.MERGE)
        state = AiState(s.differs, s.overwrites, null, "")
    }
    KitDialog(
        onDismissRequest = { later() },
        title = { Text(uiL("AI finished. Merge?", "ИИ закончил. Объединить?")) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text((if (s.agent.isNotEmpty()) s.agent + ": " else "") + why)
                if (s.overwrites) Text(
                    uiL("You changed the project after the AI started. Merge replaces your changes (the old version goes to Pocket Guard).",
                        "Вы изменили проект после начала работы ИИ. Объединение заменит ваши изменения (старая версия попадёт в Pocket Guard)."),
                    color = Color(0xFFFFB454)
                )
                if (!mayMerge) Text(uiL("Save or undo your changes first.", "Сначала сохраните или отмените свои изменения."), color = Color(0xFFFFB454))
                note?.let { Text(it, color = Color(0xFFFF8A80)) }
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                KitSoftBtn(onClick = { merge() }, enabled = mayMerge && s.differs) { Text(uiL("Merge", "Объединить")) }
                if (!testing) KitSoftBtn(onClick = { test() }, enabled = !busy && !dirty) { Text(uiL("Test", "Проверить")) }
                KitSoftBtn(onClick = { later() }) { Text(uiL("Not now", "Не сейчас")) }
            }
        }
    )
}
