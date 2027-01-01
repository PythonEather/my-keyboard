package com.expressive.keyboard

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/** 12.3.0 beta 39: picks the parent of the selected object. Itself and the objects under it are not offered. */
@Composable
internal fun ParentPicker(objects: Map<String, SceneObject>, obj: SceneObject, onPick: (String?) -> Unit) {
    var open by remember(obj.id) { mutableStateOf(false) }
    Box(Modifier.fillMaxWidth()) {
        KitSoftBtn(onClick = { open = true }) {
            Text(tr("Parent") + ": " + (obj.parent ?: tr("none")), maxLines = 1)
        }
        KitMenu(expanded = open, onDismissRequest = { open = false }, modifier = Modifier.heightIn(max = 320.dp)) {
            DropdownMenuItem(text = { Text(tr("none")) }, onClick = { open = false; onPick(null) })
            if (open) objects.values.asSequence()
                .filter { !SceneParents.isUnder(objects, it.id, obj.id) }
                .take(200)
                .forEach { o -> DropdownMenuItem(text = { Text(o.id) }, onClick = { open = false; onPick(o.id) }) }
        }
    }
}
