package kt3

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * A real brilliant cut: table, crown, girdle and pavilion facets as a 3D
 * polyhedron, rotated and rendered facet by facet. Back facets are drawn
 * first, dim and tinted (light bouncing inside the stone), then the front
 * facets with environment reflection, Fresnel, a key-light glint and
 * dispersion "fire" on a few facets. Frames are pre-rendered once.
 */
object GemArt {
    const val FRAMES = 24
    const val SIZE = 128

    private class Face(val v: IntArray, val kind: Int) // kind: 0 table, 1 crown, 2 girdle, 3 pavilion

    private val px = ArrayList<Float>(); private val py = ArrayList<Float>(); private val pz = ArrayList<Float>()
    private val faces = ArrayList<Face>()

    private fun vtx(x: Float, y: Float, z: Float): Int { px += x; py += y; pz += z; return px.size - 1 }

    init {
        val tau = (2 * PI).toFloat()
        // y grows downwards (screen convention): table on top, culet at the bottom
        val table = IntArray(8) { val a = it * tau / 8f; vtx(cos(a) * 0.54f, -0.36f, sin(a) * 0.54f) }
        val gt = IntArray(16) { val a = it * tau / 16f; vtx(cos(a), -0.06f, sin(a)) }
        val gb = IntArray(16) { val a = it * tau / 16f; vtx(cos(a), 0.02f, sin(a)) }
        val mains = IntArray(8) { val a = (it + 0.5f) * tau / 8f; vtx(cos(a) * 0.52f, 0.46f, sin(a) * 0.52f) }
        val culet = vtx(0f, 0.86f, 0f)
        faces += Face(table, 0)
        for (i in 0 until 8) {
            val t0 = table[i]; val t1 = table[(i + 1) % 8]
            val g0 = gt[2 * i]; val g1 = gt[2 * i + 1]; val g2 = gt[(2 * i + 2) % 16]
            faces += Face(intArrayOf(t0, t1, g1), 1)
            faces += Face(intArrayOf(t0, g1, g0), 1)
            faces += Face(intArrayOf(t1, g2, g1), 1)
        }
        for (k in 0 until 16) faces += Face(intArrayOf(gt[k], gt[(k + 1) % 16], gb[(k + 1) % 16], gb[k]), 2)
        for (j in 0 until 8) {
            val m0 = mains[j]; val m1 = mains[(j + 1) % 8]
            val b0 = gb[2 * j]; val b1 = gb[2 * j + 1]; val b2 = gb[(2 * j + 2) % 16]
            faces += Face(intArrayOf(b0, b1, m0), 3)
            faces += Face(intArrayOf(b1, b2, m0), 3)
            faces += Face(intArrayOf(m0, b2, m1), 3)
            faces += Face(intArrayOf(m0, m1, culet), 3)
        }
    }

    private val frames = HashMap<Int, Array<GImage>>()

    /** Rotation frames for a gem of the given colour (one 45° turn: the cut repeats every 45°). */
    fun frames(g: Gfx, color: Int): Array<GImage> = frames.getOrPut(color) { Array(FRAMES) { f -> render(g, color, f * (PI.toFloat() / 4f) / FRAMES, f) } }

    private fun hsv(h: Float, s: Float, v: Float): Int {
        val i = ((h % 1f + 1f) % 1f) * 6f; val k = i.toInt(); val f = i - k
        val p = v * (1 - s); val q = v * (1 - s * f); val t = v * (1 - s * (1 - f))
        val (r, gg, b) = when (k) { 0 -> Triple(v, t, p); 1 -> Triple(q, v, p); 2 -> Triple(p, v, t); 3 -> Triple(p, q, v); 4 -> Triple(t, p, v); else -> Triple(v, p, q) }
        return Col.argb(255, (r * 255).toInt(), (gg * 255).toInt(), (b * 255).toInt())
    }

    private fun render(g0: Gfx, color: Int, angle: Float, frame: Int): GImage {
        val img = g0.createImage(SIZE, SIZE)
        val g = g0.imageGfx(img)
        val s = SIZE * 0.42f; val ox = SIZE / 2f; val oy = SIZE * 0.47f
        val tilt = 0.22f
        val ca = cos(angle); val sa = sin(angle); val ct = cos(tilt); val st = sin(tilt)
        val n = px.size
        val sx = FloatArray(n); val sy = FloatArray(n); val rx = FloatArray(n); val ry = FloatArray(n); val rz = FloatArray(n)
        for (i in 0 until n) {
            // spin around the vertical axis, then tilt towards the viewer
            val x = px[i] * ca - pz[i] * sa; val z = px[i] * sa + pz[i] * ca; val y = py[i]
            val y2 = y * ct - z * st; val z2 = y * st + z * ct
            rx[i] = x; ry[i] = y2; rz[i] = z2
            sx[i] = ox + x * s; sy[i] = oy + y2 * s
        }
        val xs = FloatArray(8); val ys = FloatArray(8)
        val lx = -0.45f; val ly = -0.75f; val lz = 0.5f   // key light, upper left
        for (pass in 0..1) for ((fi, f) in faces.withIndex()) {
            // facet normal
            val a = f.v[0]; val b = f.v[1]; val c = f.v[2]
            val ux = rx[b] - rx[a]; val uy = ry[b] - ry[a]; val uz = rz[b] - rz[a]
            val vx = rx[c] - rx[a]; val vy = ry[c] - ry[a]; val vz = rz[c] - rz[a]
            var nx = uy * vz - uz * vy; var ny = uz * vx - ux * vz; var nz = ux * vy - uy * vx
            // orient outwards (away from the stone's centre)
            var cxm = 0f; var cym = 0f; var czm = 0f
            for (k in f.v) { cxm += rx[k]; cym += ry[k]; czm += rz[k] }
            cxm /= f.v.size; cym /= f.v.size; czm /= f.v.size
            if (nx * cxm + ny * (cym - 0.1f * ct) + nz * (czm - 0.1f * st) < 0f) { nx = -nx; ny = -ny; nz = -nz }
            val nl = sqrt(nx * nx + ny * ny + nz * nz).coerceAtLeast(1e-6f); nx /= nl; ny /= nl; nz /= nl
            // viewer looks along -z (towards the screen): front facets have nz < 0
            val front = nz < 0f
            if ((pass == 0) == front) continue
            for ((k, vi) in f.v.withIndex()) { xs[k] = sx[vi]; ys[k] = sy[vi] }
            val m = f.v.size
            if (!front) {
                // light bouncing around inside the stone: dim, saturated, faceted
                val k = 0.25f + 0.35f * abs(sin(fi * 2.3f + angle * 6f))
                g.fillPoly(xs, ys, m, Fill.solid(Col.withA(Col.darken(color, 1f - k), 255)))
                continue
            }
            // reflection of the surroundings: bright above, dark below, a window of light
            val dnv = -nz
            val rrx = 2f * dnv * nx; val rry = 2f * dnv * ny
            val sky = (0.5f - 0.5f * rry).coerceIn(0f, 1f)
            val window = max(0f, 1f - ((rrx + 0.3f) * (rrx + 0.3f) + (rry + 0.6f) * (rry + 0.6f)) * 3f)
            val fres = 0.08f + 0.92f * (1f - dnv).pow(3f)
            // internal return: brilliant cuts send light back through alternating facets
            val inner = (0.5f + 0.5f * sin(fi * 1.7f + angle * 16f)).let { it * it }
            val base = Col.mix(Col.darken(color, 0.82f), Col.lighten(color, 0.25f), inner)
            var col = Col.mix(base, Col.mix(Col.rgb(0x0A0C12), Col.rgb(0xF4F8FF), sky), fres * 0.55f)
            col = Col.mix(col, Col.WHITE, window * 0.6f)
            // the key-light glint
            val dl = nx * lx + ny * ly + (-nz) * lz
            val hlen = sqrt(lx * lx + ly * ly + (lz + 1f) * (lz + 1f))
            val sp = max(0f, (nx * lx + ny * ly + (-nz) * (lz + 1f)) / hlen).pow(60f)
            col = Col.mix(col, Col.WHITE, (sp * 1.4f).coerceAtMost(1f))
            // dispersion: a few facets flash spectral colours, changing as the stone turns
            val fire = sin(fi * 3.1f + angle * 23f)
            if (fire > 0.9f && f.kind == 1) col = Col.mix(col, hsv(fi * 0.137f + angle * 2f, 0.8f, 1f), (fire - 0.9f) / 0.1f * 0.45f)
            if (dl < 0f) col = Col.darken(col, 0.15f)
            // each facet shades slightly across its width, like polished glass does
            val a0 = f.v[0]; val a1 = f.v[m - 1]
            g.fillPoly(xs, ys, m, Fill.linear(sx[a0], sy[a0], Col.withA(Col.lighten(col, 0.18f), if (f.kind == 0) 228 else 240), sx[a1], sy[a1], Col.withA(Col.darken(col, 0.18f), if (f.kind == 0) 228 else 240)))
            // crisp facet edges catching light
            g.strokePoly(xs, ys, m, true, 0.9f, Col.argb(if (f.kind == 2) 60 else 110, 255, 255, 255))
        }
        return img
    }
}
