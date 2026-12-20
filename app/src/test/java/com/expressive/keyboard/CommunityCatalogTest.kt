package com.expressive.keyboard

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** 12.2.0 beta 82: the community catalog (index.json reading, checksum, button state, filter, submission text). Plain JVM. */
class CommunityCatalogTest {
    private val sha = "a".repeat(64)

    private fun line(id: String = "weather-fx", file: String = "plugins/weather-fx/Weather_Effects.json", hash: String = sha, name: String = "Weather"): String =
        """{"id":"$id","name":"$name","author":"me","version":"2.4","category":"weather","description":"Rain","file":"$file","size":52000,"sha256":"$hash","network":false,"review":true}"""

    private fun entry(version: String = "2.4", category: String = "weather", name: String = "Weather", minApp: String? = null) =
        CommunityEntry("weather-fx", name, "me", version, category, "Rain and snow", "plugins/weather-fx/w.json", 52000L, sha, false, false, null, minApp)

    @Test
    fun goodLinesAreKeptAndBadLinesAreSkipped() {
        val json = """{"v":1,"count":5,"plugins":[
            ${line()},
            ${line(id = "Bad Id")},
            ${line(id = "up", file = "plugins/../secret.json")},
            ${line(id = "web", file = "https://evil.example/x.json")},
            ${line(id = "nohash", hash = "zz")},
            ${line(id = "noname", name = " ")}
        ]}"""
        val list = CommunityCatalog.parse(json)
        assertEquals(1, list.size)
        assertEquals("weather-fx", list[0].id)
        assertTrue(list[0].review)
        assertEquals(52000L, list[0].size)
    }

    @Test
    fun anEmptyOrMissingListIsEmpty() {
        assertEquals(0, CommunityCatalog.parse("""{"v":1,"count":0,"plugins":[]}""").size)
        assertEquals(0, CommunityCatalog.parse("""{"v":1}""").size)
    }

    @Test(expected = IllegalArgumentException::class)
    fun aNewerCatalogFormatIsRefused() {
        CommunityCatalog.parse("""{"v":2,"plugins":[]}""")
    }

    @Test
    fun anUnknownCategoryBecomesOther() {
        val json = """{"v":1,"plugins":[${line().replace("\"weather\"", "\"nonsense\"")}]}"""
        assertEquals("other", CommunityCatalog.parse(json)[0].category)
    }

    @Test
    fun theFileAddressEncodesEachPartOfThePath() {
        val e = CommunityEntry("x1", "X", "", "1", "other", "", "plugins/my-plug/My Plugin.json", 1, sha, false, false, null, null)
        assertEquals(CommunityCatalog.BASE + "plugins/my-plug/My%20Plugin.json", CommunityCatalog.fileUrl(e))
    }

    @Test
    fun theButtonFollowsTheInstalledVersion() {
        assertEquals(CommunityCatalog.State.GET, CommunityCatalog.stateOf(entry(), null))
        assertEquals(CommunityCatalog.State.UPDATE, CommunityCatalog.stateOf(entry("2.10"), "2.9"))
        assertEquals(CommunityCatalog.State.INSTALLED, CommunityCatalog.stateOf(entry("2.4"), "2.4"))
        assertEquals(CommunityCatalog.State.INSTALLED, CommunityCatalog.stateOf(entry("2.3"), "2.4"))
    }

    @Test
    fun aPluginCanAskForANewerApp() {
        assertTrue(CommunityCatalog.needsNewerApp(entry(minApp = "12.2.0beta82"), "12.2.0beta81"))
        assertFalse(CommunityCatalog.needsNewerApp(entry(minApp = "12.2.0beta81"), "12.2.0beta81"))
        assertFalse(CommunityCatalog.needsNewerApp(entry(), "12.2.0beta81"))
    }

    @Test
    fun filterUsesCategoryAndSearchText() {
        val list = listOf(entry(name = "Matrix Rain", category = "effects"), entry(name = "Garland", category = "themes"), entry(name = "Snow", category = "weather"))
        assertEquals(3, CommunityCatalog.filter(list, null, "").size)
        assertEquals(listOf("Garland"), CommunityCatalog.filter(list, "themes", "").map { it.name })
        assertEquals(listOf("Matrix Rain"), CommunityCatalog.filter(list, null, "  matrix ").map { it.name })
        assertEquals(0, CommunityCatalog.filter(list, "games", "").size)
    }

    @Test
    fun smallHelpers() {
        assertEquals("WM", CommunityCatalog.initials("Weather, Matrix & Liquid Glass"))
        assertEquals("GA", CommunityCatalog.initials("Garland"))
        assertEquals("?", CommunityCatalog.initials("  "))
        assertEquals("weather-matrix-liquid-glass", CommunityCatalog.slug("Weather, Matrix & Liquid Glass"))
        assertEquals("my-plugin", CommunityCatalog.slug("!"))
        assertEquals("50.8 KB", CommunityCatalog.sizeText(52019L))
        assertEquals("999 B", CommunityCatalog.sizeText(999L))
        assertEquals("2.0 MB", CommunityCatalog.sizeText(2L * 1024 * 1024))
    }

    @Test
    fun checksumOfAFile() {
        val f = File.createTempFile("community", ".txt")
        try {
            f.writeText("abc")
            assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", CommunityCatalog.sha256Hex(f))
        } finally {
            f.delete()
        }
    }

    @Test
    fun theSubmissionTextHoldsValidMetaJson() {
        val body = CommunityCatalog.submissionBody("My \"Cool\" Plugin", "Ethan", "", "nonsense", "Does a thing", "my-cool-plugin.json")
        val json = body.substringAfter("```json\n").substringBefore("\n```")
        val o = JSONObject(json)
        assertEquals("My \"Cool\" Plugin", o.getString("name"))
        assertEquals("1.0", o.getString("version"))
        assertEquals("other", o.getString("category"))
        assertEquals("my-cool-plugin.json", o.getString("file"))
        assertTrue(CommunityCatalog.issueUrl("New plugin: x", body).startsWith(CommunityCatalog.REPO + "/issues/new?title="))
        assertNull(o.optString("sha256", "").ifBlank { null })
    }

    @Test
    fun theSharedFileIsAZipForPluginsWithFilesOrLua() {
        assertTrue(CommunityCatalog.sharesAsZip(hasFiles = true, isLua = false))
        assertTrue(CommunityCatalog.sharesAsZip(hasFiles = false, isLua = true))
        assertFalse(CommunityCatalog.sharesAsZip(hasFiles = false, isLua = false))
        assertEquals("pet.crabby.json", CommunityCatalog.shareFileName("pet.crabby", false))
        assertEquals("my_plugin.zip", CommunityCatalog.shareFileName("my plugin", true))
        assertEquals("plugin.json", CommunityCatalog.shareFileName("", false))
    }
}
