package kt3

import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertTrue

/** Ion drops into its own plasma: splash sound, droplets and ripples; standing in it keeps lapping. */
class LiquidLifeTest {
    @Test
    fun splashAndSlosh() {
        val played = ArrayList<Int>()
        val p = object : Platform by FakePlatform() {
            override fun playSound(id: Int, volume: Float, pitch: Float, pan: Float) { played += id }
        }
        val app = App(p)
        App::class.java.getDeclaredMethod("startLocal").apply { isAccessible = true }.invoke(app)
        App::class.java.getDeclaredMethod("beginLevel", Int::class.java).apply { isAccessible = true }.invoke(app, 0)
        val sf = App::class.java.getDeclaredField("session").apply { isAccessible = true }
        val img = BufferedImage(2400, 1080, BufferedImage.TYPE_INT_ARGB)
        fun frame() { val g2 = img.createGraphics(); app.frame(AwtGfx(g2, 2400f, 1080f), 1f / 60f); g2.dispose() }
        repeat(5) { frame() }
        val sim = (sf.get(app) as Session).sim!!
        // find the plasma pool and drop Ion into it from above
        var px = -1; var py = -1
        for (y in 0 until sim.level.rows) for (x in 0 until sim.level.cols) if (px < 0 && sim.level.tile(x, y) == T.PLASMA) { px = x; py = y }
        assertTrue(px >= 0)
        sim.px[0] = px + 0.15f; sim.py[0] = py - 1.2f; sim.pvy[0] = 6f
        repeat(14) { frame() }
        val out = File(System.getProperty("kt3.out") ?: "build/shots").apply { mkdirs() }
        ImageIO.write(img, "png", File(out, "liquid_splash.png"))
        repeat(120) { frame() }
        ImageIO.write(img, "png", File(out, "liquid_stand.png"))
        assertTrue(Sfx.SPLASH in played, "no splash sound")
        assertTrue(Sfx.SLOSH in played, "no slosh while standing in the liquid")
    }
}
