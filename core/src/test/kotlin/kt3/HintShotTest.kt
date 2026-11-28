package kt3

import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import kotlin.test.Test

class HintShotTest {
    @Test
    fun shot() {
        val out = File(System.getProperty("kt3.out") ?: "build/shots").apply { mkdirs() }
        val sim = Sim(Levels.all[35])
        val sheet = BufferedImage(1280, 720 * 2, BufferedImage.TYPE_INT_ARGB)
        val sg = sheet.createGraphics()
        val r = Renderer()
        var t = 0f
        for ((k, steps) in listOf(40, 25).withIndex()) {
            val img = BufferedImage(1280, 720, BufferedImage.TYPE_INT_ARGB)
            val g2 = img.createGraphics(); val g = AwtGfx(g2, 1280f, 720f)
            r.layout(g)
            repeat(steps) { sim.capturePrev(); sim.step(if (k == 0) In.RIGHT else 0, if (k == 0) In.RIGHT else 0); t += 1 / 60f; r.drawBackground(g, Pal.THEMES[0], 0, t); r.drawWorld(g, sim, t, ION, 1 / 60f) }
            g2.dispose(); sg.drawImage(img, 0, k * 720, null)
        }
        sg.dispose()
        ImageIO.write(sheet, "png", File(out, "hints.png"))
    }
}
