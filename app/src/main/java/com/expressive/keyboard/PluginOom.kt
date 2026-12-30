package com.expressive.keyboard

import android.app.ActivityManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.Process
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/*
 * 12.2.0 beta 60: the phone's side of the memory budget (see PluginMemory.kt for the numbers).
 *
 * [AndroidMemEnv] tells the budget how much memory the phone has and how much is free. [PluginOom.show] opens the notice when a plugin
 * hits 95% of its budget: a small Activity on top of whatever is on screen (the game screen, the keyboard, another app), with the
 * message "Out of memory click for more details or contact the developer of this plugin". A tap on it opens the details (which plugin, how
 * much of what, the last change), with a button that copies them for the plugin's developer.
 */

internal class AndroidMemEnv(context: Context) : MemEnv {
    private val am = context.applicationContext.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
    private val totalKb: Long = runCatching {
        java.io.File("/proc/meminfo").bufferedReader().use { r -> r.readLine()?.let { Regex("\\d+").find(it)?.value?.toLong() } ?: 0L }
    }.getOrDefault(0L)

    override fun totalKb(): Long = totalKb

    override fun is64Bit(): Boolean = if (Build.VERSION.SDK_INT >= 23) Process.is64Bit() else Build.SUPPORTED_64_BIT_ABIS.isNotEmpty()

    private var cached: ActivityManager.MemoryInfo? = null
    private var cachedAt = 0L

    /** What Android says about free memory; asked at most twice a second, because the budget looks at it whenever a plugin's numbers change. */
    private fun info(): ActivityManager.MemoryInfo? {
        val now = android.os.SystemClock.uptimeMillis()
        val c = cached
        if (c != null && now - cachedAt < 500L) return c
        val fresh = runCatching {
            val mi = ActivityManager.MemoryInfo()
            am?.getMemoryInfo(mi)
            mi
        }.getOrNull()
        cached = fresh
        cachedAt = now
        return fresh
    }

    override fun availBytes(): Long = info()?.availMem ?: 0L

    override fun lowBytes(): Long = info()?.threshold ?: 0L
}

internal object PluginOom {
    const val EXTRA_PLUGIN = "plugin"

    /** Opens the notice for [report]. Call it on the main thread. Never throws: a phone that refuses the Activity still has the plugin stopped. */
    fun show(context: Context, report: PluginMemory.Report) {
        runCatching {
            val screen = if (GameProc.isGame) PluginOomGameActivity::class.java else PluginOomActivity::class.java
            val i = Intent(context.applicationContext, screen)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_NO_ANIMATION)
                .putExtra(EXTRA_PLUGIN, report.pluginId)
            context.applicationContext.startActivity(i)
        }
    }

    fun nameOf(id: String): String = PluginRepository.plugins.firstOrNull { it.id == id }?.name ?: id
}

/** A see-through Activity: the message in a red card over the screen, tap for the details. */
open class PluginOomActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val id = intent?.getStringExtra(PluginOom.EXTRA_PLUGIN).orEmpty()
        val report = PluginMemory.lastReport(id)
        if (report == null) {
            finish()
            return
        }
        val details = report.text(PluginOom.nameOf(id))
        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                var open by remember { mutableStateOf(false) }
                val shape = RoundedCornerShape(22.dp)
                val red = Color(0xFFFF1E1E)
                Box(
                    Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.5f))
                        .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { finish() },
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        Modifier.padding(20.dp).widthIn(max = 460.dp).clip(shape).background(Color(0xFF2B1416)).border(1.dp, red, shape)
                            .clickable { open = !open }.padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text("Out of memory", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                        Text(PluginMemory.MESSAGE, color = Color.White.copy(alpha = 0.92f), fontSize = 14.sp)
                        if (open) {
                            Spacer(Modifier.height(4.dp))
                            Column(Modifier.heightIn(max = 300.dp).verticalScroll(rememberScrollState())) {
                                Text(details, color = Color.White.copy(alpha = 0.85f), fontSize = 12.sp)
                            }
                        } else {
                            Text("Tap for details", color = Color.White.copy(alpha = 0.6f), fontSize = 12.sp)
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                            if (open) TextButton(onClick = {
                                runCatching {
                                    (getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager)
                                        .setPrimaryClip(ClipData.newPlainText("Out of memory", details))
                                }
                            }) { Text("Copy details") }
                            TextButton(onClick = { finish() }) { Text("Close") }
                        }
                    }
                }
            }
        }
    }
}
