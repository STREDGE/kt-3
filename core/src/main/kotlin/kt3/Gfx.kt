package kt3

/** Fill style: solid colour or a gradient. Colours are ARGB ints. */
class Fill private constructor(
    val kind: Int,
    val c0: Int, val c1: Int,
    val x0: Float, val y0: Float, val x1: Float, val y1: Float,
) {
    companion object {
        const val SOLID = 0
        const val LINEAR = 1
        const val RADIAL = 2
        fun solid(c: Int) = Fill(SOLID, c, c, 0f, 0f, 0f, 0f)
        fun linear(x0: Float, y0: Float, c0: Int, x1: Float, y1: Float, c1: Int) = Fill(LINEAR, c0, c1, x0, y0, x1, y1)
        /** Radial gradient centred at (cx, cy) with radius r: c0 at centre, c1 at the rim. */
        fun radial(cx: Float, cy: Float, r: Float, c0: Int, c1: Int) = Fill(RADIAL, c0, c1, cx, cy, r, 0f)
    }
}

interface GImage {
    val w: Int
    val h: Int
}

/** Minimal 2D drawing API, implemented on Android (Canvas) and on the JVM (Java2D, for tests). */
interface Gfx {
    val width: Float
    val height: Float

    fun save()
    fun restore()
    fun translate(x: Float, y: Float)
    fun scale(sx: Float, sy: Float)
    fun rotate(rad: Float)
    fun clipRect(x: Float, y: Float, w: Float, h: Float)

    fun fillRect(x: Float, y: Float, w: Float, h: Float, f: Fill)
    fun fillRoundRect(x: Float, y: Float, w: Float, h: Float, r: Float, f: Fill)
    fun fillOval(x: Float, y: Float, w: Float, h: Float, f: Fill)
    fun fillPoly(xs: FloatArray, ys: FloatArray, n: Int, f: Fill)

    fun line(x0: Float, y0: Float, x1: Float, y1: Float, width: Float, color: Int)
    fun strokeRoundRect(x: Float, y: Float, w: Float, h: Float, r: Float, width: Float, color: Int)
    fun strokeOval(x: Float, y: Float, w: Float, h: Float, width: Float, color: Int)
    fun strokePoly(xs: FloatArray, ys: FloatArray, n: Int, closed: Boolean, width: Float, color: Int)

    /** Draws text. align: 0 = left, 1 = centre, 2 = right. y is the baseline. */
    fun text(s: String, x: Float, y: Float, size: Float, color: Int, align: Int = 0, bold: Boolean = false)
    fun textWidth(s: String, size: Float, bold: Boolean = false): Float

    fun createImage(w: Int, h: Int): GImage
    /** Image from ARGB pixels (not premultiplied), row-major. */
    fun imageFromPixels(w: Int, h: Int, argb: IntArray): GImage
    fun imageGfx(img: GImage): Gfx
    /** Replaces the pixels of an image made by [createImage] (per-frame procedural textures). */
    fun updateImage(img: GImage, argb: IntArray) {}
    fun drawImage(img: GImage, x: Float, y: Float, w: Float, h: Float, alpha: Float = 1f)

    /** Additive blending for glows (where supported). */
    fun setAdditive(on: Boolean)

    /**
     * Covers the rect with [color] except soft holes around the given lights.
     * lights: x, y, radius triples in current coordinates.
     */
    fun darkness(x: Float, y: Float, w: Float, h: Float, color: Int, lights: FloatArray, n: Int)

    /**
     * Like [darkness], but a light may carry a shape: its visibility polygon
     * (x, y interleaved, [shapeN] points) so rock casts real shadows.
     */
    fun darkness(x: Float, y: Float, w: Float, h: Float, color: Int, lights: FloatArray, n: Int, shapes: Array<FloatArray?>, shapeN: IntArray) =
        darkness(x, y, w, h, color, lights, n)
}

object Col {
    fun argb(a: Int, r: Int, g: Int, b: Int) = (a.coerceIn(0, 255) shl 24) or (r.coerceIn(0, 255) shl 16) or (g.coerceIn(0, 255) shl 8) or b.coerceIn(0, 255)
    fun rgb(hex: Int) = hex or (0xFF shl 24)
    fun a(c: Int) = (c ushr 24) and 255
    fun r(c: Int) = (c shr 16) and 255
    fun g(c: Int) = (c shr 8) and 255
    fun b(c: Int) = c and 255
    fun alpha(c: Int, a: Float) = (((Col.a(c) * a).toInt().coerceIn(0, 255)) shl 24) or (c and 0xFFFFFF)
    fun withA(c: Int, a: Int) = (a.coerceIn(0, 255) shl 24) or (c and 0xFFFFFF)
    fun mix(c0: Int, c1: Int, t: Float): Int {
        val u = t.coerceIn(0f, 1f)
        return argb(
            (a(c0) + (a(c1) - a(c0)) * u).toInt(),
            (r(c0) + (r(c1) - r(c0)) * u).toInt(),
            (g(c0) + (g(c1) - g(c0)) * u).toInt(),
            (b(c0) + (b(c1) - b(c0)) * u).toInt(),
        )
    }
    fun lighten(c: Int, t: Float) = mix(c, withA(0xFFFFFF, a(c)), t)
    fun darken(c: Int, t: Float) = mix(c, withA(0x000000, a(c)), t)

    const val WHITE = 0xFFFFFFFF.toInt()
    const val BLACK = 0xFF000000.toInt()
    const val CLEAR = 0
}
