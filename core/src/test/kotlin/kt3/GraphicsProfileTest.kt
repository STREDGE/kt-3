package kt3

import java.io.File
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** One reproducible 18-degree shot per biome, including both chapters and dark rooms. */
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
}
