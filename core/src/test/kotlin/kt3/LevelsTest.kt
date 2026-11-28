package kt3

import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class LevelsTest {
    @Test
    fun allLevelsParse() {
        val all = Levels.all
        assertEquals(60, all.size)
        assertTrue(all.drop(30).all { it.rope && it.chapter == 1 && it.tether > 0f }, "chapter 2 is chained")
        for (l in all) {
            // exits need an empty cell above and ground below
            for (e in l.exits) {
                val cx = e.x.toInt(); val cy = e.y.toInt() + 1
                assertTrue(l.tile(cx, cy + 1) != T.EMPTY, "${l.index + 1} ${l.name}: exit has no floor")
                assertEquals(T.EMPTY, l.tile(cx, cy - 1), "${l.index + 1} ${l.name}: exit top blocked")
            }
            for (o in l.objs) if (o.ch >= 0) assertTrue(o.ch < 16)
            // every channel that is listened to has a source and vice versa
            val sources = (l.plates + l.levers + l.buttons + l.receivers).map { it.ch }.toSet()
            val sinks = (l.doors + l.platforms + l.fans + l.lasers).filter { it.ch >= 0 }.map { it.ch }.toSet()
            assertTrue(sinks.all { it in sources }, "${l.index + 1} ${l.name}: sink without source ${sinks - sources}")
            assertTrue(sources.all { it in sinks }, "${l.index + 1} ${l.name}: source without sink ${sources - sinks}")
            for (t in l.teleports) assertEquals(2, l.teleports.count { it.pair == t.pair }, "${l.index + 1}: teleport pair")
            // a short simulation must not crash and state must round-trip
            val sim = Sim(l)
            repeat(120) { sim.step(In.RIGHT, In.LEFT or In.JUMP) }
            val bytes = sim.save()
            val sim2 = Sim(l); sim2.load(bytes)
            assertTrue(bytes.contentEquals(sim2.save()), "${l.index + 1}: state round-trip")
        }
    }

    @Test
    fun screenshots() {
        val out = File(System.getProperty("kt3.out") ?: "build/shots").apply { mkdirs() }
        val r = Renderer()
        for (l in Levels.all) {
            val img = BufferedImage(1280, 720, BufferedImage.TYPE_INT_ARGB)
            val g2 = img.createGraphics()
            val g = AwtGfx(g2, 1280f, 720f)
            r.layout(g)
            val sim = Sim(l)
            repeat(30) { sim.step(0, 0) }
            r.drawBackground(g, Pal.THEMES[l.world], l.world, 1f)
            r.drawWorld(g, sim, 1f, -1, 1 / 60f)
            assertEquals(0, g.depth, "${l.index + 1}: unbalanced save/restore in drawWorld")
            // grid labels to help reviewing
            r.beginWorld(g)
            for (x in 0 until Level.W step 2) g.text("$x", x + 0.5f, 0.7f, 0.45f, Col.alpha(Col.WHITE, 0.55f), 1)
            for (y in 0 until Level.H step 2) g.text("$y", 0.5f, y + 0.7f, 0.45f, Col.alpha(Col.WHITE, 0.55f), 1)
            r.endWorld(g)
            g.text("${l.index + 1}. ${l.name}", 20f, 30f, 22f, Col.WHITE, 0, true)
            g2.dispose()
            ImageIO.write(img, "png", File(out, "level_%02d.png".format(l.index + 1)))
            if (l.dark) {
                r.noDark = true
                val img2 = BufferedImage(1280, 720, BufferedImage.TYPE_INT_ARGB)
                val g3 = img2.createGraphics(); val gg = AwtGfx(g3, 1280f, 720f)
                r.drawBackground(gg, Pal.THEMES[l.world], l.world, 1f); r.drawWorld(gg, sim, 1f, -1, 1 / 60f)
                gg.text("${l.index + 1}. ${l.name} (без тьмы)", 20f, 30f, 22f, Col.WHITE, 0, true)
                g3.dispose(); r.noDark = false
                ImageIO.write(img2, "png", File(out, "level_%02d_lit.png".format(l.index + 1)))
            }
            r.resetVisuals()
        }
    }

    /** Whole-map overviews of the big scrolling levels, and one in-game frame with the camera. */
    @Test
    fun bigLevelShots() {
        val out = File(System.getProperty("kt3.out") ?: "build/shots").apply { mkdirs() }
        val only = System.getProperty("kt3.level")?.toIntOrNull()
        for (l in Levels.all.filter { it.big && (only == null || it.index + 1 == only) }) {
            val r = Renderer()
            val px = 24
            val img = BufferedImage(l.cols * px, l.rows * px, BufferedImage.TYPE_INT_ARGB)
            val g2 = img.createGraphics(); val g = AwtGfx(g2, img.width.toFloat(), img.height.toFloat())
            r.layout(g, 0f, l.cols, l.rows)
            val sim = Sim(l)
            repeat(100) { sim.step(0, 0) }
            r.drawBackground(g, Pal.THEMES[l.world], l.world, 1f)
            r.drawWorld(g, sim, 1f, -1, 1 / 60f)
            assertEquals(0, g.depth)
            r.beginWorld(g)
            for (x in 0 until l.cols step 4) g.text("$x", x + 0.5f, 0.7f, 0.5f, Col.alpha(Col.WHITE, 0.7f), 1)
            for (y in 0 until l.rows step 2) g.text("$y", 0.5f, y + 0.7f, 0.5f, Col.alpha(Col.WHITE, 0.7f), 1)
            r.endWorld(g)
            g.text("${l.index + 1}. ${l.name}  ${l.cols}x${l.rows}", 20f, 30f, 26f, Col.WHITE, 0, true)
            g2.dispose()
            ImageIO.write(img, "png", File(out, "big_%02d.png".format(l.index + 1)))
            // a normal game frame: the camera follows the pair
            val r2 = Renderer()
            val img2 = BufferedImage(1280, 720, BufferedImage.TYPE_INT_ARGB)
            val g3 = img2.createGraphics(); val gg = AwtGfx(g3, 1280f, 720f)
            r2.layout(gg)
            r2.drawBackground(gg, Pal.THEMES[l.world], l.world, 1f); r2.drawWorld(gg, sim, 1f, -1, 1 / 60f)
            g3.dispose()
            ImageIO.write(img2, "png", File(out, "big_%02d_cam.png".format(l.index + 1)))
        }
    }
}
