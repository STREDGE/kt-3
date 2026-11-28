package kt3

import kotlin.test.Test
import kotlin.test.assertTrue

class BakeTimingTest {
    @Test
    fun bakeIsFastEnough() {
        val t0 = System.nanoTime()
        for (w in 0..4) { Materials.get("rock$w", TileBaker.TEX); Materials.get("wall$w", TileBaker.TEX) }
        val t1 = System.nanoTime()
        TileBaker.bake(Levels.all[8], 62)
        val t2 = System.nanoTime()
        TileBaker.bake(Levels.all[20], 62)
        println("second level bake ${(System.nanoTime() - t2) / 1_000_000} ms")
        println("materials ${(t1 - t0) / 1_000_000} ms (once), level bake ${(t2 - t1) / 1_000_000} ms")
        assertTrue((t2 - t1) / 1_000_000 < 3000)
    }
}
