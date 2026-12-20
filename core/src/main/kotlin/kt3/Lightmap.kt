package kt3

import java.io.ByteArrayInputStream
import java.io.DataInputStream
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/** Compressed images (JPEG, PNG) to pixels: the platform's own decoder (Android), or ImageIO on a desktop JVM. */
object Images {
    class Image(val w: Int, val h: Int, val argb: IntArray)

    /** Set by the platform (Android: BitmapFactory). Without it a desktop JVM falls back to ImageIO. */
    @Volatile var decoder: ((ByteArray) -> Image?)? = null

    fun decode(bytes: ByteArray): Image? {
        decoder?.let { return try { it(bytes) } catch (e: Throwable) { null } }
        return try {
            // reflection keeps the core free of AWT, which Android does not have
            val io = Class.forName("javax.imageio.ImageIO")
            val img = io.getMethod("read", java.io.InputStream::class.java).invoke(null, ByteArrayInputStream(bytes)) ?: return null
            val c = img.javaClass
            val w = c.getMethod("getWidth").invoke(img) as Int
            val h = c.getMethod("getHeight").invoke(img) as Int
            val px = IntArray(w * h)
            val i = Int::class.javaPrimitiveType!!
            c.getMethod("getRGB", i, i, i, i, IntArray::class.java, i, i).invoke(img, 0, 0, w, h, px, 0, w)
            Image(w, h, px)
        } catch (e: Throwable) { null }
    }

    /** A file packed with the game (a resource of the core), or null. */
    fun resource(path: String): ByteArray? = try {
        Images::class.java.getResourceAsStream(path)?.use { it.readBytes() }
    } catch (e: Throwable) { null }
}

/**
 * Charts of the light atlas. A static mesh is made of primitives that do not share vertices
 * (a box is six separate faces, a lathe one sheet), so every connected piece is a chart, laid
 * flat by its own material coordinates scaled to metres. Both the bake and the game compute
 * these the same way from the same geometry; only where each chart sits in the atlas is stored.
 */
object LmCharts {
    /** [of]: the component of every vertex; components are numbered in the order of their first vertex. */
    class Comps(val of: IntArray, val count: Int)

    fun components(mb: MeshBuilder): Comps {
        val n = mb.verts
        val par = IntArray(n) { it }
        fun find(x: Int): Int {
            var a = x
            while (par[a] != a) { par[a] = par[par[a]]; a = par[a] }
            return a
        }
        val ix = mb.ix
        var t = 0
        while (t < mb.inn) {
            val a = find(ix[t]); val b = find(ix[t + 1]); val c = find(ix[t + 2])
            val m = min(a, min(b, c))
            par[a] = m; par[b] = m; par[c] = m
            t += 3
        }
        val id = IntArray(n) { -1 }
        val of = IntArray(n)
        var cnt = 0
        for (v in 0 until n) { val r = find(v); if (id[r] < 0) id[r] = cnt++; of[v] = id[r] }
        return Comps(of, cnt)
    }

    /** Per component: its box in material coordinates, metres per unit along u and v, its area. */
    class Params(n: Int) {
        val uMin = FloatArray(n) { Float.MAX_VALUE }; val vMin = FloatArray(n) { Float.MAX_VALUE }
        val uMax = FloatArray(n) { -Float.MAX_VALUE }; val vMax = FloatArray(n) { -Float.MAX_VALUE }
        val ku = FloatArray(n); val kv = FloatArray(n)
        val area = FloatArray(n); val uvArea = FloatArray(n)
        /** Size laid flat, in metres. */
        fun wM(k: Int) = (uMax[k] - uMin[k]) * ku[k]
        fun hM(k: Int) = (vMax[k] - vMin[k]) * kv[k]
    }

    fun params(mb: MeshBuilder, c: Comps): Params {
        val p = Params(c.count)
        val v = mb.v; val s = MeshBuilder.STRIDE
        for (i in 0 until mb.verts) {
            val k = c.of[i]
            val u = Float.fromBits(v[i * s + 6]); val w = Float.fromBits(v[i * s + 7])
            if (u < p.uMin[k]) p.uMin[k] = u; if (u > p.uMax[k]) p.uMax[k] = u
            if (w < p.vMin[k]) p.vMin[k] = w; if (w > p.vMax[k]) p.vMax[k] = w
        }
        val su = DoubleArray(c.count); val sv = DoubleArray(c.count); val sw = DoubleArray(c.count)
        val ix = mb.ix
        var t = 0
        while (t < mb.inn) {
            val a = ix[t] * s; val b = ix[t + 1] * s; val cc = ix[t + 2] * s
            val k = c.of[ix[t]]
            t += 3
            val ax = Float.fromBits(v[a]).toDouble(); val ay = Float.fromBits(v[a + 1]).toDouble(); val az = Float.fromBits(v[a + 2]).toDouble()
            val e1x = Float.fromBits(v[b]) - ax; val e1y = Float.fromBits(v[b + 1]) - ay; val e1z = Float.fromBits(v[b + 2]) - az
            val e2x = Float.fromBits(v[cc]) - ax; val e2y = Float.fromBits(v[cc + 1]) - ay; val e2z = Float.fromBits(v[cc + 2]) - az
            val cx = e1y * e2z - e1z * e2y; val cy = e1z * e2x - e1x * e2z; val cz = e1x * e2y - e1y * e2x
            val a3 = 0.5 * sqrt(cx * cx + cy * cy + cz * cz)
            val au = Float.fromBits(v[a + 6]).toDouble(); val av = Float.fromBits(v[a + 7]).toDouble()
            val du1 = Float.fromBits(v[b + 6]) - au; val dv1 = Float.fromBits(v[b + 7]) - av
            val du2 = Float.fromBits(v[cc + 6]) - au; val dv2 = Float.fromBits(v[cc + 7]) - av
            val det = du1 * dv2 - du2 * dv1
            p.area[k] += a3.toFloat(); p.uvArea[k] += (0.5 * abs(det)).toFloat()
            if (abs(det) > 1e-10 && a3 > 1e-9) {
                val pux = (e1x * dv2 - e2x * dv1) / det; val puy = (e1y * dv2 - e2y * dv1) / det; val puz = (e1z * dv2 - e2z * dv1) / det
                val pvx = (e2x * du1 - e1x * du2) / det; val pvy = (e2y * du1 - e1y * du2) / det; val pvz = (e2z * du1 - e1z * du2) / det
                val lu = sqrt(pux * pux + puy * puy + puz * puz); val lv = sqrt(pvx * pvx + pvy * pvy + pvz * pvz)
                if (lu < 1e3 && lv < 1e3) { su[k] += lu * a3; sv[k] += lv * a3; sw[k] += a3 }
            }
        }
        for (k in 0 until c.count) if (sw[k] > 0.0) { p.ku[k] = (su[k] / sw[k]).toFloat(); p.kv[k] = (sv[k] / sw[k]).toFloat() }
        return p
    }
}

/**
 * Light baked in Blender (Cycles path tracing) for one level: the sky with everything that
 * shades it, the sun's light bounced off rock and floors, lamps and glowing pools, with soft
 * shadows and colour bleeding. The direct sun stays real-time (sharp shadows, bump detail).
 * The atlas is stored as RGB with value = sqrt(irradiance / [EMAX]).
 *
 * [uv2]: per chunk, the atlas coordinates of every vertex (unsigned 16-bit, normalised).
 * [probe]: a coarse grid over the level (one texel per cell) of how much the baked light
 * differs from the open sky, for whatever is not baked (heroes, machines): RGB = ratio / 2.
 */
class Lightmap(val w: Int, val h: Int, val rgba: ByteArray, val uv2: Array<ShortArray?>,
               val probe: ByteArray, val pw: Int, val ph: Int, val px0: Float, val py0: Float) {
    companion object {
        const val MAGIC = 0x4C4D3031
        const val EMAX = 4f
        /** Atlas positions: bit 15 of the first word marks a piece too small for a chart of its own. */
        const val PROXY = 0x8000

        fun path(index: Int, ext: String) = "/lm/L%02d.%s".format(index, ext)

        /** The baked light of [w3]'s level, or null when there is none or it does not fit the geometry. */
        fun load(w3: World3): Lightmap? {
            if (System.getenv("KT3_NOLM") != null) return null // comparison shots without the bake
            val lay = Images.resource(path(w3.level.index, "lay")) ?: return null
            val jpg = Images.resource(path(w3.level.index, "jpg")) ?: return null
            return try { build(w3, lay, jpg) } catch (e: Exception) { null }
        }

        private fun build(w3: World3, lay: ByteArray, jpg: ByteArray): Lightmap? {
            val inp = DataInputStream(ByteArrayInputStream(lay))
            if (inp.readInt() != MAGIC) return null
            val aw = inp.readUnsignedShort(); val ah = inp.readUnsignedShort()
            val dens = inp.readFloat()
            val nCh = inp.readInt()
            if (nCh != w3.chunks.size) return null
            val nv = IntArray(nCh); val nc = IntArray(nCh)
            for (i in 0 until nCh) { nv[i] = inp.readInt(); nc[i] = inp.readInt() }
            for (i in 0 until nCh) if (w3.chunks[i].verts != nv[i]) return null
            val img = Images.decode(jpg) ?: return null
            if (img.w != aw || img.h != ah) return null
            val uv2 = arrayOfNulls<ShortArray>(nCh)
            val comps = arrayOfNulls<LmCharts.Comps>(nCh)
            val pars = arrayOfNulls<LmCharts.Params>(nCh)
            val posA = arrayOfNulls<IntArray>(nCh); val posB = arrayOfNulls<IntArray>(nCh)
            for (i in 0 until nCh) {
                val mb = w3.chunks[i]
                val pa = IntArray(nc[i]); val pb = IntArray(nc[i])
                for (k in 0 until nc[i]) { pa[k] = inp.readUnsignedShort(); pb[k] = inp.readUnsignedShort() }
                if (mb.verts == 0) { if (nc[i] != 0) return null; continue }
                val c = LmCharts.components(mb)
                if (c.count != nc[i]) return null
                val p = LmCharts.params(mb, c)
                comps[i] = c; pars[i] = p; posA[i] = pa; posB[i] = pb
                val out = ShortArray(mb.verts * 2)
                val v = mb.v; val s = MeshBuilder.STRIDE
                for (vi in 0 until mb.verts) {
                    val k = c.of[vi]
                    val tx: Float; val ty: Float
                    if (pa[k] and PROXY != 0) { tx = (pa[k] and 0x7FFF) + 0.5f; ty = (pb[k] and 0xFFF) + 0.5f }
                    else {
                        val sc = dens / (1 shl (pb[k] ushr 12))
                        tx = pa[k] + 1f + (Float.fromBits(v[vi * s + 6]) - p.uMin[k]) * p.ku[k] * sc
                        ty = (pb[k] and 0xFFF) + 1f + (Float.fromBits(v[vi * s + 7]) - p.vMin[k]) * p.kv[k] * sc
                    }
                    out[vi * 2] = (tx / aw * 65535f + 0.5f).toInt().coerceIn(0, 65535).toShort()
                    out[vi * 2 + 1] = (ty / ah * 65535f + 0.5f).toInt().coerceIn(0, 65535).toShort()
                }
                uv2[i] = out
            }
            val rgba = ByteArray(aw * ah * 4)
            for (k in 0 until aw * ah) {
                val c = img.argb[k]
                rgba[k * 4] = (c shr 16).toByte(); rgba[k * 4 + 1] = (c shr 8).toByte(); rgba[k * 4 + 2] = c.toByte(); rgba[k * 4 + 3] = -1
            }
            // the probe grid: what the baked light does to the open sky, cell by cell
            val m = World3.M; val u = World3.U
            val pw = w3.cols + 2 * m; val ph = w3.rows + u + World3.D
            val acc = DoubleArray(pw * ph * 3); val wsum = DoubleArray(pw * ph)
            val st = w3.style
            val sr = ((st.sky shr 16) and 255) / 255f; val sg = ((st.sky shr 8) and 255) / 255f; val sb = (st.sky and 255) / 255f
            val gr = ((st.ground shr 16) and 255) / 255f; val gg = ((st.ground shr 8) and 255) / 255f; val gb = (st.ground and 255) / 255f
            val e = FloatArray(3)
            for (i in 0 until nCh) {
                val mb = w3.chunks[i]; val c = comps[i] ?: continue; val pa = posA[i]!!; val out = uv2[i]!!
                val v = mb.v; val s = MeshBuilder.STRIDE; val ix = mb.ix
                var t = 0
                while (t < mb.inn) {
                    val i0 = ix[t]; val i1 = ix[t + 1]; val i2 = ix[t + 2]
                    t += 3
                    if (pa[c.of[i0]] and PROXY != 0) continue
                    val x = (Float.fromBits(v[i0 * s]) + Float.fromBits(v[i1 * s]) + Float.fromBits(v[i2 * s])) / 3f
                    val y = (Float.fromBits(v[i0 * s + 1]) + Float.fromBits(v[i1 * s + 1]) + Float.fromBits(v[i2 * s + 1])) / 3f
                    val z = (Float.fromBits(v[i0 * s + 2]) + Float.fromBits(v[i1 * s + 2]) + Float.fromBits(v[i2 * s + 2])) / 3f
                    if (z < -Z3.H - 0.25f || z > Z3.H + 0.4f) continue
                    val gx = floor(x).toInt() + m; val gy = floor(-y).toInt() + u
                    if (gx < 0 || gy < 0 || gx >= pw || gy >= ph) continue
                    val ny = (Float.fromBits(v[i0 * s + 4]) + Float.fromBits(v[i1 * s + 4]) + Float.fromBits(v[i2 * s + 4])) / 3f
                    val tu = ((out[i0 * 2].toInt() and 0xFFFF) + (out[i1 * 2].toInt() and 0xFFFF) + (out[i2 * 2].toInt() and 0xFFFF)) / (3f * 65535f)
                    val tv = ((out[i0 * 2 + 1].toInt() and 0xFFFF) + (out[i1 * 2 + 1].toInt() and 0xFFFF) + (out[i2 * 2 + 1].toInt() and 0xFFFF)) / (3f * 65535f)
                    sample(rgba, aw, ah, tu, tv, e)
                    val hk = (ny * 0.5f + 0.5f).coerceIn(0f, 1f)
                    val hr = max(0.03f, gr + (sr - gr) * hk); val hg = max(0.03f, gg + (sg - gg) * hk); val hb = max(0.03f, gb + (sb - gb) * hk)
                    val g = gy * pw + gx
                    acc[g * 3] += min(2f, e[0] / hr).toDouble(); acc[g * 3 + 1] += min(2f, e[1] / hg).toDouble(); acc[g * 3 + 2] += min(2f, e[2] / hb).toDouble()
                    wsum[g] += 1.0
                }
            }
            val r = FloatArray(pw * ph * 3) { -1f }
            for (g in 0 until pw * ph) if (wsum[g] > 0.0) for (ch in 0..2) r[g * 3 + ch] = (acc[g * 3 + ch] / wsum[g]).toFloat()
            // cells without baked surfaces (open air) take their neighbours' light
            repeat(24) {
                var changed = false
                val nr = r.copyOf()
                for (gy in 0 until ph) for (gx in 0 until pw) {
                    val g = gy * pw + gx
                    if (r[g * 3] >= 0f) continue
                    var n = 0; var a0 = 0f; var a1 = 0f; var a2 = 0f
                    for (dy in -1..1) for (dx in -1..1) {
                        val xx = gx + dx; val yy = gy + dy
                        if (xx < 0 || yy < 0 || xx >= pw || yy >= ph) continue
                        val q = yy * pw + xx
                        if (r[q * 3] < 0f) continue
                        a0 += r[q * 3]; a1 += r[q * 3 + 1]; a2 += r[q * 3 + 2]; n++
                    }
                    if (n > 0) { nr[g * 3] = a0 / n; nr[g * 3 + 1] = a1 / n; nr[g * 3 + 2] = a2 / n; changed = true }
                }
                nr.copyInto(r)
                if (!changed) return@repeat
            }
            val probe = ByteArray(pw * ph * 4)
            for (gy in 0 until ph) for (gx in 0 until pw) {
                val g = gy * pw + gx
                // a gentle blur: light changes smoothly from one cell to the next
                for (ch in 0..2) {
                    var sum = 0f; var n = 0f
                    for (dy in -1..1) for (dx in -1..1) {
                        val xx = (gx + dx).coerceIn(0, pw - 1); val yy = (gy + dy).coerceIn(0, ph - 1)
                        val q = r[(yy * pw + xx) * 3 + ch]
                        val wk = if (dx == 0 && dy == 0) 2f else 1f
                        sum += (if (q < 0f) 1f else q) * wk; n += wk
                    }
                    probe[g * 4 + ch] = ((sum / n) * 0.5f * 255f + 0.5f).toInt().coerceIn(0, 255).toByte()
                }
                probe[g * 4 + 3] = -1
            }
            return Lightmap(aw, ah, rgba, uv2, probe, pw, ph, -m.toFloat(), -u.toFloat())
        }

        /** Bilinear irradiance of the atlas at (u, v) (0..1). */
        fun sample(rgba: ByteArray, w: Int, h: Int, u: Float, v: Float, out: FloatArray) {
            val fx = u * w - 0.5f; val fy = v * h - 0.5f
            val x0 = floor(fx).toInt(); val y0 = floor(fy).toInt()
            val ax = fx - x0; val ay = fy - y0
            out[0] = 0f; out[1] = 0f; out[2] = 0f
            for (dy in 0..1) for (dx in 0..1) {
                val xx = (x0 + dx).coerceIn(0, w - 1); val yy = (y0 + dy).coerceIn(0, h - 1)
                val wk = (if (dx == 0) 1f - ax else ax) * (if (dy == 0) 1f - ay else ay)
                val o = (yy * w + xx) * 4
                for (ch in 0..2) { val c = (rgba[o + ch].toInt() and 255) / 255f; out[ch] += c * c * EMAX * wk }
            }
        }
    }
}
