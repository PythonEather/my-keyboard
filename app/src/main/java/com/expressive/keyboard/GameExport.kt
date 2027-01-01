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

    /** What the APK is called and numbered. [icon] is a PNG, or null for the PocketLight flower. */
    class Spec(val name: String, val appId: String, val version: String, val code: Int, val abi: String, val icon: ByteArray?)

    private val APP_ID = Regex("[a-z][a-z0-9_]*(\\.[a-z][a-z0-9_]*)+")

    fun validId(id: String) = APP_ID.matches(id)

    /** Both go into a shell command too. */
    fun cleanVersion(v: String) = v.filter { it in 'a'..'z' || it in 'A'..'Z' || it in '0'..'9' || it in "._-" }.ifEmpty { "1.0" }

    fun write(gameZip: ByteArray, spec: Spec, out: OutputStream) {
        require(validId(spec.appId)) { "bad package ID" }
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
            put(".github/workflows/build.yml", workflow(spec).toByteArray(Charsets.UTF_8))
            put("game.zip", game.toByteArray())
            spec.icon?.let { put("icon.png", it) }
        }
    }

    private const val D = "$"

    private fun workflow(spec: Spec) = """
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
        |          if [ -f _game/icon.png ]; then
        |            mkdir -p app/src/main/res/mipmap-xxxhdpi
        |            cp _game/icon.png app/src/main/res/mipmap-xxxhdpi/ic_player.png
        |          fi
        |
        |      - name: Signing key
        |        env:
        |          KEY: ${D}{{ secrets.GAME_KEY_BASE64 }}
        |          PASS: ${D}{{ secrets.GAME_KEY_PASSWORD }}
        |        run: |
        |          if [ -z "${D}KEY" ]; then
        |            echo "::warning::No GAME_KEY_BASE64 secret, so this APK is signed with the PUBLIC test key. Do not share it."
        |            exit 0
        |          fi
        |          echo "${D}KEY" | base64 -d > game.keystore
        |          keytool -list -keystore game.keystore -storepass "${D}PASS" -alias game > /dev/null
        |          printf '\nRELEASE_STORE_FILE=game.keystore\nRELEASE_STORE_PASSWORD=%s\nRELEASE_KEY_ALIAS=game\nRELEASE_KEY_PASSWORD=%s\n' "${D}PASS" "${D}PASS" >> local.properties
        |
        |      - name: Build APK
        |        run: >
        |          ./gradlew assembleRelease --stacktrace -Pplayer
        |          "-PplayerName=${appName(spec.name)}"
        |          -PplayerId=${spec.appId}
        |          -PplayerVersion=${cleanVersion(spec.version)}
        |          -PplayerCode=${spec.code}
        |          -Pabi=${spec.abi}
        |
        |      - name: Upload APK
        |        uses: actions/upload-artifact@v4
        |        with:
        |          name: game-apk
        |          path: app/build/outputs/apk/release/*.apk
        |          if-no-files-found: error
        |""".trimMargin()
}
