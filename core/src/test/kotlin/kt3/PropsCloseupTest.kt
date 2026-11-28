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
        // every baked prop, large, on a mid-grey wall
        val t0 = System.nanoTime()
        val sh = BufferedImage(2400, 1200, BufferedImage.TYPE_INT_ARGB)
        val gs2 = sh.createGraphics(); gs2.color = java.awt.Color(40, 44, 52); gs2.fillRect(0, 0, sh.width, sh.height)
        val gs = AwtGfx(gs2, 2400f, 1200f)
        gs.save(); gs.scale(200f, 200f)
        PropArt.platform(gs, 3).draw(gs, 0.3f, 0.4f)
        PropArt.crate(gs).draw(gs, 3.8f, 0.2f); PropArt.heavyCrate(gs).draw(gs, 5f, 0.2f)
        PropArt.leverBase(gs).draw(gs, 6.3f, 0.2f)
        gs.save(); gs.translate(6.8f, 1.05f); gs.rotate(0.6f); PropArt.leverHandle(gs, Pal.CHANNEL[0]).draw(gs, 0f, 0f); gs.restore()
        PropArt.buttonCap(gs, Pal.CHANNEL[1]).draw(gs, 7.5f, 0.2f); PropArt.buttonBase(gs).draw(gs, 7.5f, 0.2f)
        PropArt.platePad(gs, 2, Pal.CHANNEL[2]).draw(gs, 8.6f, 0.2f); PropArt.plateBase(gs, 2).draw(gs, 8.6f, 0.2f)
        PropArt.fanHousing(gs).draw(gs, 10.7f, 0.2f)
        PropArt.receiver(gs, Pal.CHANNEL[3], false).draw(gs, 0.3f, 2f); PropArt.receiver(gs, Pal.CHANNEL[3], true).draw(gs, 1.5f, 2f)
        PropArt.emitter(gs).draw(gs, 2.7f, 2f); PropArt.mine(gs).draw(gs, 3.9f, 2f); PropArt.drone(gs).draw(gs, 5.6f, 2.5f)
        PropArt.gunMount(gs).draw(gs, 7f, 2.5f); gs.save(); gs.translate(7f, 2.5f); PropArt.barrel(gs, 0.62f, 0.17f).draw(gs, 0f, 0f); gs.restore()
        PropArt.sentryHead(gs).draw(gs, 8.4f, 2.5f); PropArt.rocketPod(gs).draw(gs, 9.4f, 2.5f); PropArt.key(gs).draw(gs, 10.9f, 2.5f)
        PropArt.mast(gs).draw(gs, 11.6f, 5.8f)
        gs.restore(); gs2.dispose()
        println("PROPS baked in ${(System.nanoTime() - t0) / 1_000_000} ms")
        ImageIO.write(sh, "png", File(out, "props_sheet.png"))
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
