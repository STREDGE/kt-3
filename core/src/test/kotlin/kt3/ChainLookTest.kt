package kt3

import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import kotlin.test.Test

/** A close look at the chain between the two, hanging and taut. */
class ChainLookTest {
    @Test
    fun chain() {
        val out = File(System.getProperty("kt3.out") ?: "build/shots").apply { mkdirs() }
        val l = Levels.all[30]
        val sim = Sim(l)
        repeat(5) { sim.step(0, 0) }
        sim.px[1] = sim.px[0] + 2.2f
        sim.capturePrev()
        val img = BufferedImage(1600, 700, BufferedImage.TYPE_INT_ARGB)
        val g2 = img.createGraphics(); val g = AwtGfx(g2, 1600f, 700f)
        val r = Renderer()
        r.drawBackground(g, Pal.THEMES[0], 0, 1f)
        g.save(); g.scale(300f, 300f); g.translate(-sim.px[0] + 0.7f, -sim.py[0] + 0.6f)
        val m = Renderer::class.java.getDeclaredMethod("drawChain", Gfx::class.java, Sim::class.java, Float::class.java); m.isAccessible = true
        m.invoke(r, g, sim, 1f)
        for (p in 0..1) r.drawCharacter(g, p, sim.px[p] + Phys.PW / 2, sim.py[p] + Phys.PH, 1f, 1f, if (p == 0) 1 else -1, 0f, 0f, 1f, p)
        g.restore()
        g2.dispose()
        ImageIO.write(img, "png", File(out, "chain_closeup.png"))
    }
}
