package kt3

import java.awt.image.BufferedImage
import kotlin.test.Test
import kotlin.test.assertEquals

class ActionQueueTest {
    private val app = App(FakePlatform())
    private val image = BufferedImage(640, 300, BufferedImage.TYPE_INT_ARGB)
    private val session: Session
    private val jumpX = 640f - 1.6f * 300f * 0.085f
    private val jumpY = 300f - 1.5f * 300f * 0.085f

    init {
        App::class.java.getDeclaredMethod("startLocal").apply { isAccessible = true }.invoke(app)
        App::class.java.getDeclaredMethod("beginLevel", Int::class.java).apply { isAccessible = true }.invoke(app, 0)
        session = App::class.java.getDeclaredField("session").apply { isAccessible = true }.get(app) as Session
        frame()
    }

    private fun frame(dt: Float = Phys.DT) {
        val g = image.createGraphics()
        try { app.frame(AwtGfx(g, 640f, 300f), dt) } finally { g.dispose() }
    }

    @Test
    fun canceledFingerDoesNotEraseAnotherTapOrKeyboardInput() {
        app.touchDown(1, jumpX, jumpY)
        app.touchDown(2, jumpX, jumpY)
        app.touchUp(1, jumpX, jumpY)
        app.touchCancel(2)
        app.keyDown(Key.RIGHT2)
        app.keyUp(Key.RIGHT2)
        frame()
        assertEquals(In.JUMP or In.RIGHT, session.sim!!.pin[ION])
        frame()
        assertEquals(0, session.sim!!.pin[ION])
    }

    @Test
    fun pauseBeforeNextTickDiscardsShortAndHeldActions() {
        app.touchDown(1, jumpX, jumpY)
        app.keyDown(Key.DOWN)
        app.keyUp(Key.DOWN)
        app.onPause()
        app.back()
        frame(0f)
        frame()
        assertEquals(0, session.sim!!.pin[ION])
        app.touchUp(1, jumpX, jumpY)
        frame()
        assertEquals(0, session.sim!!.pin[ION])
    }

    @Test
    fun noHeldControlsTransferToNewHero() {
        app.touchDown(1, jumpX, jumpY)
        app.keyDown(Key.RIGHT)
        frame()
        assertEquals(In.JUMP or In.RIGHT, session.sim!!.pin[ION])
        val bar = 300f * 0.075f
        val swapX = 640f - bar * 0.27f - minOf(640f * 0.11f, bar * 2.8f) * 1.5f
        app.touchDown(2, swapX, bar / 2)
        app.touchUp(2, swapX, bar / 2)
        frame(0f)
        assertEquals(SPORE, session.me)
        frame()
        assertEquals(0, session.sim!!.pin[SPORE])
        app.touchUp(1, jumpX, jumpY)
        app.keyUp(Key.RIGHT)
        frame()
        assertEquals(0, session.sim!!.pin[SPORE])
    }
}
