package kt3

import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import kotlin.test.Test

class LiquidShotTest {
    @Test
    fun closeUp() {
        val out = File(System.getProperty("kt3.out") ?: "build/shots").apply { mkdirs() }
        val r = Renderer()
        val img = BufferedImage(2560, 1440, BufferedImage.TYPE_INT_ARGB)
        val g2 = img.createGraphics(); val g = AwtGfx(g2, 2560f, 1440f)
        r.layout(g)
        val sim = Sim(Levels.all[0], Diff.HARD)
        // put Ion in his plasma pool so the reflection shows
        repeat(30) { sim.step(0, 0) }
        sim.px[ION] = 14.6f; sim.py[ION] = 16.44f; sim.capturePrev()
        r.drawBackground(g, Pal.THEMES[0], 0, 2f)
        for (i in 0 until 3) r.drawWorld(g, sim, 2f + i / 60f, -1, 1 / 60f)
        g2.dispose()
        ImageIO.write(img.getSubimage(560, 1040, 1360, 400), "png", File(out, "liquids.png"))
    }
}
