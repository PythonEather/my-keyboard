package com.expressive.keyboard

import android.Manifest
import android.annotation.SuppressLint
import android.app.WallpaperManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.annotation.RequiresApi
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import quantize.QuantizerCelebi
import score.Score

/**
 * Wallpaper colours for Material You. Android 8.1+ hands them out with no permission.
 * Android 8.0 (and ROMs that return nothing) read the wallpaper picture, which needs the Files permission.
 */
object WallpaperSeeds {
    /** Goes up when the colours change, so the theme rebuilds. */
    var version by mutableIntStateOf(0)
        private set

    @Volatile private var cache: List<Int>? = null
    @Volatile private var reading = false
    private var watching = false
    private val main = Handler(Looper.getMainLooper())

    /** The colours offered in Settings. On Android 12+ the first one is the system accent. */
    fun choices(context: Context): List<Int> {
        val wall = colors(context)
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return wall
        return listOf(context.getColor(android.R.color.system_accent1_500)) + wall.drop(1)
    }

    fun colors(context: Context): List<Int> {
        val app = context.applicationContext
        watch(app)
        cache?.let { return it }
        val system = if (Build.VERSION.SDK_INT >= 27) systemColors(app) else emptyList()
        // an empty answer is not cached: before the first unlock there is no wallpaper yet
        if (system.isNotEmpty()) cache = system else if (needsPicture() && canReadPicture(app)) readPicture(app)
        return system
    }

    fun refresh() {
        cache = null
        main.post { version++ }
    }

    fun needsPicture(): Boolean = Build.VERSION.SDK_INT < Build.VERSION_CODES.S

    fun canReadPicture(context: Context): Boolean =
        context.checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED

    @RequiresApi(27)
    private fun systemColors(app: Context): List<Int> = runCatching {
        WallpaperManager.getInstance(app).getWallpaperColors(WallpaperManager.FLAG_SYSTEM)?.let { c ->
            listOfNotNull(c.primaryColor, c.secondaryColor, c.tertiaryColor).map { it.toArgb() }.distinct()
        }
    }.getOrNull().orEmpty()

    /** Decoding the wallpaper is slow, so it never runs on the main thread. */
    private fun readPicture(app: Context) {
        if (reading) return
        reading = true
        Thread {
            val found = pictureColors(app)
            reading = false
            if (found.isNotEmpty()) {
                cache = found
                main.post { version++ }
            }
        }.start()
    }

    @SuppressLint("MissingPermission")
    private fun pictureColors(app: Context): List<Int> = runCatching {
        val manager = WallpaperManager.getInstance(app)
        val picture = manager.drawable ?: return@runCatching emptyList<Int>()
        val small = Bitmap.createBitmap(128, 128, Bitmap.Config.ARGB_8888)
        picture.setBounds(0, 0, 128, 128)
        picture.draw(Canvas(small))
        val pixels = IntArray(128 * 128)
        small.getPixels(pixels, 0, 128, 0, 0, 128, 128)
        small.recycle()
        manager.forgetLoadedWallpaper()   // the full-size picture must not stay in RAM
        Score.score(QuantizerCelebi.quantize(pixels, 128), 3)
    }.getOrDefault(emptyList())

    @Synchronized
    private fun watch(app: Context) {
        if (watching) return
        watching = true
        runCatching {
            if (Build.VERSION.SDK_INT >= 27) {
                WallpaperManager.getInstance(app).addOnColorsChangedListener({ _, which ->
                    if (which and WallpaperManager.FLAG_SYSTEM != 0) refresh()
                }, main)
            } else {
                @Suppress("DEPRECATION")
                app.registerReceiver(object : BroadcastReceiver() {
                    override fun onReceive(c: Context, i: Intent) = refresh()
                }, IntentFilter(Intent.ACTION_WALLPAPER_CHANGED))
            }
        }
    }
}
