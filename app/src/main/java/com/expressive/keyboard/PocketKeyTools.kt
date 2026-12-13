package com.expressive.keyboard

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

// ============================================================================
// 12.2.0 beta 18: small tools of the PocketKey code editor.
//   PkFind    find and replace in the script (plain text, upper and lower case count as the same)
//   PkShift   moves the colours of the code highlighter over a small edit, so typing does not wait for a new highlight run
//   PkFindBar, PkChip, PkSnapshotsDialog   their screens
// ============================================================================

internal object PkFind {
    /** The start of the first match of [q] at or after [from], going round to the top when there is none below; -1 for no match. */
    fun next(src: String, q: String, from: Int): Int {
        if (q.isEmpty() || src.isEmpty()) return -1
        val i = src.indexOf(q, from.coerceIn(0, src.length), ignoreCase = true)
        return if (i >= 0) i else src.indexOf(q, 0, ignoreCase = true)
    }

    /** How many times [q] is in [src] (matches do not overlap). */
    fun count(src: String, q: String): Int {
        if (q.isEmpty()) return 0
        var n = 0
        var i = src.indexOf(q, 0, ignoreCase = true)
        while (i >= 0) {
            n++
            i = src.indexOf(q, i + q.length, ignoreCase = true)
        }
        return n
    }

    fun replaceAll(src: String, q: String, r: String): String = if (q.isEmpty()) src else src.replace(q, r, ignoreCase = true)

    fun replaceAt(src: String, at: Int, len: Int, r: String): String = src.replaceRange(at, at + len, r)
}

internal object PkShift {
    /** What changed between two texts: the length of the common start, where the changed part ends in the OLD text, and the change in length. */
    class Edit(val prefix: Int, val oldEnd: Int, val delta: Int)

    fun of(old: String, new: String): Edit {
        val m = minOf(old.length, new.length)
        var p = 0
        while (p < m && old[p] == new[p]) p++
        var s = 0
        while (s < m - p && old[old.length - 1 - s] == new[new.length - 1 - s]) s++
        return Edit(p, old.length - s, new.length - old.length)
    }

    /** Where the old range [start, end) is in the new text: the same place before the change, moved after it, and null when the change touched it. */
    fun map(e: Edit, start: Int, end: Int): Pair<Int, Int>? = when {
        end <= e.prefix -> start to end
        start >= e.oldEnd -> (start + e.delta) to (end + e.delta)
        else -> null
    }
}

@Composable
internal fun PkChip(label: String, on: Boolean = false, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Box(
        Modifier.clip(RoundedCornerShape(50)).background(if (on) cs.primary else cs.secondaryContainer).clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp)
    ) {
        Text(label, style = MaterialTheme.typography.labelLarge, color = if (on) cs.onPrimary else cs.onSecondaryContainer)
    }
}

@Composable
private fun PkSmallField(value: String, onValue: (String) -> Unit, hint: String, modifier: Modifier) {
    val cs = MaterialTheme.colorScheme
    Box(modifier.clip(RoundedCornerShape(50)).background(cs.surface).padding(horizontal = 16.dp, vertical = 10.dp), contentAlignment = Alignment.CenterStart) {
        if (value.isEmpty()) Text(hint, style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant, maxLines = 1)
        BasicTextField(
            value = value, onValueChange = onValue, singleLine = true,
            textStyle = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 14.sp, color = cs.onSurface),
            cursorBrush = SolidColor(cs.primary),
            modifier = Modifier.fillMaxWidth()
        )
    }
}

@Composable
internal fun PkFindBar(
    find: String, onFind: (String) -> Unit,
    repl: String, onRepl: (String) -> Unit,
    count: Int,
    onNext: () -> Unit, onReplace: () -> Unit, onAll: () -> Unit, onClose: () -> Unit
) {
    val cs = MaterialTheme.colorScheme
    Surface(shape = RoundedCornerShape(26.dp), color = cs.surfaceContainerHigh, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PkSmallField(find, onFind, uiL("Find", "Найти"), Modifier.weight(1f))
                Text(if (find.isEmpty()) "" else count.toString(), style = MaterialTheme.typography.labelLarge, color = cs.onSurfaceVariant)
                PkChip(uiL("Next", "Далее"), onClick = onNext)
                IconButton(onClick = onClose, modifier = Modifier.size(36.dp)) { Icon(Icons.Rounded.Close, null) }
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PkSmallField(repl, onRepl, uiL("Replace with", "Заменить на"), Modifier.weight(1f))
                PkChip(uiL("Replace", "Заменить"), onClick = onReplace)
                PkChip(uiL("All", "Все"), onClick = onAll)
            }
        }
    }
}

@Composable
internal fun PkSnapshotsDialog(
    snaps: List<PocketKeyStore.Snap>,
    onSaveNow: () -> Unit,
    onRestore: (PocketKeyStore.Snap) -> Unit,
    onDismiss: () -> Unit
) {
    val fmt = SimpleDateFormat("MMM d, HH:mm:ss", Locale.getDefault())
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(uiL("Saved versions", "Сохранённые версии")) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    uiL(
                        "A version is kept every time you press Run, and the newest ${PocketKeyStore.MAX_SNAPS} stay. Restoring keeps your current code as a version too.",
                        "Версия сохраняется при каждом запуске, остаются ${PocketKeyStore.MAX_SNAPS} последних. При восстановлении текущий код тоже сохраняется."
                    ),
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(8.dp))
                if (snaps.isEmpty()) Text(uiL("No versions yet.", "Версий пока нет."), style = MaterialTheme.typography.bodyLarge)
                snaps.forEach { s ->
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(fmt.format(Date(s.time)), style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Bold)
                            Text("${s.size} " + uiL("chars", "симв."), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        TextButton(onClick = { onRestore(s) }) { Text(uiL("Restore", "Вернуть")) }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onSaveNow) { Text(uiL("Save now", "Сохранить сейчас")) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(uiL("Close", "Закрыть")) } }
    )
}
