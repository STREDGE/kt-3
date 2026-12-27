package kt3

import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Frame generation against the real thing: a real frame, then a generated one half a tick later
 * with the hero running and the camera turning, then that same moment drawn in full. The
 * generated frame has to match the full one closely (only thin disocclusion seams and
 * resampling differ), and a real frame with frame generation on has to match one without.
 */
class FrameGenTest {
    private fun glOrNull(): LwjglGl? = try { LwjglGl.get() } catch (e: Throwable) { println("frame generation test skipped: $e"); null }

    private class Diff(val mean: Double, val bad: Double)

    /** Mean absolute difference per channel (0..255) and the share of pixels off by more than 32 in a channel. */
    private fun diff(a: BufferedImage, b: BufferedImage, out: File?): Diff {
        var sum = 0L; var bad = 0
        val d = if (out != null) BufferedImage(a.width, a.height, BufferedImage.TYPE_INT_RGB) else null
        for (y in 0 until a.height) for (x in 0 until a.width) {
            val p = a.getRGB(x, y); val q = b.getRGB(x, y)
            val dr = abs((p shr 16 and 255) - (q shr 16 and 255)); val dg = abs((p shr 8 and 255) - (q shr 8 and 255)); val db = abs((p and 255) - (q and 255))
            sum += dr + dg + db
            val m = maxOf(dr, dg, db)
            if (m > 32) bad++
            d?.setRGB(x, y, (minOf(255, m * 4) shl 16) or (minOf(255, m * 4) shl 8) or minOf(255, m * 4))
        }
        if (d != null && out != null) ImageIO.write(d, "png", out)
        val n = a.width.toDouble() * a.height
        return Diff(sum / (n * 3), bad / n)
    }

    @Test
    fun generatedMatchesReal() {
        val gl = glOrNull() ?: return
        val w = 1280; val h = 600
        gl.screen(w, h)
        val r = Render3D(gl)
        r.quality = 3; r.scale = 1f; r.targetHz = 120f
        val dir = File(System.getProperty("kt3.out") ?: "build/shots", "3d").apply { mkdirs() }
        val skins = intArrayOf(0, 0)
        for (lv in (System.getenv("FGLEVELS") ?: "0,21,44").split(',').map { it.trim().toInt() }) {
            val sim = Sim(Levels.all[lv]).apply { depth = true }
            val view = View3D()
            var time = 0f
            for (k in 0 until 130) {
                sim.capturePrev()
                sim.step(if (k in 20..60) In.stick(0, 0.8f, if (k < 44) 0.5f else -0.2f) else if (k > 110) In.stick(0, 0.7f, 0f) else 0, 0)
                for (e in sim.events) view.onEvent(e[0].toInt(), e[1], e[2], e[3].toInt(), e.getOrElse(4) { Float.NaN })
                time += 1 / 60f
                view.alpha = 1f
                view.update(sim, 1 / 60f, time, 0)
            }
            // one more tick in flight: the real frame half way through it, the generated one at its end,
            // the camera turning at about 120 degrees a second all along
            sim.capturePrev()
            sim.step(In.stick(0, 0.7f, 0f), 0)
            fun advance(a: Float) { view.cam.drag(0.006f, 0f); view.alpha = a; time += 1 / 120f; view.update(sim, 1 / 120f, time, 0) }

            r.frameGen = 1
            advance(0.5f)
            r.draw(view, sim, w, h, time, 0f, skins, 0)
            assertEquals(0, gl.getError())
            val realFg = gl.grab()
            val g0 = r.generated
            r.frameGen = 2
            r.draw(view, sim, w, h, time, 0f, skins, 0)
            val realFull = gl.grab()

            r.frameGen = 1
            r.draw(view, sim, w, h, time, 0f, skins, 0) // the real frame again (the static target was rebuilt)
            val cam = view.cam
            val previous = cam.view.copyOf()
            val x = cam.ex; val y = cam.ey; val z = cam.ez
            advance(1f)
            val dot = previous[2] * cam.view[2] + previous[6] * cam.view[6] + previous[10] * cam.view[10]
            val turn = kotlin.math.acos(dot.coerceIn(-1f, 1f))
            val travel = abs(cam.ex - x) + abs(cam.ey - y) + abs(cam.ez - z)
            println("FG camera L$lv: turn=$turn travel=$travel from=($x,$y,$z) to=(${cam.ex},${cam.ey},${cam.ez}) target=(${cam.tx},${cam.ty},${cam.tz})")
            val t0 = System.nanoTime()
            r.draw(view, sim, w, h, time, 0f, skins, 0)
            val genMs = (System.nanoTime() - t0) / 1e6
            assertEquals(0, gl.getError())
            assertEquals(g0 + 1, r.generated, "the second frame is generated")
            val gen = gl.grab()
            r.frameGen = 2
            val t1 = System.nanoTime()
            r.draw(view, sim, w, h, time, 0f, skins, 0)
            val fullMs = (System.nanoTime() - t1) / 1e6
            val full = gl.grab()

            ImageIO.write(gen, "png", File(dir, "fg_l%02d_generated.png".format(lv)))
            ImageIO.write(full, "png", File(dir, "fg_l%02d_full.png".format(lv)))
            val dReal = diff(realFg, realFull, null)
            val dGen = diff(gen, full, File(dir, "fg_l%02d_diff.png".format(lv)))
            // what 60 frames a second would show instead: the previous frame once more
            val dRep = diff(realFull, full, null)
            println("frame generation L$lv: real frame vs no FG mean %.2f bad %.3f%%; generated vs full mean %.2f bad %.2f%%; repeated frame vs full mean %.2f bad %.2f%%; generated %.0f ms, full %.0f ms (llvmpipe)"
                .format(dReal.mean, dReal.bad * 100, dGen.mean, dGen.bad * 100, dRep.mean, dRep.bad * 100, genMs, fullMs))
            assertTrue(dReal.mean < 1.5 && dReal.bad < 0.004, "a real frame with frame generation looks like one without (L$lv)")
            assertTrue(dGen.mean < dRep.mean * 0.6 && dGen.bad < dRep.bad * 0.5, "the generated frame is far closer to the real one than a repeated frame (L$lv)")
        }
        r.free()
    }
}
