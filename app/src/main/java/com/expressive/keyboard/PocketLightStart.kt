package com.expressive.keyboard

import android.content.Context
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/*
 * 12.1.0 beta 64, PocketLight Phase 4: the start screen of the Studio, laid out like the template picker of Roblox Studio.
 *
 *   New            templates: 3D maps (Baseplate, Flat terrain, Village, Castle, Suburban, Racing, Pirate island, Western, City, Obby, Starting place, Capture the flag, Arena, Combat, Room, Empty map) and games (Starter game), plus your own templates
 *   My projects    your plugins; a tap opens the page of one plugin (Edit, Play, Duplicate, Make template, Export, Delete)
 *   My templates   templates you made or imported; a tap creates a project, or exports or deletes the template
 *   Import         a plugin .zip or .json as a template, after a check (see PocketLightTemplates.check)
 *
 * A project made here is a normal plugin, so it also shows up in Plugins and mods. The Studio opens on its scene file.
 */

private val SC_BG = Color(0xFF0A0A0C)
private val SC_SIDE = Color(0xFF0C1626)
private val SC_SEL = Color(0xFF16304F)
private val SC_CARD = Color(0xFF121218)
private val SC_BORDER = Color(0xFF26262B)
private val SC_BLUE = Color(0xFF8CB4F0)
private val SC_MUTED = Color(0xFFA1A1AA)
private val SC_BAD = Color(0xFFFF8A80)

/** The templates you made or imported: one plugin JSON per file in the app's own folder. */
internal object TemplateStore {
    private fun dir(c: Context) = File(c.applicationContext.filesDir, "pocketlight_templates")

    /** (file name, stored plugin JSON), by name. */
    fun list(c: Context): List<Pair<String, String>> =
        (dir(c).listFiles { f -> f.isFile && f.name.endsWith(".json") }?.sortedBy { it.name } ?: emptyList())
            .mapNotNull { f -> runCatching { f.name to f.readText() }.getOrNull() }

    /** Keeps a template (a second one with the same plugin id replaces the first). Returns the file name. */
    fun save(c: Context, stored: String): String {
        val base = PocketLightTemplates.storeName(stored) ?: throw IllegalArgumentException("The template has no usable id")
        val d = dir(c).apply { mkdirs() }
        File(d, "$base.json").writeText(stored)
        return "$base.json"
    }

    fun delete(c: Context, fileName: String) {
        if (fileName.contains('/') || fileName.contains("..")) return
        File(dir(c), fileName).delete()
    }
}

/** One card of the picker: a built-in template or one of yours. */
private class Entry(
    val key: String, val title: String, val body: String, val look: PocketLightTemplates.Look, val group: PocketLightTemplates.Group,
    val builtIn: PocketLightTemplates.Template?, val storeFile: String?, val stored: String?
)

/** Something a person asked to create: a name to ask for, and how to build the stored plugin from it. */
private class Pick(val entry: Entry)

@Composable
internal fun PocketLightStartPage(
    plugins: List<KeyboardPlugin>,
    onClose: () -> Unit,
    /** The Studio opens on this plugin; [scene] is the scene file it shows first, or null. */
    onOpenProject: (id: String, scene: String?) -> Unit
) {
    Dialog(
        onDismissRequest = onClose,
        properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnBackPress = true, dismissOnClickOutside = false, decorFitsSystemWindows = false)
    ) {
        HideSystemBarsInDialog()
        val dialogView = LocalView.current
        SideEffect {
            val w = (dialogView.parent as? DialogWindowProvider)?.window
            if (w != null) {
                val c = WindowCompat.getInsetsController(w, dialogView)
                c.isAppearanceLightStatusBars = false
                c.isAppearanceLightNavigationBars = false
            }
        }
        Surface(Modifier.fillMaxSize(), color = SC_BG) {
            StartBody(plugins, onClose, onOpenProject)
        }
    }
}

@Composable
private fun StartBody(plugins: List<KeyboardPlugin>, onClose: () -> Unit, onOpenProject: (String, String?) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var section by remember { mutableIntStateOf(0) }
    var tab by remember { mutableIntStateOf(0) }
    var pageId by remember { mutableStateOf<String?>(null) }
    var pick by remember { mutableStateOf<Pick?>(null) }
    var menuFor by remember { mutableStateOf<Entry?>(null) }
    var templatesRev by remember { mutableIntStateOf(0) }
    var importing by remember { mutableStateOf<ImportJob?>(null) }
    var exportStored by remember { mutableStateOf<Pair<String, String>?>(null) }   // file name stem, stored JSON
    var busy by remember { mutableStateOf(false) }

    // 12.3.0beta58: templates are big JSON files, so they are read and parsed off the main thread. null = still reading.
    val mineRead by produceState<List<Entry>?>(null, templatesRev) {
        value = withContext(Dispatchers.IO) {
            TemplateStore.list(context).mapNotNull { (file, stored) ->
                val info = PocketLightTemplates.info(stored) ?: return@mapNotNull null
                val isMap = info.scenes > 0
                Entry(
                    "t:$file", info.title, info.body.ifBlank { if (isMap) "A 3D map template" else "A game template" },
                    PocketLightTemplates.Look(0xFF2A3350.toInt(), 0xFF3F4C75.toInt(), 0xFF4A5568.toInt(), grid = false, pad = false, walls = false),
                    if (isMap) PocketLightTemplates.Group.MAP else PocketLightTemplates.Group.GAME, null, file, stored
                )
            }
        }
    }
    val mineEntries = mineRead.orEmpty()
    val builtInEntries = remember {
        PocketLightTemplates.BUILT_IN.map { Entry("b:" + it.id, uiL(it.title, it.ruTitle), uiL(it.body, it.ruBody), it.look, it.group, it, null, null) }
    }

    // the plugin zip chosen by the importer is read and checked off the main thread
    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) {
            busy = true
            scope.launch {
                val job = withContext(Dispatchers.IO) { readImport(context, uri) }
                busy = false
                importing = job
            }
        }
    }
    val zipLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri: Uri? ->
        val ex = exportStored
        exportStored = null
        if (uri != null && ex != null) scope.launch {
            val r = withContext(Dispatchers.IO) {
                runCatching {
                    val z = PluginPackage.toZip(ex.second) { mark -> PluginParser.mediaFile(context, ex.first, mark)?.readBytes() }
                    context.contentResolver.openOutputStream(uri, "wt")?.use { it.write(z.bytes) } ?: error("cannot open file")
                }
            }
            Toast.makeText(
                context,
                r.fold({ uiL("Saved the .zip", "Zip сохранён") }, { uiL("Could not build the .zip: ", "Не удалось собрать zip: ") + it.message }),
                Toast.LENGTH_LONG
            ).show()
        }
    }

    Row(Modifier.fillMaxSize().systemBarsPadding()) {
        // ---- the sidebar: back, New, My projects, My templates, Import
        Column(
            Modifier.width(104.dp).fillMaxHeight().background(SC_SIDE).verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            IconButton(onClick = onClose, modifier = Modifier.padding(top = 6.dp).size(44.dp)) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, uiL("Back", "Назад"), tint = Color.White)
            }
            SideItem(Icons.Rounded.Add, uiL("New", "Новый"), section == 0) { section = 0; pageId = null }
            SideItem(Icons.Rounded.Folder, uiL("My projects", "Мои проекты"), section == 1) { section = 1; pageId = null }
            SideItem(Icons.Rounded.Description, uiL("My templates", "Мои шаблоны"), section == 2) { section = 2; pageId = null }
            SideItem(Icons.Rounded.Download, uiL("Import", "Импорт"), false) {
                if (!busy) importLauncher.launch(arrayOf("application/zip", "application/json", "application/octet-stream", "text/plain", "*/*"))
            }
        }

        Column(Modifier.weight(1f).fillMaxHeight()) {
            val page = pageId?.let { id -> plugins.firstOrNull { it.id == id } }
            if (page != null) {
                ProjectPage(
                    page, onBack = { pageId = null },
                    onEdit = { onOpenProject(page.id, firstScene(page)) },
                    onExport = { stored -> exportStored = page.id to stored; zipLauncher.launch((PluginPackageName.of(page.id)) + ".zip") },
                    onTemplateSaved = { templatesRev++ }
                )
            } else when (section) {
                0 -> {
                    Row(Modifier.fillMaxWidth().padding(start = 16.dp, top = 8.dp), horizontalArrangement = Arrangement.spacedBy(22.dp)) {
                        TabText(uiL("All templates", "Все шаблоны"), tab == 0) { tab = 0 }
                        TabText(uiL("3D maps", "3D-карты"), tab == 1) { tab = 1 }
                        TabText(uiL("Games", "Игры"), tab == 2) { tab = 2 }
                    }
                    val all = builtInEntries + mineEntries
                    val shown = when (tab) {
                        1 -> all.filter { it.group == PocketLightTemplates.Group.MAP }
                        2 -> all.filter { it.group == PocketLightTemplates.Group.GAME }
                        else -> all
                    }
                    CardGrid(shown) { pick = Pick(it) }
                }
                1 -> {
                    val user = plugins.filter { !it.builtIn }
                    if (user.isEmpty()) {
                        EmptyNote(uiL("You have no projects yet. Pick a template under New.", "Проектов пока нет. Выберите шаблон в разделе «Новый»."))
                    } else {
                        LazyVerticalGrid(
                            GridCells.Adaptive(150.dp), contentPadding = PaddingValues(16.dp),
                            horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            items(user, key = { it.id }) { p ->
                                val scenes = p.files.keys.count { SceneFile.isScenePath(it) }
                                CardShell(
                                    title = p.name,
                                    body = (if (p.scriptEngine == PluginScriptEngine.LUA) "Lua" else "QuickJS") + " · v" + p.version +
                                        (if (scenes > 0) " · " + uiL("$scenes scene(s)", "сцен: $scenes") else ""),
                                    onClick = { pageId = p.id }
                                ) {
                                    Box(Modifier.fillMaxWidth().aspectRatio(16f / 10f).background(Color(0xFF1B2133)), contentAlignment = Alignment.Center) {
                                        Text(p.icon.ifBlank { "🎮" }, fontSize = 34.sp)
                                    }
                                }
                            }
                        }
                    }
                }
                else -> {
                    if (mineRead != null && mineEntries.isEmpty()) {
                        EmptyNote(
                            uiL(
                                "No templates of your own yet. Open one of your projects and press Make template, or use Import.",
                                "Своих шаблонов пока нет. Откройте проект и нажмите «Сделать шаблоном» или воспользуйтесь импортом."
                            )
                        )
                    } else CardGrid(mineEntries) { menuFor = it }
                }
            }
        }
    }

    // ---- create a project from a template
    pick?.let { pk ->
        CreateDialog(pk.entry, plugins, onDismiss = { pick = null }) { name, lua ->
            val e = pk.entry
            val id = PluginPackage.idFromName(name, plugins.map { it.id }.toSet())
            val made = runCatching {
                val b = e.builtIn
                if (b != null) PocketLightTemplates.newProject(b, id, name, lua) to PocketLightTemplates.startScene(b)
                else {
                    val st = PocketLightTemplates.retarget(e.stored.orEmpty(), id, name)
                    st to firstSceneOf(st)
                }
            }
            made.onSuccess { (stored, scene) ->
                // off until Play: a new project is edited in the Studio, it does not draw on the keyboard by itself
                PluginRepository.importText(context, stored, startOn = false)
                    .onSuccess { pick = null; onOpenProject(it.id, scene) }
                    .onFailure { Toast.makeText(context, it.message ?: "", Toast.LENGTH_LONG).show() }
            }.onFailure { Toast.makeText(context, it.message ?: "", Toast.LENGTH_LONG).show() }
        }
    }

    // ---- one of your templates: create, export or delete
    menuFor?.let { e ->
        AlertDialog(
            onDismissRequest = { menuFor = null },
            title = { Text(e.title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            text = { Text(e.body, style = androidx.compose.material3.MaterialTheme.typography.bodyMedium) },
            confirmButton = {
                Row {
                    TextButton(onClick = { menuFor = null; pick = Pick(e) }) { Text(uiL("Create project", "Создать проект")) }
                    TextButton(onClick = {
                        menuFor = null
                        val stored = e.stored.orEmpty()
                        exportStored = (PocketLightTemplates.storeName(stored) ?: "template") to stored
                        zipLauncher.launch((PocketLightTemplates.storeName(stored) ?: "template") + ".zip")
                    }) { Text(uiL("Export .zip", "Экспорт .zip")) }
                }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = { e.storeFile?.let { TemplateStore.delete(context, it) }; templatesRev++; menuFor = null }) {
                        Text(uiL("Delete", "Удалить"), color = SC_BAD)
                    }
                    TextButton(onClick = { menuFor = null }) { Text(tr("Cancel")) }
                }
            }
        )
    }

    // ---- the importer: what the check found, then keep or cancel
    importing?.let { job ->
        AlertDialog(
            onDismissRequest = { importing = null },
            title = { Text(uiL("Import template", "Импорт шаблона")) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (job.error != null) Text(job.error, color = SC_BAD)
                    else {
                        Text(job.title, fontWeight = FontWeight.SemiBold)
                        job.check?.problems?.forEach { Text("✕ $it", color = SC_BAD, fontSize = 13.sp) }
                        job.check?.warnings?.forEach { Text("! $it", fontSize = 13.sp) }
                        if (job.check?.ok == true) Text(
                            uiL(
                                "It is kept under My templates. Nothing in it runs until you make a project from it and press Play.",
                                "Он сохранится в «Моих шаблонах». Ничего из него не запускается, пока вы не создадите проект и не нажмёте «Играть»."
                            ),
                            fontSize = 13.sp
                        )
                    }
                }
            },
            confirmButton = {
                if (job.error == null && job.check?.ok == true) TextButton(onClick = {
                    importing = null
                    runCatching {
                        val marked = if (PocketLightTemplates.hasTemplateMark(job.stored)) job.stored
                        else PocketLightTemplates.makeTemplate(job.stored, job.title, PocketLightTemplates.info(job.stored)?.body.orEmpty())
                        TemplateStore.save(context, marked)
                    }.onSuccess { templatesRev++; section = 2; pageId = null }
                        .onFailure { Toast.makeText(context, it.message ?: "", Toast.LENGTH_LONG).show() }
                }) { Text(uiL("Add template", "Добавить шаблон")) }
            },
            dismissButton = { TextButton(onClick = { importing = null }) { Text(tr("Cancel")) } }
        )
    }
}

/** A file picked in the importer, read and checked. [error] is set when it could not be read at all. */
private class ImportJob(val title: String, val stored: String, val check: PocketLightTemplates.Check?, val error: String?)

private fun readImport(context: Context, uri: Uri): ImportJob {
    val app = context.applicationContext
    val tmp = File.createTempFile("pl_template", ".tmp", app.cacheDir)
    val staging = File(app.cacheDir, "pl_template_media")
    return try {
        app.contentResolver.openInputStream(uri)?.use { input ->
            tmp.outputStream().use { out ->
                val buf = ByteArray(64 * 1024)
                var total = 0L
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    total += n
                    require(total <= 32L * 1024 * 1024) { "The file is larger than 32 MB. A template holds small files only" }
                    out.write(buf, 0, n)
                }
            }
        } ?: return ImportJob("", "", null, "Could not open the file")
        val isZip = tmp.inputStream().use { it.read() == 'P'.code && it.read() == 'K'.code }
        val stored = if (isZip) {
            staging.deleteRecursively()
            PluginParser.zipFileToJson(tmp, staging)
        } else {
            val t = tmp.readText().removePrefix("\uFEFF").trim()
            require(t.startsWith("{")) { "This is not a plugin: expected a .zip or a plugin .json" }
            t
        }
        val check = PocketLightTemplates.check(stored)
        val title = PocketLightTemplates.info(stored)?.title.orEmpty().ifBlank { "Template" }
        ImportJob(title, stored, check, null)
    } catch (e: Exception) {
        ImportJob("", "", null, e.message ?: "Could not read the file")
    } finally {
        tmp.delete()
        staging.deleteRecursively()
    }
}

/** The scene file a project opens on: `scenes/main.json` if it has one, else the first scene file. */
private fun firstScene(p: KeyboardPlugin): String? {
    val scenes = p.files.keys.filter { SceneFile.isScenePath(it) }.sorted()
    return if (PocketLightTemplates.MAIN_SCENE in scenes) PocketLightTemplates.MAIN_SCENE else scenes.firstOrNull()
}

private fun firstSceneOf(stored: String): String? {
    val scenes = runCatching { PluginPackage.list(stored).map { it.path }.filter { SceneFile.isScenePath(it) }.sorted() }.getOrDefault(emptyList())
    return if (PocketLightTemplates.MAIN_SCENE in scenes) PocketLightTemplates.MAIN_SCENE else scenes.firstOrNull()
}

/** A plugin id as a file name stem. */
private object PluginPackageName {
    fun of(id: String) = id.replace(Regex("[^A-Za-z0-9._-]"), "_").ifBlank { "plugin" }
}

// ---------------------------------------------------------------------------------------------------- pieces

@Composable
private fun SideItem(icon: ImageVector, label: String, selected: Boolean, onClick: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().background(if (selected) SC_SEL else Color.Transparent).clickable(onClick = onClick).padding(vertical = 12.dp, horizontal = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Icon(icon, null, tint = if (selected) SC_BLUE else Color.White, modifier = Modifier.size(24.dp))
        Text(label, color = if (selected) SC_BLUE else Color.White, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun TabText(text: String, selected: Boolean, onClick: () -> Unit) {
    Column(Modifier.clickable(onClick = onClick).padding(vertical = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(text, color = if (selected) Color.White else SC_MUTED, fontSize = 15.sp, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal)
        Box(Modifier.padding(top = 4.dp).height(2.dp).width(if (selected) 36.dp else 0.dp).background(SC_BLUE))
    }
}

@Composable
private fun EmptyNote(text: String) {
    Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
        Text(text, color = SC_MUTED, fontSize = 15.sp)
    }
}

@Composable
private fun CardGrid(entries: List<Entry>, onPick: (Entry) -> Unit) {
    LazyVerticalGrid(
        GridCells.Adaptive(150.dp), contentPadding = PaddingValues(16.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        items(entries, key = { it.key }) { e ->
            CardShell(title = e.title, body = e.body, onClick = { onPick(e) }) { Thumb(e.look) }
        }
    }
}

@Composable
private fun CardShell(title: String, body: String, onClick: () -> Unit, picture: @Composable () -> Unit) {
    Column(
        Modifier.clip(RoundedCornerShape(14.dp)).background(SC_CARD).border(1.dp, SC_BORDER, RoundedCornerShape(14.dp)).clickable(onClick = onClick)
    ) {
        picture()
        Column(Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
            Text(title, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(body, color = SC_MUTED, fontSize = 11.sp, lineHeight = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp))
        }
    }
}

/** A small drawing of a template: sky, ground, and its grid, pad or walls. Plain shapes: no GL view, so twelve cards cost nothing. */
@Composable
private fun Thumb(look: PocketLightTemplates.Look) {
    Canvas(Modifier.fillMaxWidth().aspectRatio(16f / 10f)) {
        val w = size.width
        val h = size.height
        val horizon = h * 0.46f
        drawRect(Brush.verticalGradient(listOf(Color(look.skyTop), Color(look.skyBottom)), startY = 0f, endY = horizon), size = Size(w, horizon))
        drawRect(Color(look.ground), topLeft = Offset(0f, horizon), size = Size(w, h - horizon))
        if (look.grid) {
            val line = Color.White.copy(alpha = 0.18f)
            for (i in -7..7) drawLine(line, Offset(w / 2f + i * w * 0.02f, horizon), Offset(w / 2f + i * w * 0.24f, h), strokeWidth = 1.5f)
            for (k in 1..5) {
                val t = k / 5f
                val y = horizon + (h - horizon) * t * t
                drawLine(line, Offset(0f, y), Offset(w, y), strokeWidth = 1.5f)
            }
        }
        if (look.walls) {
            val wall = Color(0xFFD9D4CC)
            val side = Color(0xFFBDB8B0)
            drawRect(wall, topLeft = Offset(w * 0.22f, h * 0.2f), size = Size(w * 0.56f, h * 0.4f))
            val left = Path().apply {
                moveTo(0f, h * 0.05f); lineTo(w * 0.22f, h * 0.2f); lineTo(w * 0.22f, h * 0.6f); lineTo(0f, h * 0.9f); close()
            }
            drawPath(left, side)
            val right = Path().apply {
                moveTo(w, h * 0.05f); lineTo(w * 0.78f, h * 0.2f); lineTo(w * 0.78f, h * 0.6f); lineTo(w, h * 0.9f); close()
            }
            drawPath(right, side)
            drawCircle(Color(0xFFFFE3B0), radius = h * 0.04f, center = Offset(w / 2f, h * 0.27f))
        }
        if (look.pad) {
            val pad = Path().apply {
                moveTo(w * 0.42f, h * 0.66f); lineTo(w * 0.58f, h * 0.66f); lineTo(w * 0.64f, h * 0.8f); lineTo(w * 0.36f, h * 0.8f); close()
            }
            drawPath(pad, Color(0xFFEDEFF3))
            drawCircle(Color(0xFF181B2B), radius = h * 0.035f, center = Offset(w / 2f, h * 0.73f))
        }
        if (look.kind.isNotEmpty()) scenery(look.kind, w, h)
    }
}

/** One small house: a wall and a roof. x is the middle of the wall, base the line it stands on. */
private fun DrawScope.house(x: Float, base: Float, width: Float, height: Float, wall: Long, roof: Long) {
    drawRect(Color(wall), topLeft = Offset(x - width / 2f, base - height), size = Size(width, height))
    val r = Path().apply {
        moveTo(x - width * 0.6f, base - height); lineTo(x + width * 0.6f, base - height); lineTo(x, base - height - height * 0.55f); close()
    }
    drawPath(r, Color(roof))
}

private fun DrawScope.tree(x: Float, base: Float, r: Float) {
    drawRect(Color(0xFF6B4A2B), topLeft = Offset(x - r * 0.15f, base - r * 0.9f), size = Size(r * 0.3f, r * 0.9f))
    drawCircle(Color(0xFF2F7A3A), radius = r, center = Offset(x, base - r * 1.4f))
}

/** What each built-in map looks like on its card: a few flat shapes on the sky and the ground that [Thumb] already drew. */
private fun DrawScope.scenery(kind: String, w: Float, h: Float) {
    val hz = h * 0.46f
    val road = Path().apply { moveTo(w * 0.47f, hz); lineTo(w * 0.53f, hz); lineTo(w * 0.8f, h); lineTo(w * 0.2f, h); close() }
    when (kind) {
        "village" -> {
            drawPath(road, Color(0xFFC9A46A))
            house(w * 0.18f, hz + h * 0.14f, w * 0.16f, h * 0.14f, 0xFFB5543A, 0xFF6B3A2A)
            house(w * 0.80f, hz + h * 0.12f, w * 0.15f, h * 0.13f, 0xFFD9C7A0, 0xFF8A3A2A)
            house(w * 0.36f, hz + h * 0.06f, w * 0.1f, h * 0.09f, 0xFFD9C7A0, 0xFF6B3A2A)
            house(w * 0.64f, hz + h * 0.05f, w * 0.09f, h * 0.08f, 0xFFB5543A, 0xFF8A3A2A)
            tree(w * 0.07f, hz + h * 0.3f, h * 0.07f)
            tree(w * 0.93f, hz + h * 0.32f, h * 0.08f)
        }
        "castle" -> {
            drawPath(road, Color(0xFFC9A46A))
            drawRect(Color(0xFF9A9CA3), topLeft = Offset(w * 0.2f, hz - h * 0.12f), size = Size(w * 0.6f, h * 0.3f))
            for (i in 0 until 7) drawRect(Color(0xFF9A9CA3), topLeft = Offset(w * 0.2f + i * w * 0.1f, hz - h * 0.17f), size = Size(w * 0.05f, h * 0.06f))
            drawRect(Color(0xFF3A2A20), topLeft = Offset(w * 0.45f, hz + h * 0.02f), size = Size(w * 0.1f, h * 0.16f))
            for (x in listOf(0.17f, 0.83f)) {
                drawRect(Color(0xFF85878F), topLeft = Offset(w * x - w * 0.05f, hz - h * 0.25f), size = Size(w * 0.1f, h * 0.43f))
                drawPath(Path().apply { moveTo(w * x - w * 0.06f, hz - h * 0.25f); lineTo(w * x + w * 0.06f, hz - h * 0.25f); lineTo(w * x, hz - h * 0.38f); close() }, Color(0xFFB03A2E))
            }
            drawRect(Color(0xFF7A7C84), topLeft = Offset(w * 0.4f, hz - h * 0.3f), size = Size(w * 0.2f, h * 0.2f))
        }
        "suburban" -> {
            drawPath(Path().apply { moveTo(w * 0.46f, hz); lineTo(w * 0.54f, hz); lineTo(w * 0.72f, h); lineTo(w * 0.28f, h); close() }, Color(0xFF3F434B))
            drawLine(Color(0xFFF2C94C), Offset(w * 0.5f, hz), Offset(w * 0.5f, h), strokeWidth = 2f)
            house(w * 0.2f, hz + h * 0.22f, w * 0.2f, h * 0.16f, 0xFFE6DCC8, 0xFF8A3A2A)
            house(w * 0.82f, hz + h * 0.2f, w * 0.2f, h * 0.15f, 0xFFC9D6E6, 0xFF3A4A6A)
            house(w * 0.36f, hz + h * 0.07f, w * 0.1f, h * 0.08f, 0xFFE6DCC8, 0xFF3A4A6A)
            house(w * 0.64f, hz + h * 0.07f, w * 0.1f, h * 0.08f, 0xFFD9B8A0, 0xFF8A3A2A)
            drawRect(Color(0xFFC0392B), topLeft = Offset(w * 0.52f, h * 0.78f), size = Size(w * 0.09f, h * 0.07f))
        }
        "racing" -> {
            drawOval(Color(0xFF3F434B), topLeft = Offset(w * 0.1f, hz + h * 0.06f), size = Size(w * 0.8f, h * 0.44f))
            drawOval(Color(0xFF5E983F), topLeft = Offset(w * 0.27f, hz + h * 0.14f), size = Size(w * 0.46f, h * 0.26f))
            for (i in 0 until 8) drawRect(if (i % 2 == 0) Color(0xFFC0392B) else Color.White, topLeft = Offset(w * 0.72f + i * 0.0f, hz + h * 0.2f + i * h * 0.012f), size = Size(w * 0.03f, h * 0.012f))
            drawRect(Color(0xFF4B5563), topLeft = Offset(w * 0.84f, hz - h * 0.06f), size = Size(w * 0.02f, h * 0.2f))
            drawRect(Color(0xFF4B5563), topLeft = Offset(w * 0.96f, hz - h * 0.06f), size = Size(w * 0.02f, h * 0.2f))
            drawRect(Color(0xFFC0392B), topLeft = Offset(w * 0.83f, hz - h * 0.1f), size = Size(w * 0.16f, h * 0.05f))
            drawRect(Color(0xFF9A9CA3), topLeft = Offset(w * 0.06f, hz - h * 0.02f), size = Size(w * 0.2f, h * 0.07f))
        }
        "pirate" -> {
            drawOval(Color(0xFFE8D8A0), topLeft = Offset(w * 0.12f, hz + h * 0.02f), size = Size(w * 0.55f, h * 0.36f))
            drawOval(Color(0xFF5FA244), topLeft = Offset(w * 0.2f, hz + h * 0.06f), size = Size(w * 0.39f, h * 0.26f))
            drawRect(Color(0xFF6B4A2B), topLeft = Offset(w * 0.4f, hz - h * 0.12f), size = Size(w * 0.015f, h * 0.24f))
            drawCircle(Color(0xFF2F7A3A), radius = h * 0.07f, center = Offset(w * 0.4f, hz - h * 0.12f))
            drawPath(Path().apply { moveTo(w * 0.72f, hz + h * 0.16f); lineTo(w * 0.94f, hz + h * 0.16f); lineTo(w * 0.9f, hz + h * 0.26f); lineTo(w * 0.76f, hz + h * 0.26f); close() }, Color(0xFF6B4A2B))
            drawRect(Color(0xFF4A3220), topLeft = Offset(w * 0.825f, hz - h * 0.1f), size = Size(w * 0.012f, h * 0.26f))
            drawRect(Color(0xFFF1EBDD), topLeft = Offset(w * 0.77f, hz - h * 0.06f), size = Size(w * 0.12f, h * 0.14f))
        }
        "western" -> {
            drawPath(road, Color(0xFFC49A5A))
            for ((x, hh) in listOf(0.2f to 0.18f, 0.8f to 0.2f, 0.36f to 0.1f, 0.64f to 0.11f)) {
                val b = hz + h * (hh * 0.9f)
                drawRect(Color(0xFF8A5A33), topLeft = Offset(w * x - w * 0.09f, b - h * hh), size = Size(w * 0.18f, h * hh))
                drawRect(Color(0xFF6B4423), topLeft = Offset(w * x - w * 0.1f, b - h * hh - h * 0.03f), size = Size(w * 0.2f, h * 0.03f))
            }
            drawRect(Color(0xFF6B4423), topLeft = Offset(w * 0.5f - w * 0.035f, hz - h * 0.22f), size = Size(w * 0.07f, h * 0.1f))
            drawRect(Color(0xFF4A3220), topLeft = Offset(w * 0.5f - w * 0.005f, hz - h * 0.12f), size = Size(w * 0.01f, h * 0.14f))
            drawRect(Color(0xFF3F8A3A), topLeft = Offset(w * 0.06f, hz + h * 0.22f), size = Size(w * 0.02f, h * 0.1f))
            drawRect(Color(0xFF3F8A3A), topLeft = Offset(w * 0.93f, hz + h * 0.26f), size = Size(w * 0.02f, h * 0.1f))
        }
        "city" -> {
            val cols = listOf(0xFF8E98A8, 0xFF6F7C92, 0xFFA9B2BF, 0xFF5E6A80)
            val hs = listOf(0.34f, 0.5f, 0.28f, 0.62f, 0.4f, 0.55f, 0.3f)
            for (i in hs.indices) {
                val x = w * (0.04f + i * 0.14f)
                drawRect(Color(cols[i % 4]), topLeft = Offset(x, hz + h * 0.1f - h * hs[i]), size = Size(w * 0.12f, h * hs[i]))
                for (r in 0 until 3) drawRect(Color(0xFFFFE9B0), topLeft = Offset(x + w * 0.02f, hz + h * 0.1f - h * hs[i] + h * 0.05f + r * h * 0.07f), size = Size(w * 0.03f, h * 0.025f))
            }
            drawPath(road, Color(0xFF2E3138))
        }
        "obby" -> {
            val cols = listOf(0xFF2E86DE, 0xFF2ECC71, 0xFFF1C40F, 0xFFE67E22, 0xFF9B59B6)
            for (i in 0 until 5) {
                val t = 1f - i * 0.17f
                val y = h * 0.92f - i * h * 0.1f
                val sz = w * 0.16f * t
                val x = w * (0.5f + (if (i % 2 == 0) -0.08f else 0.1f) * t)
                drawRect(Color(cols[i]), topLeft = Offset(x - sz / 2f, y - sz * 0.35f), size = Size(sz, sz * 0.35f))
            }
            drawRect(Color(0xFFF2C230), topLeft = Offset(w * 0.5f - w * 0.05f, hz + h * 0.02f), size = Size(w * 0.1f, h * 0.04f))
        }
        "start" -> {
            drawOval(Color(0xFF3A8FD9), topLeft = Offset(w * 0.1f, hz + h * 0.2f), size = Size(w * 0.24f, h * 0.14f))
            house(w * 0.74f, hz + h * 0.14f, w * 0.14f, h * 0.12f, 0xFFB5543A, 0xFF6B3A2A)
            tree(w * 0.9f, hz + h * 0.22f, h * 0.07f)
            tree(w * 0.06f, hz + h * 0.14f, h * 0.06f)
            drawPath(Path().apply { moveTo(w * 0.42f, h * 0.66f); lineTo(w * 0.58f, h * 0.66f); lineTo(w * 0.64f, h * 0.8f); lineTo(w * 0.36f, h * 0.8f); close() }, Color(0xFFEDEFF3))
            drawCircle(Color(0xFF181B2B), radius = h * 0.035f, center = Offset(w / 2f, h * 0.73f))
        }
        "ctf" -> {
            drawRect(Color(0xFFB03A2E), topLeft = Offset(w * 0.06f, hz + h * 0.1f), size = Size(w * 0.24f, h * 0.3f))
            drawRect(Color(0xFF2E6DB0), topLeft = Offset(w * 0.7f, hz + h * 0.1f), size = Size(w * 0.24f, h * 0.3f))
            drawLine(Color.White, Offset(w * 0.5f, hz + h * 0.04f), Offset(w * 0.5f, h), strokeWidth = 2f)
            drawRect(Color(0xFF4A3220), topLeft = Offset(w * 0.16f, hz - h * 0.12f), size = Size(w * 0.01f, h * 0.2f))
            drawRect(Color(0xFFE74C3C), topLeft = Offset(w * 0.17f, hz - h * 0.12f), size = Size(w * 0.07f, h * 0.05f))
            drawRect(Color(0xFF4A3220), topLeft = Offset(w * 0.83f, hz - h * 0.12f), size = Size(w * 0.01f, h * 0.2f))
            drawRect(Color(0xFF3498DB), topLeft = Offset(w * 0.76f, hz - h * 0.12f), size = Size(w * 0.07f, h * 0.05f))
        }
        "arena" -> {
            drawOval(Color(0xFFB4B7BE), topLeft = Offset(w * 0.1f, hz - h * 0.02f), size = Size(w * 0.8f, h * 0.5f))
            drawOval(Color(0xFF8A8D93), topLeft = Offset(w * 0.2f, hz + h * 0.05f), size = Size(w * 0.6f, h * 0.36f))
            drawOval(Color(0xFFE0A93A), topLeft = Offset(w * 0.42f, hz + h * 0.16f), size = Size(w * 0.16f, h * 0.1f))
            for ((x, y) in listOf(0.28f to 0.14f, 0.72f to 0.14f, 0.2f to 0.28f, 0.8f to 0.28f)) drawRect(Color(0xFFD9DCE2), topLeft = Offset(w * x, hz + h * y - h * 0.1f), size = Size(w * 0.03f, h * 0.1f))
        }
        "combat" -> {
            for (i in 0 until 5) drawRect(Color(0xFFB59A62), topLeft = Offset(w * (0.26f + i * 0.1f), hz + h * 0.3f), size = Size(w * 0.09f, h * 0.05f))
            drawRect(Color(0xFF6B4A2B), topLeft = Offset(w * 0.46f, hz - h * 0.06f), size = Size(w * 0.08f, h * 0.2f))
            drawRect(Color(0xFF4A3220), topLeft = Offset(w * 0.44f, hz - h * 0.12f), size = Size(w * 0.12f, h * 0.07f))
            drawRect(Color(0xFF8E6B45), topLeft = Offset(w * 0.12f, hz + h * 0.14f), size = Size(w * 0.08f, h * 0.07f))
            drawRect(Color(0xFF8E6B45), topLeft = Offset(w * 0.8f, hz + h * 0.18f), size = Size(w * 0.09f, h * 0.08f))
            drawRect(Color.White, topLeft = Offset(w * 0.62f, hz + h * 0.1f), size = Size(w * 0.04f, h * 0.04f))
            drawRect(Color(0xFFE74C3C), topLeft = Offset(w * 0.635f, hz + h * 0.1f + h * 0.012f), size = Size(w * 0.01f, h * 0.016f))
        }
    }
}

// ---------------------------------------------------------------------------------------------------- dialogs and the project page

@Composable
private fun CreateDialog(entry: Entry, plugins: List<KeyboardPlugin>, onDismiss: () -> Unit, onCreate: (name: String, lua: Boolean) -> Unit) {
    var name by remember(entry.key) { mutableStateOf(entry.title) }
    var lua by remember(entry.key) { mutableStateOf(true) }
    val fixedLanguage = entry.builtIn == null
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(uiL("New project", "Новый проект")) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(entry.body, fontSize = 13.sp)
                OutlinedTextField(value = name, onValueChange = { name = it }, singleLine = true, label = { Text(tr("Plugin name")) })
                if (!fixedLanguage) Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    FilterChip(selected = lua, onClick = { lua = true }, label = { Text("Lua") })
                    FilterChip(selected = !lua, onClick = { lua = false }, label = { Text("QuickJS") })
                }
                if (plugins.any { !it.builtIn && it.name.equals(name.trim(), ignoreCase = true) }) {
                    Text(uiL("A project with this name exists. The new one gets its own id.", "Проект с таким именем уже есть. У нового будет свой id."), fontSize = 12.sp, color = SC_MUTED)
                }
            }
        },
        confirmButton = { TextButton(enabled = name.isNotBlank(), onClick = { onCreate(name.trim(), lua) }) { Text(tr("Create")) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr("Cancel")) } }
    )
}

@Composable
private fun ProjectPage(
    p: KeyboardPlugin,
    onBack: () -> Unit,
    onEdit: () -> Unit,
    onExport: (stored: String) -> Unit,
    onTemplateSaved: () -> Unit
) {
    val context = LocalContext.current
    var confirmDelete by remember(p.id) { mutableStateOf(false) }
    var makeTemplate by remember(p.id) { mutableStateOf(false) }
    var exporting by remember(p.id) { mutableStateOf(false) }
    val enabled = PluginRepository.isEnabled(p.id)
    val scenes = p.files.keys.count { SceneFile.isScenePath(it) }
    val lua = p.scriptEngine == PluginScriptEngine.LUA

    fun storedOrToast(): String? {
        val s = PluginRepository.exportSource(context, p)?.second
        if (s == null) Toast.makeText(context, uiL("The plugin file could not be read", "Файл плагина не удалось прочитать"), Toast.LENGTH_LONG).show()
        return s
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            IconButton(onClick = onBack, modifier = Modifier.size(40.dp).background(SC_CARD, CircleShape).border(1.dp, SC_BORDER, CircleShape)) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, uiL("Back", "Назад"), tint = Color.White)
            }
            Text(p.icon.ifBlank { "🎮" }, fontSize = 28.sp)
            Column(Modifier.weight(1f)) {
                Text(p.name, color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    (if (lua) "Lua" else "QuickJS") + " · v" + p.version + " · " + p.id + (if (scenes > 0) " · " + uiL("$scenes scene(s)", "сцен: $scenes") else ""),
                    color = SC_MUTED, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis
                )
            }
        }
        if (p.description.isNotBlank()) Text(p.description, color = SC_MUTED, fontSize = 14.sp)
        Text(
            if (enabled) uiL("On in the keyboard. It shows when the keyboard opens.", "Включён в клавиатуре. Показывается при её открытии.")
            else uiL("Off in the keyboard.", "Выключен в клавиатуре."),
            color = if (enabled) SC_BLUE else SC_MUTED, fontSize = 13.sp
        )

        Button(
            onClick = onEdit, modifier = Modifier.fillMaxWidth().height(48.dp), shape = RoundedCornerShape(24.dp),
            colors = ButtonDefaults.buttonColors(containerColor = SC_BLUE, contentColor = Color.Black)
        ) {
            Icon(Icons.Rounded.Edit, null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(uiL("Edit in Studio", "Править в Studio"), fontWeight = FontWeight.SemiBold)
        }
        OutlinedButton(
            onClick = { PluginRepository.setEnabled(context, p.id, !enabled) },
            modifier = Modifier.fillMaxWidth().height(46.dp), shape = RoundedCornerShape(23.dp),
            border = BorderStroke(1.dp, SC_BLUE), colors = ButtonDefaults.outlinedButtonColors(contentColor = SC_BLUE)
        ) {
            Text(if (enabled) uiL("Turn off in the keyboard", "Выключить в клавиатуре") else uiL("Play: turn on in the keyboard", "Играть: включить в клавиатуре"))
        }
        // 12.3.0 beta 52: recovery without opening the scene
        var safe by remember(p.id) { SafeGraphics.init(context.filesDir); mutableStateOf(SafeGraphics.isOn(p.id)) }
        OutlinedButton(
            onClick = {
                if (SafeGraphics.set(p.id, !safe)) {
                    safe = !safe
                    GlSupport.touchScenes(p.id)
                    ScriptHost.log(p.id, "safe graphics " + if (safe) "on" else "off")
                } else Toast.makeText(context, uiL("Could not save the switch", "Не удалось сохранить переключатель"), Toast.LENGTH_LONG).show()
            },
            modifier = Modifier.fillMaxWidth().height(46.dp), shape = RoundedCornerShape(23.dp),
            border = BorderStroke(1.dp, SC_BLUE), colors = ButtonDefaults.outlinedButtonColors(contentColor = SC_BLUE)
        ) {
            Text(if (safe) uiL("Safe graphics: ON (tap to turn off)", "Безопасная графика: ВКЛ (нажмите, чтобы выключить)") else uiL("Scene crashes or lags? Safe graphics", "Сцена падает или тормозит? Безопасная графика"))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            ActionButton(Icons.Rounded.ContentCopy, uiL("Duplicate", "Дублировать"), Modifier.weight(1f)) {
                val stored = storedOrToast() ?: return@ActionButton
                val taken = PluginRepository.plugins.map { it.id }.toSet()
                val newName = p.name + " " + uiL("copy", "копия")
                val id = PluginPackage.idFromName(newName, taken)
                runCatching { PluginRepository.importText(context, PocketLightTemplates.retarget(stored, id, newName), startOn = false).getOrThrow() }
                    .onSuccess { Toast.makeText(context, uiL("Made \"$newName\"", "Создан «$newName»"), Toast.LENGTH_SHORT).show() }
                    .onFailure { Toast.makeText(context, it.message ?: "", Toast.LENGTH_LONG).show() }
            }
            ActionButton(Icons.Rounded.Description, uiL("Make template", "Сделать шаблоном"), Modifier.weight(1f)) { makeTemplate = true }
            ActionButton(Icons.Rounded.Share, uiL("Export", "Экспорт"), Modifier.weight(1f)) { exporting = true }
            ActionButton(Icons.Rounded.Delete, uiL("Delete", "Удалить"), Modifier.weight(1f), danger = true) { confirmDelete = true }
        }
        Text(
            uiL(
                "Saved versions of this project are in the Studio (the versions button in its top bar).",
                "Сохранённые версии проекта — в Studio (кнопка версий в верхней панели)."
            ),
            color = SC_MUTED, fontSize = 12.sp
        )
    }

    // always composed, so the file picker can answer after the dialog has closed
    GameExportDialogs(
        p, show = exporting, onClose = { exporting = false },
        onProject = { storedOrToast()?.let { onExport(it) } }
    )

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text(uiL("Delete \"${p.name}\"?", "Удалить «${p.name}»?")) },
            text = { Text(uiL("The project and its files are removed from the keyboard. Export it first if you want to keep a copy.", "Проект и его файлы будут удалены из клавиатуры. Сначала сделайте экспорт, если нужна копия.")) },
            confirmButton = { TextButton(onClick = { confirmDelete = false; PluginRepository.delete(context, p.id); onBack() }) { Text(uiL("Delete", "Удалить"), color = SC_BAD) } },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text(tr("Cancel")) } }
        )
    }
    if (makeTemplate) {
        var title by remember(p.id) { mutableStateOf(p.name) }
        var body by remember(p.id) { mutableStateOf(p.description) }
        AlertDialog(
            onDismissRequest = { makeTemplate = false },
            title = { Text(uiL("Make template", "Сделать шаблоном")) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = title, onValueChange = { title = it }, singleLine = true, label = { Text(uiL("Template name", "Название шаблона")) })
                    OutlinedTextField(value = body, onValueChange = { body = it }, maxLines = 3, label = { Text(uiL("Description", "Описание")) })
                    Text(
                        uiL("A copy of the project is kept under My templates. Big files (music, large pictures) are not kept.", "Копия проекта сохранится в «Моих шаблонах». Большие файлы (музыка, крупные картинки) не сохраняются."),
                        fontSize = 12.sp, color = SC_MUTED
                    )
                }
            },
            confirmButton = {
                TextButton(enabled = title.isNotBlank(), onClick = {
                    val stored = storedOrToast()
                    makeTemplate = false
                    if (stored != null) {
                        val result = runCatching {
                            val marked = PocketLightTemplates.makeTemplate(stored, title.trim(), body.trim())
                            val c = PocketLightTemplates.check(marked)
                            require(c.ok) { c.problems.first() }
                            TemplateStore.save(context, marked)
                        }
                        result.onSuccess {
                            onTemplateSaved()
                            Toast.makeText(context, uiL("Saved under My templates", "Сохранено в «Моих шаблонах»"), Toast.LENGTH_SHORT).show()
                        }.onFailure { Toast.makeText(context, it.message ?: "", Toast.LENGTH_LONG).show() }
                    }
                }) { Text(tr("Create")) }
            },
            dismissButton = { TextButton(onClick = { makeTemplate = false }) { Text(tr("Cancel")) } }
        )
    }
}

@Composable
private fun ActionButton(icon: ImageVector, label: String, modifier: Modifier, danger: Boolean = false, onClick: () -> Unit) {
    val tint = if (danger) SC_BAD else Color.White
    Column(
        modifier.clip(RoundedCornerShape(14.dp)).background(SC_CARD).border(1.dp, SC_BORDER, RoundedCornerShape(14.dp)).clickable(onClick = onClick).padding(vertical = 10.dp, horizontal = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Icon(icon, null, tint = tint, modifier = Modifier.size(22.dp))
        Text(label, color = tint, fontSize = 11.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}
