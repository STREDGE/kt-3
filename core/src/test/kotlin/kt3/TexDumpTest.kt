package kt3

import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import kotlin.test.Test

class TexDumpTest {
    @Test
    fun dump() {
        if (System.getenv("TEXDUMP") == null) return
        val t0 = System.nanoTime()
        val l = MatTex.get(); val n = l.size
        println("textures: ${Lay.COUNT} layers of ${n}px in ${(System.nanoTime() - t0) / 1000000} ms")
        val img = BufferedImage(n * 6, n * 2 * ((Lay.COUNT + 5) / 6), BufferedImage.TYPE_INT_RGB)
        for (layer in 0 until Lay.COUNT) {
            val ox = (layer % 6) * n; val oy = (layer / 6) * n * 2
            for (y in 0 until n) for (x in 0 until n) {
                val i = ((layer * n + y) * n + x) * 4
                val r = l.albedo[i].toInt() and 255; val g = l.albedo[i + 1].toInt() and 255; val b = l.albedo[i + 2].toInt() and 255
                img.setRGB(ox + x, oy + y, (r shl 16) or (g shl 8) or b)
                val sr = l.surface[i].toInt() and 255; val sg = l.surface[i + 1].toInt() and 255; val sa = l.surface[i + 3].toInt() and 255
                img.setRGB(ox + x, oy + n + y, (sr shl 16) or (sg shl 8) or sa)
            }
        }
        ImageIO.write(img, "png", File(System.getProperty("kt3.out") ?: "build/shots", "3d/tex.png"))
    }

    /** Per-layer means of the procedural textures (the Blender materials are matched to them): TEXSTATS=<file>. */
    @Test
    fun stats() {
        val out = System.getenv("TEXSTATS") ?: return
        val l = MatTex.procedural(); val n = l.size
        val sb = StringBuilder("{")
        for (layer in 0 until Lay.COUNT) {
            var a = 0.0; var r = 0.0; var c = 0.0; var nx = 0.0
            for (i in 0 until n * n) {
                val k = (layer * n * n + i) * 4
                a += (l.albedo[k].toInt() and 255) / 255.0
                r += (l.surface[k + 2].toInt() and 255) / 255.0
                c += (l.surface[k + 3].toInt() and 255) / 255.0
                val x = (l.surface[k].toInt() and 255) / 127.5 - 1; val y = (l.surface[k + 1].toInt() and 255) / 127.5 - 1
                nx += Math.sqrt(x * x + y * y)
            }
            val m = (n * n).toDouble()
            if (layer > 0) sb.append(',')
            sb.append("\"$layer\":{\"alb\":%.5f,\"rough\":%.5f,\"cav\":%.5f,\"slope\":%.5f}".format(java.util.Locale.ROOT, a / m, r / m, c / m, nx / m))
        }
        File(out).writeText(sb.append("}").toString())
    }
}
