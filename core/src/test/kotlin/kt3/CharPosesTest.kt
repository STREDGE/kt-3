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
        val cols = 7; val cw = 260; val rh = 330; val rows = 2 * Skins.COUNT
        val img = BufferedImage(cols * cw, rows * rh, BufferedImage.TYPE_INT_ARGB)
        val g2 = img.createGraphics(); val g = AwtGfx(g2, img.width.toFloat(), img.height.toFloat())
        val r = Renderer()
        r.drawBackground(g, Pal.THEMES[0], 0, 1f)
        val pose = FloatArray(CharArt.POSE)
        for (who in 0..1) for (sk in 0 until Skins.COUNT) {
            val row = who * Skins.COUNT + sk
            val rig = CharArt.rig(who, sk)
            fun P(vx: Float, walk: Float, gr: Boolean, vy: Float, push: Boolean) =
                if (rig.creature) CharArt.creaturePose(pose, vx, walk, gr, vy, push, 1f, 0) else CharArt.pose(pose, vx, walk, gr, vy, push, 1f, 0, rig.style)
            for (c in 0 until cols) {
                when (c) {
                    0 -> P(0f, 0f, true, 0f, false)
                    1, 2, 3 -> P(Phys.RUN, (c - 1) * 1.05f, true, 0f, false)
                    4 -> P(2f, 0f, false, -8f, false)
                    5 -> P(2f, 0f, false, 8f, false)
                    else -> P(1.5f, 1f, true, 0f, true)
                }
                if (!rig.creature && c != 4 && c != 5) CharArt.plant(pose)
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
