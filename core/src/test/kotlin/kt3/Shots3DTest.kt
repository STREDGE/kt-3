package kt3

import java.io.File
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Renders the 3D mode headless (Mesa llvmpipe through EGL) with the phone's own renderer:
 * one shot per world and a few chapter-2 levels, the shared screen and the hero close-ups.
 * Skips itself where no EGL is available.
 */
class Shots3DTest {
    private fun glOrNull(): LwjglGl? = try { LwjglGl.get() } catch (e: Throwable) { println("3D shots skipped: $e"); null }

    private fun play(view: View3D, sim: Sim, ticks: Int, local: Int, t0: Float, in0: (Int) -> Int, in1: (Int) -> Int = { 0 }): Float {
        var time = t0
        for (k in 0 until ticks) {
            sim.capturePrev()
            sim.step(in0(k), in1(k))
            for (e in sim.events) view.onEvent(e[0].toInt(), e[1], e[2], e[3].toInt(), e.getOrElse(4) { Float.NaN })
            time += 1 / 60f
            view.alpha = 1f
            view.update(sim, 1 / 60f, time, local)
        }
        return time
    }

    private fun out(): File = File(System.getProperty("kt3.out") ?: "build/shots", "3d").apply { mkdirs() }

    @Test
    fun levels() {
        val gl = glOrNull() ?: return
        val w = 1280; val h = 600
        gl.screen(w, h)
        val r = Render3D(gl)
        r.quality = 3; r.scale = 1f
        val dir = out()
        val picks = (System.getenv("SHOTS3D") ?: "0,3,6,9,12,15,18,21,24,27,30,33,35,44,50,58").split(',').map { it.trim().toInt() }
        for (i in picks) {
            val sim = Sim(Levels.all[i]).apply { depth = true }
            val view = View3D()
            // SHOTCAM=1: the side camera (it looks at the outer face of the cliff)
            val camStyle = System.getenv("SHOTCAM")?.toIntOrNull()
            if (camStyle != null) view.cam.style = camStyle
            // walk right and drift towards the open side of the band, like a player looking around
            val time = play(view, sim, 130, 0, 0f, { if (it in 20..60) In.stick(0, 0.8f, if (it < 44) 0.5f else -0.2f) else 0 })
            val t0 = System.nanoTime()
            r.draw(view, sim, w, h, time, 0f, intArrayOf(0, 0), 0)
            val err = gl.getError()
            val img = gl.grab()
            val ms = (System.nanoTime() - t0) / 1e6
            ImageIO.write(img, "png", File(dir, if (camStyle != null) "l%02d_cam%d.png".format(i, camStyle) else "l%02d.png".format(i)))
            println("3D level $i ${Levels.all[i].name}: ${r.drawCalls} draws, ${r.triangles} tris, MSAA ${r.samples}x, aniso ${r.anisotropy}, %.0f ms (llvmpipe)".format(ms))
            assertEquals(0, err, "GL error 0x${Integer.toHexString(err)} on level $i")
        }
        r.free()
    }

    @Test
    fun sharedAndQualities() {
        val gl = glOrNull() ?: return
        val w = 1280; val h = 600
        gl.screen(w, h)
        val r = Render3D(gl)
        val dir = out()
        val sim = Sim(Levels.all[30]).apply { depth = true }
        val view = View3D()
        val time = play(view, sim, 120, -1, 0f, { if (it in 10..90) In.RIGHT else 0 }, { if (it in 30..100) In.RIGHT else 0 })
        for (q in 1..3) {
            r.quality = q; r.scale = 1f
            r.draw(view, sim, w, h, time, 0f, intArrayOf(1, 2), -1)
            assertEquals(0, gl.getError())
            ImageIO.write(gl.grab(), "png", File(dir, "shared_q$q.png"))
            println("3D shared q$q: ${r.drawCalls} draws, ${r.triangles} tris")
        }
        r.free()
    }

    @Test
    fun heroes() {
        val gl = glOrNull() ?: return
        val w = 900; val h = 600
        gl.screen(w, h)
        val r = Render3D(gl)
        r.quality = 3; r.scale = 1f
        val dir = out()
        for (pair in 0 until Skins.COUNT) {
            val sim = Sim(Levels.all[0]).apply { depth = true }
            val view = View3D()
            var time = play(view, sim, 40, 0, 0f, { 0 }, { if (it < 14) In.stick(0, -0.7f, 0.6f) else 0 })
            view.cam.zoom = 1.3f
            time = play(view, sim, 60, 0, time, { 0 })
            r.draw(view, sim, w, h, time, 0f, intArrayOf(pair, pair), 0)
            assertEquals(0, gl.getError())
            ImageIO.write(gl.grab(), "png", File(dir, "heroes_$pair.png"))
        }
        r.free()
    }
}
