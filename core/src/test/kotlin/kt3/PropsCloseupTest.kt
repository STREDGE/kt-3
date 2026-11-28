package kt3

import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import kotlin.test.Test

/** Close-up of gems, liquids, exits and doors in a real level for reviewing their detail. */
class PropsCloseupTest {
    @Test
    fun closeup() {
        val out = File(System.getProperty("kt3.out") ?: "build/shots").apply { mkdirs() }
        val r = Renderer()
        for ((idx, name) in listOf(0 to "props_01", 8 to "props_09", 18 to "props_19")) {
            val img = BufferedImage(2400, 1350, BufferedImage.TYPE_INT_ARGB)
            val g2 = img.createGraphics(); val g = AwtGfx(g2, 2400f, 1350f)
            r.layout(g)
            val sim = Sim(Levels.all[idx])
            repeat(40) { sim.step(0, 0) }
            r.drawBackground(g, Pal.THEMES[sim.level.world], sim.level.world, 1f)
            r.drawWorld(g, sim, 2.3f, -1, 1 / 60f)
            g2.dispose()
            ImageIO.write(img, "png", File(out, "$name.png"))
        }
        // gem frames sheet
        val sheet = BufferedImage(GemArt.SIZE * 8, GemArt.SIZE * 2, BufferedImage.TYPE_INT_ARGB)
        val g2 = sheet.createGraphics(); g2.color = java.awt.Color(20, 22, 34); g2.fillRect(0, 0, sheet.width, sheet.height)
        val g = AwtGfx(g2, sheet.width.toFloat(), sheet.height.toFloat())
        for ((row, c) in listOf(Col.rgb(0x3FA8FF), Col.rgb(0x2FD26A)).withIndex()) {
            val fr = GemArt.frames(g, c)
            for (k in 0 until 8) g.drawImage(fr[k * 3], k * GemArt.SIZE.toFloat(), row * GemArt.SIZE.toFloat(), GemArt.SIZE.toFloat(), GemArt.SIZE.toFloat())
        }
        g2.dispose()
        ImageIO.write(sheet, "png", File(out, "gems.png"))
    }
}
