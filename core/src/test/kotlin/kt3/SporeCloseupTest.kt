package kt3

import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import kotlin.test.Test

/** Large close-up of the mushroom girl (idle, run, jump) for reviewing details. */
class SporeCloseupTest {
    @Test
    fun closeup() {
        val out = File(System.getProperty("kt3.out") ?: "build/shots").apply { mkdirs() }
        val img = BufferedImage(1500, 820, BufferedImage.TYPE_INT_ARGB)
        val g2 = img.createGraphics(); val g = AwtGfx(g2, 1500f, 820f)
        val r = Renderer()
        r.drawBackground(g, Pal.THEMES[1], 1, 1f)
        val pose = FloatArray(CharArt.POSE)
        val style = CharArt.rig(SPORE, 0).style
        for (c in 0 until 3) {
            when (c) {
                0 -> CharArt.pose(pose, 0f, 0f, true, 0f, false, 1f, 0, style)
                1 -> CharArt.pose(pose, Phys.RUN, 2.1f, true, 0f, false, 1f, 0, style)
                else -> CharArt.pose(pose, 2f, 0f, false, -8f, false, 1f, 0, style)
            }
            g.save(); g.translate(250f + c * 500f, 790f); g.scale(660f, 660f)
            r.drawCharacter(g, SPORE, 0f, 0f, 1f, 1f, 1, 0f, 0f, 1.3f, 0, 0, pose)
            g.restore()
        }
        g2.dispose()
        ImageIO.write(img, "png", File(out, "spore_closeup.png"))
    }
}
