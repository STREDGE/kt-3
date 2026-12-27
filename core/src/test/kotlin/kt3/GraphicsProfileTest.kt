package kt3

import java.io.File
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** One reproducible 18-degree shot per biome, including both chapters and the obsidian world. */
class GraphicsProfileTest {
    @Test
    fun compareWorlds() {
        val gl = LwjglGl.get()
        val out = File(System.getProperty("kt3.out") ?: "build/shots", "graphics").apply { mkdirs() }
        val w = 960; val h = 600
        gl.screen(w, h)
        val r = Render3D(gl).apply { quality = 3; scale = 1f; frameGen = 2 }
        try {
            for (index in intArrayOf(0, 11, 44, 50, 26)) {
                val sim = Sim(Levels.all[index]).apply { depth = true }
                val view = View3D()
                repeat(48) { k ->
                    sim.capturePrev()
                    sim.step(0, 0)
                    view.alpha = 1f
                    view.update(sim, Phys.DT, (k + 1) * Phys.DT, SPORE)
                }
                val skins = intArrayOf(0, 0)
                val time = 48 * Phys.DT
                r.draw(view, sim, w, h, time, 0f, skins, SPORE)
                val image = gl.grab()
                assertEquals(0, gl.getError())
                assertEquals(Math.toRadians(18.0).toFloat(), view.cam.pitch, 1e-5f)
                println("PROFILE L$index: draws=${r.drawCalls} triangles=${r.triangles} samples=${r.samples} baked=${r.baked} dark=${sim.dark}")
                assertTrue(ImageIO.write(image, "png", File(out, "world_$index.png")))
            }
        } finally {
            r.free()
        }
    }

    @Test
    fun aMissingOverscanBufferKeeps3dAndCanRetryAtLowerResolution() {
        val gl = LwjglGl.get()
        val w = 640; val h = 400
        gl.screen(w, h)
        val sim = Sim(Levels.all[26], Diff.NIGHTMARE).apply { depth = true }
        val view = View3D()
        val limited = object : Gl by gl {
            var reject = false
            var failures = 0
            override fun checkFramebufferStatus(target: Int): Int {
                if (!reject) return gl.checkFramebufferStatus(target)
                failures++
                return 0x8cd6 // GL_FRAMEBUFFER_INCOMPLETE_ATTACHMENT
            }
        }
        val r = Render3D(limited).apply { quality = 3; frameGen = 2 }
        try {
            fun render(tick: Int) {
                val t = tick * Phys.DT
                view.update(sim, Phys.DT, t, SPORE)
                r.draw(view, sim, w, h, t, 0f, intArrayOf(0, 0), SPORE)
                assertEquals(0, gl.getError())
            }
            render(1)
            r.frameGen = 1
            limited.reject = true
            render(2)
            assertTrue(limited.failures > 0 && !r.fgOn)
            val attempts = limited.failures
            render(3)
            assertEquals(attempts, limited.failures)
            val out = File(System.getProperty("kt3.out") ?: "build/shots", "graphics").apply { mkdirs() }
            assertTrue(ImageIO.write(gl.grab(), "png", File(out, "nightmare.png")))
            limited.reject = false
            r.quality = 1; r.scale = 0.8f
            render(4)
            assertTrue(r.fgOn)
            r.quality = 2
            render(5)
            assertTrue(r.fgOn)
            assertEquals(0, r.generated, "different profiles cannot share an old frame")
        } finally {
            r.free()
        }
    }
}
