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
        val body = CommunityCatalog.submissionBody("My \"Cool\" Plugin", " Ethan ", "1.2", "tools", " Does a thing ", "my-cool-plugin.json", "12.2.0")
        val json = body.substringAfter("```json\n").substringBefore("\n```")
        val o = JSONObject(json)
        assertEquals("My \"Cool\" Plugin", o.getString("name"))
        assertEquals("Ethan", o.getString("author"))
        assertEquals("1.2", o.getString("version"))
        assertEquals("tools", o.getString("category"))
        assertEquals("Does a thing", o.getString("description"))
        assertEquals("my-cool-plugin.json", o.getString("file"))
        assertEquals("12.2.0", o.getString("min_app"))
        assertTrue(CommunityCatalog.issueUrl("New plugin: x", body).startsWith(CommunityCatalog.REPO + "/issues/new?title="))
        assertNull(o.optString("sha256", "").ifBlank { null })
    }

    @Test
    fun theSubmissionTextRepairsNothingAndHasNoMinAppWithoutOne() {
        val body = CommunityCatalog.submissionBody("Plug", "Ethan", "2.0", "games", "A game with tanks and more", "plug.json")
        val o = JSONObject(body.substringAfter("```json\n").substringBefore("\n```"))
        assertEquals("2.0", o.getString("version"))
        assertEquals("games", o.getString("category"))
        assertFalse(o.has("min_app"))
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

    private fun codes(list: List<ShareIssue>) = list.map { it.code }

    private fun blocking(list: List<ShareIssue>) = list.filter { it.blocks }.map { it.code }

    private val goodText = "Rain and snow that follow the weather, with a gravity well."

    @Test
    fun aGoodFormHasNothingToFix() {
        assertTrue(CommunityCatalog.checkForm("Rain Maker", "Ethan", "1.0", "weather", goodText, null).isEmpty())
    }

    @Test
    fun theFormFindsEachProblem() {
        assertEquals(listOf("NAME_EMPTY"), blocking(CommunityCatalog.checkForm("  ", "Ethan", "1.0", "tools", goodText, null)))
        assertEquals(listOf("NAME_LONG"), blocking(CommunityCatalog.checkForm("x".repeat(41), "Ethan", "1.0", "tools", goodText, null)))
        assertEquals(listOf("NAME_NO_LETTERS"), blocking(CommunityCatalog.checkForm("!", "Ethan", "1.0", "tools", goodText, null)))
        assertEquals(listOf("NAME_NO_LETTERS"), blocking(CommunityCatalog.checkForm("\u041f\u043e\u0433\u043e\u0434\u0430", "Ethan", "1.0", "tools", goodText, null)))
        assertEquals(listOf("VERSION_EMPTY"), blocking(CommunityCatalog.checkForm("Rain", "Ethan", " ", "tools", goodText, null)))
        assertEquals(listOf("VERSION_NO_NUMBER"), blocking(CommunityCatalog.checkForm("Rain", "Ethan", "final", "tools", goodText, null)))
        assertEquals(listOf("VERSION_LONG"), blocking(CommunityCatalog.checkForm("Rain", "Ethan", "1.0.0.0.0.0.0.0.0.0.0.0", "tools", goodText, null)))
        assertEquals(listOf("AUTHOR_FAKE"), blocking(CommunityCatalog.checkForm("Rain", "Me", "1.0", "tools", goodText, null)))
        assertEquals(listOf("AUTHOR_FAKE"), blocking(CommunityCatalog.checkForm("Rain", "", "1.0", "tools", goodText, null)))
        assertEquals(listOf("DESC_SHORT"), blocking(CommunityCatalog.checkForm("Rain", "Ethan", "1.0", "tools", "Rain", null)))
        assertEquals(listOf("DESC_LONG"), blocking(CommunityCatalog.checkForm("Rain", "Ethan", "1.0", "tools", "x".repeat(201), null)))
        assertEquals(listOf("NO_CATEGORY"), blocking(CommunityCatalog.checkForm("Rain", "Ethan", "1.0", null, goodText, null)))
        assertEquals(listOf("NO_CATEGORY"), blocking(CommunityCatalog.checkForm("Rain", "Ethan", "1.0", "nonsense", goodText, null)))
    }

    @Test
    fun placeholderAuthorsAreNotRealNames() {
        assertFalse(CommunityCatalog.authorIsReal("  me "))
        assertFalse(CommunityCatalog.authorIsReal("Unknown"))
        assertFalse(CommunityCatalog.authorIsReal("x"))
        assertTrue(CommunityCatalog.authorIsReal("Wasif Khan"))
        assertTrue(CommunityCatalog.authorIsReal("Ethan"))
    }

    @Test
    fun aPluginThatIsAlreadyListedNeedsAHigherVersion() {
        val listed = entry(version = "2.6", name = "Weather")
        // same slug as the listed line, which is "weather-fx": the folder is made from the name
        val same = CommunityCatalog.listedFor(listOf(listed), "Weather Fx")
        assertEquals("weather-fx", same?.id)
        assertNull(CommunityCatalog.listedFor(listOf(listed), "Something else"))
        assertEquals(listOf("LISTED_NOT_NEWER"), blocking(CommunityCatalog.checkForm("Weather Fx", "Ethan", "2.6", "weather", goodText, listed)))
        assertEquals(listOf("LISTED_NOT_NEWER"), blocking(CommunityCatalog.checkForm("Weather Fx", "Ethan", "2.5", "weather", goodText, listed)))
        // a higher version is allowed, with a note
        val update = CommunityCatalog.checkForm("Weather Fx", "Ethan", "2.10", "weather", goodText, listed)
        assertTrue(blocking(update).isEmpty())
        assertEquals(listOf("LISTED_UPDATE"), codes(update))
        assertEquals("2.6", update[0].a)
    }

    @Test
    fun theFileIsCheckedForKeysSizeAndForTheNameAndVersionItSaysItself() {
        val ok = """{"id":"fx.rain","name":"Rain Maker","version":"1.0","script":"var a = 1;"}"""
        assertTrue(CommunityCatalog.checkFile("Rain Maker", "1.0", ok, false).isEmpty())
        // a file without a version says nothing about it
        assertTrue(CommunityCatalog.checkFile("Rain Maker", "1.0", """{"id":"fx.rain","name":"Rain Maker"}""", false).isEmpty())
        assertEquals(listOf("UNREADABLE"), codes(CommunityCatalog.checkFile("Rain Maker", "1.0", null, false)))
        assertEquals(listOf("FILE_NAME_DIFFERS"), blocking(CommunityCatalog.checkFile("Weather", "1.0", ok, false)))
        assertEquals(listOf("FILE_VERSION_DIFFERS"), blocking(CommunityCatalog.checkFile("Rain Maker", "3.1", ok, false)))
        // a name the app cut at 40 characters is the same name the check on GitHub reads
        val long = "N".repeat(45)
        assertTrue(CommunityCatalog.checkFile("N".repeat(40), "1.0", """{"name":"$long","version":"1.0"}""", false).isEmpty())
        // a key or token is a hard stop
        val key = """{"name":"Rain Maker","version":"1.0","script":"var k = 'ghp_${"a".repeat(30)}';"}"""
        assertEquals(listOf("SECRET"), blocking(CommunityCatalog.checkFile("Rain Maker", "1.0", key, false)))
        // one file over 2 MB is too big, a zip has its own limit
        val big = """{"name":"Rain Maker","version":"1.0","script":"${"a".repeat(2 * 1024 * 1024)}"}"""
        assertEquals(listOf("TOO_BIG"), blocking(CommunityCatalog.checkFile("Rain Maker", "1.0", big, false)))
        assertTrue(blocking(CommunityCatalog.checkFile("Rain Maker", "1.0", big, true)).isEmpty())
    }

    @Test
    fun networkCallsAndDynamicCodeAreOnlyNotes() {
        val net = """{"name":"Rain Maker","version":"1.0","script":"fetch('https://example.org/x')"}"""
        val r = CommunityCatalog.checkFile("Rain Maker", "1.0", net, false)
        assertEquals(listOf("NETWORK"), codes(r))
        assertTrue(blocking(r).isEmpty())
        val code = """{"name":"Rain Maker","version":"1.0","script":"eval(x)"}"""
        assertEquals(listOf("CODE"), codes(CommunityCatalog.checkFile("Rain Maker", "1.0", code, false)))
    }

    @Test
    fun theMinimumAppIsTheFirstNumbersOfTheAppThatShares() {
        assertEquals("12.2.0", CommunityCatalog.minAppFor("12.2.0beta88"))
        assertEquals("12.2.0", CommunityCatalog.minAppFor("12.2.0"))
        assertEquals("12.2", CommunityCatalog.minAppFor("12.2"))
        assertEquals("12.2.0", CommunityCatalog.minAppFor("12.2.0-debug"))
        assertNull(CommunityCatalog.minAppFor("beta"))
        assertNull(CommunityCatalog.minAppFor(""))
        // a beta and the stable release of that version are both new enough, an older version is not
        val e = entry(minApp = CommunityCatalog.minAppFor("12.2.0beta88"))
        assertFalse(CommunityCatalog.needsNewerApp(e, "12.2.0beta83"))
        assertFalse(CommunityCatalog.needsNewerApp(e, "12.2.0"))
        assertTrue(CommunityCatalog.needsNewerApp(e, "12.1.9"))
    }
}
