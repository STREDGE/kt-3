package kt3

import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import kotlin.test.Test

/** The three liquids up close (rendered big and cropped). */
class PoolCloseupTest {
    @Test
    fun closeup() {
        val out = File(System.getProperty("kt3.out") ?: "build/shots").apply { mkdirs() }
        val r = Renderer()
        val l = Levels.all[2]
        val sim = Sim(l)
        repeat(20) { sim.step(0, 0) }
        val img = BufferedImage(3840, 2160, BufferedImage.TYPE_INT_ARGB)
        val g2 = img.createGraphics(); val g = AwtGfx(g2, 3840f, 2160f)
        r.layout(g)
        repeat(12) { r.drawBackground(g, Pal.THEMES[l.world], l.world, 2f + it / 60f); r.drawWorld(g, sim, 2f + it / 60f, -1, 1 / 60f) }
        g2.dispose()
        // find the pools and crop around each
        val sheet = BufferedImage(1500, 3 * 420, BufferedImage.TYPE_INT_ARGB)
        val sg = sheet.createGraphics()
        var row = 0
        val seen = HashSet<Int>()
        for (cy in 0 until l.rows) for (cx in 0 until l.cols) {
            val t = l.tile(cx, cy)
            if (!T.isPool(t) || t in seen || row >= 3) continue
            seen += t
            val px = (r.ox + cx * r.scale).toInt(); val py = (r.oy + (cy - 1.6f) * r.scale).toInt()
            sg.drawImage(img.getSubimage(px.coerceIn(0, 3840 - 1500), py.coerceIn(0, 2160 - 420), 1500, 420), 0, row * 420, null)
            row++
        }
        sg.dispose()
        ImageIO.write(sheet, "png", File(out, "pools_closeup.png"))
    }
}
