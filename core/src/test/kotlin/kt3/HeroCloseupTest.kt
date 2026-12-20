package kt3

import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Every hero skin up close in the game's own renderer, seen from the front: one sheet with the
 * Ion team on top and the Spore team below (HEROSHOTS=1; build/shots/3d/heroes_closeup.png).
 */
class HeroCloseupTest {
    @Test
    fun closeup() {
        if (System.getenv("HEROSHOTS") == null) return
        val gl = try { LwjglGl.get() } catch (e: Throwable) { println("skipped: $e"); return }
        val w = 640; val h = 720
        gl.screen(w, h)
        val r = Render3D(gl)
        r.quality = 3; r.scale = 1f
        val lvl = (System.getenv("HEROLEVEL") ?: "0").toInt()
        val sheet = BufferedImage(w * 4, h * 2, BufferedImage.TYPE_INT_RGB)
        val g = sheet.createGraphics()
        for (skin in 0 until Skins.COUNT) for (who in 0..1) {
            val sim = Sim(Levels.all[lvl]).apply { depth = true }
            val view = View3D()
            var time = 0f
            fun tick(n: Int) {
                repeat(n) {
                    sim.capturePrev(); sim.step(0, 0)
                    time += 1 / 60f
                    view.alpha = 1f
                    view.update(sim, 1 / 60f, time, who)
                }
            }
            tick(50)
            view.cam.zoom = (System.getenv("HEROZOOM") ?: "4.2").toFloat()
            view.cam.drag((System.getenv("HEROYAW") ?: "-0.82").toFloat(), (System.getenv("HEROPITCH") ?: "-0.1").toFloat())
            tick(200)
            r.draw(view, sim, w, h, time, 0f, intArrayOf(skin, skin), who)
            assertEquals(0, gl.getError())
            g.drawImage(gl.grab(), skin * w, who * h, null)
        }
        g.dispose()
        val dir = File(System.getProperty("kt3.out") ?: "build/shots", "3d").apply { mkdirs() }
        ImageIO.write(sheet, "png", File(dir, "heroes_closeup.png"))
        r.free()
    }
}
