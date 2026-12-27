package kt3

import java.io.File
import javax.imageio.ImageIO
import kotlin.math.atan2
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class Cam3AngleShotsTest {
    @Test
    fun compareSideAnglesAtSporeSpawn() {
        val gl = try { LwjglGl.get() } catch (e: Throwable) {
            println("3D angle shots skipped: $e")
            return
        }
        val w = 1280; val h = 800
        gl.screen(w, h)
        val dir = File(System.getProperty("kt3.out") ?: "build/shots", "3d").apply { mkdirs() }
        val ticks = 40
        val time = ticks * Phys.DT
        val renderer = Render3D(gl).apply { quality = 3; scale = 1f; frameGen = 2 }
        try {
            for (degrees in intArrayOf(6, 12, 18)) {
                // Replay the same idle ticks so both heroes finish their spawn animation.
                val sim = Sim(Levels.all.first()).apply { depth = true }
                val view = View3D()
                val cam = view.cam
                repeat(ticks) { k ->
                    sim.capturePrev()
                    sim.step(0, 0)
                    view.update(sim, Phys.DT, (k + 1) * Phys.DT, SPORE)
                }
                assertTrue(sim.px[ION] < sim.px[SPORE])
                val angle = Math.toRadians(degrees.toDouble()).toFloat()
                // Render the chosen default without any input. The others simulate a drag.
                if (degrees != 18) cam.drag(0f, (angle - cam.pitch) / 2.2f)
                view.update(sim, 0f, time, SPORE)
                renderer.draw(view, sim, w, h, time, 0f, intArrayOf(0, 0), SPORE)

                assertEquals(sim.px[SPORE] + Phys.PW / 2, cam.tx, 1e-4f)
                assertEquals(0f, cam.yaw, 1e-5f)
                assertEquals(angle, cam.pitch, 1e-5f)
                assertEquals(10f, cam.dist, 1e-4f)
                assertEquals(10f, cam.distTo(cam.tx, cam.ty, cam.tz), 1e-4f)
                assertEquals(angle, atan2(cam.ey - cam.ty, cam.ez - cam.tz), 1e-5f)
                assertEquals(0f, cam.fwdX, 1e-5f)
                assertEquals(-1f, cam.fwdZ, 1e-5f)

                val image = gl.grab()
                assertEquals(0, gl.getError())
                val file = File(dir, "side_${degrees.toString().padStart(2, '0')}.png")
                assertTrue(ImageIO.write(image, "png", file))
            }
        } finally {
            renderer.free()
        }
    }
}
