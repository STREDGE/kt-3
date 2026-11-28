package kt3

import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import kotlin.test.Test

/** The six original creatures, large, idle and mid-run, for reviewing their look. */
class CreaturesCloseupTest {
    @Test
    fun closeup() {
        val out = File(System.getProperty("kt3.out") ?: "build/shots").apply { mkdirs() }
        val img = BufferedImage(1800, 1100, BufferedImage.TYPE_INT_ARGB)
        val g2 = img.createGraphics(); val g = AwtGfx(g2, 1800f, 1100f)
        val r = Renderer()
        r.drawBackground(g, Pal.THEMES[0], 0, 1f)
        val pose = FloatArray(CharArt.POSE)
        for (who in 0..1) for (sk in 0 until 3) {
            CharArt.creaturePose(pose, if (sk == 1) Phys.RUN * 0.6f else 0f, 0.7f, true, 0f, false, 1.3f, sk)
            g.save(); g.translate(300f + sk * 600f, 500f + who * 540f); g.scale(380f, 380f)
            r.drawCharacter(g, who, 0f, 0f, 1f, 1f, 1, 0f, 0f, 1.3f, sk, sk, pose)
            g.restore()
            g.text(Skins.name(who, sk), 300f + sk * 600f, 540f + who * 540f, 40f, Col.WHITE, 1, true)
        }
        g2.dispose()
        ImageIO.write(img, "png", File(out, "creatures.png"))
    }
}
