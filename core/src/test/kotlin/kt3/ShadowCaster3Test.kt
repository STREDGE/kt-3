package kt3

import java.io.File
import javax.imageio.ImageIO
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ShadowCaster3Test {
    @Test
    fun shadowMapSnapsBothAxesToTheirOwnTexelGrid() {
        val view = M4.identity()
        val proj = FloatArray(16); val vp = FloatArray(16); val point = FloatArray(4)
        for (size in intArrayOf(Quality3.MEDIUM.shadow, Quality3.HIGH.shadow)) {
            val dx = 32f / size; val dy = 24f / size
            fun check(x: Float, y: Float, expectedX: Float, expectedY: Float) {
                view[12] = x * dx; view[13] = y * dy
                val padding = Render3D.shadowProjection(view, proj, vp, size)
                assertEquals(maxOf(dx, dy), padding)
                M4.xform(vp, 0f, 0f, -10f, point)
                assertEquals(expectedX, point[0] * size * 0.5f, 1e-5f)
                assertEquals(expectedY, point[1] * size * 0.5f, 1e-5f)
            }
            // The same point stays fixed under subpixel motion, then steps one texel.
            check(2.75f, -4.75f, 3f, -5f)
            check(3.25f, -5.25f, 3f, -5f)
            check(3.75f, -5.25f, 4f, -5f)
            check(3.75f, -5.75f, 4f, -6f)
        }
    }

    @Test
    fun movingCasterKeepsOneTexelAtTheEdge() {
        val light = Frustum3()
        light.set(M4.ortho(FloatArray(16), -16f, 16f, -12f, 12f, 5f, 58f))
        val box = Mesh3(0, 0, 0, 36, -1f, -1f, -1f, 1f, 1f, 1f)
        val texel = 32f / Quality3.HIGH.shadow
        val model = M4.identity()
        fun visible(x: Float) = light.visibleCaster(box, M4.trs(model, x, 0f, -10f), texel)
        assertFalse(visible(17f + 2f * texel))
        assertTrue(visible(17f + 0.5f * texel))
        assertTrue(visible(16.5f))
        assertFalse(visible(-18f))
    }

    @Test
    fun animatedPartsKeepEveryCornerInTheLight() {
        val view = M4.lookAt(FloatArray(16), 12f, 23f, 21f, 2f, -4f, 0f, 0f, 1f, 0f)
        val proj = M4.ortho(FloatArray(16), -16f, 16f, -12f, 12f, 5f, 58f)
        val vp = M4.mul(FloatArray(16), proj, view)
        val light = Frustum3().apply { set(vp) }
        val part = Mesh3(0, 0, 0, 36, -0.5f, -1.5f, 0.2f, 3f, 0.5f, 1f)
        val pose = FloatArray(16); val limb = FloatArray(16); val model = FloatArray(16)
        val world = FloatArray(4); val clip = FloatArray(4)
        var inside = 0; var rejected = 0
        for (x in -30..30) for (y in -24..24 step 2) {
            M4.trs(pose, x.toFloat(), y.toFloat(), 1f, ry = x * 0.15f, rx = y * 0.3f, sx = -1.5f, sy = 0.4f)
            M4.trs(limb, 1f, 0.5f, 0f, rz = y * 0.7f, sy = 2f)
            M4.mul(model, pose, limb)
            val visible = light.visibleCaster(part, model, 32f / Quality3.HIGH.shadow)
            if (!visible) rejected++
            for (mask in 0..7) {
                M4.xform(model, if (mask and 1 == 0) part.minX else part.maxX,
                    if (mask and 2 == 0) part.minY else part.maxY,
                    if (mask and 4 == 0) part.minZ else part.maxZ, world)
                M4.xform(vp, world[0], world[1], world[2], clip)
                if (abs(clip[0]) <= 1f && abs(clip[1]) <= 1f && abs(clip[2]) <= 1f) {
                    inside++
                    assertTrue(visible, "lost a shadow at ($x, $y), corner $mask")
                }
            }
        }
        assertTrue(inside > 0 && rejected > 0)
    }

    /** Count indexed work actually sent to GLES with colour writes disabled. */
    private class ShadowMeter(private val gl: Gl) : Gl by gl {
        private var depthOnly = false
        var calls = 0
        var triangles = 0
        override fun colorMask(r: Boolean, g: Boolean, b: Boolean, a: Boolean) {
            depthOnly = !(r || g || b || a)
            if (depthOnly) { calls = 0; triangles = 0 }
            gl.colorMask(r, g, b, a)
        }
        override fun drawElements(mode: Int, count: Int, type: Int, offset: Int) {
            if (depthOnly) { calls++; triangles += count / 3 }
            gl.drawElements(mode, count, type, offset)
        }
    }

    @Test
    fun fewerShadowDrawsAt18DegreesWithIdenticalPixels() {
        val gl = try { LwjglGl.get() } catch (e: Throwable) {
            println("3D shadow comparison skipped: $e")
            return
        }
        val w = 960; val h = 600
        gl.screen(w, h)
        val meter = ShadowMeter(gl)
        val renderer = Render3D(meter).apply { quality = 3; scale = 1f; frameGen = 2 }
        try {
            val sim = Sim(Levels.all[44]).apply { depth = true }
            val view = View3D()
            val ticks = 40
            repeat(ticks) { k ->
                sim.capturePrev()
                sim.step(0, 0)
                view.update(sim, Phys.DT, (k + 1) * Phys.DT, SPORE)
            }
            assertEquals(Math.toRadians(18.0).toFloat(), view.cam.pitch, 1e-5f)
            val skins = intArrayOf(0, 0)
            fun render() {
                renderer.draw(view, sim, w, h, ticks * Phys.DT, 0f, skins, SPORE, noDark = true)
                assertEquals(0, gl.getError())
            }
            val dir = File(System.getProperty("kt3.out") ?: "build/shots", "3d").apply { mkdirs() }
            fun pixels(name: String): IntArray {
                val image = gl.grab()
                assertEquals(0, gl.getError())
                ImageIO.write(image, "png", File(dir, "shadow_l44_18_${name}.png"))
                return image.getRGB(0, 0, w, h, null, 0, w)
            }
            render() // initialise targets and warm up
            renderer.cullDynamicShadows = false
            render()
            val calls = meter.calls; val triangles = meter.triangles
            val before = pixels("reference")
            renderer.cullDynamicShadows = true
            render()
            val after = pixels("culled")
            println("Shadow L44 tick=$ticks 18deg ${w}x$h high FG off MSAA=${renderer.samples} " +
                "anisotropy=${renderer.anisotropy} baked=${renderer.baked} " +
                "draws $calls -> ${meter.calls}, triangles $triangles -> ${meter.triangles}")
            assertTrue(meter.calls in 1 until calls && meter.triangles in 1 until triangles)
            assertTrue(before.contentEquals(after), "caster culling changed the rendered frame")
        } finally {
            renderer.free()
        }
    }
}
