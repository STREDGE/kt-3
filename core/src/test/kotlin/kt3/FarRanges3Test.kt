package kt3

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class FarRanges3Test {
    @Test
    fun keepsSwayAndInternalGapsAndClampsThePartialTail() {
        val mesh = MeshBuilder()
        fun vertex(x: Float) = mesh.vert(x, 0f, 0f, 0f, 1f, 0f, 0f, 0f)
        val edge = vertex(1.06f)
        val outside = vertex(-4f)
        val tail = vertex(1.22f)
        repeat(512) { mesh.tri(outside, outside, outside) }
        repeat(512) { mesh.tri(edge, edge, edge) }
        repeat(512) { mesh.tri(outside, outside, outside) }
        mesh.tri(tail, tail, tail)
        val ranges = FarRanges3(mesh)
        val cam = Cam3()
        val vp = M4.identity()
        cam.extractPlanes(vp)
        assertEquals(512 * 3, ranges.select(cam, vp))
        assertEquals(512 * 3 * 4, ranges.offsetBytes)
        vp[0] = 0.8f
        cam.extractPlanes(vp)
        assertEquals(1025 * 3, ranges.select(cam, vp))
        assertEquals(mesh.inn * 4, ranges.offsetBytes + 1025 * 3 * 4)
        vp[12] = 12f
        cam.extractPlanes(vp)
        assertEquals(0, ranges.select(cam, vp))
        assertEquals(0, ranges.offsetBytes)
    }

    @Test
    fun expandedFrustumCanSeePastTheEyeAtAnObliqueAngle() {
        val cam = Cam3().apply { aspect = 1.6f; yaw = 0.78f; compute(); extractPlanes() }
        val mesh = MeshBuilder()
        mesh.box(-100f, -100f, cam.ez + 1f, 100f, 100f, cam.ez + 2f)
        val ranges = FarRanges3(mesh)
        assertEquals(0, ranges.select(cam))
        val source = FrameSource3()
        source.prepare(cam, 800, 500, 32, 20)
        cam.extractPlanes(source.vp)
        assertEquals(mesh.inn, ranges.select(cam, source.vp))
    }

    private class Meter(private val gl: Gl) : Gl by gl {
        var calls = 0
        var triangles = 0
        override fun drawElements(mode: Int, count: Int, type: Int, offset: Int) {
            calls++; triangles += count / 3
            gl.drawElements(mode, count, type, offset)
        }
    }

    @Test
    fun fewerTrianglesAt18DegreesAndIdenticalPixelsInBothDirections() {
        val gl = try { LwjglGl.get() } catch (e: Throwable) {
            println("3D vista comparison skipped: $e")
            return
        }
        val w = 800; val h = 500
        gl.screen(w, h)
        val meter = Meter(gl)
        val renderer = Render3D(meter).apply { quality = 3; scale = 1f; frameGen = 2; targetHz = 120f }
        try {
            val sim = Sim(Levels.all[18]).apply { depth = true }
            val view = View3D()
            val ticks = 40
            repeat(ticks) { k ->
                sim.capturePrev()
                sim.step(0, 0)
                view.update(sim, Phys.DT, (k + 1) * Phys.DT, SPORE)
            }
            val skins = intArrayOf(0, 0)
            fun render(cull: Boolean) {
                renderer.cullFar = cull
                meter.calls = 0; meter.triangles = 0
                // Fixed time forces a fresh wide source on both FG draws.
                renderer.draw(view, sim, w, h, ticks * Phys.DT, 0f, skins, SPORE, noDark = true)
                assertEquals(0, gl.getError())
                assertEquals(renderer.frameGen == 1, renderer.fgOn)
            }
            fun pixels(): IntArray {
                val image = gl.grab()
                assertEquals(0, gl.getError())
                return image.getRGB(0, 0, w, h, null, 0, w)
            }
            render(false) // warm up
            val total = renderer.world!!.far.tris
            fun compare(side: Boolean) {
                render(false)
                val before = pixels()
                val calls = meter.calls; val triangles = meter.triangles
                val reported = renderer.triangles
                val passes = if (renderer.fgOn) 2 else 1
                render(true)
                val saved = triangles - meter.triangles
                val label = "Far L18 side=$side FG=${renderer.fgOn}"
                println("$label triangles $triangles -> ${meter.triangles}, saved $saved of ${passes * total}, draws $calls -> ${meter.calls}")
                assertEquals(saved, reported - renderer.triangles, label)
                assertTrue(meter.calls in (calls - passes)..calls, label)
                if (side) assertTrue(saved in (passes * total / 2)..(passes * total), label)
                else assertTrue(saved in 0 until passes * total, label)
                assertTrue(before.contentEquals(pixels()), "$label changed the rendered frame")
            }
            assertEquals(Math.toRadians(18.0).toFloat(), view.cam.pitch, 1e-5f)
            compare(side = true)
            renderer.frameGen = 1
            compare(side = true)
            // Stand at the open edge of the level, looking across the valley.
            view.cam.apply {
                level = null
                tx = 16f; ty = -8f; tz = 3.25f
                yaw = Math.PI.toFloat(); dist = 6f
            }
            compare(side = false)
            assertTrue(view.cam.fwdZ > 0.95f)
            renderer.frameGen = 2
            compare(side = false)
        } finally {
            renderer.free()
        }
    }
}
