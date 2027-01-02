package com.expressive.keyboard

import androidx.compose.ui.graphics.Color
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/*
 * 12.2.0 beta 15, PocketLight Shaders: the material list, on the left of the shader editor (the model is MaterialList.kt).
 *
 * It lists the material slots and the objects of the scene file that is open in the Scene tab. Tap a row to pick it (it is marked); when
 * the row has a shader, that shader file opens in the editor. The buttons act on the row that was tapped last:
 *  - + Material   makes a slot that names the shader that is open in the editor, and picks it.
 *  - Use shader   puts the open shader on the picked slot or object.
 *  - No shader    takes the shader off the picked slot or object.
 *  - To slot      makes the picked object name the picked slot (an object and a slot can both be picked: one of each).
 *  - Normal map / Env map (12.2.0 beta 75)  open a list of the project's pictures; the one you tap goes on the picked slot or object (\"none\" takes it off).
 * A change goes into the scene text the Scene tab shows, like a change in the Inspector: the scene changes at once, and Save scene writes
 * it into the project. Each change writes a `materials:` line to the Log tab.
 */
private val STRIP_W = 132.dp

@Composable
internal fun MaterialStrip(
    pluginId: String,
    sceneFile: StudioSceneFile?,
    openShader: String?,
    shaderFiles: List<String>,
    /** 12.2.0 beta 75: the picture files of the project, for the Normal map and Env map buttons. */
    pictureFiles: List<String> = emptyList(),
    editable: Boolean,
    onSceneText: (String) -> Unit,
    onOpenShader: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val cs = MaterialTheme.colorScheme
    var target by remember(sceneFile?.path) { mutableStateOf<String?>(null) } // "s:<slot>" or "o:<object id>"
    var pickedSlot by remember(sceneFile?.path) { mutableStateOf<String?>(null) }
    var pickedObj by remember(sceneFile?.path) { mutableStateOf<String?>(null) }
    var note by remember(sceneFile?.path) { mutableStateOf<String?>(null) }
    var menuField by remember(sceneFile?.path) { mutableStateOf<String?>(null) } // "normalMap", "envMap" or null (no list open)

    val parsed: Pair<MaterialList.Listing?, String?>? = remember(sceneFile?.path, sceneFile?.text) {
        if (sceneFile == null) null
        else try {
            Pair<MaterialList.Listing?, String?>(MaterialList.read(sceneFile.path, sceneFile.text), null)
        } catch (e: IllegalArgumentException) {
            Pair<MaterialList.Listing?, String?>(null, e.message ?: "unreadable")
        }
    }
    val listing = parsed?.first

    /** Makes a change to the scene text, or says why it cannot be made. */
    fun change(block: (String, String) -> SceneMaterials.Edit) {
        val sf = sceneFile ?: return
        if (!editable) return
        try {
            val e = block(sf.path, sf.text)
            onSceneText(e.text)
            ScriptHost.log(pluginId, "materials: " + e.summary)
            note = e.summary
        } catch (ex: IllegalArgumentException) {
            note = ex.message
        }
    }

    fun pickShader(shader: String?) {
        if (shader != null && shader in shaderFiles) onOpenShader(shader)
    }

    val t = target
    val targetName = t?.substring(2)
    val canApply = editable && listing != null && t != null && openShader != null
    val canRemove = editable && listing != null && t != null

    if (newPagesOn(androidx.compose.ui.platform.LocalContext.current)) {
        Column(modifier.width(170.dp).background(NextBack).verticalScroll(rememberScrollState()).padding(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Materials", color = Color.White, fontSize = 16.sp)
            if (listing == null) Text(parsed?.second ?: "Open a scene file from Files first.", color = Color(0xFFBDBDBD), fontSize = 12.sp)
            else {
                Text("1. Pick a thing", color = Color(0xFFBDBDBD), fontSize = 12.sp)
                for (m in listing.slots) Act(Icons.Rounded.Palette, m.name, main = t == "s:" + m.name) { pickedSlot = m.name; target = "s:" + m.name; pickShader(m.shader) }
                for (o in listing.objects) Act(Icons.Rounded.ViewInAr, o.id, main = t == "o:" + o.id) { pickedObj = o.id; target = "o:" + o.id; pickShader(o.shader) }
                Text("2. Change it", color = Color(0xFFBDBDBD), fontSize = 12.sp)
                Act(Icons.Rounded.AutoAwesome, "Use shader", main = canApply, enabled = canApply) {
                    val sh = openShader ?: return@Act
                    val tt = t ?: return@Act
                    change { p, x -> if (tt.startsWith("s:")) MaterialList.useOnSlot(p, x, tt.substring(2), sh) else MaterialList.useOnObject(p, x, tt.substring(2), sh) }
                }
                Act(Icons.Rounded.Block, "No shader", enabled = canRemove) {
                    val tt = t ?: return@Act
                    change { p, x -> if (tt.startsWith("s:")) MaterialList.useOnSlot(p, x, tt.substring(2), null) else MaterialList.useOnObject(p, x, tt.substring(2), null) }
                }
                Act(Icons.Rounded.Add, "New material", enabled = editable && openShader != null) {
                    val sh = openShader ?: return@Act
                    change { p, x -> val r = MaterialList.newSlot(p, x, sh); pickedSlot = r.first; target = "s:" + r.first; r.second }
                }
                Act(Icons.Rounded.Download, "Put in slot", enabled = editable && pickedObj != null && pickedSlot != null) {
                    val o = pickedObj ?: return@Act
                    val m = pickedSlot ?: return@Act
                    change { p, x -> MaterialList.giveToSlot(p, x, o, m) }
                }
                for ((field, label) in listOf("normalMap" to "Bump picture", "envMap" to "Reflection picture")) Box {
                    Act(Icons.Rounded.Image, label, enabled = canRemove) { menuField = field }
                    PictureMenu(menuField == field, pictureFiles, onDismiss = { menuField = null }) { pic ->
                        val tt = t ?: return@PictureMenu
                        change { p, x -> if (tt.startsWith("s:")) MaterialList.pictureOnSlot(p, x, tt.substring(2), field, pic) else MaterialList.pictureOnObject(p, x, tt.substring(2), field, pic) }
                    }
                }
                note?.let { Text(it, color = Color.White, fontSize = 12.sp) }
            }
        }
        return
    }

    Column(modifier.width(STRIP_W).background(cs.surfaceContainerLow)) {
        Text(
            uiL("Materials", "Материалы"), Modifier.fillMaxWidth().background(cs.surfaceContainerHigh).padding(horizontal = 8.dp, vertical = 5.dp),
            fontSize = 12.sp, color = cs.onSurface, maxLines = 1
        )
        if (sceneFile == null || listing == null) {
            Text(
                parsed?.second ?: uiL(
                    "No scene file is open. Open one in the Files tab: this list shows its materials and objects.",
                    "Файл сцены не открыт. Откройте его во вкладке Files: здесь будут его материалы и объекты."
                ),
                Modifier.padding(8.dp), style = MaterialTheme.typography.labelSmall, color = if (parsed?.second != null) cs.error else cs.onSurfaceVariant
            )
            return@Column
        }
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())) {
            SectionTitle(uiL("Slots", "Слоты") + " (${listing.slots.size})")
            if (listing.slots.isEmpty()) Text(uiL("none yet", "пока нет"), Modifier.padding(horizontal = 8.dp, vertical = 2.dp), style = MaterialTheme.typography.labelSmall, color = cs.outline)
            listing.slots.forEach { s ->
                MatRow(
                    s.name, (s.shader?.substringAfterLast('/') ?: uiL("no shader", "без шейдера")) + " · ${s.users}",
                    picked = pickedSlot == s.name
                ) {
                    pickedSlot = s.name; target = "s:" + s.name; pickShader(s.shader)
                }
            }
            SectionTitle(uiL("Objects", "Объекты") + " (${listing.objectCount})")
            listing.objects.forEach { o ->
                val sub = listOfNotNull(o.slot?.let { "slot $it" }, o.shader?.substringAfterLast('/')).joinToString(" · ").ifEmpty { null }
                MatRow(o.id, sub, picked = pickedObj == o.id) {
                    pickedObj = o.id; target = "o:" + o.id; pickShader(o.shader)
                }
            }
            if (listing.objectCount > listing.objects.size) {
                Text("+${listing.objectCount - listing.objects.size}", Modifier.padding(horizontal = 8.dp, vertical = 2.dp), style = MaterialTheme.typography.labelSmall, color = cs.outline)
            }
        }
        Text(
            note ?: (if (t == null) uiL("Tap a slot or an object.", "Выберите слот или объект.") else "$targetName"),
            Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 2.dp), style = MaterialTheme.typography.labelSmall,
            color = cs.onSurfaceVariant, maxLines = 3
        )
        Row(Modifier.fillMaxWidth().padding(horizontal = 3.dp, vertical = 1.dp), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            StripButton(uiL("+ Material", "+ Материал"), editable && openShader != null && sceneFile != null, Modifier.weight(1f)) {
                val sh = openShader ?: return@StripButton
                change { p, x ->
                    val r = MaterialList.newSlot(p, x, sh)
                    pickedSlot = r.first; target = "s:" + r.first
                    r.second
                }
            }
            StripButton(uiL("Use shader", "Взять шейдер"), canApply, Modifier.weight(1f)) {
                val sh = openShader ?: return@StripButton
                val tt = t ?: return@StripButton
                change { p, x -> if (tt.startsWith("s:")) MaterialList.useOnSlot(p, x, tt.substring(2), sh) else MaterialList.useOnObject(p, x, tt.substring(2), sh) }
            }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 3.dp, vertical = 1.dp), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            StripButton(uiL("No shader", "Без шейдера"), canRemove, Modifier.weight(1f)) {
                val tt = t ?: return@StripButton
                change { p, x -> if (tt.startsWith("s:")) MaterialList.useOnSlot(p, x, tt.substring(2), null) else MaterialList.useOnObject(p, x, tt.substring(2), null) }
            }
            StripButton(uiL("To slot", "В слот"), editable && pickedObj != null && pickedSlot != null, Modifier.weight(1f)) {
                val o = pickedObj ?: return@StripButton
                val s = pickedSlot ?: return@StripButton
                change { p, x -> MaterialList.giveToSlot(p, x, o, s) }
            }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 3.dp, vertical = 1.dp), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            Box(Modifier.weight(1f)) {
                StripButton(uiL("Normal map", "Карта нормалей"), canRemove, Modifier.fillMaxWidth()) { menuField = "normalMap" }
                PictureMenu(menuField == "normalMap", pictureFiles, onDismiss = { menuField = null }) { pic ->
                    val tt = t ?: return@PictureMenu
                    change { p, x -> if (tt.startsWith("s:")) MaterialList.pictureOnSlot(p, x, tt.substring(2), "normalMap", pic) else MaterialList.pictureOnObject(p, x, tt.substring(2), "normalMap", pic) }
                }
            }
            Box(Modifier.weight(1f)) {
                StripButton(uiL("Env map", "Окружение"), canRemove, Modifier.fillMaxWidth()) { menuField = "envMap" }
                PictureMenu(menuField == "envMap", pictureFiles, onDismiss = { menuField = null }) { pic ->
                    val tt = t ?: return@PictureMenu
                    change { p, x -> if (tt.startsWith("s:")) MaterialList.pictureOnSlot(p, x, tt.substring(2), "envMap", pic) else MaterialList.pictureOnObject(p, x, tt.substring(2), "envMap", pic) }
                }
            }
        }
        Spacer(Modifier.height(3.dp))
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(text, Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 3.dp), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary, maxLines = 1)
}

@Composable
private fun MatRow(label: String, sub: String?, picked: Boolean, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Column(
        Modifier.fillMaxWidth().background(if (picked) cs.primaryContainer else cs.surfaceContainerLow).clickable { onClick() }.padding(horizontal = 8.dp, vertical = 3.dp)
    ) {
        Text(label, fontSize = 11.sp, color = if (picked) cs.onPrimaryContainer else cs.onSurface, maxLines = 1)
        if (sub != null) Text(sub, fontSize = 9.sp, color = if (picked) cs.onPrimaryContainer else cs.onSurfaceVariant, maxLines = 1)
    }
}

@Composable
private fun StripButton(label: String, enabled: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Box(
        modifier.height(26.dp).clip(RoundedCornerShape(4.dp)).background(cs.surfaceVariant).clickable(enabled = enabled) { onClick() },
        contentAlignment = Alignment.Center
    ) { Text(label, fontSize = 10.sp, color = if (enabled) cs.onSurface else cs.outline, maxLines = 1) }
}

/** 12.2.0 beta 75: the list of the project's pictures under the Normal map / Env map buttons. [onPick] gets the file, or "" for none. */
@Composable
private fun PictureMenu(open: Boolean, files: List<String>, onDismiss: () -> Unit, onPick: (String) -> Unit) {
    KitMenu(expanded = open, onDismissRequest = onDismiss) {
        DropdownMenuItem(text = { Text(uiL("none", "нет"), fontSize = 12.sp) }, onClick = { onDismiss(); onPick("") })
        if (files.isEmpty()) {
            DropdownMenuItem(text = { Text(uiL("no pictures in the project", "в проекте нет картинок"), fontSize = 12.sp) }, enabled = false, onClick = {})
        }
        files.take(40).forEach { f ->
            DropdownMenuItem(text = { Text(f, fontSize = 12.sp, maxLines = 1) }, onClick = { onDismiss(); onPick(f) })
        }
    }
}
