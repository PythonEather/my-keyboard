package com.expressive.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SceneCpuBeta61Test {
    @Test
    fun mergingRestsWhenItSavesLittleAndStaysWhenItSavesMuch() {
        val poor = MergeRest()
        var stopped = false
        repeat(MergeRest.WINDOW) { stopped = poor.measure(2, 600) }
        assertTrue(stopped)
        assertTrue(poor.resting)
        repeat(MergeRest.FIRST_REST) { assertTrue(poor.skip()) }
        assertFalse(poor.skip())

        val good = MergeRest()
        repeat(MergeRest.WINDOW * 3) { assertFalse(good.measure(100, 600)) }
        assertFalse(good.resting)
    }

    @Test
    fun theSharedJobCoversEveryItemOnce() {
        for (count in listOf(0, 1, 3, 257, 1000)) {
            val seen = IntArray(count)
            val sum = ScenePrep(3).run(count) { from, to ->
                for (i in from until to) seen[i]++
                to - from
            }
            assertEquals(count, sum)
            assertTrue(seen.all { it == 1 })
        }
    }

    @Test
    fun theVisibleListFollowsAddsAndRemoves() {
        val map = LinkedHashMap<String, SceneObject>()
        fun make(id: String, on: Boolean) = SceneObject(id, "cube").also { it.visible = on }
        for (i in 0 until 4) map["o$i"] = make("o$i", i != 1)
        val list = ShownObjects(map)
        assertTrue(list.remove(map.remove("o2")!!))
        val added = make("o4", true)
        map["o4"] = added
        list.add(added)
        assertEquals(map.values.filter { it.visible }.map { it.id }, list.visible().map { it.id })
    }
}
