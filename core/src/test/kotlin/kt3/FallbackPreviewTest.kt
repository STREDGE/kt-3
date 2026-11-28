package kt3

import kotlin.test.Test
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO

/** CPU replica of the Android 12 (no AGSL) colour-matrix post-processing path. */
class FallbackPreviewTest {
    private fun run(src: BufferedImage, k: Float, o: Float, radius: Int, sat: Float, ct: Float, co: Float): BufferedImage {
        val w = src.width; val h = src.height
        val ch = Array(3) { FloatArray(w * h) }
        for (y in 0 until h) for (x in 0 until w) {
            val p = src.getRGB(x, y)
            ch[0][y * w + x] = ((p shr 16) and 255).toFloat(); ch[1][y * w + x] = ((p shr 8) and 255).toFloat(); ch[2][y * w + x] = (p and 255).toFloat()
        }
        val br = Array(3) { c -> FloatArray(w * h) { i -> (ch[c][i] * k + o).coerceIn(0f, 255f) } }
        for (c in 0 until 3) repeat(3) { blur(br[c], w, h, radius / 2) }
        val out = BufferedImage(w, h, BufferedImage.TYPE_INT_RGB)
        for (i in 0 until w * h) {
            val v = FloatArray(3) { c -> val a = ch[c][i] / 255f; val b = br[c][i] / 255f; (1 - (1 - a) * (1 - b)) * 255f }
            val l = 0.2126f * v[0] + 0.7152f * v[1] + 0.0722f * v[2]
            val r = IntArray(3) { c -> ((l + (v[c] - l) * sat) * ct + co).toInt().coerceIn(0, 255) }
            out.setRGB(i % w, i / w, (r[0] shl 16) or (r[1] shl 8) or r[2])
        }
        return out
    }
    private fun blur(a: FloatArray, w: Int, h: Int, r: Int) {
        if (r < 1) return
        val t = a.copyOf()
        for (y in 0 until h) { var acc = 0f; for (x in -r..r) acc += t[y * w + x.coerceIn(0, w - 1)]
            for (x in 0 until w) { a[y * w + x] = acc / (2 * r + 1); acc += t[y * w + (x + r + 1).coerceIn(0, w - 1)] - t[y * w + (x - r).coerceIn(0, w - 1)] } }
        System.arraycopy(a, 0, t, 0, a.size)
        for (x in 0 until w) { var acc = 0f; for (y in -r..r) acc += t[y.coerceIn(0, h - 1) * w + x]
            for (y in 0 until h) { a[y * w + x] = acc / (2 * r + 1); acc += t[(y + r + 1).coerceIn(0, h - 1) * w + x] - t[(y - r).coerceIn(0, h - 1) * w + x] } }
    }

    @Test
    fun preview() {
        val dir = File(System.getProperty("kt3.out") ?: "build/shots")
        val f = File(dir, "level_21.png"); if (!f.exists()) return
        val img = ImageIO.read(f)
        val src = BufferedImage(img.width, img.height, BufferedImage.TYPE_INT_RGB).also { it.createGraphics().drawImage(img, 0, 0, null) }
        val rad = (src.height * 0.022f).toInt()
        val old = run(src, 2.4f, -175f, rad, 1.18f, 1.12f, -12f)
        val k = 2.2f
        val new = run(src, k, -0.62f * 255f * k, (src.height * 0.016f).toInt(), 1.1f, 1.05f, -5f)
        val cmp = BufferedImage(src.width, src.height * 2, BufferedImage.TYPE_INT_RGB)
        cmp.createGraphics().apply { drawImage(old, 0, 0, null); drawImage(new, 0, src.height, null)
            font = java.awt.Font(java.awt.Font.SANS_SERIF, java.awt.Font.BOLD, 36); color = java.awt.Color.WHITE
            drawString("Было (Android 12)", 30, 50); drawString("Стало", 30, src.height + 50) }
        ImageIO.write(cmp, "png", File(dir, "fallback_compare.png"))
    }
}
