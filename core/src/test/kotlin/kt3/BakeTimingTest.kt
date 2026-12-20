package kt3

import kotlin.test.Test
import kotlin.test.assertTrue

class BakeTimingTest {
    @Test
    fun bakeIsFastEnough() {
        val t0 = System.nanoTime()
        for (w in 0..4) { Materials.get("rock$w", TileBaker.TEX); Materials.get("wall$w", TileBaker.TEX) }
        val t1 = System.nanoTime()
        // wall-clock timing: work left over from the suites before (software 3D rendering on every core,
        // a full heap) can still slow the first try, so the best of a few runs is what the bake costs
        var best = Long.MAX_VALUE
        for (i in 0 until 3) {
            System.gc()
            val a = System.nanoTime()
            TileBaker.bake(Levels.all[8], 62)
            best = minOf(best, (System.nanoTime() - a) / 1_000_000)
            if (best < 3000) break
        }
        val t2 = System.nanoTime()
        TileBaker.bake(Levels.all[20], 62)
        println("second level bake ${(System.nanoTime() - t2) / 1_000_000} ms")
        println("materials ${(t1 - t0) / 1_000_000} ms (once), level bake $best ms (best try)")
        assertTrue(best < 3000, "level bake took $best ms")
    }
}
