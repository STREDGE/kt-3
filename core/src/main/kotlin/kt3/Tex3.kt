package kt3

import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Procedural material textures for the 3D mode, generated once on the CPU (tileable), one
 * layer per core in parallel. Two arrays share the layers listed in [Lay]:
 *  - albedo: grey-scale detail (the vertex colour tints it) in rgb, height in a;
 *  - surface: normal x/y in rg, roughness in b, cavity (ambient occlusion) in a.
 * [Lay.DETAIL] is fine grit laid over every surface close to the camera, at four times the
 * density, so floors and walls stay sharp even right under the hero's feet.
 */
object MatTex {
    const val SIZE = 512

    class Layers(val size: Int, val albedo: ByteArray, val surface: ByteArray)

    @Volatile private var cached: Layers? = null

    fun get(): Layers = cached ?: synchronized(this) { cached ?: build(SIZE, true).also { cached = it } }

    /** The textures as the code alone makes them (without the materials baked in Blender). */
    fun procedural(): Layers = build(SIZE, false)

    /** The materials modelled and baked in Blender (tools/matbake.py), by layer; the rest are made here. */
    private val BAKED = mapOf(Lay.ROCK to "rock", Lay.STRATA to "strata", Lay.METAL to "metal", Lay.WOOD to "wood", Lay.TILES to "tiles",
        Lay.BASALT to "basalt", Lay.MOSS to "moss", Lay.GRATE to "grate", Lay.BRICK to "brick", Lay.CLIFF to "cliff")

    /**
     * A layer baked in Blender: <name>_n.jpg holds normal x, normal y and height, <name>_c.jpg
     * albedo, roughness and cavity (ray-traced ambient occlusion). False when it is not there.
     */
    private fun loadBaked(layer: Int, n: Int, alb: ByteArray, sur: ByteArray): Boolean {
        if (System.getenv("KT3_PROCTEX") != null) return false
        val name = BAKED[layer] ?: return false
        val nb = Images.resource("/mat/${name}_n.jpg") ?: return false
        val cb = Images.resource("/mat/${name}_c.jpg") ?: return false
        val ni = Images.decode(nb) ?: return false
        val ci = Images.decode(cb) ?: return false
        if (ni.w != n || ni.h != n || ci.w != n || ci.h != n) return false
        val o = layer * n * n * 4
        for (i in 0 until n * n) {
            val np = ni.argb[i]; val cp = ci.argb[i]
            val k = o + i * 4
            val l = (cp ushr 16 and 255).toByte()
            alb[k] = l; alb[k + 1] = l; alb[k + 2] = l
            alb[k + 3] = (np and 255).toByte()
            sur[k] = (np ushr 16 and 255).toByte()
            sur[k + 1] = (np ushr 8 and 255).toByte()
            sur[k + 2] = (cp ushr 8 and 255).toByte()
            sur[k + 3] = (cp and 255).toByte()
        }
        return true
    }

    /** Fine grain added to each layer (height; half as much to the shade), indexed by [Lay]. */
    private val MICRO = floatArrayOf(0.09f, 0.08f, 0.012f, 0.035f, 0.02f, 0.01f, 0.03f, 0.07f, 0.1f, 0.025f, 0.02f, 0.06f, 0.08f, 0f, 0f)

    // ---------------------------------------------------------------- tileable noise
    private fun h2(x: Int, y: Int, s: Int): Float {
        var h = x * 374761393 + y * 668265263 + s * 1442695041
        h = (h xor (h ushr 13)) * 1274126177
        h = h xor (h ushr 16)
        return (h and 0xFFFFFF) / 16777215f
    }
    private fun fade(t: Float) = t * t * (3f - 2f * t)
    /** Value noise with lattice period [p] (so it tiles over p cells). */
    private fun vn(x: Float, y: Float, p: Int, s: Int): Float {
        val xi = floor(x).toInt(); val yi = floor(y).toInt()
        val fx = fade(x - xi); val fy = fade(y - yi)
        fun c(i: Int, j: Int) = h2(Math.floorMod(i, p), Math.floorMod(j, p), s)
        val a = c(xi, yi); val b = c(xi + 1, yi); val cc = c(xi, yi + 1); val d = c(xi + 1, yi + 1)
        return (a + (b - a) * fx) + ((cc + (d - cc) * fx) - (a + (b - a) * fx)) * fy
    }
    /** Fractal noise over the unit square (u, v in 0..1), tiling, base frequency [f]. */
    private fun fbm(u: Float, v: Float, f: Int, oct: Int, s: Int, gain: Float = 0.5f): Float {
        var sum = 0f; var amp = 1f; var norm = 0f; var fr = f
        for (o in 0 until oct) { sum += vn(u * fr, v * fr, fr, s + o * 31) * amp; norm += amp; amp *= gain; fr *= 2 }
        return sum / norm
    }
    /** Tiling Voronoi: distance to the nearest and second nearest feature point (cells per side [n]). */
    private fun voronoi(u: Float, v: Float, n: Int, s: Int, out: FloatArray) {
        val x = u * n; val y = v * n
        val xi = floor(x).toInt(); val yi = floor(y).toInt()
        var d1 = 9f; var d2 = 9f; var id = 0f
        for (j in -1..1) for (i in -1..1) {
            val cx = xi + i; val cy = yi + j
            val wx = Math.floorMod(cx, n); val wy = Math.floorMod(cy, n)
            val px = cx + h2(wx, wy, s); val py = cy + h2(wx, wy, s + 7)
            val d = sqrt((px - x) * (px - x) + (py - y) * (py - y))
            if (d < d1) { d2 = d1; d1 = d; id = h2(wx, wy, s + 13) } else if (d < d2) d2 = d
        }
        out[0] = d1; out[1] = d2; out[2] = id
    }
    private fun ss(e0: Float, e1: Float, x: Float): Float { val t = ((x - e0) / (e1 - e0)).coerceIn(0f, 1f); return t * t * (3 - 2 * t) }

    private fun build(n: Int, baked: Boolean): Layers {
        val alb = ByteArray(n * n * 4 * Lay.COUNT)
        val sur = ByteArray(n * n * 4 * Lay.COUNT)
        // the layers are independent: hand them out to every core
        val next = java.util.concurrent.atomic.AtomicInteger(0)
        val err = java.util.concurrent.atomic.AtomicReference<Throwable?>(null)
        val work = Runnable {
            try {
                while (err.get() == null) { val l = next.getAndIncrement(); if (l >= Lay.COUNT) break; if (!baked || !loadBaked(l, n, alb, sur)) layer(l, n, alb, sur) }
            } catch (t: Throwable) { err.compareAndSet(null, t) }
        }
        val helpers = (1 until min(Lay.COUNT, max(1, Runtime.getRuntime().availableProcessors()))).map {
            Thread(work, "kt3-tex-$it").apply { isDaemon = true; start() }
        }
        work.run()
        for (t in helpers) t.join()
        err.get()?.let { throw it }
        return Layers(n, alb, sur)
    }

    private fun layer(layer: Int, n: Int, alb: ByteArray, sur: ByteArray) {
        val hgt = FloatArray(n * n); val lum = FloatArray(n * n); val rgh = FloatArray(n * n); val cav = FloatArray(n * n)
        val vo = FloatArray(3)
        val micro = MICRO[layer]
        run {
            var bump = 1f
            for (y in 0 until n) for (x in 0 until n) {
                val u = x / n.toFloat(); val v = y / n.toFloat()
                val i = y * n + x
                var h: Float; var l: Float; var r: Float; var c = 1f
                when (layer) {
                    Lay.ROCK -> {
                        val base = fbm(u, v, 4, 5, 11)
                        voronoi(u, v, 6, 3, vo)
                        val crack = ss(0f, 0.09f, vo[1] - vo[0])
                        val grit = fbm(u, v, 32, 2, 5)
                        h = base * 0.75f + grit * 0.2f - (1f - crack) * 0.35f + vo[2] * 0.08f
                        l = 0.62f + (base - 0.5f) * 0.5f + (grit - 0.5f) * 0.2f + (vo[2] - 0.5f) * 0.16f - (1f - crack) * 0.3f
                        r = 0.82f + grit * 0.15f
                        c = 0.55f + 0.45f * crack
                        bump = 2.2f
                    }
                    Lay.STRATA -> {
                        val warp = fbm(u, v, 3, 3, 21) * 0.25f
                        val band = ((v + warp) * 9f)
                        val fr = band - floor(band)
                        val bid = h2(floor(band).toInt() and 255, 0, 9)
                        val grit = fbm(u, v, 24, 3, 4)
                        h = ss(0f, 0.15f, fr) * 0.5f + grit * 0.4f + bid * 0.1f
                        l = 0.5f + bid * 0.25f + (grit - 0.5f) * 0.3f - (1f - ss(0f, 0.12f, fr)) * 0.2f
                        r = 0.88f
                        c = 0.6f + 0.4f * ss(0f, 0.15f, fr)
                        bump = 1.8f
                    }
                    Lay.METAL -> {
                        // 2x2 panels with grooves and rivets, brushed
                        val pu = (u * 2f) % 1f; val pv = (v * 2f) % 1f
                        val edge = min(min(pu, 1f - pu), min(pv, 1f - pv))
                        val groove = ss(0.008f, 0.03f, edge)
                        var rivet = 0f
                        for ((ru, rv) in arrayOf(0.07f to 0.07f, 0.93f to 0.07f, 0.07f to 0.93f, 0.93f to 0.93f)) {
                            val d = sqrt((pu - ru) * (pu - ru) + (pv - rv) * (pv - rv))
                            rivet = max(rivet, 1f - ss(0.015f, 0.03f, d))
                        }
                        val brush = vn(u * 4f, v * 160f, 4, 17) * 0.6f + vn(u * 8f, v * 300f, 8, 19) * 0.4f
                        val pid = h2((u * 2f).toInt(), (v * 2f).toInt(), 3)
                        h = groove * 0.6f + rivet * 0.35f + brush * 0.05f
                        l = 0.7f + (brush - 0.5f) * 0.12f + (pid - 0.5f) * 0.1f - (1f - groove) * 0.35f + rivet * 0.1f
                        r = 0.32f + brush * 0.2f + (1f - groove) * 0.3f
                        c = 0.5f + 0.5f * groove
                        bump = 1.2f
                    }
                    Lay.WOOD -> {
                        // planks along u, four per tile, with grain and knots
                        val pv = v * 4f
                        val plank = floor(pv).toInt()
                        val fv = pv - plank
                        val off = h2(plank, 1, 5)
                        val gx = u + off
                        val grain = vn(gx * 3f, fv * 8f + plank * 3f, 3, 33 + plank)
                        val lines = abs(((gx * 40f + grain * 6f + fbm(u, v, 4, 2, 7) * 4f) % 1f) - 0.5f) * 2f
                        voronoi(u + off, v, 3, 41 + plank, vo)
                        val knot = 1f - ss(0f, 0.12f, vo[0])
                        val seam = ss(0f, 0.05f, min(fv, 1f - fv))
                        h = seam * 0.6f + lines * 0.12f - knot * 0.15f
                        l = 0.55f + (off - 0.5f) * 0.2f + lines * 0.14f - knot * 0.25f - (1f - seam) * 0.3f
                        r = 0.7f + lines * 0.1f
                        c = 0.55f + 0.45f * seam
                        bump = 1.4f
                    }
                    Lay.ICE -> {
                        voronoi(u, v, 5, 61, vo)
                        val crack = ss(0f, 0.025f, vo[1] - vo[0])
                        val frost = fbm(u, v, 16, 3, 63)
                        h = 0.5f + frost * 0.15f - (1f - crack) * 0.2f
                        l = 0.85f + frost * 0.15f + (1f - crack) * 0.15f
                        r = 0.08f + frost * 0.22f + (1f - crack) * 0.2f
                        c = 0.9f
                        bump = 0.8f
                    }
                    Lay.SMOOTH -> {
                        val nz = fbm(u, v, 8, 3, 71)
                        h = nz * 0.1f; l = 0.97f + (nz - 0.5f) * 0.06f; r = 0.9f + nz * 0.1f; c = 1f
                        bump = 0.25f
                    }
                    Lay.TILES -> {
                        val tu = u * 4f; val tv = v * 4f
                        val fu = tu - floor(tu); val fv = tv - floor(tv)
                        val e = min(min(fu, 1f - fu), min(fv, 1f - fv))
                        val grout = ss(0.02f, 0.05f, e)
                        val tid = h2(floor(tu).toInt(), floor(tv).toInt(), 81)
                        val nz = fbm(u, v, 16, 3, 83)
                        h = grout * (0.7f + tid * 0.1f) + nz * 0.05f
                        l = 0.72f + (tid - 0.5f) * 0.12f + (nz - 0.5f) * 0.1f - (1f - grout) * 0.35f
                        r = 0.45f + nz * 0.2f + (1f - grout) * 0.4f
                        c = 0.55f + 0.45f * grout
                        bump = 1.2f
                    }
                    Lay.BASALT -> {
                        voronoi(u, v, 5, 91, vo)
                        val e = ss(0.01f, 0.08f, vo[1] - vo[0])
                        val nz = fbm(u, v, 12, 3, 93)
                        h = e * (0.6f + vo[2] * 0.3f) + nz * 0.1f
                        l = 0.45f + vo[2] * 0.25f + (nz - 0.5f) * 0.2f - (1f - e) * 0.3f
                        r = 0.7f + nz * 0.2f
                        c = 0.5f + 0.5f * e
                        bump = 1.8f
                    }
                    Lay.MOSS -> {
                        val a = fbm(u, v, 16, 4, 101)
                        val b = fbm(u, v, 64, 2, 103)
                        h = a * 0.6f + b * 0.4f
                        l = 0.55f + (a - 0.5f) * 0.6f + (b - 0.5f) * 0.3f
                        r = 0.95f
                        c = 0.7f + 0.3f * a
                        bump = 2f
                    }
                    Lay.SKIN -> {
                        val a = fbm(u, v, 24, 2, 111)
                        voronoi(u, v, 24, 113, vo)
                        val pore = ss(0f, 0.25f, vo[0])
                        h = a * 0.2f + pore * 0.1f
                        l = 0.95f + (a - 0.5f) * 0.08f
                        r = 0.55f + a * 0.15f
                        c = 0.9f + 0.1f * pore
                        bump = 0.5f
                    }
                    Lay.GRATE -> {
                        val gu = (u * 8f) % 1f; val gv = (v * 8f) % 1f
                        val bar = max(ss(0.32f, 0.38f, abs(gu - 0.5f)), ss(0.32f, 0.38f, abs(gv - 0.5f)))
                        val nz = fbm(u, v, 16, 2, 121)
                        h = bar * 0.9f + nz * 0.05f
                        l = 0.12f + bar * 0.6f + nz * 0.1f
                        r = 0.4f + nz * 0.2f
                        c = 0.25f + 0.75f * bar
                        bump = 1.6f
                    }
                    Lay.CLIFF -> {
                        // bedded rock: horizontal beds of uneven thickness, broken by joints into
                        // blocks that each tilt a little; weathered edges, fine grit
                        val warp = fbm(u, v, 2, 3, 141) * 0.22f + fbm(u, v, 8, 2, 155) * 0.03f
                        val bed = (v + warp) * 7f
                        val row = floor(bed).toInt()
                        val fr = bed - row
                        val rid = Math.floorMod(row, 7)
                        val jn = 1 + (h2(rid, 0, 143) * 2.99f).toInt()
                        val ju = (u + fbm(u, v, 4, 2, 157) * 0.12f) * jn + h2(rid, 1, 145)
                        val col = floor(ju).toInt()
                        val fj = ju - col
                        val cid = Math.floorMod(col, jn)
                        val bid = h2(cid, rid, 147)
                        val eV = min(fr, 1f - fr)
                        val eU = min(fj, 1f - fj) * 5f / jn
                        val edge = ss(0f, 0.11f, min(eV, eU * 0.8f))
                        val grit = fbm(u, v, 32, 3, 149)
                        val big = fbm(u, v, 6, 3, 151)
                        val tilt = (fj - 0.5f) * (bid - 0.5f) * 0.35f + (fr - 0.5f) * (h2(cid, rid, 153) - 0.5f) * 0.35f
                        voronoi(u, v, 7, 159, vo)
                        val crack = ss(0f, 0.035f, vo[1] - vo[0])
                        val streak = vn(u * 24f, 0.5f, 24, 161) * (0.45f + 0.55f * fbm(u, v, 2, 2, 163))
                        h = edge * (0.55f + bid * 0.25f) + tilt + grit * 0.15f + big * 0.12f - (1f - crack) * 0.12f
                        l = 0.52f + (bid - 0.5f) * 0.26f + (big - 0.5f) * 0.4f + (grit - 0.5f) * 0.22f - (1f - edge) * 0.34f - (1f - crack) * 0.16f - max(0f, streak - 0.55f) * 0.5f
                        r = 0.84f + grit * 0.12f
                        c = 0.42f + 0.58f * edge
                        bump = 2.4f
                    }
                    Lay.DETAIL -> {
                        // grit for close-ups: fine relief at several scales, little pits, faint scratches
                        val a = fbm(u, v, 8, 4, 171)
                        val b = fbm(u, v, 48, 2, 173)
                        voronoi(u, v, 22, 175, vo)
                        val pit = 1f - ss(0f, 0.22f, vo[0])
                        val scr = ss(0.9f, 1f, 1f - abs(vn(u * 6f + v * 2f, v * 1.5f, 6, 177) * 2f - 1f)) * ss(0.55f, 0.8f, fbm(u, v, 3, 2, 179))
                        h = 0.5f + (a - 0.5f) * 0.55f + (b - 0.5f) * 0.4f - pit * 0.22f * (0.4f + vo[2]) - scr * 0.12f
                        l = 0.5f + (a - 0.5f) * 0.28f + (b - 0.5f) * 0.22f - pit * 0.1f - scr * 0.06f
                        r = 0.85f + b * 0.1f
                        c = 1f - pit * 0.35f
                        bump = 1.3f
                    }
                    Lay.WAVES -> {
                        // a liquid's skin: a soft swell, sharper crests, fine capillary ripples (steep
                        // normals: the shader scales them down per liquid); thin winding veins in the
                        // shade, a net of cells in the cavity (scum, bubbles)
                        val big = fbm(u, v, 3, 4, 181, 0.55f)
                        val ridge = 1f - abs(fbm(u, v, 6, 3, 183) * 2f - 1f)
                        val cap = fbm(u, v, 24, 2, 185)
                        h = big * 0.5f + ridge * ridge * 0.32f + cap * 0.1f
                        val wu = u + (fbm(u, v, 4, 3, 187) - 0.5f) * 0.4f; val wv = v + (fbm(u, v, 4, 3, 189) - 0.5f) * 0.4f
                        l = 1f - ss(0f, 0.045f, abs(fbm(wu, wv, 5, 3, 191) - 0.5f))
                        voronoi(u, v, 9, 193, vo)
                        r = 0.1f
                        c = ss(0f, 0.16f, vo[1] - vo[0])
                        bump = 7f
                    }
                    else -> { // BRICK
                        val bv = v * 12f
                        val row = floor(bv).toInt()
                        val bu = u * 6f + if (row % 2 == 0) 0f else 0.5f
                        val fu = bu - floor(bu); val fv = bv - row
                        val e = min(min(fu, 1f - fu) * 0.5f, min(fv, 1f - fv))
                        val mortar = ss(0.03f, 0.07f, e)
                        val bid = h2(floor(bu).toInt() and 255, row, 131)
                        val nz = fbm(u, v, 16, 3, 133)
                        h = mortar * (0.7f + bid * 0.2f) + nz * 0.1f
                        l = 0.6f + (bid - 0.5f) * 0.25f + (nz - 0.5f) * 0.15f - (1f - mortar) * 0.3f
                        r = 0.85f
                        c = 0.55f + 0.45f * mortar
                        bump = 1.6f
                    }
                }
                if (micro > 0f) {
                    val m = fbm(u, v, 96, 2, 900 + layer) - 0.5f
                    h += m * micro; l += m * micro * 0.5f
                }
                hgt[i] = h; lum[i] = l.coerceIn(0f, 1f); rgh[i] = r.coerceIn(0.02f, 1f); cav[i] = c.coerceIn(0f, 1f)
            }
            val o = layer * n * n * 4
            for (y in 0 until n) for (x in 0 until n) {
                val i = y * n + x
                val hl = hgt[y * n + (x + n - 1) % n]; val hr = hgt[y * n + (x + 1) % n]
                val hd = hgt[((y + n - 1) % n) * n + x]; val hu = hgt[((y + 1) % n) * n + x]
                // v grows with y in the image; tangent-space +v is texture +y
                var nx = (hl - hr) * bump * n / 64f; var ny = (hd - hu) * bump * n / 64f
                val len = sqrt(nx * nx + ny * ny + 1f); nx /= len; ny /= len
                val k = o + i * 4
                val lb = (lum[i] * 255f).toInt().coerceIn(0, 255).toByte()
                alb[k] = lb; alb[k + 1] = lb; alb[k + 2] = lb
                alb[k + 3] = (hgt[i].coerceIn(0f, 1f) * 255f).toInt().toByte()
                sur[k] = ((nx * 0.5f + 0.5f) * 255f).toInt().coerceIn(0, 255).toByte()
                sur[k + 1] = ((ny * 0.5f + 0.5f) * 255f).toInt().coerceIn(0, 255).toByte()
                sur[k + 2] = (rgh[i] * 255f).toInt().coerceIn(0, 255).toByte()
                sur[k + 3] = (cav[i] * 255f).toInt().coerceIn(0, 255).toByte()
            }
        }
    }
}
