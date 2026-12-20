package kt3

import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * The traps and objects (Blender pack, or the simple ones with KT3_NOKIT) set out on level 0 and
 * shot in the game's renderer (OBJSHOTS=1; build/shots/3d/objects_small.png, objects_band.png).
 */
class ObjectShowcaseTest {
    @Test
    fun showcase() {
        if (System.getenv("OBJSHOTS") == null) return
        val gl = try { LwjglGl.get() } catch (e: Throwable) { println("skipped: $e"); return }
        val w = 1280; val h = 720
        gl.screen(w, h)
        val r = Render3D(gl)
        r.quality = 3; r.scale = 1f
        val md = r.models
        val dir = File(System.getProperty("kt3.out") ?: "build/shots", "3d").apply { mkdirs() }
        for (shot in 0..1) {
            val sim = Sim(Levels.all[0]).apply { depth = true }
            val view = View3D()
            var time = 0f
            fun tick(n: Int) = repeat(n) {
                sim.capturePrev(); sim.step(0, 0)
                time += 1 / 60f
                view.alpha = 1f
                view.update(sim, 1 / 60f, time, 0)
            }
            tick(40)
            val x0 = sim.px[0] + Phys.PW / 2; val fy = -(sim.py[0] + Phys.PH)
            r.showcase = if (shot == 0) { put ->
                put(md.leverBase, x0 + 2.2f, fy, -1.6f, 0f, 1.25f); put(md.leverHandle, x0 + 2.2f, fy + 0.12f, -1.6f, 0f, 1.25f)
                put(md.buttonBase, x0 + 2.2f, fy, 1.4f, 0f, 1.25f); put(md.buttonCap, x0 + 2.2f, fy + 0.1f, 1.4f, 0f, 1.25f)
                put(md.fanBlades, x0 + 4f, fy + 0.2f, 0f, time, 1f)
                put(md.key, x0 + 3.2f, fy + 0.9f, -2.6f, time * 1.6f, 1.3f); put(md.gem, x0 + 3.2f, fy + 0.9f, 2.4f, time, 1.3f)
                put(md.drone, x0 + 5.5f, fy + 1.4f, -1.2f, -2.4f, 1f); put(md.mine, x0 + 4.8f, fy, 1.3f, 0f, 1f)
                put(md.sentryHead, x0 + 6.8f, fy + 1.2f, 1.6f, 3.1f, 1f); put(md.rocket, x0 + 3.8f, fy + 1.7f, 0f, 2.2f, 1.2f)
                put(md.banner, x0 + 6.2f, fy + 2.2f, -2.8f, 0f, 2.1f)
                for (k in 0 until 6) put(md.chainLink, x0 + 1.4f + k * 0.17f, fy + 0.4f, 0f, if (k % 2 == 0) 0f else 1.57f, 1.6f)
            } else { put ->
                put(md.saw, x0 + 2.6f, fy + 0.55f, 0f, 0f, 1f)
                put(md.crate, x0 + 4.4f, fy + 0.48f, 0f, 0f, 1f)
                put(md.heavy, x0 + 5.6f, fy + 0.48f, 0f, 0f, 1f)
                put(md.coil, x0 + 6.9f, fy, 0f, 0f, 1f); put(md.springPad, x0 + 6.9f, fy + 0.38f, 0f, 0f, 1f)
                put(md.trapSpikes, x0 + 8.0f, fy + 0.075f, 0f, 0f, 1f)
                put(md.crumble, x0 + 9.2f, fy + 0.5f, 0f, 0f, 1f)
                put(md.lock, x0 + 10.4f, fy + 0.5f, 0f, 0f, 1f)
                put(md.mace, x0 + 4.4f, fy + 2.4f, 0f, 0f, 1f)
                put(md.emitterHead, x0 + 8.0f, fy + 2.4f, 0f, 0f, 1f)
                put(md.faller, x0 + 9.6f, fy + 2.9f, 0f, 0f, 1f)
            }
            if (shot == 1) { view.cam.drag(-0.42f, 0.05f) }
            tick(30)
            r.draw(view, sim, w, h, time, 0f, intArrayOf(0, 0), 0)
            assertEquals(0, gl.getError())
            ImageIO.write(gl.grab(), "png", File(dir, if (shot == 0) "objects_small.png" else "objects_band.png"))
        }
        r.free()
    }
}
