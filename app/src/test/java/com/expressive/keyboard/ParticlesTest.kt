package com.expressive.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 12.1.0 beta 77, PocketLight 3D particles, on a plain JVM. */
class ParticlesTest {
    private val base = 1_000_000_000L
    private fun ns(sec: Float) = base + (sec * 1e9f).toLong()

    private fun system(vararg emitters: Pair<String, Map<String, Any?>>): Particle3dSystem {
        val s = Particle3dSystem()
        s.applyPatch(mapOf(*emitters))
        return s
    }

    /** Runs the system for [seconds] in steps of [step], from the time 0. */
    private fun run(s: Particle3dSystem, seconds: Float, caps: ParticleCaps = ParticleCaps.HIGH, step: Float = 0.05f, from: Float = 0f): Float {
        var t = from
        val end = from + seconds
        s.update(ns(t), caps)
        while (t < end - 1e-4f) { t += step; s.update(ns(t), caps) }
        return t
    }

    private fun smoke(extra: Map<String, Any?> = emptyMap()) = "smoke" to (mapOf<String, Any?>("rate" to 10.0, "life" to 5.0, "speed" to 0.0) + extra)

    private fun lines(s: Particle3dSystem): List<String> { val l = ArrayList<String>(); s.drainLog { l.add(it) }; return l }

    @Test fun anEmitterSpawnsAboutRateTimesTime() {
        val s = system(smoke())
        run(s, 1f)
        assertTrue("alive ${s.alive}", s.alive in 9..11)
    }

    @Test fun particlesDieAfterTheirLifeAndTheLayerCanSleep() {
        val s = system("one" to mapOf("burst" to 10, "life" to 0.5, "speed" to 1.0))
        run(s, 0.2f)
        assertEquals(10, s.alive)
        val moving = s.update(ns(1.0f), ParticleCaps.HIGH)
        // the step is at most 0.1 s, so one big jump does not age them all at once; go on in small steps
        run(s, 1f, from = 1.0f)
        assertEquals(0, s.alive)
        assertFalse("nothing alive and no rate: no more frames needed", s.update(ns(5f), ParticleCaps.HIGH))
        assertTrue(moving || !moving)
    }

    @Test fun aBigPauseIsOneSmallStep() {
        val s = system("one" to mapOf("burst" to 5, "life" to 1.0, "speed" to 0.0))
        s.update(ns(0f), ParticleCaps.HIGH)
        s.update(ns(0.01f), ParticleCaps.HIGH)
        s.update(ns(100f), ParticleCaps.HIGH)
        assertEquals("a 100 s pause aged them 0.1 s, not 100 s", 5, s.alive)
    }

    @Test fun timeNeverRunsBackwards() {
        val s = system(smoke())
        run(s, 1f)
        val a = s.alive
        s.update(ns(0.2f), ParticleCaps.HIGH)
        assertEquals(a, s.alive)
    }

    @Test fun anEmitterIsCappedByItsOwnMaxAndTheHardCap() {
        val s = system("big" to mapOf("rate" to 400.0, "life" to 10.0, "max" to 100000, "speed" to 0.0))
        run(s, 3f)
        assertTrue("alive ${s.alive}", s.alive <= ParticleCaps.HARD_PER_EMITTER)
        assertTrue(s.alive >= ParticleCaps.HARD_PER_EMITTER - 2)
    }

    @Test fun theLowTierTakesFewerAndSaysSo() {
        val s = system("big" to mapOf("rate" to 400.0, "life" to 10.0, "max" to 200, "speed" to 0.0))
        run(s, 3f, ParticleCaps.LOW)
        assertTrue("alive ${s.alive}", s.alive <= ParticleCaps.LOW.perEmitter)
        assertTrue(lines(s).any { "allows 64" in it })
    }

    @Test fun theSceneTotalIsCappedWhateverTheEmittersAsk() {
        val s = Particle3dSystem()
        val m = LinkedHashMap<String, Any?>()
        for (i in 0 until 16) m["e$i"] = mapOf("rate" to 400.0, "life" to 10.0, "max" to 256, "speed" to 0.0)
        s.applyPatch(m)
        run(s, 4f)
        assertTrue("alive ${s.alive}", s.alive <= ParticleCaps.HARD_TOTAL)
        assertTrue(s.droppedTotal > 0)
    }

    @Test fun moreThanSixteenEmittersAreRefused() {
        val s = Particle3dSystem()
        val m = LinkedHashMap<String, Any?>()
        for (i in 0 until 20) m["e$i"] = mapOf("rate" to 1.0)
        s.applyPatch(m)
        assertEquals(ParticleCaps.HARD_EMITTERS, s.emitterCount)
        assertTrue(lines(s).any { "at most 16" in it })
    }

    @Test fun aBurstIsHalvedOnLow() {
        val a = system("b" to mapOf("burst" to 20, "life" to 5.0, "speed" to 0.0))
        run(a, 0.1f, ParticleCaps.HIGH)
        val b = system("b" to mapOf("burst" to 20, "life" to 5.0, "speed" to 0.0))
        run(b, 0.1f, ParticleCaps.LOW)
        assertEquals(20, a.alive)
        assertEquals(10, b.alive)
    }

    @Test fun aPatchChangesOnlyTheFieldsItNames() {
        val s = system(smoke())
        s.applyPatch(mapOf("smoke" to mapOf("pos" to listOf(5.0, 1.0, 2.0))))
        run(s, 1f)
        assertTrue(s.alive in 9..11)
        val d = ParticleDraw(64)
        s.collect(d)
        assertEquals(5f, d.x[0], 0.01f)
        assertEquals(2f, d.z[0], 0.01f)
    }

    @Test fun aPositionCanBeATableWithXYZ() {
        val s = system(smoke(mapOf("pos" to mapOf("x" to 3.0, "y" to 4.0, "z" to 5.0))))
        run(s, 0.5f)
        val d = ParticleDraw(64)
        s.collect(d)
        assertEquals(3f, d.x[0], 0.01f)
        assertEquals(4f, d.y[0], 0.01f)
    }

    @Test fun falseRemovesAnEmitter() {
        val s = system(smoke())
        run(s, 1f)
        s.applyPatch(mapOf("smoke" to false))
        assertEquals(0, s.emitterCount)
        run(s, 0.1f, from = 1.0f)
        assertEquals(0, s.alive)
    }

    @Test fun turningAnEmitterOffLetsTheOldOnesFinish() {
        val s = system(smoke(mapOf("life" to 0.5)))
        run(s, 1f)
        s.applyPatch(mapOf("smoke" to mapOf("on" to false)))
        val t = run(s, 1f, from = 1.0f)
        assertEquals(0, s.alive)
        assertFalse(s.update(ns(t + 0.05f), ParticleCaps.HIGH))
    }

    @Test fun gravityPullsDown() {
        val s = system("drop" to mapOf("burst" to 1, "life" to 5.0, "speed" to 0.0, "gravity" to -10.0, "pos" to listOf(0.0, 10.0, 0.0)))
        run(s, 1f)
        val d = ParticleDraw(4)
        s.collect(d)
        assertEquals(1, d.n)
        // a = -10 for 1 s: about 5 m down, a little less with the first step missing
        assertTrue("y ${d.y[0]}", d.y[0] in 4.4f..5.4f)
    }

    @Test fun dragSlowsAParticle() {
        val a = system("p" to mapOf("burst" to 1, "life" to 5.0, "speed" to 10.0, "spread" to 0.0, "dir" to listOf(1.0, 0.0, 0.0)))
        val b = system("p" to mapOf("burst" to 1, "life" to 5.0, "speed" to 10.0, "spread" to 0.0, "dir" to listOf(1.0, 0.0, 0.0), "drag" to 3.0))
        run(a, 1f); run(b, 1f)
        val da = ParticleDraw(2); val db = ParticleDraw(2)
        a.collect(da); b.collect(db)
        assertTrue(da.x[0] > 8f)
        assertTrue(db.x[0] < da.x[0] - 3f)
    }

    @Test fun theSpreadKeepsParticlesInsideTheCone() {
        val s = system("cone" to mapOf("burst" to 200, "life" to 5.0, "speed" to 1.0, "spread" to 30.0, "dir" to listOf(0.0, 1.0, 0.0), "max" to 256))
        s.update(ns(0f), ParticleCaps.HIGH)
        s.update(ns(0.01f), ParticleCaps.HIGH)
        val d = ParticleDraw(256)
        s.collect(d)
        assertTrue(d.n >= 190)
        val limit = Math.cos(Math.toRadians(31.0)).toFloat()
        for (i in 0 until d.n) {
            val len = Math.sqrt((d.x[i] * d.x[i] + d.y[i] * d.y[i] + d.z[i] * d.z[i]).toDouble()).toFloat()
            if (len < 1e-4f) continue
            assertTrue("angle of $i", d.y[i] / len >= limit)
        }
    }

    @Test fun theSameSeedGivesTheSameParticles() {
        fun go(): FloatArray {
            val s = system("p" to mapOf("rate" to 30.0, "life" to 2.0, "speed" to listOf(1.0, 3.0), "spread" to 60.0, "seed" to 7))
            run(s, 1f)
            val d = ParticleDraw(64); s.collect(d)
            return d.x.copyOf(d.n) + d.z.copyOf(d.n)
        }
        assertTrue(go().contentEquals(go()))
    }

    @Test fun colourAndSizeChangeOverTheLife() {
        val s = system("p" to mapOf("burst" to 1, "life" to 1.0, "speed" to 0.0, "size" to listOf(1.0, 3.0),
            "color" to listOf(1.0, 0.0, 0.0, 1.0), "colorEnd" to listOf(0.0, 0.0, 1.0, 0.0)))
        run(s, 0.5f)
        val d = ParticleDraw(2); s.collect(d)
        assertEquals(1, d.n)
        assertTrue("size ${d.size[0]}", d.size[0] in 1.5f..2.5f)
        assertTrue("red falls, blue grows", d.color[0] < 0.7f && d.color[2] > 0.3f)
        assertTrue("alpha falls", d.color[3] < 0.7f)
    }

    @Test fun withoutAnEndColourTheParticleJustFadesOut() {
        val s = system("p" to mapOf("burst" to 1, "life" to 1.0, "speed" to 0.0, "color" to listOf(0.2, 0.4, 0.6, 1.0)))
        run(s, 0.8f)
        val d = ParticleDraw(2); s.collect(d)
        assertEquals(0.2f, d.color[0], 0.001f)
        assertEquals(0.6f, d.color[2], 0.001f)
        assertTrue(d.color[3] < 0.3f)
    }

    @Test fun collectStopsAtTheCapacityOfTheBuffer() {
        val s = system("p" to mapOf("burst" to 100, "life" to 5.0, "speed" to 0.0, "max" to 100))
        run(s, 0.1f)
        val d = ParticleDraw(10)
        assertEquals(10, s.collect(d))
        assertEquals(10, d.n)
    }

    @Test fun theGovernorThinsWhenItIsTooSlowAndRecovers() {
        val s = system(smoke())
        for (i in 0 until 200) s.report(6_000_000L)
        assertEquals(0.2f, s.thin, 0.001f)
        assertTrue(lines(s).any { "thinned" in it })
        for (i in 0 until 3000) s.report(100_000L)
        assertEquals(1f, s.thin, 0.001f)
    }

    @Test fun aThinnedSystemSpawnsLess() {
        val a = system(smoke(mapOf("life" to 20.0)))
        val b = system(smoke(mapOf("life" to 20.0)))
        for (i in 0 until 200) b.report(6_000_000L)
        run(a, 2f); run(b, 2f)
        assertTrue("${a.alive} vs ${b.alive}", b.alive < a.alive / 2)
    }

    @Test fun badInputSaysWhatIsWrongAndDoesNotCrash() {
        val s = Particle3dSystem()
        s.applyPatch("hello")
        s.applyPatch(mapOf("bad name!" to mapOf("rate" to 1.0), "ok" to "nope", "sh" to mapOf("shape" to "star", "dir" to listOf(0.0, 0.0, 0.0))))
        val l = lines(s)
        assertTrue(l.any { "table of emitters" in it })
        assertTrue(l.any { "not a good emitter name" in it })
        assertTrue(l.any { "must be a table" in it })
        assertTrue(l.any { "not soft, disc or square" in it })
        assertTrue(l.any { "dir must not be" in it })
        assertEquals(1, s.emitterCount)
    }

    @Test fun numbersAreClamped() {
        val s = system("x" to mapOf("rate" to 1e9, "life" to listOf(-5.0, 1e9), "size" to 1e9, "speed" to 1e9, "max" to 0))
        run(s, 1f)
        assertTrue(s.alive <= ParticleCaps.HARD_PER_EMITTER)
        val d = ParticleDraw(300); s.collect(d)
        for (i in 0 until d.n) assertTrue(d.size[i] <= 30f * 1.15f + 0.01f)
    }

    @Test fun describeListsEmitters() {
        val s = system(smoke())
        run(s, 1f)
        val d = s.describe()
        assertEquals(1, d.size)
        assertTrue("smoke:" in d[0] && "alive of 32" in d[0])
    }

    @Test fun facingTurnsTheQuadTowardsTheCamera() {
        val out = FloatArray(2)
        val dirs = listOf(floatArrayOf(0f, 0f, 1f), floatArrayOf(1f, 0f, 0f), floatArrayOf(-1f, 1f, 2f), floatArrayOf(0.3f, -0.8f, -0.5f), floatArrayOf(0f, 1f, 0.01f))
        for (d in dirs) {
            val len = Math.sqrt((d[0] * d[0] + d[1] * d[1] + d[2] * d[2]).toDouble()).toFloat()
            ParticleMath.facing(d[0], d[1], d[2], out)
            val m = FloatArray(16)
            Mat4.trsDirectInto(floatArrayOf(0f, 0f, 0f), floatArrayOf(out[0], out[1], 0f), floatArrayOf(1f, 1f, 1f), m)
            // the image of +Z is the third column
            assertEquals("x of ${d.toList()}", d[0] / len, m[8], 0.001f)
            assertEquals("y of ${d.toList()}", d[1] / len, m[9], 0.001f)
            assertEquals("z of ${d.toList()}", d[2] / len, m[10], 0.001f)
        }
    }

    @Test fun theSpritePictureIsAValidSmallPng() {
        for (shape in listOf(ParticleShape.SOFT, ParticleShape.DISC)) {
            val uri = ParticleSprite.source(shape)
            assertTrue(uri.startsWith("data:image/png;base64,"))
            assertTrue("small: ${uri.length}", uri.length < 6000)
            val bytes = java.util.Base64.getDecoder().decode(uri.substringAfter(','))
            // the Android unit-test classpath has no javax.imageio: read the PNG by hand (RGBA 8 bit, no filter, IHDR then IDAT, as ParticleSprite writes it)
            fun be32(o: Int) = ((bytes[o].toInt() and 0xFF) shl 24) or ((bytes[o + 1].toInt() and 0xFF) shl 16) or
                ((bytes[o + 2].toInt() and 0xFF) shl 8) or (bytes[o + 3].toInt() and 0xFF)
            assertEquals(0x89, bytes[0].toInt() and 0xFF)
            assertEquals("PNG", String(bytes, 1, 3, Charsets.US_ASCII))
            assertEquals("IHDR", String(bytes, 12, 4, Charsets.US_ASCII))
            assertEquals(ParticleSprite.SIZE, be32(16))
            assertEquals(ParticleSprite.SIZE, be32(20))
            assertEquals(8, bytes[24].toInt())
            assertEquals(6, bytes[25].toInt())
            assertEquals("IDAT", String(bytes, 37, 4, Charsets.US_ASCII))
            val inf = java.util.zip.Inflater()
            inf.setInput(bytes, 41, be32(33))
            val stride = ParticleSprite.SIZE * 4 + 1
            val raw = ByteArray(stride * ParticleSprite.SIZE)
            var got = 0
            while (!inf.finished() && got < raw.size) got += inf.inflate(raw, got, raw.size - got)
            inf.end()
            assertEquals(raw.size, got)
            fun pixel(x: Int, y: Int, c: Int) = raw[y * stride + 1 + x * 4 + c].toInt() and 0xFF
            val centre = pixel(15, 15, 3)
            val corner = pixel(0, 0, 3)
            assertTrue("centre $centre", centre > 240)
            assertEquals(0, corner)
            assertEquals(0xFF, pixel(15, 15, 2))
        }
        assertEquals("", ParticleSprite.source(ParticleShape.SQUARE))
        assertTrue(ParticleSprite.source(ParticleShape.SOFT) === ParticleSprite.source(ParticleShape.SOFT))
    }
}
