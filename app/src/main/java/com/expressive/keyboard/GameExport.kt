package com.expressive.keyboard

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * 12.3.0 beta 35: "Export for APK". A .zip to unpack into an empty private GitHub repository: the game (game.zip) and a workflow that
 * packs it into the prebuilt player APK of this fork (12.3.0 beta 37: nothing is compiled).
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
        |      - uses: actions/checkout@v4
        |
        |      - name: Get the prebuilt engine
        |        run: git clone -q --depth 1 --branch player-engine https://github.com/PythonEather/my-keyboard.git _engine
        |
        |      - name: Pack and sign the APK
        |        env:
        |          KEY: ${D}{{ secrets.GAME_KEY_BASE64 }}
        |          PASS: ${D}{{ secrets.GAME_KEY_PASSWORD }}
        |        run: |
        |          STORE=_engine/ci-debug.keystore
        |          ALIAS=androiddebugkey
        |          if [ -n "${D}KEY" ]; then
        |            echo "${D}KEY" | base64 -d > game.keystore
        |            STORE=game.keystore
        |            ALIAS=game
        |          else
        |            echo "::warning::No GAME_KEY_BASE64 secret, so this APK is signed with the PUBLIC test key. Do not share it."
        |            export PASS=android
        |          fi
        |          python3 _engine/pack.py --engine _engine/player.apk --game game.zip --out out/game.apk \
        |            --keystore "${D}STORE" --alias "${D}ALIAS" "--name=${appName(spec.name)}" --id ${spec.appId} \
        |            --version=${cleanVersion(spec.version)} --code ${spec.code} --abi ${spec.abi}${if (spec.icon != null) " --icon icon.png" else ""}
        |
        |      - name: Upload APK
        |        uses: actions/upload-artifact@v4
        |        with:
        |          name: game-apk
        |          path: out/game.apk
        |          if-no-files-found: error
        |""".trimMargin()
}
