package kt3

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.min
import kotlin.math.sin

/**
 * 2D ray-traced light: for a point light, casts rays across the tile grid
 * (exact cell-by-cell traversal) and returns the visibility polygon — the
 * area the light can actually reach. Rock casts hard-edged shadows that the
 * quarter-resolution light map softens into penumbras. Rays reach a little
 * into the rock they hit, so lit faces of stone catch the light.
 */
class Shadows(val level: Level) {
    /** Tiles that block light: anything that looks like rock (illusions too — they look solid). */
    private val opaque = BooleanArray(level.cols * level.rows) { i ->
        when (level.tiles[i]) { T.SOLID, T.CONV_L, T.CONV_R, T.LOCK, T.FAKE, T.ICE -> true; else -> false }
    }

    private fun opaqueAt(cx: Int, cy: Int) = cx < 0 || cy < 0 || cx >= level.cols || cy >= level.rows || opaque[cy * level.cols + cx]

    /** Distance a ray travels from (x, y) along (dx, dy) before entering an opaque cell (capped at [max]). */
    fun cast(x: Float, y: Float, dx: Float, dy: Float, max: Float): Float {
        var cx = floor(x).toInt(); var cy = floor(y).toInt()
        if (opaqueAt(cx, cy)) return 0f
        val stepX = if (dx > 0f) 1 else -1; val stepY = if (dy > 0f) 1 else -1
        val tdx = if (dx != 0f) abs(1f / dx) else 1e9f; val tdy = if (dy != 0f) abs(1f / dy) else 1e9f
        var tmx = if (dx > 0f) (cx + 1 - x) * tdx else if (dx < 0f) (x - cx) * tdx else 1e9f
        var tmy = if (dy > 0f) (cy + 1 - y) * tdy else if (dy < 0f) (y - cy) * tdy else 1e9f
        while (true) {
            val t: Float
            if (tmx < tmy) { t = tmx; tmx += tdx; cx += stepX } else { t = tmy; tmy += tdy; cy += stepY }
            if (t >= max) return max
            if (opaqueAt(cx, cy)) return t
        }
    }

    /**
     * Fills [out] (x, y interleaved) with the visibility polygon of a light at (x, y) with radius [r];
     * returns the number of points. [bleed] is how far light reaches into the faces it hits.
     */
    fun polygon(x: Float, y: Float, r: Float, out: FloatArray, rays: Int = out.size / 2, bleed: Float = 0.3f): Int {
        val n = min(rays, out.size / 2)
        // a light inside rock (a gun in a wall, a lamp on a ceiling) starts just outside it
        for (k in 0 until n) {
            val a = k * 6.2831855f / n + 0.013f
            val dx = cos(a); val dy = sin(a)
            val d = cast(x, y, dx, dy, r)
            val e = if (d >= r) r else min(r, d + bleed)
            out[k * 2] = x + dx * e; out[k * 2 + 1] = y + dy * e
        }
        return n
    }

    /** A cone of light (a lantern beam) towards angle [a], [half] radians either side: origin first, then the lit arc. */
    fun cone(x: Float, y: Float, r: Float, a: Float, half: Float, out: FloatArray, rays: Int = out.size / 2 - 1, bleed: Float = 0.3f): Int {
        val n = min(rays, out.size / 2 - 1)
        out[0] = x; out[1] = y
        for (k in 0 until n) {
            val an = a - half + 2f * half * k / (n - 1)
            val dx = cos(an); val dy = sin(an)
            val d = cast(x, y, dx, dy, r)
            val e = if (d >= r) r else min(r, d + bleed)
            out[k * 2 + 2] = x + dx * e; out[k * 2 + 3] = y + dy * e
        }
        return n + 1
    }

    /** True when nothing opaque lies between the two points. */
    fun clear(x0: Float, y0: Float, x1: Float, y1: Float): Boolean {
        val dx = x1 - x0; val dy = y1 - y0
        val len = kotlin.math.sqrt(dx * dx + dy * dy)
        if (len < 1e-4f) return true
        return cast(x0, y0, dx / len, dy / len, len) >= len - 1e-3f
    }
}
