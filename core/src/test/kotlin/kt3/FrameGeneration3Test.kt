package kt3

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Reproducible refresh traces and camera motion, including on runners without EGL. */
class FrameGeneration3Test {
    private val rates = intArrayOf(60, 90, 120, 144)

    @Test
    fun alternatingMissedRefreshesEnableGenerationBeforeReducingResolution() {
        for (rate in rates) {
            val hz = rate.toFloat()
            val pace = FramePacing3()
            repeat(rate / 2) { pace.update(2f / hz, hz, 0) } // loading
            repeat(rate * 2) { pace.update(1f / hz, hz, 0) }
            pace.update(0.12f, hz, 0) // one hitch
            repeat(rate) { pace.update(1f / hz, hz, 0) }
            assertFalse(pace.enabled(0, hz), "unexpected generation after warm-up at $rate Hz")
            var reduced = false
            repeat(rate * 2) { i ->
                val active = pace.enabled(0, hz)
                val change = pace.update((if (i % 2 == 0) 2f else 1f) / hz, hz, 0)
                if (change == FramePacing3.Change.REDUCE) {
                    assertTrue(active, "lost resolution before trying generation at $rate Hz")
                    reduced = true
                }
            }
            assertTrue(pace.enabled(0, hz) && reduced)
            var restored = false
            repeat(rate * 4) {
                if (pace.update(1f / hz, hz, 0) == FramePacing3.Change.RESTORE) restored = true
            }
            assertTrue(restored)
            assertFalse(pace.enabled(2, hz))
            pace.reset()
            assertFalse(pace.enabled(0, hz))
            assertTrue(pace.enabled(1, hz))
            assertFalse(pace.enabled(1, 30f))
        }
    }

    @Test
    fun persistentStallsReduceWorkWithoutAllocatingAnUnusableSource() {
        for (rate in rates) {
            val hz = rate.toFloat()
            val pace = FramePacing3()
            var reduced = false
            repeat(rate) {
                if (pace.update(3f / hz, hz, 0) == FramePacing3.Change.REDUCE) reduced = true
                assertFalse(pace.enabled(0, hz))
            }
            assertTrue(reduced)
        }
    }

    private val sim = Sim(Levels.all.first()).apply { depth = true }
    private val source = FrameSource3()
    private fun camera() = Cam3().apply {
        aspect = 1280f / 600f
        tx = 6f; ty = -12f
        compute()
    }

    private fun save(cam: Cam3, time: Float = 1f) {
        source.prepare(cam, 1280, 600, 52, 24)
        source.save(sim, cam, Quality3.HIGH, ION, false, time)
    }

    private fun take(cam: Cam3, hz: Float = 120f, time: Float = 1f + 1f / hz) =
        source.take(sim, cam, Quality3.HIGH, ION, false, time, hz)

    @Test
    fun sideViewReusesOneFrameDuringARunAndSmallTurn() {
        for (hz in rates) {
            val cam = camera()
            save(cam)
            cam.tx += 4.3f / hz
            cam.yaw -= 0.021f
            cam.compute()
            assertTrue(take(cam, hz.toFloat()), "safe turn rejected at $hz Hz")
            assertFalse(take(cam, hz.toFloat(), 1f + 2f / hz), "one source reused twice")
        }
    }

    @Test
    fun foregroundAndDistantCornersMustBothFitInsideTheOldImage() {
        val cam = camera()
        save(cam)
        cam.tx += 0.25f
        cam.compute()
        assertTrue(take(cam))
        cam.dist = 3.6f
        cam.compute()
        save(cam)
        cam.tx += 0.25f
        cam.compute()
        assertFalse(take(cam), "the same sideways motion exposes a strip at close range")
        save(cam)
        cam.dist -= 0.25f
        cam.compute()
        assertFalse(take(cam), "a fast zoom-in would magnify too few texels")
        save(cam)
        cam.yaw += 0.05f
        cam.compute()
        assertFalse(take(cam), "a fast turn exposes a distant corner")
    }

    @Test
    fun skipsStaleFramesAndChangesToTheRenderedWorld() {
        val cam = camera()
        for (hz in rates) {
            save(cam)
            assertTrue(take(cam, hz.toFloat(), 1f + 2f / hz), "one missed refresh at $hz Hz")
            save(cam)
            assertFalse(take(cam, hz.toFloat(), 1f + 3f / hz), "stale after three periods")
        }
        save(cam, 999.995f)
        assertFalse(take(cam, time = 1000.003f), "shader animation clock rolled over")
        save(cam)
        assertFalse(take(cam, time = 0.99f))
        save(cam)
        assertFalse(source.take(sim, cam, Quality3.MEDIUM, ION, false, 1.01f, 120f))
        save(cam)
        assertFalse(source.take(sim, cam, Quality3.HIGH, SPORE, false, 1.01f, 120f))
        save(cam)
        assertFalse(source.take(sim, cam, Quality3.HIGH, ION, true, 1.01f, 120f))
        save(cam)
        sim.px[ION] += 5f
        assertFalse(take(cam), "hero teleported while the camera was catching up")
        save(cam)
        sim.tick += 3
        assertFalse(take(cam))
        save(cam)
        source.clear()
        assertFalse(take(cam))
    }
}
