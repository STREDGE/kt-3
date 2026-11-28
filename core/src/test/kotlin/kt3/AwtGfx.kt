package kt3

import java.awt.AlphaComposite
import java.awt.BasicStroke
import java.awt.Color
import java.awt.Font
import java.awt.Graphics2D
import java.awt.LinearGradientPaint
import java.awt.MultipleGradientPaint
import java.awt.Paint
import java.awt.RadialGradientPaint
import java.awt.RenderingHints
import java.awt.geom.AffineTransform
import java.awt.geom.Ellipse2D
import java.awt.geom.Line2D
import java.awt.geom.Path2D
import java.awt.geom.Point2D
import java.awt.geom.Rectangle2D
import java.awt.geom.RoundRectangle2D
import java.awt.image.BufferedImage

class AwtImage(val img: BufferedImage) : GImage {
    override val w get() = img.width
    override val h get() = img.height
}

class AwtGfx(private val g: Graphics2D, override val width: Float, override val height: Float) : Gfx {
    private val stack = ArrayList<Pair<AffineTransform, java.awt.Shape?>>()
    val depth get() = stack.size

    init {
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON)
        g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY)
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR)
    }

    private fun color(c: Int) = Color(c, true)

    private fun paint(f: Fill): Paint = when (f.kind) {
        Fill.LINEAR -> if (f.x0 == f.x1 && f.y0 == f.y1) color(f.c0) else
            LinearGradientPaint(Point2D.Float(f.x0, f.y0), Point2D.Float(f.x1, f.y1), floatArrayOf(0f, 1f), arrayOf(color(f.c0), color(f.c1)), MultipleGradientPaint.CycleMethod.NO_CYCLE)
        Fill.RADIAL -> if (f.x1 <= 0f) color(f.c0) else RadialGradientPaint(Point2D.Float(f.x0, f.y0), f.x1, floatArrayOf(0f, 1f), arrayOf(color(f.c0), color(f.c1)))
        else -> color(f.c0)
    }

    override fun save() { stack.add(Pair(g.transform, g.clip)) }
    override fun restore() { val (t, c) = stack.removeAt(stack.size - 1); g.transform = t; g.clip = c }
    override fun translate(x: Float, y: Float) = g.translate(x.toDouble(), y.toDouble())
    override fun scale(sx: Float, sy: Float) = g.scale(sx.toDouble(), sy.toDouble())
    override fun rotate(rad: Float) = g.rotate(rad.toDouble())
    override fun clipRect(x: Float, y: Float, w: Float, h: Float) = g.clip(Rectangle2D.Float(x, y, w, h))

    override fun fillRect(x: Float, y: Float, w: Float, h: Float, f: Fill) { g.paint = paint(f); g.fill(Rectangle2D.Float(x, y, w, h)) }
    override fun fillRoundRect(x: Float, y: Float, w: Float, h: Float, r: Float, f: Fill) { g.paint = paint(f); g.fill(RoundRectangle2D.Float(x, y, w, h, r * 2, r * 2)) }
    override fun fillOval(x: Float, y: Float, w: Float, h: Float, f: Fill) { g.paint = paint(f); g.fill(Ellipse2D.Float(x, y, w, h)) }
    override fun fillPoly(xs: FloatArray, ys: FloatArray, n: Int, f: Fill) { g.paint = paint(f); g.fill(path(xs, ys, n, true)) }

    private fun path(xs: FloatArray, ys: FloatArray, n: Int, closed: Boolean): Path2D.Float {
        val p = Path2D.Float()
        p.moveTo(xs[0], ys[0])
        for (i in 1 until n) p.lineTo(xs[i], ys[i])
        if (closed) p.closePath()
        return p
    }

    private fun stroke(w: Float) { g.stroke = BasicStroke(w, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND) }
    override fun line(x0: Float, y0: Float, x1: Float, y1: Float, width: Float, color: Int) { stroke(width); g.paint = color(color); g.draw(Line2D.Float(x0, y0, x1, y1)) }
    override fun strokeRoundRect(x: Float, y: Float, w: Float, h: Float, r: Float, width: Float, color: Int) { stroke(width); g.paint = color(color); g.draw(RoundRectangle2D.Float(x, y, w, h, r * 2, r * 2)) }
    override fun strokeOval(x: Float, y: Float, w: Float, h: Float, width: Float, color: Int) { stroke(width); g.paint = color(color); g.draw(Ellipse2D.Float(x, y, w, h)) }
    override fun strokePoly(xs: FloatArray, ys: FloatArray, n: Int, closed: Boolean, width: Float, color: Int) { stroke(width); g.paint = color(color); g.draw(path(xs, ys, n, closed)) }

    private fun font(size: Float, bold: Boolean) = Font(Font.SANS_SERIF, if (bold) Font.BOLD else Font.PLAIN, 12).deriveFont(size)
    override fun text(s: String, x: Float, y: Float, size: Float, color: Int, align: Int, bold: Boolean) {
        g.font = font(size, bold); g.paint = color(color)
        val w = g.fontMetrics.stringWidth(s).toFloat().let { g.font.getStringBounds(s, g.fontRenderContext).width.toFloat() }
        val dx = when (align) { 1 -> -w / 2; 2 -> -w; else -> 0f }
        g.drawString(s, x + dx, y)
    }
    override fun textWidth(s: String, size: Float, bold: Boolean): Float = font(size, bold).getStringBounds(s, g.fontRenderContext).width.toFloat()

    override fun createImage(w: Int, h: Int): GImage = AwtImage(BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB))
    override fun imageFromPixels(w: Int, h: Int, argb: IntArray): GImage = AwtImage(BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB).also { it.setRGB(0, 0, w, h, argb, 0, w) })
    override fun updateImage(img: GImage, argb: IntArray) { val i = (img as AwtImage).img; i.setRGB(0, 0, i.width, i.height, argb, 0, i.width) }
    override fun imageGfx(img: GImage): Gfx { val i = (img as AwtImage).img; return AwtGfx(i.createGraphics(), i.width.toFloat(), i.height.toFloat()) }
    override fun drawImage(img: GImage, x: Float, y: Float, w: Float, h: Float, alpha: Float) {
        val i = (img as AwtImage).img
        val old = g.composite
        if (alpha < 1f) g.composite = AlphaComposite.getInstance(AlphaComposite.SRC_OVER, alpha)
        val t = AffineTransform(g.transform)
        g.translate(x.toDouble(), y.toDouble()); g.scale((w / i.width).toDouble(), (h / i.height).toDouble())
        g.drawImage(i, 0, 0, null)
        g.transform = t
        g.composite = old
    }

    /** Additive blending like the phone's: colour times alpha added onto what is there. */
    override fun setAdditive(on: Boolean) { g.composite = if (on) AddComposite else AlphaComposite.SrcOver }

    private object AddComposite : java.awt.Composite {
        override fun createContext(srcCM: java.awt.image.ColorModel, dstCM: java.awt.image.ColorModel, hints: RenderingHints) = object : java.awt.CompositeContext {
            override fun dispose() {}
            override fun compose(src: java.awt.image.Raster, dstIn: java.awt.image.Raster, dstOut: java.awt.image.WritableRaster) {
                val w = minOf(src.width, dstIn.width); val h = minOf(src.height, dstIn.height)
                var so: Any? = null; var dob: Any? = null
                for (y in 0 until h) for (x in 0 until w) {
                    so = src.getDataElements(x + src.minX, y + src.minY, so); val s = srcCM.getRGB(so)
                    val a = (s ushr 24) and 255
                    if (a == 0) { dob = dstIn.getDataElements(x + dstIn.minX, y + dstIn.minY, dob); dstOut.setDataElements(x + dstOut.minX, y + dstOut.minY, dob); continue }
                    dob = dstIn.getDataElements(x + dstIn.minX, y + dstIn.minY, dob); val d = dstCM.getRGB(dob)
                    fun ch(sh: Int) = minOf(255, ((d shr sh) and 255) + ((s shr sh) and 255) * a / 255)
                    val da = maxOf((d ushr 24) and 255, a)
                    val out = (da shl 24) or (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
                    dstOut.setDataElements(x + dstOut.minX, y + dstOut.minY, dstCM.getDataElements(out, null))
                }
            }
        }
    }

    override fun darkness(x: Float, y: Float, w: Float, h: Float, color: Int, lights: FloatArray, n: Int) =
        darkness(x, y, w, h, color, lights, n, arrayOfNulls(0), IntArray(0))

    override fun darkness(x: Float, y: Float, w: Float, h: Float, color: Int, lights: FloatArray, n: Int, shapes: Array<FloatArray?>, shapeN: IntArray) {
        val t = g.transform
        val sx = t.scaleX.toFloat()
        val iw = (w * sx).toInt().coerceAtLeast(1); val ih = (h * sx).toInt().coerceAtLeast(1)
        val img = BufferedImage(iw, ih, BufferedImage.TYPE_INT_ARGB)
        val ig = img.createGraphics()
        ig.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
        ig.color = Color(color, true)
        ig.fillRect(0, 0, iw, ih)
        ig.composite = AlphaComposite.getInstance(AlphaComposite.DST_OUT)
        for (i in 0 until n) {
            val cx = (lights[i * 3] - x) * sx; val cy = (lights[i * 3 + 1] - y) * sx; val r = lights[i * 3 + 2] * sx
            ig.paint = RadialGradientPaint(Point2D.Float(cx, cy), r, floatArrayOf(0f, 0.55f, 1f), arrayOf(Color(0, 0, 0, 255), Color(0, 0, 0, 200), Color(0, 0, 0, 0)))
            val poly = if (i < shapes.size) shapes[i] else null
            if (poly != null && shapeN[i] >= 3) {
                val p = Path2D.Float()
                p.moveTo((poly[0] - x) * sx, (poly[1] - y) * sx)
                for (q in 1 until shapeN[i]) p.lineTo((poly[q * 2] - x) * sx, (poly[q * 2 + 1] - y) * sx)
                p.closePath(); ig.fill(p)
            } else ig.fill(Ellipse2D.Float(cx - r, cy - r, r * 2, r * 2))
        }
        ig.dispose()
        drawImage(AwtImage(img), x, y, w, h)
    }
}
