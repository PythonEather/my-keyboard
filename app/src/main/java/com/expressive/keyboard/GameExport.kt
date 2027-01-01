package com.expressive.keyboard

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * 12.3.0 beta 35: "Export for APK". A .zip to unpack into an empty private GitHub repository: the game (game.zip) and a workflow that
 * builds it as a standalone app with the engine of this fork.
 */
internal object GameExport {
    private val LEFT_OUT = Regex("(^|/)(notes|tools)/")
    private val TYPING = Regex("""\bkb\.(commit|insert|deleteBefore|deleteAfter|textBefore)\s*\(""")

    /** Why this plugin cannot be a standalone game, or null when it can. */
    fun problem(p: KeyboardPlugin): String? = when {
        p.scriptEngine != PluginScriptEngine.LUA -> uiL("Only Lua games can be built as an APK", "В APK можно собрать только игры на Lua")
        p.display == null || "screen" !in p.permissions ->
            uiL("Only a full-screen game (\"display\" and the \"screen\" permission) can be built as an APK", "В APK можно собрать только полноэкранную игру (\"display\" и разрешение \"screen\")")
        else -> null
    }

    fun usesTyping(script: String) = TYPING.containsMatchIn(script)

    /** com.pythoneather.<name>: the same name gives the same id, so a new build installs over the old one. */
    fun appId(name: String, pluginId: String): String {
        fun clean(s: String) = s.lowercase().filter { it in 'a'..'z' || it in '0'..'9' }
        val part = clean(name).let { if (it.firstOrNull()?.isLetter() == true) it else "game" + clean(pluginId) }
        return "com.pythoneather.$part"
    }

    /** The name goes into a shell command of the workflow, so only plain characters stay. */
    private fun appName(name: String) = name.filter { it.isLetterOrDigit() || it in " -_.!" }.trim().ifEmpty { "PocketLight Game" }

    fun write(gameZip: ByteArray, name: String, pluginId: String, abi: String, out: OutputStream) {
        val game = ByteArrayOutputStream()
        ZipInputStream(ByteArrayInputStream(gameZip)).use { from ->
            ZipOutputStream(game).use { to ->
                while (true) {
                    val e = from.nextEntry ?: break
                    if (LEFT_OUT.containsMatchIn(e.name)) continue
                    to.putNextEntry(ZipEntry(e.name))
                    from.copyTo(to)
                    to.closeEntry()
                }
            }
        }
        ZipOutputStream(out).use { z ->
            fun put(path: String, data: ByteArray) { z.putNextEntry(ZipEntry(path)); z.write(data); z.closeEntry() }
            put(".github/workflows/build.yml", workflow(appName(name), appId(name, pluginId), abi).toByteArray(Charsets.UTF_8))
            put("game.zip", game.toByteArray())
        }
    }

    private fun workflow(name: String, id: String, abi: String) = """
        |name: Build game APK
        |
        |on:
        |  workflow_dispatch:
        |
        |permissions:
        |  contents: read
        |
        |jobs:
        |  build:
        |    runs-on: ubuntu-latest
        |    steps:
        |      - name: Get the engine
        |        uses: actions/checkout@v4
        |        with:
        |          repository: PythonEather/my-keyboard
        |
        |      - name: Get the game
        |        uses: actions/checkout@v4
        |        with:
        |          path: _game
        |
        |      - name: Android setup
        |        uses: ./.github/actions/android-setup
        |
        |      - name: Put the game in
        |        run: |
        |          mkdir -p app/src/main/assets/player
        |          cp _game/game.zip app/src/main/assets/player/game.zip
        |
        |      - name: Build APK
        |        run: >
        |          ./gradlew assembleRelease --stacktrace -Pplayer
        |          "-PplayerName=$name"
        |          -PplayerId=$id
        |          -Pabi=$abi
        |
        |      - name: Upload APK
        |        uses: actions/upload-artifact@v4
        |        with:
        |          name: game-apk
        |          path: app/build/outputs/apk/release/*.apk
        |          if-no-files-found: error
        |""".trimMargin()
}
