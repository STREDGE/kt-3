package kt3

import kotlin.test.Test
import kotlin.test.assertTrue

class LiquidSpeedTest {
    @Test
    fun fastEnough() {
        val w = 10 * 26; val h = 27
        val out = IntArray(w * h); val near = FloatArray(w) { 12.4f }
        repeat(30) { LiquidShader.render(out, w, h, 26, 5f, 12f, near, 12.97f, T.PLASMA, it / 60f, Pal.PLASMA_TOP, Pal.PLASMA, Pal.PLASMA_DEEP) }
        val t0 = System.nanoTime()
        repeat(200) { LiquidShader.render(out, w, h, 26, 5f, 12f, near, 12.97f, T.PLASMA, it / 60f, Pal.PLASMA_TOP, Pal.PLASMA, Pal.PLASMA_DEEP) }
        val ms = (System.nanoTime() - t0) / 1e6 / 200
        println("LIQUID 10-tile pool: ${"%.3f".format(ms)} ms")
        assertTrue(ms < 4.0, "liquid shader too slow: $ms ms")
    }
}
