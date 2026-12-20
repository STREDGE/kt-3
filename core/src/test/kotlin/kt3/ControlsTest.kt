package kt3

import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ControlsTest {
    private val W = 2400; private val H = 1080
    private fun frame(app: App, img: BufferedImage) { val g2 = img.createGraphics(); app.frame(AwtGfx(g2, W.toFloat(), H.toFloat()), 1f / 60f); g2.dispose() }

    @Test
    fun dragButtonAndJoystick() {
        val out = File(System.getProperty("kt3.out") ?: "build/shots").apply { mkdirs() }
        val p = FakePlatform()
        val app = App(p)
        val img = BufferedImage(W, H, BufferedImage.TYPE_INT_ARGB)
        app.screen = App.Screen.CONTROLS
        frame(app, img); frame(app, img)
        // the online jump button sits bottom-right; drag it to the middle
        val jx = W - H * 0.085f * 0.35f - H * 0.085f * 1.25f; val jy = H - H * 0.085f * 0.35f - H * 0.085f - H * 0.085f * 0.15f
        app.touchDown(1, jx, jy)
        for (k in 1..10) { app.touchMove(1, jx - k * 60f, jy - k * 30f); frame(app, img) }
        app.touchUp(1, jx - 600f, jy - 300f)
        frame(app, img)
        val layout = p.prefs["ctl_layout"] ?: ""
        println("layout = $layout")
        assertTrue(layout.contains("N0k2="), "jump button override saved")
        ImageIO.write(img, "png", File(out, "ui_controls.png"))

        // joystick style in a solo game: drag left on the left half -> Ion walks left (Spore is the partner AI)
        app.ctlStyle = 1
        val f = App::class.java.getDeclaredMethod("startLocal"); f.isAccessible = true; f.invoke(app)
        val b = App::class.java.getDeclaredMethod("beginLevel", Int::class.java); b.isAccessible = true; b.invoke(app, 0)
        app.touchDown(5, W * 0.6f, H * 0.5f); app.touchUp(5, W * 0.6f, H * 0.5f) // dismiss the hint
        repeat(5) { frame(app, img) }
        val sess = App::class.java.getDeclaredField("session").also { it.isAccessible = true }.get(app) as Session
        val x0 = sess.sim!!.px[ION]
        app.touchDown(2, W * 0.2f, H * 0.7f)
        app.touchMove(2, W * 0.2f - 200f, H * 0.7f)
        repeat(40) { frame(app, img) }
        val x1 = sess.sim!!.px[ION]
        ImageIO.write(img, "png", File(out, "ui_joystick.png"))
        // drag far to the right: the base follows, so reversing is instant
        app.touchMove(2, W * 0.2f + 300f, H * 0.7f)
        repeat(30) { frame(app, img) }
        val x2 = sess.sim!!.px[ION]
        ImageIO.write(img, "png", File(out, "ui_joystick2.png"))
        app.touchUp(2, 0f, 0f)
        repeat(20) { frame(app, img) }
        ImageIO.write(img, "png", File(out, "ui_joystick_hidden.png"))
        println("joystick moved Ion from $x0 to $x1, then right to $x2")
        assertTrue(x2 > x1 + 0.5f, "reversing direction works")
        assertTrue(x1 < x0 - 0.3f, "Ion walked left with the joystick")
        assertEquals(SPORE, sess.bot?.hero, "the partner AI plays Spore")
        // the right half is no second joystick any more: a finger there does not move Ion
        val x3 = sess.sim!!.px[ION]
        app.touchDown(3, W * 0.8f, H * 0.7f)
        app.touchMove(3, W * 0.8f - 200f, H * 0.7f)
        repeat(30) { frame(app, img) }
        app.touchUp(3, W * 0.8f - 200f, H * 0.7f)
        val x4 = sess.sim!!.px[ION]
        println("a drag on the right half moved Ion from $x3 to $x4")
        assertTrue(abs(x4 - x3) < 0.2f, "no stick on the right half")
    }
}
