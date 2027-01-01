package com.expressive.keyboard

import android.app.Activity
import android.content.Context
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.widget.ScrollView
import android.widget.TextView
import java.io.File

private const val LAUNCHED = "launched"

/** 12.3.0 beta 33: the start screen of a player build. Installs assets/player/game.zip once, then runs it in the game process. */
class PlayerActivity : Activity() {
    private val main = Handler(Looper.getMainLooper())
    private var plugin: KeyboardPlugin? = null
    private var launched = false
    private var front = false
    private var failed = false

    private val check = object : Runnable {
        override fun run() {
            if (!front || failed) return
            if (GameSessions.active) {
                main.postDelayed(this, 300L)
                return
            }
            val status = GameSessions.status
            if (status != null && !status.endsWith("closed normally")) fail(report(status)) else finish()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // a second copy opened on top of a running game closes itself and leaves the game there
        if (!isTaskRoot || savedInstanceState?.getBoolean(LAUNCHED) == true) {
            finish()
            return
        }
        message("")   // plain black: the logo screen of the game is the loading screen
        val app = applicationContext
        KeyboardPrefs.ensureInit(app)
        BetaPrefs.init(app)
        Thread {
            val result = runCatching { install(app) }
            main.post {
                if (isFinishing || isDestroyed) return@post
                result.onSuccess {
                    plugin = it
                    if (front) launch()
                }.onFailure { fail("Could not load the game:\n" + (it.message ?: it.javaClass.simpleName)) }
            }
        }.start()
    }

    /** Imports the bundled game on the first start and again after an app update. Saves are not touched. */
    private fun install(app: Context): KeyboardPlugin {
        PluginRepository.ensureLoaded(app)
        val prefs = app.getSharedPreferences("player", Context.MODE_PRIVATE)
        val stamp = app.packageManager.getPackageInfo(app.packageName, 0).lastUpdateTime
        val known = prefs.getString("id", null)
        if (known != null && prefs.getLong("stamp", 0L) == stamp) {
            PluginRepository.plugins.firstOrNull { it.id == known }?.let { return it }
        }
        val tmp = File(app.cacheDir, "player_game.zip")
        val game = try {
            app.assets.open("player/game.zip").use { input -> tmp.outputStream().use { input.copyTo(it) } }
            PluginRepository.importFrom(app, Uri.fromFile(tmp)).getOrThrow()
        } finally {
            tmp.delete()
        }
        prefs.edit().putString("id", game.id).putLong("stamp", stamp).apply()
        return game
    }

    private fun launch() {
        val game = plugin ?: return
        if (launched || failed) return
        launched = true
        val app = applicationContext
        PartGuard.turnBackOn(app, PartGuard.plugin(game.id))
        val turn = when (game.display) {
            "landscape" -> 90
            "landscape-right" -> -90
            else -> 0
        }
        if (!GameSessions.start(app, game, turn, game.orientation, null, "topEnd", GameTrigger("auto", ""))) {
            fail("Android did not open the game screen.")
            return
        }
        main.postDelayed(check, 1000L)
    }

    override fun onResume() {
        super.onResume()
        front = true
        if (!launched) launch() else main.postDelayed(check, 300L)
    }

    override fun onPause() {
        super.onPause()
        front = false
        main.removeCallbacks(check)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(LAUNCHED, launched)
    }

    private fun report(status: String): String {
        val crash = runCatching { File(filesDir, "game_process_crash.txt").takeIf { it.exists() }?.readText() }.getOrNull()
        val log = plugin?.id?.let { ScriptHost.logs[it] }.orEmpty().takeLast(40).joinToString("\n") { it.text }
        return status + "\n\n" + (crash ?: "") + "\n" + log
    }

    private fun fail(why: String) {
        failed = true
        message(why)
    }

    private fun message(body: String) {
        val view = TextView(this)
        view.text = body
        view.setTextColor(Color.WHITE)
        view.textSize = 14f
        view.setPadding(48, 96, 48, 48)
        view.setTextIsSelectable(true)
        val scroll = ScrollView(this)
        scroll.setBackgroundColor(Color.BLACK)
        scroll.addView(view)
        setContentView(scroll)
    }
}
