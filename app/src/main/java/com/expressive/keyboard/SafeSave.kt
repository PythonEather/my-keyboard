package com.expressive.keyboard

import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import java.io.File
import java.io.FileOutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

/*
 * 12.2.0 beta 107: a saved project must survive a crash in the middle of a save, and the list must not keep every file of
 * every plugin in memory.
 */
internal object SafeSave {
    fun backup(target: File) = File(target.path + ".bak")

    private fun temp(target: File) = File(target.path + ".tmp")

    /** Writes a new file next to the old one, then swaps them. The old one is kept as `.bak`. */
    fun write(target: File, text: String) {
        val tmp = temp(target)
        FileOutputStream(tmp).use { out ->
            val w = out.writer(Charsets.UTF_8)
            w.write(text)
            w.flush()
            out.fd.sync()
        }
        if (target.length() > 0L) target.renameTo(backup(target))
        if (!tmp.renameTo(target)) {
            tmp.copyTo(target, overwrite = true)
            tmp.delete()
        }
    }

    /** A save stopped between the two renames leaves only the `.bak`: put it back. */
    fun recover(dir: File) {
        dir.listFiles { f -> f.name.endsWith(".json.bak") }?.forEach { b ->
            val target = File(dir, b.name.removeSuffix(".bak"))
            if (!target.exists()) runCatching { b.copyTo(target) }
        }
    }

    fun delete(target: File) {
        // the backup goes first, so recover() can never bring a deleted plugin back
        backup(target).delete()
        temp(target).delete()
        target.delete()
    }
}

/** The "files" of a stored plugin. The names are kept; the contents are read from disk only when something asks for one. */
internal class LazyFiles(private val source: File, private val names: Set<String>, private val stamp: String) : Map<String, String> {
    private val loaded: Map<String, String> by lazy {
        runCatching {
            val out = HashMap<String, String>()
            JSONObject(source.readText().removePrefix("\uFEFF")).optJSONObject("files")
                ?.let { f -> f.keys().forEach { k -> out[k] = f.optString(k) } }
            out
        }.getOrDefault(HashMap())
    }

    override val size: Int get() = names.size
    override val keys: Set<String> get() = names
    override val values: Collection<String> get() = loaded.values
    override val entries: Set<Map.Entry<String, String>> get() = loaded.entries
    override fun isEmpty(): Boolean = names.isEmpty()
    override fun containsKey(key: String): Boolean = key in names
    override fun containsValue(value: String): Boolean = loaded.containsValue(value)
    override fun get(key: String): String? = if (key in names) loaded[key] else null

    // comparing or hashing two plugins must not read their files
    override fun equals(other: Any?): Boolean =
        this === other || (other is LazyFiles && other.source == source && other.stamp == stamp)

    override fun hashCode(): Int = 31 * source.path.hashCode() + stamp.hashCode()
}

/** Copies a stored file to a place the person picks, without reading it into memory. */
@Composable
internal fun SaveFileButton(file: File, saveAs: String, label: String) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri: Uri? ->
        if (uri != null) scope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    val out = context.contentResolver.openOutputStream(uri, "wt") ?: error("cannot open file")
                    out.use { o -> file.inputStream().use { it.copyTo(o) } }
                }.isSuccess
            }
            Toast.makeText(context, tr(if (ok) "Saved" else "Export failed"), Toast.LENGTH_LONG).show()
        }
    }
    OutlinedButton(onClick = { launcher.launch(saveAs) }) { Text(tr(label)) }
}
