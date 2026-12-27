package kt3

import java.awt.image.BufferedImage
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ResponsiveControlsTest {
    @Test
    fun tapsBetweenSimulationTicksAreDeliveredOnce() {
        val app = App(FakePlatform())
        App::class.java.getDeclaredMethod("startLocal").apply { isAccessible = true }.invoke(app)
        App::class.java.getDeclaredMethod("beginLevel", Int::class.java).apply { isAccessible = true }.invoke(app, 0)
        val session = App::class.java.getDeclaredField("session").apply { isAccessible = true }.get(app) as Session
        val sim = session.sim!!
        val w = 640f; val h = 300f
        val image = BufferedImage(w.toInt(), h.toInt(), BufferedImage.TYPE_INT_ARGB)
        fun frame(dt: Float = Phys.DT) {
            val g = image.createGraphics()
            try { app.frame(AwtGfx(g, w, h), dt) } finally { g.dispose() }
        }
        repeat(5) { frame() }
        val r = h * 0.085f
        val x = w - 1.6f * r; val y = h - 1.5f * r
        app.touchDown(2, x, y)
        app.touchCancel(2)
        frame()
        assertEquals(0, sim.pin[ION] and In.JUMP)
        val tick = sim.tick
        app.touchDown(3, x, y)
        frame(Phys.DT / 2)
        app.touchUp(3, x, y)
        assertEquals(tick, sim.tick)
        frame(Phys.DT / 2)
        assertTrue(sim.pjump[ION] && sim.pvy[ION] < 0f)
        frame()
        assertEquals(0, sim.pin[ION] and In.JUMP)

        // A held press already sampled by the simulation must not generate a second pulse.
        app.touchDown(4, x, y)
        frame()
        assertEquals(In.JUMP, sim.pin[ION] and In.JUMP)
        app.touchUp(4, x, y)
        frame()
        assertEquals(0, sim.pin[ION] and In.JUMP)
        app.keyDown(Key.DOWN); app.keyUp(Key.DOWN)
        frame()
        assertEquals(In.DOWN, sim.pin[ION] and In.DOWN)
        frame()
        assertEquals(0, sim.pin[ION] and In.DOWN)

        // A quick tap followed by swapping heroes in the same half-tick belongs to Ion.
        app.touchDown(5, x, y)
        app.touchUp(5, x, y)
        val bar = h * 0.075f
        val swapX = w - bar * 0.27f - minOf(w * 0.11f, bar * 2.8f) * 1.5f
        app.touchDown(6, swapX, bar / 2)
        app.touchUp(6, swapX, bar / 2)
        frame(Phys.DT / 2)
        assertEquals(SPORE, session.me)
        frame(Phys.DT / 2)
        assertEquals(0, sim.pin[SPORE] and In.JUMP)
    }

    @Test
    fun landingAnimationKeepsTheSameTimingAtDifferentRefreshRates() {
        val s = Sim(Levels.all.first())
        repeat(5) { s.step(0, 0) }
        s.capturePrev()
        fun sample(hz: Int): Float {
            val r = Renderer()
            r.vis[0].squash = 0.28f
            val gfx = BufferedImage(200, 150, BufferedImage.TYPE_INT_ARGB).createGraphics()
            try {
                val g = AwtGfx(gfx, 200f, 150f)
                repeat(hz / 10) { r.drawPlayers(g, s, it / hz.toFloat(), 1f / hz) }
                return r.vis[0].squash
            } finally { gfx.dispose() }
        }
        assertEquals(sample(60), sample(120), 0.0001f)
    }
}
