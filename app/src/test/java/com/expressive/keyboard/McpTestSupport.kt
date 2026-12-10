package com.expressive.keyboard

/** A fake [StudioCommands] with two projects, for the MCP tests. */
internal class FakeCommands : StudioCommands {
    val sceneText = """{"format":"kb-scene","version":1,"name":"House","models":{"box":"cube"},
        "camera":{"pos":[0,2,-5],"target":[0,0,0],"fov":60},
        "lights":[{"type":"directional","dir":[0,-1,0]}],
        "objects":[{"id":"b1","model":"box","pos":[1,0,2]},{"id":"b2","model":"box","pos":[0,1,0],"scale":[2,2,2],"visible":false}]}"""
    val mainText = (1..10).joinToString("\n") { "line $it" }
    var failOn: String? = null
    var syntaxProblem: String? = null
    var syntaxUnavailable = false

    private val files = mapOf(
        "my.game" to listOf(
            StudioCommands.FileEntry("plugin.json", "manifest", 120),
            StudioCommands.FileEntry("main.lua", "main", mainText.length),
            StudioCommands.FileEntry("scenes/house.json", "text", sceneText.length),
            StudioCommands.FileEntry("models/tree.glb", "binary", 5000)
        ),
        "other" to listOf(StudioCommands.FileEntry("main.js", "main", 10))
    )

    override fun appVersion() = "12.1.0beta70"
    override fun projects() = listOf(
        StudioCommands.Project("my.game", "My game", "1.0", "lua", false, true, 4),
        StudioCommands.Project("other", "Other", "0.2", "js", false, false, 1),
        StudioCommands.Project("builtin.smart-quotes", "Smart quotes", "1", "js", true, true, 1)
    )
    override fun files(project: String): List<StudioCommands.FileEntry>? {
        if (failOn == "files") throw IllegalStateException("boom")
        return files[project]
    }
    override fun readText(project: String, path: String): String? = when {
        project == "my.game" && path == "main.lua" -> mainText
        project == "my.game" && path == "scenes/house.json" -> sceneText
        project == "my.game" && path == "plugin.json" -> """{"id":"my.game"}"""
        project == "other" && path == "main.js" -> "var x = ;"
        else -> null
    }
    override fun log(project: String): List<String>? = if (project == "my.game") listOf(
        "10:00:00.001 [I] started", "10:00:01.000 [W] slow frame", "10:00:02.500 [E] attempt to index a nil value", "10:00:03.000 [I] stopped"
    ) else if (project == "other") emptyList() else null
    override fun isLua(project: String): Boolean? = if (project == "my.game") true else if (project == "other") false else null
    override fun syntax(source: String, lua: Boolean): String? {
        if (syntaxUnavailable) throw McpError("E_UNAVAILABLE", "The checker is not available.", "Update the app.")
        return syntaxProblem
    }
}
