package kt3

import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import kotlin.test.Test

/** A strip of frames: appearing, running (lean), take-off, mid-air, landing — cropped around Ion. */
class AnimShotsTest {
    @Test
    fun strip() {
        val out = File(System.getProperty("kt3.out") ?: "build/shots").apply { mkdirs() }
        val r = Renderer()
        val sim = Sim(Levels.all[0])
        val strip = BufferedImage(8 * 360, 300, BufferedImage.TYPE_INT_ARGB)
        val sg = strip.createGraphics()
        // (frames to step, input) before each shot
        val plan = listOf(4 to 0, 6 to 0, 30 to In.RIGHT, 12 to In.RIGHT, 1 to (In.RIGHT or In.JUMP), 4 to In.RIGHT, 14 to In.RIGHT, 30 to In.RIGHT)
        var t = 0f
        for ((k, step) in plan.withIndex()) {
            val img = BufferedImage(1280, 720, BufferedImage.TYPE_INT_ARGB)
            val g2 = img.createGraphics(); val g = AwtGfx(g2, 1280f, 720f)
            r.layout(g)
            repeat(step.first) { sim.capturePrev(); sim.step(step.second, 0); t += 1 / 60f; r.drawBackground(g, Pal.THEMES[0], 0, t); r.drawWorld(g, sim, t, -1, 1 / 60f) }
            g2.dispose()
            val px = (r.ox + (sim.px[0] + 0.36f) * r.scale).toInt(); val py = (r.oy + (sim.py[0] + 0.5f) * r.scale).toInt()
            val cx = (px - 180).coerceIn(0, 1280 - 360); val cy = (py - 170).coerceIn(0, 720 - 300)
            sg.drawImage(img.getSubimage(cx, cy, 360, 300), k * 360, 0, null)
        }
        sg.dispose()
        ImageIO.write(strip, "png", File(out, "anim_strip.png"))
    }
}

/** The phone as a window and a lantern: the same frame tilted both ways, lanterns aimed. */
class TiltShotsTest {
    @Test
    fun tilted() {
        val out = File(System.getProperty("kt3.out") ?: "build/shots").apply { mkdirs() }
        for ((name, lvl) in listOf("tilt_a" to 2, "tilt_b" to 33)) {
            val sim = Sim(Levels.all[lvl])
            repeat(40) { sim.step(In.RIGHT, In.RIGHT) }
            val sheet = BufferedImage(1280, 720 * 2, BufferedImage.TYPE_INT_ARGB)
            val sg = sheet.createGraphics()
            for ((k, tilt) in listOf(-0.3f, 0.3f).withIndex()) {
                val r = Renderer()
                val img = BufferedImage(1280, 720, BufferedImage.TYPE_INT_ARGB)
                val g2 = img.createGraphics(); val g = AwtGfx(g2, 1280f, 720f)
                r.layout(g)
                r.tiltX = tilt; r.tiltY = tilt * 0.5f
                r.aim[0] = -0.45f; r.aim[1] = 0.35f
                repeat(30) { r.drawBackground(g, Pal.THEMES[sim.level.world], sim.level.world, 1f + it / 60f); r.drawWorld(g, sim, 1f + it / 60f, -1, 1 / 60f) }
                g2.dispose()
                sg.drawImage(img, 0, k * 720, null)
            }
            sg.dispose()
            ImageIO.write(sheet, "png", File(out, "$name.png"))
        }
    }
}
