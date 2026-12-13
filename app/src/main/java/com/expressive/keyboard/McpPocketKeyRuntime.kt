package com.expressive.keyboard

import android.content.Context

/**
 * 12.2.0 beta 19, PocketKey MCP: the real [PocketKeyMods], on top of PocketKeyStore, PluginRepository and ScriptHost.
 *
 * The server thread calls these; everything that touches the running scripts is handed to the main thread (ScriptHost.runOnMain), the way the
 * play tools do it. A save is the editor's own fast path (PocketKeyStore.saveFast): only this mod restarts, the other mods stay.
 */
internal class AndroidPocketKeyMods(private val app: Context) : PocketKeyMods {
    private fun find(id: String): KeyboardPlugin? = PocketKeyStore.mods().firstOrNull { it.id == id }

    private fun notFound(id: String): Nothing = throw McpError("E_NOT_FOUND", "There is no PocketKey mod \"$id\".", "Call list_mods for the ids.")

    override fun mods(): List<PocketKeyMods.Mod> = PocketKeyStore.mods().map {
        PocketKeyMods.Mod(
            it.id, it.name, PluginRepository.isEnabled(it.id), it.script?.length ?: 0, it.permissions.toList().sorted(),
            PocketKeyStore.snapshots(app, it.id).size, PocketKeyStore.readDraft(app, it.id) != null
        )
    }

    override fun source(id: String): String? = find(id)?.let { PocketKeyStore.load(app, it)?.body }

    override fun editorHasUnsavedChanges(id: String): Boolean = PocketKeyStore.editing == id && PocketKeyStore.editingDirty

    override fun missingPermissions(id: String, body: String): List<String> {
        val have = find(id)?.permissions.orEmpty()
        return PocketKeyStore.neededPermissions(body).filter { it !in have }.sorted()
    }

    override fun install(id: String, body: String) {
        val mod = find(id) ?: notFound(id)
        val doc = PocketKeyStore.load(app, mod) ?: throw McpError("E_FAILED", "The stored file of \"$id\" could not be read.", "Open the mod in PocketKey and check it, then copy the console.")
        // the old script and the new one become versions (the Versions list of the editor), the same way Run does it
        PocketKeyStore.addSnapshot(app, id, doc.body)
        PocketKeyStore.addSnapshot(app, id, body)
        val enabled = PluginRepository.isEnabled(id)
        val done = try {
            ScriptHost.runOnMain(3000L) {
                ScriptHost.clearLog(id)
                if (enabled) {
                    PocketKeyStore.saveFast(app, doc.json, body).getOrThrow()
                } else {
                    // a mod that is off stays off
                    doc.json.put("script", body)
                    PluginRepository.importText(app, doc.json.toString(2), startOn = false).getOrThrow()
                }
                PocketKeyStore.clearDraft(app, id)
                PocketKeyStore.announceExternalChange(id, body)
            }
        } catch (e: McpError) {
            throw e
        } catch (e: Throwable) {
            throw McpError("E_FAILED", "The mod could not be saved: ${e.message ?: e.toString()}", "Call read_console and mod_log for the details.")
        }
        if (!done) throw McpError("E_FAILED", "The phone did not answer within 3 seconds.", "Try again; if it keeps failing, copy the console.")
    }

    override fun restart(id: String) {
        val mod = find(id) ?: notFound(id)
        if (!PluginRepository.isEnabled(id)) throw McpError("E_UNAVAILABLE", "The mod \"$id\" is switched off.", "Switch it on with set_enabled (needs Write) or on the plugins page, then call run_mod again.")
        val doc = PocketKeyStore.load(app, mod) ?: throw McpError("E_FAILED", "The stored file of \"$id\" could not be read.", "Open the mod in PocketKey and check it.")
        val done = try {
            ScriptHost.runOnMain(3000L) {
                ScriptHost.clearLog(id)
                PocketKeyStore.saveFast(app, doc.json, doc.body).getOrThrow()
            }
        } catch (e: Throwable) {
            throw McpError("E_FAILED", "The mod could not be restarted: ${e.message ?: e.toString()}", "Call read_console and mod_log for the details.")
        }
        if (!done) throw McpError("E_FAILED", "The phone did not answer within 3 seconds.", "Try again; if it keeps failing, copy the console.")
    }

    override fun log(id: String): List<String>? {
        if (find(id) == null) return null
        return ScriptHost.exportLog(id).split("\n").filter { it.isNotBlank() }
    }

    override fun versions(id: String): List<PocketKeyMods.Version>? {
        if (find(id) == null) return null
        return PocketKeyStore.snapshots(app, id).map { PocketKeyMods.Version(it.time, it.size) }
    }

    override fun versionText(id: String, time: Long): String? {
        if (find(id) == null) return null
        return PocketKeyStore.snapshots(app, id).firstOrNull { it.time == time }?.let { PocketKeyStore.readSnapshot(it) }
    }
}
