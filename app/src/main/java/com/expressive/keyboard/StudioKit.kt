package com.expressive.keyboard

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.window.Dialog
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// 12.3.0 beta 25: one button and one page hint for all the Studio editors
internal val KitAccent = Color(0xFF3B82F6)
internal val KitButtonColor = Color(0xFF2C3442)

@Composable
internal fun KitButton(text: String, modifier: Modifier = Modifier, selected: Boolean = false, enabled: Boolean = true, onClick: () -> Unit) {
    Box(
        modifier.height(38.dp).clip(RoundedCornerShape(10.dp))
            .background(if (selected) KitAccent else KitButtonColor)
            .clickable(enabled = enabled, onClick = onClick).padding(horizontal = 10.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(text, color = if (enabled) Color.White else Color.Gray, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

@Composable
internal fun KitHint(tab: Int) {
    val (title, help) = when (tab) {
        0 -> "Code" to "The script that runs your game."
        2 -> "Log" to "Messages and errors from your game."
        3 -> "Patch" to "Paste a code change from an AI here."
        5 -> "Files" to "Every picture, sound and map in your project."
        else -> "Shell" to "Type commands. You do not need this to make a game."
    }
    Column(Modifier.fillMaxWidth().background(Color(0xFF1B212B)).padding(horizontal = 14.dp, vertical = 8.dp)) {
        Text(title, color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold)
        Text(help, color = Color(0xFFAAB4C4), fontSize = 12.sp)
    }
}

@Composable
internal fun KitBtn(onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, content: @Composable RowScope.() -> Unit) {
    Button(onClick = onClick, modifier = modifier.heightIn(min = 50.dp), enabled = enabled, shape = RoundedCornerShape(16.dp), content = content)
}

@Composable
internal fun KitSoftBtn(onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, content: @Composable RowScope.() -> Unit) {
    FilledTonalButton(onClick = onClick, modifier = modifier.heightIn(min = 50.dp), enabled = enabled, shape = RoundedCornerShape(16.dp), content = content)
}

@Composable
internal fun KitChip(selected: Boolean, onClick: () -> Unit, label: @Composable () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, leadingIcon: (@Composable () -> Unit)? = null) {
    val cs = MaterialTheme.colorScheme
    val tint = if (!enabled) cs.outline else if (selected) cs.onPrimary else cs.onSurface
    Box(
        modifier.heightIn(min = 46.dp).clip(RoundedCornerShape(14.dp)).background(if (selected) cs.primary else cs.surfaceVariant)
            .clickable(enabled = enabled, onClick = onClick).padding(horizontal = 16.dp),
        contentAlignment = Alignment.Center
    ) {
        CompositionLocalProvider(LocalContentColor provides tint) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) { leadingIcon?.invoke(); label() }
        }
    }
}

/** The title of a settings section: an icon, the name, and an arrow that opens or closes it. */
@Composable
internal fun KitSection(title: String, icon: ImageVector, open: Boolean, onToggle: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(onClick = onToggle), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(Modifier.size(38.dp).clip(RoundedCornerShape(12.dp)).background(cs.primaryContainer), contentAlignment = Alignment.Center) {
            Icon(icon, null, Modifier.size(22.dp), tint = cs.onPrimaryContainer)
        }
        Text(title, Modifier.weight(1f), fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = cs.onSurface)
        Icon(if (open) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, null, tint = cs.onSurfaceVariant)
    }
}

/** Every small dialog of the Studio: a card with the icon, the title and full-width answers. */
@Composable
internal fun KitDialog(
    onDismissRequest: () -> Unit, confirmButton: @Composable () -> Unit, dismissButton: (@Composable () -> Unit)? = null,
    icon: (@Composable () -> Unit)? = null, title: (@Composable () -> Unit)? = null, text: (@Composable () -> Unit)? = null
) {
    Dialog(onDismissRequest = onDismissRequest) {
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(Color(0xFF1C232F)).padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            CompositionLocalProvider(LocalContentColor provides Color.White) {
                icon?.invoke()
                if (title != null) ProvideTextStyle(TextStyle(fontSize = 20.sp, fontWeight = FontWeight.Bold)) { title() }
                if (text != null) Box(Modifier.fillMaxWidth().weight(1f, fill = false)) { text() }
                confirmButton()
                dismissButton?.invoke()
            }
        }
    }
}

/** The Studio's drop-down menu: the same list with large rounded corners. */
@Composable
internal fun KitMenu(expanded: Boolean, onDismissRequest: () -> Unit, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    MaterialTheme(shapes = MaterialTheme.shapes.copy(extraSmall = RoundedCornerShape(18.dp))) {
        androidx.compose.material3.DropdownMenu(expanded = expanded, onDismissRequest = onDismissRequest, modifier = modifier, content = content)
    }
}
