package com.expressive.keyboard

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import android.widget.Toast

/**
 * The app icon choice (12.0.0 beta 4). Every icon is a launcher entry (an activity-alias in the manifest) and exactly one of them is
 * enabled. Which one it is lives in the system, so there is nothing to save or restore: [current] asks the system.
 * The default is [DEFAULT] (Flower keys since 12.1.0 beta 1; Rose is now one of the options); its alias is the one the manifest enables.
 */
internal object AppIcons {
    const val DEFAULT = "flower"

    class Option(val id: String, val title: String, val alias: String, val background: Int, val foreground: Int)

    val options = listOf(
        Option("flower", "Flower keys", "IconFlower", R.color.ic_icon_flower_bg, R.drawable.ic_icon_flower_fg),
        Option("rose", "Rose", "IconRose", R.color.ic_launcher_background, R.drawable.ic_launcher_foreground),
        Option("mint", "Mint", "IconMint", R.color.ic_icon_mint_bg, R.drawable.ic_icon_mint_fg),
        Option("bubble", "Bubble", "IconBubble", R.color.ic_icon_bubble_bg, R.drawable.ic_icon_bubble_fg),
        Option("ebadge", "E badge", "IconEbadge", R.color.ic_icon_ebadge_bg, R.drawable.ic_icon_ebadge_fg),
        Option("clover", "Clover", "IconClover", R.color.ic_icon_clover_bg, R.drawable.ic_icon_clover_fg),
        Option("smile", "Smile", "IconSmile", R.color.ic_icon_smile_bg, R.drawable.ic_icon_smile_fg),
        Option("livingkey", "Living Key", "IconLivingKey", R.color.ic_icon_livingkey_bg, R.drawable.ic_icon_livingkey_fg)
    )

    // the alias classes are named after the code namespace, not after the application id
    private fun component(context: Context, o: Option) = ComponentName(context.packageName, "com.expressive.keyboard." + o.alias)

    /** The id of the icon that is on now. If the system says nothing about any of them, it is the default. */
    fun current(context: Context): String = runCatching {
        val pm = context.packageManager
        // a choice the user made (explicitly enabled) wins over the manifest default
        val chosen = options.firstOrNull { o ->
            pm.getComponentEnabledSetting(component(context, o)) == PackageManager.COMPONENT_ENABLED_STATE_ENABLED
        }
        if (chosen != null) return@runCatching chosen.id
        val on = options.firstOrNull { o ->
            when (pm.getComponentEnabledSetting(component(context, o))) {
                PackageManager.COMPONENT_ENABLED_STATE_DISABLED -> false
                else -> o.id == DEFAULT
            }
        }
        on?.id ?: DEFAULT
    }.getOrDefault(DEFAULT)

    /**
     * 12.1.0 beta 1: the default changed from Rose to Flower keys. Someone who had picked another icon still has that one switched
     * on, and the new default would now show next to it. This keeps exactly one launcher entry: their choice stays, and a person
     * who never chose anything gets Flower keys.
     */
    fun repair(context: Context) {
        runCatching {
            val pm = context.packageManager
            var visible = 0
            for (o in options) {
                val st = pm.getComponentEnabledSetting(component(context, o))
                if (st == PackageManager.COMPONENT_ENABLED_STATE_ENABLED || (st == PackageManager.COMPONENT_ENABLED_STATE_DEFAULT && o.id == DEFAULT)) visible++
            }
            if (visible != 1) set(context, current(context))
        }
    }

    /** Turns [id] on first and the others off after it, so there is always at least one launcher entry. */
    fun set(context: Context, id: String): Boolean = runCatching {
        val pm = context.packageManager
        val pick = options.first { it.id == id }
        pm.setComponentEnabledSetting(component(context, pick), PackageManager.COMPONENT_ENABLED_STATE_ENABLED, PackageManager.DONT_KILL_APP)
        for (o in options) if (o !== pick) {
            pm.setComponentEnabledSetting(component(context, o), PackageManager.COMPONENT_ENABLED_STATE_DISABLED, PackageManager.DONT_KILL_APP)
        }
        true
    }.getOrDefault(false)
}

/** Two rows of three round previews; the tapped one becomes the app icon. The preview crops like a launcher does (the middle 72 of 108). */
@Composable
internal fun AppIconPicker() {
    val context = LocalContext.current
    val cs = MaterialTheme.colorScheme
    var selected by remember { mutableStateOf(AppIcons.current(context)) }
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(cs.surfaceBright).padding(vertical = 14.dp, horizontal = 8.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        for (row in AppIcons.options.chunked(3)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                for (o in row) {
                    val on = o.id == selected
                    Column(
                        Modifier.clip(RoundedCornerShape(16.dp)).clickable {
                            if (o.id == selected) return@clickable
                            val ok = AppIcons.set(context, o.id)
                            if (ok) selected = o.id
                            Toast.makeText(
                                context,
                                tr(if (ok) "The icon changes in a moment. Some launchers need a few seconds" else "Could not change the icon"),
                                Toast.LENGTH_LONG
                            ).show()
                        }.padding(6.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Box(
                            Modifier.size(68.dp).clip(CircleShape).background(colorResource(o.background))
                                .border(if (on) 3.dp else 0.dp, if (on) cs.primary else cs.surfaceBright, CircleShape),
                            contentAlignment = Alignment.Center
                        ) {
                            Image(painterResource(o.foreground), null, Modifier.requiredSize(102.dp))
                            if (on) Box(
                                Modifier.align(Alignment.BottomEnd).padding(2.dp).size(22.dp).clip(CircleShape).background(cs.primary),
                                contentAlignment = Alignment.Center
                            ) { Icon(Icons.Rounded.Check, null, Modifier.size(15.dp), tint = cs.onPrimary) }
                        }
                        Text(
                            tr(o.title),
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = if (on) FontWeight.Bold else FontWeight.Normal,
                            color = if (on) cs.primary else cs.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}
