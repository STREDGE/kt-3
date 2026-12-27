package kt3

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class FrameCadenceTest {
    @Test
    fun ambientEffectsKeepTheSameRateOnFastScreensAndStopWhilePaused() {
        for (rate in listOf(60, 90, 120, 144)) {
            val p = Particles3()
            var ticks = 0
            repeat(rate * 10) {
                if (p.ambientTick(1f / rate)) ticks++
                assertTrue(!p.ambientTick(0f))
            }
            assertEquals(600, ticks, "$rate Hz")
            assertTrue(p.ambientTick(0.5f))
            assertTrue(!p.ambientTick(1f / 144f))
            p.clear()
            assertTrue(!p.ambientTick(1f / 90f))
        }
    }

    @Test
    fun appDefaultsToMaxAndLoadsTheExistingCapPreference() {
        val app = App(FakePlatform())
        app.displayHz = 144f
        assertEquals(144f, app.renderHz)
        app.displayHz = 60f
        assertEquals(60f, app.renderHz)
        val capped = App(FakePlatform().apply { prefs["fps60"] = "1" })
        capped.displayHz = 90f
        assertEquals(60f, capped.renderHz)
        capped.cap60 = false
        assertEquals(90f, capped.renderHz)
    }

    @Test
    fun capUsesSixtyOnEveryFastDisplayAndRespectsSlowerModes() {
        for (rate in listOf(60f, 90f, 120f, 144f)) {
            assertEquals(rate, FrameCadence.targetHz(rate, cap60 = false, halfRate = false))
            assertEquals(60f, FrameCadence.targetHz(rate, cap60 = true, halfRate = false))
            assertEquals(60f, FrameCadence.targetHz(rate, cap60 = true, halfRate = true))
        }
        assertEquals(59.94f, FrameCadence.targetHz(59.94f, true, false))
        assertEquals(48f, FrameCadence.targetHz(48f, true, false))
        assertEquals(60f, FrameCadence.targetHz(Float.NaN, false, false))
    }

    @Test
    fun onlyHighRefresh3dHalves() {
        assertEquals(72f, FrameCadence.targetHz(144f, false, true))
        assertEquals(60f, FrameCadence.targetHz(120f, false, true))
        assertEquals(90f, FrameCadence.targetHz(90f, false, true))
        assertEquals(60f, FrameCadence.targetHz(60f, false, true))
    }

    @Test
    fun variableWorkAndLateWakingDoNotDriftOrDoubleTheWait() {
        val clock = FrameCadence()
        val origin = 3_000_000_000L
        var now = origin
        repeat(61) { frame ->
            val start = clock.startNanos(now, 60f)
            assertEquals(origin + frame * 16_666_667L, start)
            // A late wake-up, then variable drawing time including any blocked swaps.
            now = start + 300_000L + if (frame % 2 == 0) 4_000_000L else 14_000_000L
        }
        val afterStall = now + 250_000_000L
        assertEquals(afterStall, clock.startNanos(afterStall, 60f))
        assertEquals(afterStall + 16_666_667L, clock.startNanos(afterStall + 1_000_000L, 60f))
    }

    @Test
    fun changingLimitsOrReturningToMaxDiscardsTheOldDeadline() {
        val clock = FrameCadence()
        assertEquals(0L, clock.startNanos(0L, 60f))
        assertEquals(5_000_000L, clock.startNanos(5_000_000L, 0f))
        assertEquals(8_000_000L, clock.startNanos(8_000_000L, 0f))
        assertEquals(12_000_000L, clock.startNanos(12_000_000L, 60f))
        assertEquals(17_000_000L, clock.startNanos(17_000_000L, 72f))
        assertTrue(clock.startNanos(20_000_000L, 72f) in 30_888_888L..30_888_890L)
    }
}
