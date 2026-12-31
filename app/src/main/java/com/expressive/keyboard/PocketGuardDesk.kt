package com.expressive.keyboard

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import java.io.File

/* 12.2.1 beta 46: what only the person can do with a workspace and Pocket Guard. */
internal object GuardDesk {
    private val main = Handler(Looper.getMainLooper())

    fun workspaces(c: Context) = Workspaces(File(c.applicationContext.filesDir, "ai_workspace"))
    fun guard(c: Context) = PocketGuard(File(c.applicationContext.filesDir, "pocket_guard"))

    fun toast(c: Context, text: String) {
        val app = c.applicationContext
        main.post { Toast.makeText(app, text, Toast.LENGTH_LONG).show() }
    }

    fun installed(c: Context, id: String): String? = runCatching {
        PluginRepository.plugins.firstOrNull { it.id == id && !it.builtIn }?.let { PluginRepository.exportSource(c.applicationContext, it)?.second }
    }.getOrNull()

    private fun install(app: Context, id: String, text: String) {
        PluginRepository.importText(app, text, startOn = if (PluginRepository.isEnabled(id)) null else false).getOrThrow()
        StudioExternal.bump(id)
    }

    /** The workspace version each test copy was last made from. */
    val testStamps = java.util.concurrent.ConcurrentHashMap<String, Long>()

    private fun syntaxProblem(next: String): String? {
        if (!NativeSyntax.available()) return null
        for (entry in PluginPackage.list(next)) {
            val lua = entry.path.endsWith(".lua")
            if (!lua && !entry.path.endsWith(".js")) continue
            val source = PluginPackage.read(next, entry.path) ?: continue
            val problem = SyntaxCheck.check(source, lua)
            if (problem != null) return "Syntax error in " + entry.path + ": " + problem
        }
        return null
    }

    /** Makes or updates the test copy, switched on, for the Studio to play. Null when done, else why not. */
    fun testRun(c: Context, id: String): String? {
        val app = c.applicationContext
        val spaces = workspaces(app)
        val stamp = spaces.stamp(id)
        val next = spaces.text(id) ?: return "There is nothing to test."
        testStamps[id] = stamp
        return runCatching {
            // a half-written file must not replace a test that runs
            syntaxProblem(next) ?: run {
                putTest(app, id, next, null)
                null
            }
        }.getOrElse { it.message ?: it.javaClass.simpleName }
    }

    private fun putTest(app: Context, id: String, next: String, startOn: Boolean?): KeyboardPlugin {
        val testId = TestCopy.idOf(id)
        val text = TestCopy.of(next, id)
        val plugin = PluginParser.parse(text, false)
        // large files such as music are kept outside the project text
        val media = PluginParser.mediaDir(app, id)
        val testMedia = PluginParser.mediaDir(app, testId)
        testMedia.deleteRecursively()
        if (media.isDirectory) media.copyRecursively(testMedia, overwrite = true)
        PluginRepository.importText(app, text, startOn = startOn).getOrThrow()
        StudioExternal.bump(testId)
        return plugin
    }

    /** Installs the workspace as a separate project, switched off. The real game is not touched. */
    fun testCopy(c: Context, id: String): String {
        val app = c.applicationContext
        val next = workspaces(app).text(id) ?: return "There is nothing to test."
        return runCatching {
            val plugin = putTest(app, id, next, false)
            "Open PocketLight, open \"" + plugin.name + "\" and press Play."
        }.getOrElse { "No test copy: " + (it.message ?: it.javaClass.simpleName) }
    }

    fun removeTest(c: Context, id: String) {
        val testId = TestCopy.idOf(id)
        if (PluginRepository.plugins.any { it.id == testId && !it.builtIn }) PluginRepository.delete(c.applicationContext, testId)
    }

    /** Merges the workspace into the installed project. Returns what happened, in words. */
    fun merge(c: Context, id: String): String {
        val app = c.applicationContext
        val spaces = workspaces(app)
        val next = spaces.text(id) ?: return "There is nothing to merge."
        val now = installed(app, id) ?: return "The project is not installed."
        return runCatching {
            val plugin = PluginParser.parse(next, false)
            if (plugin.id != id) return "Not merged. The id in plugin.json was changed from " + id + " to " + plugin.id + "."
            syntaxProblem(next)?.let { return "Not merged. " + it }
            val guard = guard(app)
            guard.keep(id, now)
            guard.setUnproven(id, plugin.script.orEmpty())
            install(app, id, next)
            spaces.discard(id)
            removeTest(app, id)
            "Merged. The old version is in Pocket Guard."
        }.getOrElse {
            guard(app).clearUnproven(id)
            "Not merged: " + (it.message ?: it.javaClass.simpleName)
        }
    }

    fun restore(c: Context, id: String, copy: PocketGuard.Copy): String {
        val app = c.applicationContext
        val now = installed(app, id) ?: return "The project is not installed."
        return runCatching {
            // read first: keeping the current version may remove this file
            val text = copy.file.readText()
            val guard = guard(app)
            guard.keep(id, now)
            guard.clearUnproven(id)
            install(app, id, text)
            workspaces(app).answered(id, Workspaces.RESTORE)
            "Restored."
        }.getOrElse { "Not restored: " + (it.message ?: it.javaClass.simpleName) }
    }

    fun worksNow(c: Context, id: String): String {
        val now = installed(c, id) ?: return "The project is not installed."
        guard(c).markWorks(id, now)
        return "Marked. Pocket Guard will not remove this version until you mark a newer one."
    }

    /** A plugin started. A version that was just merged is no longer on trial. */
    fun started(c: Context, p: KeyboardPlugin) {
        runCatching {
            val guard = guard(c)
            if (guard.hasUnproven(p.id) && guard.isUnproven(p.id, p.script.orEmpty())) guard.clearUnproven(p.id)
        }
    }

    /** A just-merged version did not start: the old one comes back and the broken one goes to the workspace. */
    fun startFailed(c: Context, p: KeyboardPlugin) {
        val app = c.applicationContext
        runCatching {
            val guard = guard(app)
            if (!guard.hasUnproven(p.id) || !guard.isUnproven(p.id, p.script.orEmpty())) return
            guard.clearUnproven(p.id)
            main.post {
                runCatching {
                    val broken = installed(app, p.id) ?: return@runCatching
                    val old = guard.copies(p.id).firstOrNull()?.file?.readText() ?: return@runCatching
                    val spaces = workspaces(app)
                    spaces.open(p.id, old)
                    spaces.save(p.id, broken)
                    install(app, p.id, old)
                    toast(app, "Safe mode: the new version of " + p.name + " did not start. The old one is back, the new one is in the workspace.")
                }
            }
        }
    }
}
