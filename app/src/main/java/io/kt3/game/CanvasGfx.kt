package io.kt3.game

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import kt3.Fill
import kt3.GImage
import kt3.Gfx

class BitmapImage(val bmp: Bitmap) : GImage {
    override val w get() = bmp.width
    override val h get() = bmp.height
}

/** [Gfx] on top of android.graphics.Canvas. */
class CanvasGfx(var canvas: Canvas, override var width: Float, override var height: Float) : Gfx {
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
    }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG)
    private val imgPaint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val path = Path()
    private val rect = RectF()
    private val src = Rect()
    private val add = PorterDuffXfermode(PorterDuff.Mode.ADD)
    private val regular = Typeface.create(Typeface.DEFAULT, Typeface.NORMAL)
    private val bold = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    private var additive = false

    // darkness buffer
    private var darkBmp: Bitmap? = null
    private var darkCanvas: Canvas? = null
    private val darkPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_OUT) }
    private val mtx = FloatArray(9)
    private val matrix = android.graphics.Matrix()

    private fun apply(p: Paint, f: Fill) {
        when (f.kind) {
            Fill.LINEAR -> {
                if (f.x0 == f.x1 && f.y0 == f.y1) { p.shader = null; p.color = f.c0 }
                else { p.shader = LinearGradient(f.x0, f.y0, f.x1, f.y1, f.c0, f.c1, Shader.TileMode.CLAMP); p.color = -1 }
            }
            Fill.RADIAL -> {
                if (f.x1 <= 0f) { p.shader = null; p.color = f.c0 }
                else { p.shader = RadialGradient(f.x0, f.y0, f.x1, f.c0, f.c1, Shader.TileMode.CLAMP); p.color = -1 }
            }
            else -> { p.shader = null; p.color = f.c0 }
        }
        p.xfermode = if (additive) add else null
    }

    override fun save() { canvas.save() }
    override fun restore() { canvas.restore() }
    override fun translate(x: Float, y: Float) = canvas.translate(x, y)
    override fun scale(sx: Float, sy: Float) = canvas.scale(sx, sy)
    override fun rotate(rad: Float) = canvas.rotate(Math.toDegrees(rad.toDouble()).toFloat())
    override fun clipRect(x: Float, y: Float, w: Float, h: Float) { canvas.clipRect(x, y, x + w, y + h) }

    override fun fillRect(x: Float, y: Float, w: Float, h: Float, f: Fill) { apply(fill, f); canvas.drawRect(x, y, x + w, y + h, fill) }
    override fun fillRoundRect(x: Float, y: Float, w: Float, h: Float, r: Float, f: Fill) {
        apply(fill, f); rect.set(x, y, x + w, y + h); canvas.drawRoundRect(rect, r, r, fill)
    }
    override fun fillOval(x: Float, y: Float, w: Float, h: Float, f: Fill) { apply(fill, f); rect.set(x, y, x + w, y + h); canvas.drawOval(rect, fill) }
    override fun fillPoly(xs: FloatArray, ys: FloatArray, n: Int, f: Fill) {
        apply(fill, f); poly(xs, ys, n, true); canvas.drawPath(path, fill)
    }

    private fun poly(xs: FloatArray, ys: FloatArray, n: Int, closed: Boolean) {
        path.rewind()
        path.moveTo(xs[0], ys[0])
        for (i in 1 until n) path.lineTo(xs[i], ys[i])
        if (closed) path.close()
    }

    private fun stroke(width: Float, color: Int) {
        stroke.strokeWidth = width; stroke.color = color; stroke.shader = null
        stroke.xfermode = if (additive) add else null
    }
    override fun line(x0: Float, y0: Float, x1: Float, y1: Float, width: Float, color: Int) { stroke(width, color); canvas.drawLine(x0, y0, x1, y1, stroke) }
    override fun strokeRoundRect(x: Float, y: Float, w: Float, h: Float, r: Float, width: Float, color: Int) {
        stroke(width, color); rect.set(x, y, x + w, y + h); canvas.drawRoundRect(rect, r, r, stroke)
    }
    override fun strokeOval(x: Float, y: Float, w: Float, h: Float, width: Float, color: Int) { stroke(width, color); rect.set(x, y, x + w, y + h); canvas.drawOval(rect, stroke) }
    override fun strokePoly(xs: FloatArray, ys: FloatArray, n: Int, closed: Boolean, width: Float, color: Int) {
        stroke(width, color); poly(xs, ys, n, closed); canvas.drawPath(path, stroke)
    }

    override fun text(s: String, x: Float, y: Float, size: Float, color: Int, align: Int, bold: Boolean) {
        text.textSize = size; text.color = color; text.typeface = if (bold) this.bold else regular
        text.textAlign = when (align) { 1 -> Paint.Align.CENTER; 2 -> Paint.Align.RIGHT; else -> Paint.Align.LEFT }
        canvas.drawText(s, x, y, text)
    }
    override fun textWidth(s: String, size: Float, bold: Boolean): Float {
        text.textSize = size; text.typeface = if (bold) this.bold else regular
        return text.measureText(s)
    }

    override fun createImage(w: Int, h: Int): GImage = BitmapImage(Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888))
    override fun imageFromPixels(w: Int, h: Int, argb: IntArray): GImage = BitmapImage(Bitmap.createBitmap(argb, w, h, Bitmap.Config.ARGB_8888).apply { setHasMipMap(true) })
    override fun updateImage(img: GImage, argb: IntArray) { val b = (img as BitmapImage).bmp; b.setPixels(argb, 0, b.width, 0, 0, b.width, b.height) }
    override fun imageGfx(img: GImage): Gfx { val b = (img as BitmapImage).bmp; return CanvasGfx(Canvas(b), b.width.toFloat(), b.height.toFloat()) }
    override fun drawImage(img: GImage, x: Float, y: Float, w: Float, h: Float, alpha: Float) {
        val b = (img as BitmapImage).bmp
        imgPaint.alpha = (alpha * 255).toInt().coerceIn(0, 255)
        src.set(0, 0, b.width, b.height); rect.set(x, y, x + w, y + h)
        canvas.drawBitmap(b, src, rect, imgPaint)
    }

    override fun setAdditive(on: Boolean) { additive = on }

    override fun darkness(x: Float, y: Float, w: Float, h: Float, color: Int, lights: FloatArray, n: Int) =
        darkness(x, y, w, h, color, lights, n, noShapes, noN)

    private val noShapes = arrayOfNulls<FloatArray>(0); private val noN = IntArray(0)
    private val shapePath = Path()

    override fun darkness(x: Float, y: Float, w: Float, h: Float, color: Int, lights: FloatArray, n: Int, shapes: Array<FloatArray?>, shapeN: IntArray) {
        // render the shadow mask at quarter resolution, then stretch it (soft edges for free)
        canvas.getMatrix(matrix); matrix.getValues(mtx)
        val sx = mtx[0] / 4f
        val bw = (w * sx).toInt().coerceIn(1, 1024); val bh = (h * sx).toInt().coerceIn(1, 1024)
        var b = darkBmp
        if (b == null || b.width != bw || b.height != bh) {
            b?.recycle()
            b = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888)
            darkBmp = b; darkCanvas = Canvas(b)
        }
        val c = darkCanvas!!
        c.drawColor(color, PorterDuff.Mode.SRC)
        val k = bw / w
        for (i in 0 until n) {
            val cx = (lights[i * 3] - x) * k; val cy = (lights[i * 3 + 1] - y) * k; val r = lights[i * 3 + 2] * k
            darkPaint.shader = RadialGradient(cx, cy, r, intArrayOf(0xFF000000.toInt(), 0xC8000000.toInt(), 0x00000000), floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP)
            val poly = if (i < shapes.size) shapes[i] else null
            if (poly != null && shapeN[i] >= 3) {
                // the light only reaches what it can see: rock casts a shadow
                shapePath.rewind()
                shapePath.moveTo((poly[0] - x) * k, (poly[1] - y) * k)
                for (q in 1 until shapeN[i]) shapePath.lineTo((poly[q * 2] - x) * k, (poly[q * 2 + 1] - y) * k)
                shapePath.close()
                c.drawPath(shapePath, darkPaint)
            } else c.drawCircle(cx, cy, r, darkPaint)
        }
        src.set(0, 0, bw, bh); rect.set(x, y, x + w, y + h)
        imgPaint.alpha = 255
        canvas.drawBitmap(b, src, rect, imgPaint)
    }
}
