package com.expressive.keyboard

import org.junit.Assert.assertEquals
import org.junit.Test

/** 12.1.0 beta 55, PocketLight Phase 4: which icon a project file gets in the Project panel of the docked editor. */
class StudioFileKindTest {
    @Test fun modelsPicturesScriptsAndMapsAreTold() {
        assertEquals(StudioFileKind.MODEL, StudioFileKind.of("models/lamp.glb"))
        assertEquals(StudioFileKind.MODEL, StudioFileKind.of("house/walls.OBJ"))
        assertEquals(StudioFileKind.MODEL, StudioFileKind.of("a.gltf"))
        assertEquals(StudioFileKind.PICTURE, StudioFileKind.of("tex/wood.png"))
        assertEquals(StudioFileKind.PICTURE, StudioFileKind.of("tex/wood.JPG"))
        assertEquals(StudioFileKind.SCRIPT, StudioFileKind.of("main.lua"))
        assertEquals(StudioFileKind.SCRIPT, StudioFileKind.of("plugin.js"))
        assertEquals(StudioFileKind.MAP, StudioFileKind.of("maps/hall.json"))
    }

    @Test fun aJsonFileOutsideMapsIsNotAMap() {
        assertEquals(StudioFileKind.OTHER, StudioFileKind.of("data/items.json"))
        assertEquals(StudioFileKind.OTHER, StudioFileKind.of("entities/door.json"))
        assertEquals(StudioFileKind.OTHER, StudioFileKind.of("models.plpack"))
        assertEquals(StudioFileKind.OTHER, StudioFileKind.of("house.mtl"))
    }

    @Test fun aSceneFileIsAScene() {
        assertEquals(StudioFileKind.SCENE, StudioFileKind.of("scenes/house.json"))
        assertEquals(StudioFileKind.OTHER, StudioFileKind.of("scenes/house.txt"))
        assertEquals(StudioFileKind.OTHER, StudioFileKind.of("data/scenes/house.json"))
    }

    @Test fun theLabelIsTheFileNameWithoutItsFolder() {
        assertEquals("lamp.glb", StudioFileKind.label("models/lamp.glb"))
        assertEquals("main.lua", StudioFileKind.label("main.lua"))
    }
}
