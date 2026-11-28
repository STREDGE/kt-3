package kt3

import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import kotlin.test.Test

class SkinShotsTest {
    @Test
    fun skins() {
        val out = File(System.getProperty("kt3.out") ?: "build/shots").apply { mkdirs() }
        val p = FakePlatform()
        p.prefs["skin0"] = "2"; p.prefs["skin1"] = "1"
        val app = App(p)
        val f = App::class.java.getDeclaredMethod("startLocal"); f.isAccessible = true; f.invoke(app)
        app.screen = App.Screen.CHARS
        val img = BufferedImage(2400, 1080, BufferedImage.TYPE_INT_ARGB)
        repeat(3) { val g2 = img.createGraphics(); app.frame(AwtGfx(g2, 2400f, 1080f), 1f / 60f); g2.dispose() }
        ImageIO.write(img, "png", File(out, "ui_chars.png"))
        // lineup of all six looks
        val r = Renderer()
        val lineup = BufferedImage(2400, 520, BufferedImage.TYPE_INT_ARGB)
        val g2 = lineup.createGraphics(); val g = AwtGfx(g2, 2400f, 520f)
        r.drawBackground(g, Pal.THEMES[0], 0, 1f)
        for (who in 0..1) for (sk in 0 until Skins.COUNT) {
            val i = who * Skins.COUNT + sk
            g.save(); g.translate(150f + i * 300f, 400f); g.scale(260f, 260f)
            r.drawCharacter(g, who, 0f, 0.5f, 1f, 1f, 1, 0f, 0f, 1.3f, i, sk)
            g.restore()
            g.text(Skins.name(who, sk), 150f + i * 300f, 480f, 36f, Col.WHITE, 1, true)
        }
        g2.dispose()
        ImageIO.write(lineup, "png", File(out, "skins.png"))
    }
}
