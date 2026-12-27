package kt3

import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertTrue

class LedgeDetailTest {
    @Test
    fun allBiomesKeepTranslucentEdgesAndTileBounds() {
        for (ppt in intArrayOf(16, 40, 96)) {
            val stride = 16 * ppt
            // Transparent air, a partially covered stripe through every pattern, then solid stone.
            val base = IntArray(stride * ppt * 3) { i ->
                val a = when ((i % ppt) % 7) { 0 -> 0; 1 -> 130; else -> 255 }
                Col.argb(a, 88, 88, 88)
            }
            for (world in Pal.THEMES.indices) {
                val painted = base.copyOf()
                for (cx in 1..14) TileBaker.dressLedge(painted, stride, ppt, cx, 1, world)
                var changed = 0
                for (i in base.indices) if (painted[i] != base[i]) {
                    val x = i % stride; val y = i / stride
                    assertTrue(x in ppt until stride - ppt && y in ppt + 1..ppt + ppt / 2)
                    assertTrue(Col.a(base[i]) == 255 && Col.a(painted[i]) == 255)
                    changed++
                }
                assertTrue(changed > 0, "missing detail in world $world at $ppt px/tile")
            }
        }
    }

    @Test
    fun solidAndFalseFloorsBakeIdentically() {
        val ppt = 40
        val width = Level.W * ppt
        val strip = BufferedImage(width, 2 * ppt * Pal.THEMES.size, BufferedImage.TYPE_INT_ARGB)
        for (biome in Pal.THEMES.indices) {
            fun bake(floor: Char): IntArray {
                val fixture = level(0) {
                    world = biome
                    map = List(Level.H) { row ->
                        when (row) {
                            Level.H - 3 -> "..P.Q..................A.B".padEnd(Level.W, '.')
                            Level.H - 2 -> String(CharArray(Level.W) { if (it % 9 == 0) '.' else floor })
                            else -> ".".repeat(Level.W)
                        }
                    }.joinToString("\n")
                }
                return TileBaker.bake(fixture, ppt)
            }
            val solid = bake('#')
            assertTrue(solid.contentEquals(bake('?')), "false floor visible in world $biome")
            strip.setRGB(0, biome * 2 * ppt, width, 2 * ppt, solid, (Level.H - 3) * ppt * width, width)
        }
        val dir = File(System.getProperty("kt3.out") ?: "build/shots").apply { mkdirs() }
        assertTrue(ImageIO.write(strip, "png", File(dir, "biome_ledges.png")))
    }
}
