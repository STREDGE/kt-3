package kt3

import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.test.Test

/**
 * CPU reference of the Android GPU pipeline (PostFx.kt): bright pass, blur,
 * screen-blend bloom, chromatic aberration, contrast-adaptive sharpening,
 * ACES tone curve, saturation, tint, vignette and grain. Used to preview and
 * tune the look on screenshots.
 */
object PostPreview {
    private fun smooth(e0: Float, e1: Float, x: Float): Float { val t = ((x - e0) / (e1 - e0)).coerceIn(0f, 1f); return t * t * (3 - 2 * t) }
    private fun filmic(v: Float): Float { val x = v.coerceIn(0f, 1f); val s = x * x * (3 - 2 * x); return max(x + (s - x) * 0.45f - 0.015f, 0f) * 1.015f }

    fun apply(src: BufferedImage, tint: Int, time: Float = 1f): BufferedImage {
        val w = src.width; val h = src.height
        val r = FloatArray(w * h); val g = FloatArray(w * h); val b = FloatArray(w * h)
        for (y in 0 until h) for (x in 0 until w) {
            val c = src.getRGB(x, y); val i = y * w + x
            r[i] = ((c shr 16) and 255) / 255f; g[i] = ((c shr 8) and 255) / 255f; b[i] = (c and 255) / 255f
        }
        // bright pass at quarter resolution, then blur (three box passes ≈ gaussian)
        val q = 4; val qw = w / q; val qh = h / q
        val br = FloatArray(qw * qh); val bg = FloatArray(qw * qh); val bb = FloatArray(qw * qh)
        for (y in 0 until qh) for (x in 0 until qw) {
            val i = (y * q) * w + x * q
            val l = max(r[i], max(g[i], b[i]))
            val k = smooth(0.68f, 0.95f, l) * 0.75f
            br[y * qw + x] = r[i] * k; bg[y * qw + x] = g[i] * k; bb[y * qw + x] = b[i] * k
        }
        val rad = max(1, (h * 0.022f / q).toInt())
        repeat(3) { boxBlur(br, qw, qh, rad); boxBlur(bg, qw, qh, rad); boxBlur(bb, qw, qh, rad) }
        // screen blend
        for (y in 0 until h) for (x in 0 until w) {
            val i = y * w + x; val j = min(qh - 1, y / q) * qw + min(qw - 1, x / q)
            r[i] = 1 - (1 - r[i]) * (1 - br[j]); g[i] = 1 - (1 - g[i]) * (1 - bg[j]); b[i] = 1 - (1 - b[i]) * (1 - bb[j])
        }
        val out = BufferedImage(w, h, BufferedImage.TYPE_INT_RGB)
        val tr = ((tint shr 16) and 255) / 255f; val tg = ((tint shr 8) and 255) / 255f; val tb = (tint and 255) / 255f
        fun at(a: FloatArray, x: Int, y: Int) = a[y.coerceIn(0, h - 1) * w + x.coerceIn(0, w - 1)]
        for (y in 0 until h) for (x in 0 until w) {
            val dx = x.toFloat() / w - 0.5f; val dy = y.toFloat() / h - 0.5f
            val r2 = dx * dx + dy * dy
            val cax = (dx * r2 * 7f * w / w).toInt(); val cay = (dy * r2 * 7f).toInt()
            val cs = floatArrayOf(at(r, x + cax, y + cay), at(g, x, y), at(b, x - cax, y - cay))
            val chans = arrayOf(r, g, b)
            for (k in 0..2) {
                val a = chans[k]
                val c = cs[k]
                val n = at(a, x, y - 1); val s = at(a, x, y + 1); val e = at(a, x + 1, y); val wv = at(a, x - 1, y)
                val mn = min(c, min(min(n, s), min(e, wv))); val mx = max(c, max(max(n, s), max(e, wv)))
                val amp = sqrt((min(mn, 1 - mx) / max(mx, 0.0001f)).coerceIn(0f, 1f))
                val wt = -amp * 0.14f
                cs[k] = (c + (n + s + e + wv) * wt) / (1 + 4 * wt)
                cs[k] = filmic(cs[k] * 1.05f)
            }
            val l = 0.2126f * cs[0] + 0.7152f * cs[1] + 0.0722f * cs[2]
            val tints = floatArrayOf(tr, tg, tb)
            val vig = 1f - smooth(0.18f, 0.75f, r2) * 0.5f
            val grain = (((sin((x * 12.9898f + y * 78.233f + time * 97f)) * 43758.5453f) % 1f + 1f) % 1f - 0.5f) * 0.03f
            var px = 0
            for (k in 0..2) {
                var v = l + (cs[k] - l) * 1.18f
                v *= 1f + (tints[k] - 1f) * 0.10f
                v = (v * vig + grain).coerceIn(0f, 1f)
                px = (px shl 8) or (v * 255).toInt()
            }
            out.setRGB(x, y, px)
        }
        return out
    }

    private fun boxBlur(a: FloatArray, w: Int, h: Int, r: Int) {
        val t = FloatArray(a.size)
        for (y in 0 until h) { var acc = 0f; for (x in -r..r) acc += a[y * w + x.coerceIn(0, w - 1)]
            for (x in 0 until w) { t[y * w + x] = acc / (2 * r + 1); acc += a[y * w + (x + r + 1).coerceIn(0, w - 1)] - a[y * w + (x - r).coerceIn(0, w - 1)] } }
        for (x in 0 until w) { var acc = 0f; for (y in -r..r) acc += t[y.coerceIn(0, h - 1) * w + x]
            for (y in 0 until h) { a[y * w + x] = acc / (2 * r + 1); acc += t[(y + r + 1).coerceIn(0, h - 1) * w + x] - t[(y - r).coerceIn(0, h - 1) * w + x] } }
    }
}

class PostPreviewTest {
    @Test
    fun preview() {
        val dir = File(System.getProperty("kt3.out") ?: "build/shots")
        val src = File(dir, "ui_game.png")
        if (!src.exists()) return
        val before = ImageIO.read(src)
        val rgb = BufferedImage(before.width, before.height, BufferedImage.TYPE_INT_RGB).also { it.createGraphics().drawImage(before, 0, 0, null) }
        val after = PostPreview.apply(rgb, Pal.THEMES[1].top)
        ImageIO.write(after, "png", File(dir, "ui_game_ultra.png"))
        // side-by-side crop: left half before, right half after
        val cmp = BufferedImage(rgb.width, rgb.height, BufferedImage.TYPE_INT_RGB)
        val g = cmp.createGraphics()
        g.drawImage(rgb, 0, 0, null)
        g.drawImage(after.getSubimage(rgb.width / 2, 0, rgb.width / 2, rgb.height), rgb.width / 2, 0, null)
        g.color = java.awt.Color.WHITE; g.fillRect(rgb.width / 2 - 2, 0, 4, rgb.height)
        g.font = java.awt.Font(java.awt.Font.SANS_SERIF, java.awt.Font.BOLD, 40)
        g.drawString("Высокая", 40, rgb.height - 40); g.drawString("Ультра (Связь-SR)", rgb.width / 2 + 40, rgb.height - 40)
        ImageIO.write(cmp, "png", File(dir, "ui_game_compare.png"))
    }
}
