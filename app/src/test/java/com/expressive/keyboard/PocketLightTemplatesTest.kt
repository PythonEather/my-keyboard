package com.expressive.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 12.1.0 beta 64, PocketLight Phase 4: the start screen's templates, the template mark and the importer's check. */
class PocketLightTemplatesTest {
    private val maps get() = PocketLightTemplates.BUILT_IN.filter { it.group == PocketLightTemplates.Group.MAP }

    @Test fun everyMapTemplateMakesAScenePocketLightReadsWithoutProblems() {
        for (t in maps) {
            val text = PocketLightTemplates.sceneText(t)
            assertNotNull(t.id, text)
            val problems = ArrayList<String>()
            val scene = SceneFile.parse(PocketLightTemplates.MAIN_SCENE, text!!, problems)
            assertNotNull(t.id, scene)
            assertEquals(t.id + " " + problems, 0, problems.size)
            val spec = SceneParser.parse(scene)
            assertNotNull(t.id + " parses as a scene", spec)
            assertTrue(t.id, spec!!.initial.objects.size <= 240)
        }
    }

    @Test fun theBuiltInSetHasTheRobloxStyleMaps() {
        val want = listOf(
            "scene2d_top", "scene2d_iso", "baseplate", "flat_terrain", "village", "castle", "suburban", "racing", "pirate_island", "western", "city", "obby",
            "starting_place", "capture_the_flag", "arena", "combat", "room", "empty_map", "starter_game"
        )
        assertEquals(want, PocketLightTemplates.BUILT_IN.map { it.id })
        for (t in PocketLightTemplates.BUILT_IN) {
            assertTrue(t.id + " title", t.title.isNotBlank() && t.ruTitle.isNotBlank())
            assertTrue(t.id + " text", t.body.isNotBlank() && t.ruBody.isNotBlank())
        }
        assertEquals(PocketLightTemplates.BUILT_IN.size, PocketLightTemplates.BUILT_IN.map { it.title }.toSet().size)
    }

    @Test fun everyBigMapHasManyObjectsEachWithItsOwnId() {
        for (id in PocketLightMaps.IDS) {
            val t = PocketLightTemplates.byId(id)!!
            val text = PocketLightTemplates.sceneText(t)!!
            val spec = SceneParser.parse(SceneFile.parse(PocketLightTemplates.MAIN_SCENE, text))!!
            val inFile = Regex("\"id\":").findAll(text).count()
            assertEquals(id + " ids are unique", inFile, spec.initial.objects.size)
            assertTrue(id + " has " + inFile + " objects", inFile in 30..240)
            assertTrue(id + " names its models", spec.models.keys.all { it in setOf("cube", "plane", "sphere", "cylinder") })
        }
    }

    @Test fun aMapProjectFromABigTemplateIsARealPlugin() {
        val stored = PocketLightTemplates.newProject(PocketLightTemplates.byId("castle")!!, "my.castle", "Castle", true)
        assertTrue(PocketLightTemplates.check(stored).ok)
        assertEquals("scenes/main.json", PocketLightTemplates.startScene(PocketLightTemplates.byId("castle")!!))
    }

    @Test fun baseplateHasAGroundAGridAndASpawnPad() {
        val spec = SceneParser.parse(SceneFile.parse("scenes/main.json", PocketLightTemplates.sceneText(PocketLightTemplates.byId("baseplate")!!)!!))!!
        val ids = spec.initial.objects.keys
        assertTrue(ids.contains("ground"))
        assertTrue(ids.contains("spawn"))
        assertTrue(ids.contains("gx0") && ids.contains("gz0"))
    }

    @Test fun theEmptyMapHasNoObjectsAndTheGameTemplateHasNoScene() {
        val spec = SceneParser.parse(SceneFile.parse("scenes/main.json", PocketLightTemplates.sceneText(PocketLightTemplates.byId("empty_map")!!)!!))!!
        assertEquals(0, spec.initial.objects.size)
        assertNull(PocketLightTemplates.sceneText(PocketLightTemplates.byId("starter_game")!!))
        assertNull(PocketLightTemplates.startScene(PocketLightTemplates.byId("starter_game")!!))
        assertEquals("scenes/main.json", PocketLightTemplates.startScene(PocketLightTemplates.byId("room")!!))
    }

    @Test fun aMapProjectIsARealPluginWithASceneAScriptAndAReadme() {
        for (lua in listOf(true, false)) {
            val stored = PocketLightTemplates.newProject(PocketLightTemplates.byId("baseplate")!!, "my.test", "Test", lua)
            val paths = PluginPackage.list(stored).map { it.path }
            assertTrue(paths.contains("plugin.json"))
            assertTrue(paths.contains("scenes/main.json"))
            assertTrue(paths.contains("README.md"))
            assertTrue(paths.contains(if (lua) "main.lua" else "main.js"))
            val script = PluginPackage.read(stored, PluginPackage.mainPath(stored))!!
            assertTrue(script.contains("kb.loadScene"))
            assertTrue(script.contains("scenes/main.json"))
            assertTrue(PocketLightTemplates.check(stored).ok)
        }
    }

    @Test fun theGameTemplateIsTheClassicStarter() {
        val stored = PocketLightTemplates.newProject(PocketLightTemplates.byId("starter_game")!!, "my.game", "Game", true)
        val paths = PluginPackage.list(stored).map { it.path }
        assertTrue(paths.contains("maps/start.json"))
        assertTrue(paths.contains("entities/marker.json"))
    }

    @Test fun makingATemplateMarksItAndMakingAProjectFromItClearsTheMark() {
        val stored = PocketLightTemplates.newProject(PocketLightTemplates.byId("room")!!, "my.room", "My Room", true)
        assertFalse(PocketLightTemplates.hasTemplateMark(stored))
        val tpl = PocketLightTemplates.makeTemplate(stored, "Cosy room", "A room with a lamp")
        assertTrue(PocketLightTemplates.hasTemplateMark(tpl))
        val again = PocketLightTemplates.makeTemplate(tpl, "Cosy room 2", "Changed")
        val info = PocketLightTemplates.info(again)!!
        assertEquals("Cosy room 2", info.title)
        assertEquals("Changed", info.body)
        assertEquals(1, info.scenes)
        assertTrue(info.lua)

        val project = PocketLightTemplates.retarget(again, "my.copy", "Copy")
        assertFalse(PocketLightTemplates.hasTemplateMark(project))
        assertTrue(PluginPackage.list(project).any { it.path == "scenes/main.json" })
        assertTrue(project.contains("my.copy"))
        assertEquals("Copy", PocketLightTemplates.info(project)!!.title)
    }

    @Test fun aPluginWithoutTheMarkShowsItsOwnNameAndDescription() {
        val stored = PocketLightTemplates.newProject(PocketLightTemplates.byId("flat_terrain")!!, "my.field", "Field", true)
        val info = PocketLightTemplates.info(stored)!!
        assertEquals("Field", info.title)
        assertTrue(info.body.contains("Flat terrain"))
    }

    @Test fun theImporterRefusesANewerEngineABrokenSceneAndBigFiles() {
        val stored = PocketLightTemplates.newProject(PocketLightTemplates.byId("room")!!, "my.room", "Room", true)
        assertTrue(PocketLightTemplates.check(stored).ok)

        val newer = stored.replaceFirst("\"engine\":1", "\"engine\":2")
        assertTrue(newer != stored)
        val c1 = PocketLightTemplates.check(newer)
        assertFalse(c1.ok)
        assertTrue(c1.problems.first().contains("newer Expressive Keyboard Pro"))

        val broken = PluginPackage.write(stored, "scenes/main.json", "{ \"format\": \"kb-scene\", \"version\": 9, \"objects\": [] }")
        val c2 = PocketLightTemplates.check(broken)
        assertFalse(c2.ok)
        assertTrue(c2.problems.any { it.contains("scenes/main.json") })

        assertFalse(PocketLightTemplates.check("not json at all").ok)
        assertFalse(PocketLightTemplates.check("[1, 2]").ok)

        val big = stored.replaceFirst("\"files\":{", "\"files\":{\"models/big.glb\":\"@media:abc\",")
        assertTrue(big != stored)
        assertFalse(PocketLightTemplates.check(big).ok)
    }

    @Test fun theImporterWarnsAboutAScriptAndPermissions() {
        val stored = PocketLightTemplates.newProject(PocketLightTemplates.byId("room")!!, "my.room", "Room", true)
        val c = PocketLightTemplates.check(stored)
        assertTrue(c.warnings.any { it.contains("script") })
        val withNet = stored.replaceFirst("\"permissions\":[]", "\"permissions\":[\"network\"]")
        assertTrue(withNet != stored)
        val c2 = PocketLightTemplates.check(withNet)
        assertTrue(c2.warnings.any { it.contains("network") })
    }

    @Test fun theStoreNameIsASafeFileName() {
        assertEquals("my.room", PocketLightTemplates.storeName(PocketLightTemplates.newProject(PocketLightTemplates.byId("room")!!, "my.room", "Room", true)))
        assertEquals("a_b", PocketLightTemplates.storeName("{ \"id\": \"a/b\" }"))
        assertNull(PocketLightTemplates.storeName("{ \"id\": \"x\" }"))
        assertNull(PocketLightTemplates.storeName("nope"))
    }
}
