package com.expressive.keyboard

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/** Buttons and forms for the tools that only an AI could call before. They run the same code on the open Studio package. */
private class HandWriter(var pkg: String) : StudioWriter {
    override fun allowed() = true
    override fun exists(project: String) = true
    override fun stored(project: String): String = pkg
    override fun save(project: String, old: String, new: String) { pkg = new }
    override fun undo(project: String) = false
    override fun setEnabled(project: String, on: Boolean) {}
}

@Composable
internal fun HandToolsDialog(pkg: String, pluginId: String, onChange: (String) -> Unit, onClose: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var result by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    val values = remember { mutableStateMapOf<String, String>() }
    var rights by remember { mutableStateOf(false) }
    val files = remember(pkg) { runCatching { PluginPackage.list(pkg).map { it.path } }.getOrDefault(emptyList()) }

    fun v(key: String, def: String = "") = values[key] ?: def
    fun n(key: String, def: String) = v(key, def).toDoubleOrNull() ?: def.toDouble()
    fun args() = JSONObject().put("project", pluginId)

    fun go(work: (HandWriter) -> String) {
        if (busy) return
        busy = true
        val w = HandWriter(pkg)
        scope.launch {
            result = withContext(Dispatchers.Default) { runCatching { work(w) }.getOrElse { it.message ?: it.toString() } }
            if (w.pkg != pkg) onChange(w.pkg)
            busy = false
        }
    }

    fun call(list: (StudioWriter) -> List<McpTool>, name: String, a: JSONObject) = go { w -> list(w).first { it.name == name }.run(a) }

    @Composable
    fun field(key: String, label: String, def: String = "") =
        OutlinedTextField(v(key, def), { values[key] = it }, label = { Text(label) }, singleLine = true, modifier = Modifier.fillMaxWidth())

    @Composable
    fun pick(key: String, label: String, vararg ends: String) {
        field(key, label)
        Row(Modifier.horizontalScroll(rememberScrollState())) {
            files.filter { f -> ends.any { f.endsWith(it) } }.forEach { f -> TextButton(onClick = { values[key] = f }) { Text(f.substringAfterLast('/')) } }
        }
    }

    @Composable
    fun act(text: String, enabled: Boolean = true, onClick: () -> Unit) = Button(onClick, enabled = enabled && !busy) { Text(text) }

    @Composable
    fun head(text: String) = Text(text, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 12.dp))

    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize()) {
            Column(Modifier.systemBarsPadding().imePadding().padding(12.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("Tools", style = MaterialTheme.typography.titleLarge)
                    TextButton(onClose) { Text("Close") }
                }
                if (result.isNotEmpty()) Column(Modifier.heightIn(max = 160.dp).verticalScroll(rememberScrollState())) { Text(result) }
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    head("Physics (run the game first)")
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        act("Bodies") { go { PluginPhysics.mcpSnapshot(pluginId, 0, 60, true) } }
                        act("Contacts") { go { PluginPhysics.mcpContacts(pluginId, 0, 30) } }
                        act("Vehicles") { go { PluginPhysics.mcpVehicles(pluginId, 0) } }
                        act("Ray down") {
                            val from = floatArrayOf(n("rx", "0").toFloat(), 100f, n("rz", "0").toFloat())
                            go { PluginPhysics.mcpRaycast(pluginId, 0, from, floatArrayOf(0f, -1f, 0f), 200f, true) }
                        }
                    }
                    field("rx", "Ray X", "0"); field("rz", "Ray Z", "0")

                    head("Draw on a picture")
                    pick("sp", "Picture", ".png")
                    field("sc", "Colour", "#CC2222")
                    field("sx", "X (0 to 1)", "0.25"); field("sy", "Y (0 to 1)", "0.25"); field("ss", "Size (0 to 1)", "0.3")
                    fun stamp(s: JSONObject) = call(McpTextureGen::tools, "stamp_texture",
                        args().put("path", v("sp")).put("stamps", JSONArray().put(s.put("color", v("sc", "#CC2222")))))
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        val x = n("sx", "0.25"); val y = n("sy", "0.25"); val s = n("ss", "0.3")
                        act("Box") { stamp(JSONObject().put("kind", "rect").put("x", x).put("y", y).put("w", s).put("h", s)) }
                        act("Circle") { stamp(JSONObject().put("kind", "circle").put("x", x).put("y", y).put("r", s / 2)) }
                        act("Line") { stamp(JSONObject().put("kind", "line").put("x1", x).put("y1", y).put("x2", x + s).put("y2", y + s).put("width", 4)) }
                    }

                    head("Picture from the web")
                    field("url", "https link"); field("un", "Name")
                    Row { Checkbox(rights, { rights = it }); Text("I may use this picture") }
                    act("Download", rights) {
                        call(McpTextureMapTools::tools, "fetch_texture", args().put("url", v("url")).put("name", v("un")).put("confirm_rights", rights))
                    }

                    head("Remix a sound")
                    pick("rp", "Sound", ".wav")
                    pick("rl", "Second sound (optional)", ".wav")
                    field("pi", "Pitch (0.5 to 2)", "1"); field("vo", "Volume (0 to 2)", "1")
                    act("Remix") {
                        val a = args().put("path", v("rp")).put("pitch", n("pi", "1")).put("volume", n("vo", "1"))
                        if (v("rl").isNotBlank()) a.put("layer", v("rl"))
                        call(McpSounds::tools, "remix_sound", a)
                    }

                    head("Test particles")
                    field("pr", "Particles per second", "12"); field("pl", "Life (seconds)", "1.5")
                    act("Test") {
                        val e = JSONObject().put("rate", n("pr", "12")).put("life", n("pl", "1.5"))
                        go { McpMotion.checkParticles(args().put("particles", JSONObject().put("test", e))) }
                    }

                    head("Test animation states")
                    field("as", "State names, with commas", "idle, walk, run"); field("al", "Clip length (seconds)", "1")
                    act("Play states") {
                        val names = v("as", "idle, walk, run").split(',').map { it.trim().replace(Regex("[^A-Za-z0-9_]"), "_") }.filter { it.isNotEmpty() }.distinct()
                        if (names.isEmpty()) result = "Write at least one state name."
                        else {
                            val params = JSONObject(); val states = JSONObject(); val moves = JSONArray(); val steps = JSONArray(); val clips = JSONObject()
                            names.forEachIndexed { i, s ->
                                params.put("go_$s", "trigger"); states.put(s, JSONObject().put("clip", s)); clips.put(s, n("al", "1"))
                                moves.put(JSONObject().put("from", "any").put("to", s).put("when", "go_$s"))
                                if (i > 0) steps.put(JSONObject().put("at", i).put("trigger", "go_$s"))
                            }
                            val layer = JSONObject().put("start", names[0]).put("states", states).put("transitions", moves)
                            val machine = JSONObject().put("params", params).put("layers", JSONObject().put("base", layer))
                            go { McpMotion.checkAnim(args().put("machine", machine).put("steps", steps).put("clips", clips).put("seconds", names.size + 1)) }
                        }
                    }

                    head("Rename or move a file")
                    pick("mf", "File", ".png", ".wav", ".glb", ".lua", ".js", ".json")
                    field("mt", "New path")
                    act("Move") { call(McpFiles::tools, "move_file", args().put("path", v("mf")).put("new_path", v("mt"))) }

                    head("Saved games")
                    act("Show saves") {
                        go {
                            val prefix = "$pluginId/"
                            val saved = context.getSharedPreferences("plugin_saves", Context.MODE_PRIVATE).all
                                .filter { it.key.startsWith(prefix) }.entries.associate { it.key.removePrefix(prefix) to (it.value?.toString() ?: "") }
                            if (saved.isEmpty()) "No saved data." else savesText(saved)
                        }
                    }
                }
            }
        }
    }
}
