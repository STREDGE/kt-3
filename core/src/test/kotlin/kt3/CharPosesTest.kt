package kt3

import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals

/** Close-up sheet of every character in idle, run, jump, fall and push poses. */
class CharPosesTest {
    @Test
    fun poses() {
        val out = File(System.getProperty("kt3.out") ?: "build/shots").apply { mkdirs() }
        val cols = 7; val cw = 260; val rh = 330
        val img = BufferedImage(cols * cw, 6 * rh, BufferedImage.TYPE_INT_ARGB)
        val g2 = img.createGraphics(); val g = AwtGfx(g2, img.width.toFloat(), img.height.toFloat())
        val r = Renderer()
        r.drawBackground(g, Pal.THEMES[0], 0, 1f)
        val pose = FloatArray(CharArt.POSE)
        for (who in 0..1) for (sk in 0 until Skins.COUNT) {
            val row = who * 3 + sk
            for (c in 0 until cols) {
                when (c) {
                    0 -> CharArt.pose(pose, 0f, 0f, true, 0f, false, 1f, 0, CharArt.rig(who, sk).style)
                    1, 2, 3 -> CharArt.pose(pose, Phys.RUN, (c - 1) * 1.05f, true, 0f, false, 1f, 0)
                    4 -> CharArt.pose(pose, 2f, 0f, false, -8f, false, 1f, 0)
                    5 -> CharArt.pose(pose, 2f, 0f, false, 8f, false, 1f, 0)
                    else -> CharArt.pose(pose, 1.5f, 1f, true, 0f, true, 1f, 0)
                }
                g.save(); g.translate(cw * (c + 0.5f), rh * (row + 0.9f)); g.scale(280f, 280f)
                r.drawCharacter(g, who, 0f, 0f, 1f, 1f, 1, 0f, 0f, 1.3f, 0, sk, pose)
                g.restore()
            }
        }
        assertEquals(0, g.depth)
        g2.dispose()
        ImageIO.write(img, "png", File(out, "char_poses.png"))
    }
}
