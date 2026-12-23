package com.expressive.keyboard

import android.content.Context
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import java.io.File
import android.content.Intent
import android.widget.Toast
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString

/** 12.2.0 beta 108: the whole layout (letters and both symbol pages) as text, to copy, send and paste. */
@Composable
internal fun LayoutShare() {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val settings by KeyboardPrefs.observe()
    val languages = remember(settings.languages, settings.langLayouts, Languages.extra) { Languages.enabled(settings) }
    var langId by remember { mutableStateOf(languages.first().id) }
    val lang = languages.firstOrNull { it.id == langId } ?: languages.first()
    val user = settings.userLayoutMap
    val pageIds = remember(lang, user) { LayoutSlots.pageIds(lang) }
    val mine = remember(lang, user, settings) {
        val sb = StringBuilder(FullLayouts.BEGIN).append('\n')
        for (p in 0..2) {
            if (p > 0) sb.append('\n')
            val saved = user[FullLayouts.id(pageIds[p])]
            val body = if (saved != null) FullLayouts.pageBody(saved) else FullLayouts.exportRows(
                KeyboardLayouts.rows(
                    lang, p, settings.showNumberRow && p == 0, settings.showGlobeKey, settings.showEmojiKey, settings.punctuationKeys,
                    languages.map { it.label }, settings.spaceLeftKey, settings.spaceRightKey, user
                )
            ).trim('\n')
            sb.append(body).append('\n')
        }
        sb.append(FullLayouts.END).toString()
    }
    var pasted by remember { mutableStateOf("") }
    var message by remember { mutableStateOf<String?>(null) }
    var before by remember { mutableStateOf<Map<String, List<String>?>?>(null) }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            languages.forEach { l -> FilterChip(selected = l.id == lang.id, onClick = { langId = l.id; message = null; before = null }, label = { Text(l.label) }) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = {
                clipboard.setText(AnnotatedString(mine))
                Toast.makeText(context, tr("Copied"), Toast.LENGTH_SHORT).show()
            }) { Text(tr("Copy my layout")) }
            OutlinedButton(onClick = {
                val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, mine)
                runCatching { context.startActivity(Intent.createChooser(send, tr("Share"))) }
            }) { Text(tr("Share")) }
        }
        OutlinedTextField(value = pasted, onValueChange = { pasted = it; message = null }, modifier = Modifier.fillMaxWidth(),
            label = { Text(tr("Paste a layout here")) }, minLines = 4, maxLines = 10)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { pasted = clipboard.getText()?.text.orEmpty(); message = null }) { Text(tr("Paste")) }
            Button(enabled = pasted.isNotBlank(), onClick = {
                val parsed = FullLayouts.parsePages(pasted)
                val pages = parsed.pages
                if (pages == null) message = parsed.error
                else {
                    val changes = LinkedHashMap<String, List<String>?>()
                    pages.take(pageIds.size).forEachIndexed { i, lines -> changes[FullLayouts.id(pageIds[i])] = lines }
                    changes[FullLayouts.SLOT_ACTIVE] = null
                    before = changes.keys.associateWith { user[it] }
                    UserLayouts.saveMany(context, user, changes)
                    message = tr("Layout applied")
                }
            }) { Text(tr("Apply")) }
            before?.let { old ->
                TextButton(onClick = { UserLayouts.saveMany(context, user, old); before = null; message = null }) { Text(tr("Undo")) }
            }
        }
        message?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
    }
}
