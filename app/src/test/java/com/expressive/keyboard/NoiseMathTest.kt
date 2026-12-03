package com.expressive.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * 12.1.0 alpha 27: NoiseMath must give exactly the numbers of the Lua code (and of kb.noise in lua_helpers.c). The expected values
 * were made by running that Lua code in the Lua library of the app and printing 17 digits; they are compared bit for bit.
 */
class NoiseMathTest {
    private fun same(expected: Double, actual: Double, what: String) =
        assertEquals(what, expected.toRawBits(), actual.toRawBits())

    @Test
    fun hashMatchesTheLuaCode() {
        val cases = listOf(
            Triple(0L, 0L, 0.0),
            Triple(1L, 0L, 0.50812446093186736),
            Triple(0L, 1L, 0.76827455428428948),
            Triple(-1L, -1L, 0.17023825296200812),
            Triple(123456L, -654321L, 0.20455860742367804),
            Triple(2147483647L, -2147483648L, 0.54049834539182484),
            Triple(7L, 9L, 0.17372075049206614),
        )
        for ((x, z, e) in cases) same(e, NoiseMath.hash(x, z), "hash($x, $z)")
    }

    @Test
    fun valueMatchesTheLuaCode() {
        val cases = listOf(
            Triple(0.0, 0.0, 0.0),
            Triple(0.5, 0.5, 0.48506254720268771),
            Triple(1.25, -3.75, 0.082764259859004596),
            Triple(-7.2999999999999998, 12.9, 0.76339970075014985),
            Triple(100.125, 200.5, 0.62384397280266057),
            Triple(-450.0, 450.0, 0.79501025378704071),
            Triple(3.1415899999999999, 2.71828, 0.17316580950423877),
            Triple(-0.001, 0.001, 3.923692759379463e-06),
            Triple(1234.5678, -8765.4321, 0.61252757128316437),
            Triple(-3000.25, -3000.75, 0.18310033336319975),
        )
        for ((x, z, e) in cases) same(e, NoiseMath.value(x, z), "value($x, $z)")
    }

    @Test
    fun fbmMatchesTheLuaCode() {
        // each row: x, z, octaves, expected with the defaults (2, 0.5, 17.3, 9.1), expected with 2.03, 0.5, 17.3, 9.1
        val cases = listOf(
            doubleArrayOf(0.0, 0.0, 2.0, 0.27567802252784357, 0.27567802252784357),
            doubleArrayOf(0.5, 0.5, 3.0, 0.61463681527329139, 0.62117294096086495),
            doubleArrayOf(1.25, -3.75, 4.0, 0.21538423347150504, 0.21401923931814776),
            doubleArrayOf(-7.2999999999999998, 12.9, 5.0, 0.56768302491329736, 0.61637083676457627),
            doubleArrayOf(100.125, 200.5, 6.0, 0.61145191099161222, 0.53731354824929645),
            doubleArrayOf(-450.0, 450.0, 1.0, 0.79501025378704071, 0.79501025378704071),
            doubleArrayOf(3.1415899999999999, 2.71828, 2.0, 0.26014948487569917, 0.23018328135058327),
            doubleArrayOf(-0.001, 0.001, 3.0, 0.343097472560497, 0.34311206147914508),
            doubleArrayOf(1234.5678, -8765.4321, 4.0, 0.54721307816223408, 0.56179103713135303),
            doubleArrayOf(-3000.25, -3000.75, 5.0, 0.24592113463157528, 0.33175528829922885),
        )
        for (c in cases) {
            val n = c[2].toInt()
            same(c[3], NoiseMath.fbm(c[0], c[1], n, 2.0, 0.5, 17.3, 9.1), "fbm default ${c[0]}, ${c[1]}, $n")
            same(c[4], NoiseMath.fbm(c[0], c[1], n, 2.03, 0.5, 17.3, 9.1), "fbm 2.03 ${c[0]}, ${c[1]}, $n")
        }
    }

    @Test
    fun ridgedMatchesTheLuaCode() {
        // each row: x, z, octaves, expected with the defaults (2, 0.5, 31.7, -13.9), expected with 2.1, 0.5, 31.7, -13.9
        val cases = listOf(
            doubleArrayOf(0.0, 0.0, 2.0, 0.29903536061839403, 0.29903536061839403),
            doubleArrayOf(0.5, 0.5, 3.0, 0.80398157621929589, 0.88210116653308379),
            doubleArrayOf(1.25, -3.75, 4.0, 0.22776906354944462, 0.1506312834590714),
            doubleArrayOf(-7.2999999999999998, 12.9, 5.0, 0.3314445993498385, 0.34136799322350808),
            doubleArrayOf(100.125, 200.5, 6.0, 0.39759197843476801, 0.39561645866495582),
            doubleArrayOf(-450.0, 450.0, 1.0, 0.16808318420981383, 0.16808318420981383),
            doubleArrayOf(3.1415899999999999, 2.71828, 2.0, 0.28118318593658959, 0.18950298967349108),
            doubleArrayOf(-0.001, 0.001, 3.0, 0.37258165135517479, 0.37252051339637315),
            doubleArrayOf(1234.5678, -8765.4321, 4.0, 0.49117550185388431, 0.54251288407199894),
            doubleArrayOf(-3000.25, -3000.75, 5.0, 0.27294661559262212, 0.40010030549291181),
        )
        for (c in cases) {
            val n = c[2].toInt()
            same(c[3], NoiseMath.ridged(c[0], c[1], n, 2.0, 0.5, 31.7, -13.9), "ridged default ${c[0]}, ${c[1]}, $n")
            same(c[4], NoiseMath.ridged(c[0], c[1], n, 2.1, 0.5, 31.7, -13.9), "ridged 2.1 ${c[0]}, ${c[1]}, $n")
        }
    }

    @Test
    fun customSettingsMatchTheLuaCode() {
        // each row: x, z, expected fbm and expected ridged with 5 octaves, lacunarity 1.7, gain 0.6, offsets 3.5 and -4.25
        val cases = listOf(
            doubleArrayOf(0.0, 0.0, 0.22251542699169768, 0.28601276465437425),
            doubleArrayOf(0.5, 0.5, 0.5412774603652154, 0.69219602711630357),
            doubleArrayOf(1.25, -3.75, 0.33212889156358749, 0.33701144912116143),
            doubleArrayOf(-7.2999999999999998, 12.9, 0.54377242798001668, 0.41182445092556091),
            doubleArrayOf(100.125, 200.5, 0.68148022269977127, 0.38406224251522647),
            doubleArrayOf(-450.0, 450.0, 0.64129887159623311, 0.48246704289397574),
            doubleArrayOf(3.1415899999999999, 2.71828, 0.30763536672676106, 0.43785895769949951),
            doubleArrayOf(-0.001, 0.001, 0.22329016713279681, 0.28637690626997336),
            doubleArrayOf(1234.5678, -8765.4321, 0.53124726981391091, 0.46041416481579239),
            doubleArrayOf(-3000.25, -3000.75, 0.43746348807001961, 0.37092887074385922),
        )
        for (c in cases) {
            same(c[2], NoiseMath.fbm(c[0], c[1], 5, 1.7, 0.6, 3.5, -4.25), "fbm custom ${c[0]}, ${c[1]}")
            same(c[3], NoiseMath.ridged(c[0], c[1], 5, 1.7, 0.6, 3.5, -4.25), "ridged custom ${c[0]}, ${c[1]}")
        }
    }

    @Test
    fun aGridIsTheSameAsOneCallPerPointAndAsTheLuaCode() {
        val fbm = doubleArrayOf(0.61567108710192797, 0.45050229524599239, 0.55900588673147744, 0.75777482644543448, 0.68437720225967458, 0.68129209267727997, 0.47698940891621361, 0.63121519349816257, 0.71386003149947308, 0.6489348553707226, 0.59101171505533168, 0.30061227948299063)
        val ridged = doubleArrayOf(0.68784721703510165, 0.76385675056787083, 0.78416572534428775, 0.29939893530363243, 0.45921061384168171, 0.47193388528389663, 0.67706865166064323, 0.47909604118134613, 0.29275448154807687, 0.26024928532135039, 0.85746726586778854, 0.67271588184131248)
        val a = NoiseMath.grid(mapOf("x" to -1.5, "z" to 2.0, "dx" to 0.75, "dz" to 0.5, "nx" to 4.0, "nz" to 3.0, "octaves" to 3.0))
        val b = NoiseMath.grid(
            mapOf(
                "kind" to "ridged", "x" to -1.5, "z" to 2.0, "dx" to 0.75, "dz" to 0.5, "nx" to 4.0, "nz" to 3.0,
                "octaves" to 3.0, "lacunarity" to 2.1, "gain" to 0.5, "offsetX" to 31.7, "offsetZ" to -13.9
            )
        )
        assertEquals(12, a.size)
        assertEquals(12, b.size)
        for (k in 0 until 12) {
            same(fbm[k], a.data[k], "grid fbm $k")
            same(ridged[k], b.data[k], "grid ridged $k")
        }
        // the value kind is the plain value noise, row by row with x running fastest
        val v = NoiseMath.grid(mapOf("kind" to "value", "x" to 0.25, "z" to 0.5, "dx" to 1.5, "dz" to 2.5, "nx" to 3.0, "nz" to 2.0))
        for (j in 0 until 2) for (i in 0 until 3) same(NoiseMath.value(0.25 + i * 1.5, 0.5 + j * 2.5), v.data[j * 3 + i], "value grid $i,$j")
    }

    @Test
    fun badInputIsRefused() {
        fun refused(options: Map<String, Any?>) {
            try {
                NoiseMath.grid(options)
                fail("should be refused: $options")
            } catch (expected: IllegalArgumentException) {
                assertTrue(expected.message!!.startsWith("kb.noiseGrid") || expected.message!!.startsWith("noise"))
            }
        }
        refused(emptyMap())
        refused(mapOf("nx" to 0.0, "nz" to 4.0))
        refused(mapOf("nx" to 2.5, "nz" to 4.0))
        refused(mapOf("nx" to 300.0, "nz" to 300.0))
        refused(mapOf("nx" to 4.0, "nz" to 4.0, "octaves" to 0.0))
        refused(mapOf("nx" to 4.0, "nz" to 4.0, "octaves" to 33.0))
        refused(mapOf("nx" to 4.0, "nz" to 4.0, "kind" to "perlin"))
        refused(mapOf("nx" to 4.0, "nz" to 4.0, "x" to Double.NaN))
        refused(mapOf("nx" to 4.0, "nz" to 4.0, "x" to 1e19))
        assertEquals(65536, NoiseMath.grid(mapOf("nx" to 256.0, "nz" to 256.0, "octaves" to 1.0)).size)
    }
}
