package com.expressive.keyboard

/*
 * 12.1.0 beta 64, PocketLight Phase 4: the start screen (Roblox Studio style) and its templates.
 *
 * A template is a project, so a map made from one is a real plugin: Play, Update plugin, the Plugins list and export all work with no
 * special case. The built-in map templates are made of basic shapes only (a few dozen objects, no models), so they cost nothing on a
 * cheap phone.
 *
 *   built-in template   BUILT_IN: Baseplate, Flat terrain, Village, Castle, Suburban, Racing, Pirate island, Western, City, Obby, Starting place,
 *                       Capture the flag, Arena, Combat, Room, Empty map and the Starter game (the bigger maps are in PocketLightMaps)
 *   your template       a plugin with a `template.json` file in its files (`kb-template`, version 1): a name, a description, an engine number
 *   import              a plugin .zip or .json; `check` lists what is wrong and what to be careful about before it is kept
 *
 * No Android classes here, so it is unit-tested on a plain JVM.
 */
object PocketLightTemplates {
    const val TEMPLATE_FILE = "template.json"
    const val TEMPLATE_FORMAT = "kb-template"
    const val MAIN_SCENE = "scenes/main.json"
    /** The most a template may hold (all files together, as text). */
    const val MAX_BYTES = 6 * 1024 * 1024

    enum class Group { MAP, GAME }

    /** What the card's picture draws: a sky, a ground, and a few shapes. Plain colours (ARGB), no GL. */
    class Look(val skyTop: Int, val skyBottom: Int, val ground: Int, val grid: Boolean, val pad: Boolean, val walls: Boolean, val kind: String = "")

    class Template(
        val id: String, val title: String, val ruTitle: String, val body: String, val ruBody: String,
        val group: Group, val look: Look
    )

    val BUILT_IN: List<Template> = listOf(
        // 12.3.0 beta 16: the 2D and 2.5D projects (see Scene2d)
        Template(
            "scene2d_top", "2D top-down", "2D вид сверху",
            "A kb.world2d map with a Scene tab and the Atlas editor.", "Карта kb.world2d с вкладкой сцены и редактором атласа.",
            Group.GAME, Look(0xFF2F4F6F.toInt(), 0xFF5A86A8.toInt(), 0xFF4C8C3F.toInt(), grid = true, pad = false, walls = false)
        ),
        Template(
            "scene2d_iso", "2.5D isometric", "2.5D изометрия",
            "An isometric kb.world2d map with a Scene tab and the Atlas editor.", "Изометрическая карта kb.world2d со сценой и атласом.",
            Group.GAME, Look(0xFF3A2F5F.toInt(), 0xFF8A6FA8.toInt(), 0xFF3F7A45.toInt(), grid = true, pad = false, walls = false)
        ),
        Template(
            "baseplate", "Baseplate", "Базовая плита",
            "A flat grey grid with a spawn pad. The usual place to start.", "Плоская серая сетка с площадкой появления. Обычное начало.",
            Group.MAP, Look(0xFF2F6FBF.toInt(), 0xFF9CCBF2.toInt(), 0xFF5D6575.toInt(), grid = true, pad = true, walls = false)
        ),
        Template(
            "flat_terrain", "Flat terrain", "Ровная местность",
            "A wide green field under a light haze.", "Широкое зелёное поле под лёгкой дымкой.",
            Group.MAP, Look(0xFF3A7BD5.toInt(), 0xFFBFDDF5.toInt(), 0xFF4F8C3A.toInt(), grid = false, pad = false, walls = false)
        ),
        Template(
            "village", "Village", "Деревня",
            "Houses along a dirt street, a well, a barn and trees.", "Дома вдоль грунтовой улицы, колодец, амбар и деревья.",
            Group.MAP, Look(0xFF3A7BD5.toInt(), 0xFFBFDDF5.toInt(), 0xFF66A046.toInt(), grid = false, pad = false, walls = false, kind = "village")
        ),
        Template(
            "castle", "Castle", "Замок",
            "Stone walls with a gate, round towers and a keep.", "Каменные стены с воротами, круглые башни и главная башня.",
            Group.MAP, Look(0xFF3A7BD5.toInt(), 0xFFC9DCEE.toInt(), 0xFF5E983F.toInt(), grid = false, pad = false, walls = false, kind = "castle")
        ),
        Template(
            "suburban", "Suburban", "Пригород",
            "A road with houses, lawns, fences and parked cars.", "Дорога с домами, газонами, заборами и машинами.",
            Group.MAP, Look(0xFF3A7BD5.toInt(), 0xFFCFE3F2.toInt(), 0xFF6BA648.toInt(), grid = false, pad = false, walls = false, kind = "suburban")
        ),
        Template(
            "racing", "Racing", "Гонки",
            "An oval track with kerbs, a start arch and a grandstand.", "Овальная трасса с бордюрами, стартовой аркой и трибуной.",
            Group.MAP, Look(0xFF3A7BD5.toInt(), 0xFFCFE3F2.toInt(), 0xFF5E983F.toInt(), grid = false, pad = false, walls = false, kind = "racing")
        ),
        Template(
            "pirate_island", "Pirate island", "Пиратский остров",
            "A palm island in the sea, a ship, a chest and rocks.", "Остров с пальмами в море, корабль, сундук и скалы.",
            Group.MAP, Look(0xFF3A8FD9.toInt(), 0xFFBFE0F5.toInt(), 0xFF2E7FC1.toInt(), grid = false, pad = false, walls = false, kind = "pirate")
        ),
        Template(
            "western", "Western", "Вестерн",
            "A dusty main street with shops, a water tower and cacti.", "Пыльная главная улица с лавками, водокачкой и кактусами.",
            Group.MAP, Look(0xFF5FA4DC.toInt(), 0xFFEBD9B2.toInt(), 0xFFD9B36F.toInt(), grid = false, pad = false, walls = false, kind = "western")
        ),
        Template(
            "city", "City", "Город",
            "Streets and towers of different heights, lamps and cars.", "Улицы и башни разной высоты, фонари и машины.",
            Group.MAP, Look(0xFFE0A06A.toInt(), 0xFFD7C8B8.toInt(), 0xFF4A4D55.toInt(), grid = false, pad = false, walls = false, kind = "city")
        ),
        Template(
            "obby", "Obby", "Паркур",
            "Coloured platforms over lava to the golden finish.", "Цветные платформы над лавой до золотого финиша.",
            Group.MAP, Look(0xFF4A8BD8.toInt(), 0xFFB9D8F2.toInt(), 0xFFC0392B.toInt(), grid = false, pad = false, walls = false, kind = "obby")
        ),
        Template(
            "starting_place", "Starting place", "Стартовая площадка",
            "A green field with a spawn pad, a cabin, a pond and trees.", "Зелёное поле с площадкой появления, домиком, прудом и деревьями.",
            Group.MAP, Look(0xFF3A7BD5.toInt(), 0xFFBFDDF5.toInt(), 0xFF5C9A3E.toInt(), grid = false, pad = false, walls = false, kind = "start")
        ),
        Template(
            "capture_the_flag", "Capture the flag", "Захват флага",
            "Two bases, two flags and cover in the middle.", "Две базы, два флага и укрытия посередине.",
            Group.MAP, Look(0xFF3A7BD5.toInt(), 0xFFCFE3F2.toInt(), 0xFF5E983F.toInt(), grid = false, pad = false, walls = false, kind = "ctf")
        ),
        Template(
            "arena", "Arena", "Арена",
            "A round arena with a ring wall, spawn pads and pillars.", "Круглая арена с кольцевой стеной, точками появления и колоннами.",
            Group.MAP, Look(0xFF2E3340.toInt(), 0xFF4A5368.toInt(), 0xFF8A8D93.toInt(), grid = false, pad = false, walls = false, kind = "arena")
        ),
        Template(
            "combat", "Combat", "Бой",
            "Sandbags, a watchtower, crates and health stations.", "Мешки с песком, сторожевая вышка, ящики и аптечки.",
            Group.MAP, Look(0xFF4F8AD0.toInt(), 0xFFCFE3F2.toInt(), 0xFF7A8450.toInt(), grid = false, pad = false, walls = false, kind = "combat")
        ),
        Template(
            "room", "Room", "Комната",
            "A floor, three walls and a warm lamp. A start for an indoor game.", "Пол, три стены и тёплая лампа. Начало для игры в помещении.",
            Group.MAP, Look(0xFF3B3F4E.toInt(), 0xFF565B6E.toInt(), 0xFF9E7852.toInt(), grid = false, pad = false, walls = true)
        ),
        Template(
            "empty_map", "Empty map", "Пустая карта",
            "Only a camera and a light. Add everything yourself.", "Только камера и свет. Всё остальное добавляете вы.",
            Group.MAP, Look(0xFF20232E.toInt(), 0xFF2E3242.toInt(), 0xFF2E3242.toInt(), grid = false, pad = false, walls = false)
        ),
        Template(
            "starter_game", "Starter game", "Заготовка игры",
            "The classic start: a main script, a map file and an entity file.", "Классическое начало: главный скрипт, файл карты и файл сущности.",
            Group.GAME, Look(0xFF2A2F45.toInt(), 0xFF3C4466.toInt(), 0xFF4F8C3A.toInt(), grid = false, pad = false, walls = false)
        )
    )

    fun byId(id: String): Template? = BUILT_IN.firstOrNull { it.id == id }

    // ------------------------------------------------------------------------------------------------ the scenes

    private fun f(vararg v: Number): List<Float> = v.map { it.toFloat() }

    private fun obj(id: String, model: String, pos: List<Float>, scale: List<Float>, color: List<Float>, emissive: List<Float>? = null): Map<String, Any?> {
        val m = LinkedHashMap<String, Any?>()
        m["id"] = id
        m["model"] = model
        m["pos"] = pos
        if (scale.any { it != 1f }) m["scale"] = scale
        val mat = LinkedHashMap<String, Any?>()
        mat["color"] = color
        if (emissive != null) mat["emissive"] = emissive
        m["material"] = mat
        return m
    }

    private fun sun(): Map<String, Any?> = linkedMapOf("type" to "directional", "dir" to f(-0.4, -1, -0.3), "color" to f(1.0, 0.97, 0.9))

    private fun scene(name: String, camera: Map<String, Any?>, ambient: List<Float>, lights: List<Map<String, Any?>>, fog: Map<String, Any?>?, objects: List<Map<String, Any?>>, sky: SkyPresets.Preset? = null): String {
        val m = LinkedHashMap<String, Any?>()
        m["format"] = SceneFile.FORMAT
        m["version"] = SceneFile.VERSION
        m["name"] = name
        m["camera"] = camera
        m["ambient"] = ambient
        if (lights.isNotEmpty()) m["lights"] = lights
        if (fog != null) m["fog"] = fog
        // beta 67: a sky behind the land (the fog of these templates takes the colour of its horizon)
        if (sky != null) m["skybox"] = linkedMapOf<String, Any?>("top" to sky.top, "horizon" to sky.horizon, "bottom" to sky.bottom, "sun" to true)
        m["objects"] = objects
        return SceneFile.toText(m)
    }

    private fun camera(pos: List<Float>, target: List<Float>): Map<String, Any?> =
        linkedMapOf("pos" to pos, "target" to target, "fov" to 60f, "near" to 0.1f, "far" to 200f)

    /** The text of `scenes/main.json` for a map template, or null for a template that has no scene. */
    fun sceneText(t: Template): String? = when (t.id) {
        "baseplate" -> {
            val objs = ArrayList<Map<String, Any?>>()
            objs += obj("ground", "plane", f(0, 0, 0), f(64, 1, 64), f(0.33, 0.36, 0.42))
            // grid lines every 4 units: thin boxes, drawn together by the engine
            var i = -32
            while (i <= 32) {
                objs += obj("gx$i", "cube", f(i, 0.01, 0), f(0.08, 0.02, 64), f(0.46, 0.49, 0.56))
                objs += obj("gz$i", "cube", f(0, 0.012, i), f(64, 0.02, 0.08), f(0.46, 0.49, 0.56))
                i += 4
            }
            objs += obj("spawn", "cube", f(0, 0.06, 0), f(4, 0.12, 4), f(0.92, 0.93, 0.95))
            objs += obj("spawn_mark", "cube", f(0, 0.13, 0), f(1.4, 0.04, 1.4), f(0.09, 0.11, 0.17))
            scene(
                "Baseplate", camera(f(0, 6, 13), f(0, 0, 0)), f(0.38, 0.4, 0.45), listOf(sun()),
                linkedMapOf("color" to SkyPresets.DAY.fog, "density" to 0.011f), objs, SkyPresets.DAY
            )
        }
        "flat_terrain" -> scene(
            "Flat terrain", camera(f(0, 4, 12), f(0, 1, 0)), f(0.4, 0.43, 0.45), listOf(sun()),
            linkedMapOf("color" to SkyPresets.DAY.fog, "density" to 0.01f),
            listOf(obj("ground", "plane", f(0, 0, 0), f(200, 1, 200), f(0.31, 0.55, 0.23))), SkyPresets.DAY
        )
        "room" -> scene(
            "Room", camera(f(0, 2.2, 6), f(0, 1.2, -2)), f(0.22, 0.2, 0.2),
            listOf(linkedMapOf("type" to "point", "pos" to f(0, 2.6, -1), "color" to f(1.0, 0.82, 0.58), "range" to 14f)), null,
            listOf(
                obj("floor", "plane", f(0, 0, 0), f(12, 1, 12), f(0.62, 0.47, 0.32)),
                obj("wall_back", "cube", f(0, 1.5, -6), f(12, 3, 0.3), f(0.86, 0.84, 0.8)),
                obj("wall_left", "cube", f(-6, 1.5, 0), f(0.3, 3, 12), f(0.84, 0.82, 0.78)),
                obj("wall_right", "cube", f(6, 1.5, 0), f(0.3, 3, 12), f(0.84, 0.82, 0.78)),
                obj("lamp", "sphere", f(0, 2.6, -1), f(0.3, 0.3, 0.3), f(1.0, 0.9, 0.7), f(1.0, 0.8, 0.5)),
                obj("crate", "cube", f(2, 0.5, -3), f(1, 1, 1), f(0.55, 0.38, 0.2))
            )
        )
        "empty_map" -> scene("Empty map", camera(f(0, 3, 8), f(0, 0, 0)), f(0.35, 0.35, 0.38), listOf(sun()), null, emptyList())
        "scene2d_top", "scene2d_iso" -> null
        else -> PocketLightMaps.sceneText(t.id)
    }

    // ------------------------------------------------------------------------------------------------ a new project

    private fun luaScript(title: String) =
        "-- $title: this plugin shows scenes/main.json.\n" +
            "-- Change the map in Plugin Studio (Scene tab), press Save scene, then Update plugin.\n" +
            "local LAYER = \"world\"\n\n" +
            "local function start()\n" +
            "  local ok, scene = pcall(kb.loadScene, \"scenes/main.json\")\n" +
            "  if not ok then kb.log(\"scene: \" .. tostring(scene)); return end\n" +
            "  kb.overlay({ { type = \"gl\", id = LAYER, fps = 30, scene = scene } })\n" +
            "end\n\n" +
            "setTimeout(start, 600)\n" +
            "kb.on(\"show\", start)\n"

    private fun jsScript(title: String) =
        "// $title: this plugin shows scenes/main.json.\n" +
            "// Change the map in Plugin Studio (Scene tab), press Save scene, then Update plugin.\n" +
            "const LAYER = \"world\";\n\n" +
            "function start() {\n" +
            "  let scene;\n" +
            "  try { scene = kb.loadScene(\"scenes/main.json\"); } catch (e) { kb.log(\"scene: \" + e); return; }\n" +
            "  kb.overlay([{ type: \"gl\", id: LAYER, fps: 30, scene: scene }]);\n" +
            "}\n\n" +
            "setTimeout(start, 600);\n" +
            "kb.on(\"show\", start);\n"

    private fun readme(title: String) =
        "# $title\n\n" +
            "Made from a PocketLight template.\n\n" +
            "- `scenes/main.json` is the map. Open it in Plugin Studio (the Scene tab), move things, drag models in from the Project panel, then press **Save scene**.\n" +
            "- The main script loads it with `kb.loadScene` and shows it when the keyboard opens. Press **Update plugin** after a change.\n" +
            "- To make it a full-screen game, add `\"display\": \"fullscreen\"` to the manifest (see docs/POCKETLIGHT.md).\n"

    /**
     * The stored JSON of a new project made from [t]: a map template gives a plugin with `scenes/main.json`, a short script that shows it and a
     * README; the game template is the classic starter.
     */
    fun newProject(t: Template, id: String, name: String, lua: Boolean): String {
        if (t.id == "scene2d_top" || t.id == "scene2d_iso") return Scene2d.newProject(id, name, t.id == "scene2d_iso")
        val scene = sceneText(t) ?: return PluginPackage.newPlugin(id, name, lua)
        val o = LinkedHashMap<String, Any?>()
        o["id"] = id
        o["name"] = name
        o["version"] = "0.1.0"
        o["description"] = "3D map made in PocketLight (${t.title})"
        o["scriptEngine"] = if (lua) "lua" else "quickjs"
        o["engine"] = PocketLightContract.ENGINE
        o["permissions"] = emptyList<String>()
        o["script"] = if (lua) luaScript(name) else jsScript(name)
        val files = LinkedHashMap<String, Any?>()
        files[MAIN_SCENE] = b64(scene)
        files["README.md"] = b64(readme(name))
        o["files"] = files
        return JsonOut.write(o, 0)
    }

    /** The scene file a project made from [t] opens on, or null when the template has none. */
    fun startScene(t: Template): String? = if (sceneText(t) != null) MAIN_SCENE else null

    /** True while the main script is still the starter, which only shows the scene file. Comments are not compared. */
    fun isStarterScript(script: String): Boolean {
        fun bare(s: String) = s.lines().map { it.trim() }
            .filter { it.isNotEmpty() && !it.startsWith("--") && !it.startsWith("//") }.joinToString("\n")
        val now = bare(script)
        return now == bare(luaScript("")) || now == bare(jsScript(""))
    }

    private fun b64(text: String): String = java.util.Base64.getEncoder().encodeToString(text.toByteArray(Charsets.UTF_8))

    // ------------------------------------------------------------------------------------------------ your templates

    @Suppress("UNCHECKED_CAST")
    private fun parseStored(stored: String): LinkedHashMap<String, Any?> {
        val v = try { MiniJson.parse(stored.removePrefix("\uFEFF")) } catch (e: Exception) { throw IllegalArgumentException("not valid JSON: ${e.message}") }
        require(v is Map<*, *>) { "a plugin must be a JSON object" }
        return LinkedHashMap(v as Map<String, Any?>)
    }

    /** The same plugin under another id and name, back at version 0.1.0 and without the template mark. */
    fun retarget(stored: String, id: String, name: String): String {
        var s = stored
        if (hasTemplateMark(s)) s = PluginPackage.remove(s, TEMPLATE_FILE)
        val o = parseStored(s)
        o["id"] = id
        o["name"] = name
        o["version"] = "0.1.0"
        return JsonOut.write(o, 0)
    }

    fun hasTemplateMark(stored: String): Boolean = runCatching { PluginPackage.list(stored).any { it.path == TEMPLATE_FILE } }.getOrDefault(false)

    /** [stored] marked as a template with a title and a description: the `template.json` file is added or replaced. */
    fun makeTemplate(stored: String, title: String, body: String): String {
        val meta = LinkedHashMap<String, Any?>()
        meta["format"] = TEMPLATE_FORMAT
        meta["version"] = 1
        meta["name"] = title
        meta["description"] = body
        meta["engine"] = PocketLightContract.ENGINE
        val text = SceneFile.toText(meta)
        return if (hasTemplateMark(stored)) PluginPackage.write(stored, TEMPLATE_FILE, text) else PluginPackage.add(stored, TEMPLATE_FILE, text)
    }

    /** What a template shows on its card. */
    class Info(val title: String, val body: String, val engine: Int, val scenes: Int, val files: Int, val lua: Boolean)

    fun info(stored: String): Info? = try {
        val o = parseStored(stored)
        var title = (o["name"] as? String).orEmpty()
        var body = (o["description"] as? String).orEmpty()
        if (hasTemplateMark(stored)) {
            val meta = PluginPackage.read(stored, TEMPLATE_FILE)?.let { runCatching { MiniJson.parse(it) }.getOrNull() } as? Map<*, *>
            (meta?.get("name") as? String)?.takeIf { it.isNotBlank() }?.let { title = it }
            (meta?.get("description") as? String)?.let { body = it }
        }
        val entries = PluginPackage.list(stored)
        Info(
            title.ifBlank { (o["id"] as? String).orEmpty() }, body,
            PocketLightContract.wholeNumber(o["engine"])?.toInt() ?: 1,
            entries.count { SceneFile.isScenePath(it.path) },
            entries.count { it.kind == PluginPackage.Kind.TEXT || it.kind == PluginPackage.Kind.BINARY },
            (o["scriptEngine"] as? String)?.lowercase() == "lua"
        )
    } catch (e: Exception) { null }

    /** A file name for a template in the store: the plugin id with the characters a file name may not have turned into `_`. */
    fun storeName(stored: String): String? = try {
        (parseStored(stored)["id"] as? String)?.replace(Regex("[^A-Za-z0-9._-]"), "_")?.take(64)?.takeIf { it.length >= 2 }
    } catch (e: Exception) { null }

    // ------------------------------------------------------------------------------------------------ the importer's check

    /** [problems] stop the import. [warnings] are shown and the person decides. */
    class Check(val problems: List<String>, val warnings: List<String>) { val ok get() = problems.isEmpty() }

    fun check(stored: String): Check {
        val problems = ArrayList<String>()
        val warnings = ArrayList<String>()
        val o = try { parseStored(stored) } catch (e: Exception) { return Check(listOf(e.message ?: "not a plugin"), warnings) }
        val id = (o["id"] as? String).orEmpty()
        if (id.length < 2) problems += "The file has no plugin id"
        if ((o["name"] as? String).isNullOrBlank()) problems += "The file has no plugin name"
        try { PocketLightContract.checkEngine(o["engine"]) } catch (e: IllegalArgumentException) { problems += e.message ?: "engine" }
        val entries = try { PluginPackage.list(stored) } catch (e: Exception) { return Check(problems + (e.message ?: "unreadable"), warnings) }
        if (PluginPackage.mediaMarks(stored).isNotEmpty()) problems += "It has big files kept on disk (music or large pictures). A template holds small files only"
        if (stored.length > MAX_BYTES) problems += "It is larger than ${MAX_BYTES / (1024 * 1024)} MB. A template holds small files only"
        var shown = 0
        for (e in entries) {
            if (e.kind != PluginPackage.Kind.TEXT) continue
            if (!WorldFiles.isWorldPath(e.path) && !SceneFile.isScenePath(e.path) && !Terrain.isTerrainPath(e.path)) continue
            val text = PluginPackage.read(stored, e.path) ?: continue
            for (p in WorldFiles.check(e.path, text)) {
                if (shown++ < 8) problems += p
            }
        }
        if (entries.none { it.kind == PluginPackage.Kind.MAIN }) warnings += "It has no main script"
        else warnings += "It has a script. Nothing runs until you press Play in a project made from it."
        val perms = (o["permissions"] as? List<*>)?.filterIsInstance<String>().orEmpty()
        if (perms.isNotEmpty()) warnings += "It asks for these permissions: " + perms.joinToString(", ")
        if ("network" in perms) warnings += "It asks to use the network. Make sure you trust the person who made it."
        return Check(problems, warnings)
    }
}
