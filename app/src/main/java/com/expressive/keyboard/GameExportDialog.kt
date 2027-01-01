package com.expressive.keyboard

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import java.io.ByteArrayOutputStream
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 12.3.0 beta 36: the one Export button of a project: the project .zip, or the files that build it as an APK. */
@Composable
internal fun GameExportDialogs(p: KeyboardPlugin, show: Boolean, onClose: () -> Unit, onProject: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    // remembered per project: a changed package ID would install as a second app
    val prefs = remember { context.getSharedPreferences("apk_export", Context.MODE_PRIVATE) }
    val iconFile = remember(p.id) { File(context.filesDir, "apk_icon_" + p.id.replace(Regex("[^A-Za-z0-9._-]"), "_") + ".png") }
    var apk by remember(p.id) { mutableStateOf(false) }
    var name by remember(p.id) { mutableStateOf(prefs.getString(p.id + ".name", null) ?: p.name) }
    var appId by remember(p.id) { mutableStateOf(prefs.getString(p.id + ".id", null) ?: GameExport.appId(p.name, p.id)) }
    var version by remember(p.id) { mutableStateOf(prefs.getString(p.id + ".version", null) ?: p.version.toString()) }
    var hasIcon by remember(p.id) { mutableStateOf(iconFile.exists()) }

    val iconPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) scope.launch {
            val ok = withContext(Dispatchers.IO) { runCatching { saveIcon(context, uri, iconFile) }.isSuccess }
            hasIcon = iconFile.exists()
            if (!ok) Toast.makeText(context, uiL("That picture could not be read", "Не удалось прочитать картинку"), Toast.LENGTH_LONG).show()
        }
    }

    val saver = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri: Uri? ->
        if (uri != null) scope.launch {
            var typing = false
            val r = withContext(Dispatchers.IO) {
                runCatching {
                    val stored = PluginRepository.exportSource(context, p)?.second ?: error("the plugin file could not be read")
                    typing = GameExport.usesTyping(stored)
                    val z = PluginPackage.toZip(stored) { mark -> PluginParser.mediaFile(context, p.id, mark)?.readBytes() }
                    require(z.missing.isEmpty()) { "missing files: " + z.missing.joinToString(", ") }
                    val spec = GameExport.Spec(
                        name, appId, version,
                        (System.currentTimeMillis() / 60000L).toInt(),   // always higher than the build before
                        android.os.Build.SUPPORTED_ABIS[0],
                        iconFile.takeIf { it.exists() }?.readBytes()
                    )
                    context.contentResolver.openOutputStream(uri, "wt")?.use { GameExport.write(z.bytes, spec, it) } ?: error("cannot open file")
                }
            }
            val msg = r.fold(
                { if (typing) uiL("Exported. Typing calls do nothing in an APK", "Экспортировано. Вызовы набора текста в APK не работают") else uiL("Exported for APK", "Экспортировано для APK") },
                { uiL("Could not export: ", "Не удалось экспортировать: ") + it.message }
            )
            Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
        }
    }

    if (show && !apk) AlertDialog(
        onDismissRequest = onClose,
        title = { Text(uiL("Export", "Экспорт")) },
        text = {
            Text(uiL("Project: a .zip to back up or share. APK build: files for GitHub that build a standalone app.",
                "Проект: .zip для копии или передачи. APK: файлы для GitHub, из которых собирается отдельное приложение."))
        },
        confirmButton = {
            TextButton(onClick = {
                val why = GameExport.problem(p)
                if (why != null) Toast.makeText(context, why, Toast.LENGTH_LONG).show() else apk = true
            }) { Text(uiL("APK build", "Сборка APK")) }
        },
        dismissButton = { TextButton(onClick = { onClose(); onProject() }) { Text(uiL("Project (.zip)", "Проект (.zip)")) } }
    )

    if (show && apk) {
        val close = { apk = false; onClose() }
        AlertDialog(
            onDismissRequest = close,
            title = { Text(uiL("Your app", "Ваше приложение")) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), label = { Text(uiL("Name", "Название")) }, singleLine = true)
                    OutlinedTextField(appId, { appId = it.trim() }, Modifier.fillMaxWidth(), label = { Text(uiL("Package ID", "ID пакета")) },
                        singleLine = true, isError = !GameExport.validId(appId))
                    OutlinedTextField(version, { version = it.trim() }, Modifier.fillMaxWidth(), label = { Text(uiL("Version", "Версия")) }, singleLine = true)
                    TextButton(onClick = { iconPicker.launch(arrayOf("image/*")) }) {
                        Text(if (hasIcon) uiL("Icon chosen. Change", "Значок выбран. Заменить") else uiL("Choose an icon", "Выбрать значок"))
                    }
                    Text(uiL("Your own key: add the secrets GAME_KEY_BASE64 and GAME_KEY_PASSWORD to the GitHub repository (key alias: game). Without them the public test key is used.",
                        "Свой ключ: добавьте в репозиторий GitHub секреты GAME_KEY_BASE64 и GAME_KEY_PASSWORD (имя ключа: game). Без них используется общий тестовый ключ."))
                }
            },
            confirmButton = {
                TextButton(enabled = GameExport.validId(appId), onClick = {
                    prefs.edit().putString(p.id + ".name", name).putString(p.id + ".id", appId).putString(p.id + ".version", version).apply()
                    close()
                    saver.launch(p.id.replace(Regex("[^A-Za-z0-9._-]"), "_").ifBlank { "game" } + "-apk.zip")
                }) { Text(uiL("Export", "Экспорт")) }
            },
            dismissButton = { TextButton(onClick = close) { Text(tr("Cancel")) } }
        )
    }
}

/** The middle square of the picture as a 192 px PNG. */
private fun saveIcon(context: Context, uri: Uri, to: File) {
    fun open() = context.contentResolver.openInputStream(uri) ?: error("cannot open")
    val size = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    open().use { BitmapFactory.decodeStream(it, null, size) }
    val opts = BitmapFactory.Options().apply { inSampleSize = maxOf(1, minOf(size.outWidth, size.outHeight) / 384) }
    val full = open().use { BitmapFactory.decodeStream(it, null, opts) } ?: error("not a picture")
    val side = minOf(full.width, full.height)
    val square = Bitmap.createBitmap(full, (full.width - side) / 2, (full.height - side) / 2, side, side)
    val out = ByteArrayOutputStream()
    Bitmap.createScaledBitmap(square, 192, 192, true).compress(Bitmap.CompressFormat.PNG, 100, out)
    to.writeBytes(out.toByteArray())
}
