package kt3

import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * Procedural texture synthesis: periodic value/fBm/ridged noise and Worley
 * (cellular) noise, used to build seamless material textures with a height
 * map; lighting is baked from the height-derived normals.
 */
object Noise {
    private fun h(x: Int, y: Int, s: Int): Float {
        var n = x * 374761393 + y * 668265263 + s * 2147483647.toInt() * 31
        n = (n xor (n ushr 13)) * 1274126177
        n = n xor (n ushr 16)
        return (n and 0xFFFFFF) / 16777216f
    }

    private fun fade(t: Float) = t * t * (3 - 2 * t)

    /** Periodic value noise; x, y in lattice units, period p. */
    fun value(x: Float, y: Float, p: Int, seed: Int): Float {
        val xi = floor(x).toInt(); val yi = floor(y).toInt()
        val fx = fade(x - xi); val fy = fade(y - yi)
        val x0 = Math.floorMod(xi, p); val x1 = Math.floorMod(xi + 1, p)
        val y0 = Math.floorMod(yi, p); val y1 = Math.floorMod(yi + 1, p)
        val a = h(x0, y0, seed); val b = h(x1, y0, seed); val c = h(x0, y1, seed); val d = h(x1, y1, seed)
        return a + (b - a) * fx + (c - a) * fy + (a - b - c + d) * fx * fy
    }

    /** Seamless fractal noise over a unit tile: u, v in 0..1. */
    fun fbm(u: Float, v: Float, freq: Int, octaves: Int, seed: Int, gain: Float = 0.5f): Float {
        var sum = 0f; var amp = 1f; var norm = 0f; var f = freq
        for (o in 0 until octaves) {
            sum += value(u * f, v * f, f, seed + o * 17) * amp
            norm += amp; amp *= gain; f *= 2
        }
        return sum / norm
    }

    /** Ridged noise: thin bright ridges (cracks, veins). */
    fun ridged(u: Float, v: Float, freq: Int, octaves: Int, seed: Int): Float {
        var sum = 0f; var amp = 1f; var norm = 0f; var f = freq
        for (o in 0 until octaves) {
            val n = 1f - abs(value(u * f, v * f, f, seed + o * 23) * 2f - 1f)
            sum += n * n * amp; norm += amp; amp *= 0.5f; f *= 2
        }
        return sum / norm
    }

    /** Periodic Worley noise: returns F1, F2 and the id of the nearest cell. */
    fun worley(u: Float, v: Float, cells: Int, seed: Int, out: FloatArray) {
        val x = u * cells; val y = v * cells
        val xi = floor(x).toInt(); val yi = floor(y).toInt()
        var f1 = 9f; var f2 = 9f; var id = 0f
        for (j in -1..1) for (i in -1..1) {
            val cx = xi + i; val cy = yi + j
            val wx = Math.floorMod(cx, cells); val wy = Math.floorMod(cy, cells)
            val px = cx + 0.15f + 0.7f * h(wx, wy, seed); val py = cy + 0.15f + 0.7f * h(wx, wy, seed + 1)
            val dx = px - x; val dy = py - y
            val d = sqrt(dx * dx + dy * dy)
            if (d < f1) { f2 = f1; f1 = d; id = h(wx, wy, seed + 2) } else if (d < f2) f2 = d
        }
        out[0] = f1; out[1] = f2; out[2] = id
    }
}

/** A seamless square material: baked colour (lighting included) plus height. */
class Material(val size: Int) {
    val color = IntArray(size * size)
    val height = FloatArray(size * size)
    /** Emission mask 0..1 (lava, neon): not darkened by occlusion. */
    val glow = FloatArray(size * size)

    fun at(x: Int, y: Int) = color[Math.floorMod(y, size) * size + Math.floorMod(x, size)]

    /** Bilinear sample at fractional texel coordinates (smooth when magnified or slightly minified). */
    fun sample(x: Float, y: Float): Int {
        val x0 = floor(x).toInt(); val y0 = floor(y).toInt(); val tx = x - x0; val ty = y - y0
        val xa = Math.floorMod(x0, size); val xb = if (xa + 1 == size) 0 else xa + 1
        val ya = Math.floorMod(y0, size) * size; val yb = if (ya + size == size * size) 0 else ya + size
        val a = color[ya + xa]; val b = color[ya + xb]; val c = color[yb + xa]; val d = color[yb + xb]
        val w00 = (1f - tx) * (1f - ty); val w10 = tx * (1f - ty); val w01 = (1f - tx) * ty; val w11 = tx * ty
        val r = (((a shr 16) and 255) * w00 + ((b shr 16) and 255) * w10 + ((c shr 16) and 255) * w01 + ((d shr 16) and 255) * w11).toInt()
        val g = (((a shr 8) and 255) * w00 + ((b shr 8) and 255) * w10 + ((c shr 8) and 255) * w01 + ((d shr 8) and 255) * w11).toInt()
        val bl = ((a and 255) * w00 + (b and 255) * w10 + (c and 255) * w01 + (d and 255) * w11).toInt()
        return (255 shl 24) or (r.coerceIn(0, 255) shl 16) or (g.coerceIn(0, 255) shl 8) or bl.coerceIn(0, 255)
    }
    fun glowSample(x: Float, y: Float): Float = glowAt(floor(x + 0.5f).toInt(), floor(y + 0.5f).toInt())
    fun glowAt(x: Int, y: Int) = glow[Math.floorMod(y, size) * size + Math.floorMod(x, size)]
}

object Materials {
    private fun mix(a: Int, b: Int, t: Float) = Col.mix(a, b, t)
    private fun ss(e0: Float, e1: Float, x: Float): Float { val t = ((x - e0) / (e1 - e0)).coerceIn(0f, 1f); return t * t * (3 - 2 * t) }

    /** Bakes lambert + specular lighting from the height map into the colour. */
    private fun light(m: Material, albedo: IntArray, strength: Float, spec: Float = 0f, shininess: Float = 24f, specMap: FloatArray? = null, cavity: Float = 0f) {
        val n = m.size
        // cavity occlusion: darker where the surface sits below its blurred surroundings
        val blur = if (cavity > 0f) boxBlur(m.height, n, max(2, n / 64)) else null
        // light from the upper left, slightly in front
        val lx = -0.45f; val ly = -0.62f; val lz = 0.64f
        for (y in 0 until n) for (x in 0 until n) {
            val i = y * n + x
            val hl = m.height[y * n + Math.floorMod(x - 1, n)]; val hr = m.height[y * n + Math.floorMod(x + 1, n)]
            val hu = m.height[Math.floorMod(y - 1, n) * n + x]; val hd = m.height[Math.floorMod(y + 1, n) * n + x]
            var nx = (hl - hr) * strength; var ny = (hu - hd) * strength; var nz = 1f
            val len = sqrt(nx * nx + ny * ny + nz * nz); nx /= len; ny /= len; nz /= len
            val lam = max(0f, nx * lx + ny * ly + nz * lz)
            var s = 0.42f + 0.78f * lam
            if (blur != null) s *= (1f - ((blur[i] - m.height[i]) * cavity).coerceIn(0f, 0.6f))
            val c = albedo[i]
            var r = Col.r(c) * s; var g = Col.g(c) * s; var b = Col.b(c) * s
            val spk = if (specMap != null) spec * specMap[i] else spec
            if (spk > 0f) {
                // Blinn half-vector with the viewer straight ahead
                val hx = lx; val hy = ly; val hz = lz + 1f
                val hlen = sqrt(hx * hx + hy * hy + hz * hz)
                val sp = max(0f, (nx * hx + ny * hy + nz * hz) / hlen).pow(shininess) * spk * 255f
                r += sp; g += sp; b += sp
            }
            val gl = m.glow[i]
            if (gl > 0f) { r = r + (Col.r(c) * 1.3f - r) * gl; g = g + (Col.g(c) * 1.3f - g) * gl; b = b + (Col.b(c) * 1.3f - b) * gl }
            m.color[i] = Col.argb(255, r.toInt(), g.toInt(), b.toInt())
        }
    }

    private fun boxBlur(src: FloatArray, n: Int, r: Int): FloatArray {
        val tmp = FloatArray(n * n); val out = FloatArray(n * n); val k = 1f / (2 * r + 1)
        for (y in 0 until n) { var acc = 0f; for (d in -r..r) acc += src[y * n + Math.floorMod(d, n)]
            for (x in 0 until n) { tmp[y * n + x] = acc * k; acc += src[y * n + Math.floorMod(x + r + 1, n)] - src[y * n + Math.floorMod(x - r, n)] } }
        for (x in 0 until n) { var acc = 0f; for (d in -r..r) acc += tmp[Math.floorMod(d, n) * n + x]
            for (y in 0 until n) { out[y * n + x] = acc * k; acc += tmp[Math.floorMod(y + r + 1, n) * n + x] - tmp[Math.floorMod(y - r, n) * n + x] } }
        return out
    }

    /**
     * Natural cave rock: large masses split by irregular joints, sedimentary
     * layers with small ledges, fractures, pores, grit and mineral flecks,
     * iron stains and damp streaks running down, moss or volcanic glass by world.
     */
    private fun naturalRock(m: Material, alb: IntArray, n: Int, world: Int, wall: Boolean): FloatArray {
        val base = Pal.THEMES[world].stone
        val sd = world * 100 + (if (wall) 50 else 0)
        val w = FloatArray(3); val w2 = FloatArray(3)
        val specMap = FloatArray(n * n)
        val PI2 = 6.2831855f
        for (y in 0 until n) for (x in 0 until n) {
            val u = x / n.toFloat(); val v = y / n.toFloat(); val i = y * n + x
            val wu = u + 0.05f * (Noise.fbm(u, v, 3, 3, sd + 1) - 0.5f)
            val wv = v + 0.05f * (Noise.fbm(u, v, 3, 3, sd + 2) - 0.5f)
            Noise.worley(wu, wv, if (wall) 3 else 4, sd + 3, w)
            // joints only show in places (real fractures are intermittent), never on the far wall
            val jmask = if (wall) 0f else ss(0.5f, 0.62f, Noise.fbm(wu, wv, 6, 3, sd + 18))
            val joint = 1f - (1f - ss(0f, 0.022f, w[1] - w[0])) * jmask
            val mid = Noise.fbm(u, v, 8, 4, sd + 7)
            val grit = Noise.fbm(u, v, 48, 2, sd + 6)
            val layerP = wv * (if (wall) 6f else 9f) + 0.7f * Noise.fbm(wu, wv, 2, 3, sd + 4)
            val lf = layerP - floor(layerP)
            val layerMask = ss(0.42f, 0.6f, Noise.fbm(u, v, 4, 3, sd + 5))
            val groove = if (wall) 0f else (1f - ss(0f, 0.05f, lf)) * layerMask
            val band = 0.5f + 0.5f * kotlin.math.sin(layerP * PI2)
            val crack = Noise.ridged(wu, wv, 5, 3, sd + 8)
            Noise.worley(u, v, 56, sd + 9, w2)
            val pit = (1f - ss(0.03f, 0.1f, w2[0])) * ss(0.6f, 0.72f, mid) * 0.7f
            // height
            var h = (1f - w[0] * 0.6f) * 0.3f + mid * 0.36f + grit * 0.1f + (if (wall) 0f else ss(0f, 0.12f, lf) * 0.1f + band * 0.06f)
            h -= (1f - joint) * 0.32f + groove * 0.1f + pit * 0.12f
            if (crack > 0.88f) h -= (crack - 0.88f) * (if (wall) 1.2f else 2.6f)
            m.height[i] = h
            // colour
            var c = mix(Col.darken(base, 0.32f), Col.lighten(base, 0.16f), mid * 0.65f + grit * 0.35f)
            c = mix(c, if (w[2] > 0.5f) Col.lighten(base, 0.1f) else Col.darken(base, 0.12f), abs(w[2] - 0.5f) * 0.5f)
            c = mix(c, Col.lighten(c, 0.16f), band * (if (wall) 0.15f else 0.45f))
            // broad colour blotches: warmer ochre and cooler grey areas, like real rock
            val blot = Noise.fbm(u, v, 2, 3, sd + 19)
            c = mix(c, mix(base, Col.rgb(0x8A7458), 0.45f), ss(0.55f, 0.75f, blot) * 0.35f)
            c = mix(c, mix(base, Col.rgb(0x48566A), 0.5f), ss(0.45f, 0.25f, blot) * 0.3f)
            c = mix(Col.darken(base, 0.6f), c, 0.4f + 0.6f * joint)
            c = mix(c, Col.darken(c, 0.5f), groove * 0.6f + pit * 0.5f)
            if (crack > 0.88f) c = Col.darken(c, ((crack - 0.88f) * 5f).coerceAtMost(0.7f))
            // stains and damp streaks running down from joints
            val streak = ss(0.62f, 0.86f, Noise.value(u * 24f, 0.5f, 24, sd + 10)) * ss(0.3f, 0.75f, Noise.fbm(u, v, 3, 3, sd + 11))
            var spec = 0.15f + streak * 0.6f
            when (world) {
                0 -> {
                    c = mix(c, Col.rgb(0x5A4A3A), ss(0.62f, 0.8f, Noise.fbm(u, v, 5, 3, sd + 12)) * 0.35f)   // iron oxide
                    c = mix(c, Col.darken(c, 0.35f), streak * 0.6f)
                    c = mix(c, Col.rgb(0x2E4A5E), ss(0.6f, 0.78f, Noise.fbm(u, v, 3, 3, sd + 13)) * 0.25f)    // damp blue-grey
                }
                3 -> {
                    // moss in the joints and over the upper faces of the rock masses
                    val moss = ss(0.5f, 0.68f, Noise.fbm(u, v, 6, 4, sd + 14)) * (0.35f + 0.65f * (1f - joint) + 0.4f * ss(0.6f, 0.2f, w[0]))
                    val mc = mix(Col.rgb(0x2C4A2E), Col.rgb(0x6A9A4A), grit * 0.6f + mid * 0.4f)
                    c = mix(c, mc, moss.coerceIn(0f, 1f) * 0.75f)
                    h += moss * 0.05f * grit; m.height[i] = h
                    c = mix(c, Col.darken(c, 0.3f), streak * 0.4f)
                    spec *= 1f - moss.coerceIn(0f, 1f) * 0.8f
                }
                4 -> {
                    // basalt with patches of volcanic glass and violet crystal veins
                    val glass = ss(0.58f, 0.66f, Noise.fbm(wu, wv, 4, 4, sd + 15))
                    c = mix(c, Col.rgb(0x120E18), glass * 0.85f); spec = max(spec, glass * 1.4f)
                    val vein = Noise.ridged(u, v, 3, 4, sd + 16)
                    if (vein > 0.92f) { val k = ss(0.92f, 0.985f, vein); c = mix(c, Col.rgb(0xA77AFF), k * 0.8f); m.glow[i] = k * 0.55f }
                }
            }
            // mica / quartz flecks
            if (!wall && hash(x, y, sd + 17) > 0.9965f) { c = Col.lighten(c, 0.55f); spec = 1.5f }
            if (wall) c = mix(Col.darken(c, 0.22f), Col.darken(base, 0.4f), 0.22f)
            specMap[i] = spec
            alb[i] = c
        }
        return specMap
    }

    private val cache = HashMap<String, Material>()

    fun get(name: String, size: Int = 256): Material = synchronized(cache) {
        cache.getOrPut("$name:$size") { build(name, size) }
    }

    private fun build(name: String, n: Int): Material {
        val m = Material(n)
        val alb = IntArray(n * n)
        val w = FloatArray(3)
        val th = { k: Int -> Pal.THEMES[k] }
        when (name) {
            "rock0", "rock3", "rock4", "wall0", "wall3", "wall4" -> {
                val world = name.last() - '0'
                val wall = name.startsWith("wall")
                val spec = naturalRock(m, alb, n, world, wall)
                light(m, alb, if (wall) 5f else 12f, if (world == 4) 0.5f else 0.25f, if (world == 4) 60f else 30f, spec, cavity = if (wall) 3f else 5f)
            }
            "rock1", "wall1" -> {
                // forge: fired bricks of uneven size, chipped and pitted, burnt dark by the fire,
                // soot climbing up the wall, white efflorescence in the crumbling mortar, hot cracks
                val wall = name.startsWith("wall")
                val base = th(1).stone
                val rows = 8
                val spec = FloatArray(n * n)
                for (y in 0 until n) for (x in 0 until n) {
                    val u = x / n.toFloat(); val v = y / n.toFloat(); val i = y * n + x
                    // warp a little: hand-laid courses are never straight
                    val wu = u + 0.006f * (Noise.fbm(u, v, 4, 3, 41) - 0.5f)
                    val wv = v + 0.008f * (Noise.fbm(u, v, 4, 3, 42) - 0.5f)
                    val ry = wv * rows; val row = floor(ry).toInt(); val fy = ry - row
                    // per course: an offset and bricks of 3–5 per texture width
                    val per = 3 + (Noise.value(row * 1.7f, 0.5f, 1000, 43) * 2.99f).toInt()
                    val rx = wu * per + Noise.value(row * 2.3f, 3.5f, 1000, 44); val col = floor(rx).toInt(); val fx = rx - col
                    val bid = Noise.value(col * 3.1f + row * 0.37f, row * 7.3f, 1000, 45)
                    // distance to the joint, roughened so edges look chipped
                    val chip = (Noise.fbm(u, v, 40, 3, 46) - 0.5f) * 0.09f
                    val dj = min(min(fy, 1f - fy), min(fx, 1f - fx) * rows.toFloat() / per) + chip
                    val brick = ss(0.035f, 0.11f, dj)
                    val bevel = ss(0.035f, 0.22f, dj)
                    val pores = Noise.fbm(u, v, 64, 2, 47); val f = Noise.fbm(u, v, 12, 4, 48)
                    Noise.worley(u, v, 40, 49, w)
                    val pit = (1f - ss(0.02f, 0.07f, w[0])) * ss(0.55f, 0.7f, f)
                    val soot = ss(0.3f, 0.85f, Noise.fbm(u, v, 3, 4, 13) * 0.7f + (1f - v) * 0.45f)
                    m.height[i] = brick * (0.45f + 0.25f * bevel) + f * 0.18f + pores * 0.06f - pit * 0.15f - (1f - brick) * 0.25f
                    // fired clay: reds, oranges, a few over-burnt purple-black ones
                    var c = when {
                        bid < 0.12f -> mix(Col.rgb(0x3A2228), Col.rgb(0x5A3438), f)
                        bid > 0.85f -> mix(Col.rgb(0xA86A42), Col.rgb(0xC08452), f)
                        else -> mix(Col.rgb(0x6E3424), Col.rgb(0x9A4E32), bid)
                    }
                    c = mix(c, Col.lighten(base, 0.05f), 0.18f)
                    c = mix(c, Col.darken(c, 0.35f), f * 0.6f)
                    c = mix(c, Col.lighten(c, 0.12f), bevel * (1f - bevel) * 2f)       // worn, lighter arrises
                    c = mix(c, Col.darken(c, 0.5f), pit)
                    // mortar: grey, crumbling, salt-white bloom
                    val salt = ss(0.55f, 0.8f, Noise.fbm(u, v, 10, 3, 50))
                    val mortar = mix(mix(Col.rgb(0x3A3430), Col.rgb(0x8A8478), salt * 0.6f), Col.rgb(0x1A1614), ss(0.6f, 0.9f, pores))
                    c = mix(mortar, c, brick)
                    // soot and scorch
                    c = mix(c, Col.rgb(0x120E0C), soot * 0.72f)
                    var sp = 0.1f + 0.35f * soot * brick   // soot-glazed brick shines dully
                    if (!wall) {
                        val lava = Noise.ridged(u, v, 3, 3, 21)
                        if (lava > 0.93f && brick < 0.9f || lava > 0.975f) {
                            val k = ss(0.93f, 0.99f, lava)
                            c = mix(c, mix(Col.rgb(0xFF5A10), Col.rgb(0xFFC060), k), k); m.glow[i] = k; sp = 0f
                        }
                        // heat-tempered brick near the cracks glows faintly orange
                        if (lava > 0.85f) c = mix(c, Col.rgb(0xC05020), ss(0.85f, 0.93f, lava) * 0.35f)
                    }
                    if (wall) c = mix(Col.darken(c, 0.35f), Col.darken(base, 0.45f), 0.2f)
                    spec[i] = sp
                    alb[i] = c
                }
                light(m, alb, if (wall) 5f else 9f, 0.4f, 26f, spec, cavity = if (wall) 3f else 5f)
            }
            "rock2", "wall2" -> {
                // lab: bevelled steel panels of two sizes, bolts, vent grilles, cable conduit,
                // indicator lamps, a rare hazard panel, brushing that changes direction per panel,
                // fingerprints and scratches, oxidised seams
                val wall = name.startsWith("wall")
                val spec = FloatArray(n * n)
                for (y in 0 until n) for (x in 0 until n) {
                    val u = x / n.toFloat(); val v = y / n.toFloat(); val i = y * n + x
                    val big = if (wall) 2f else 3f
                    val pi = floor(u * big).toInt(); val pj = floor(v * big).toInt()
                    val pu = u * big - pi; val pv = v * big - pj
                    val pid = Noise.value(pi * 5.3f, pj * 2.9f, 1000, 51)
                    val seamD = min(min(pu, 1f - pu), min(pv, 1f - pv))
                    val panel = ss(0.006f, 0.02f, seamD)
                    val bevel = ss(0.015f, 0.06f, seamD)
                    // inset border
                    val inset = 1f - ss(0.085f, 0.095f, seamD) * (1f - ss(0.105f, 0.115f, seamD))
                    val vertical = pid > 0.5f
                    val brushed = Noise.fbm(if (vertical) u * 0.08f else u, if (vertical) v else v * 0.08f, 96, 3, 31) * 0.6f + Noise.fbm(u, v, 8, 3, 33) * 0.4f
                    val scratch = Noise.ridged(u, v, 10, 2, 35)
                    var rivet = 0f
                    for (cy in 0..1) for (cx in 0..1) {
                        val dx = pu - (0.05f + cx * 0.9f); val dy = pv - (0.05f + cy * 0.9f)
                        val d = sqrt(dx * dx + dy * dy)
                        if (d < 0.028f) rivet = max(rivet, sqrt(1f - d / 0.028f))
                    }
                    var h = panel * 0.4f + bevel * 0.12f + brushed * 0.08f + rivet * 0.5f - (1f - inset) * 0.04f
                    var c = mix(Col.rgb(0x52646E), Col.rgb(0x8CA2AC), brushed)
                    c = mix(c, Col.lighten(c, 0.08f), (pid - 0.5f) * 0.6f)
                    var sp = 0.6f + 0.4f * brushed
                    var glow = 0f
                    // vent grilles on some panels
                    if (pid in 0.15f..0.3f && pu in 0.2f..0.8f && pv in 0.25f..0.75f) {
                        val slot = ((pv - 0.25f) * 18f) % 1f
                        val s0 = ss(0.25f, 0.35f, slot) * (1f - ss(0.65f, 0.75f, slot))
                        h -= s0 * 0.3f; c = mix(c, Col.rgb(0x0C1012), s0 * 0.9f); sp *= 1f - s0
                    }
                    // a cable conduit across the panel
                    if (pid in 0.6f..0.72f) {
                        val dc = abs(pv - 0.7f)
                        if (dc < 0.05f) { val k = sqrt(1f - dc / 0.05f); h += k * 0.35f; c = mix(Col.rgb(0x2A3036), Col.rgb(0x6A747E), k); sp = 0.4f }
                        if (dc < 0.055f && (pu * 6f) % 1f < 0.06f) { c = Col.rgb(0x9AA4AE); h += 0.1f }
                    }
                    // hazard panel
                    if (pid > 0.93f && !wall) {
                        val st = ((pu + pv) * 6f) % 1f
                        c = mix(c, if (st < 0.5f) Col.rgb(0xC89A20) else Col.rgb(0x1E1E22), 0.85f * inset)
                    }
                    // indicator lamp
                    if (pid in 0.4f..0.5f) {
                        val dx = pu - 0.82f; val dy = pv - 0.18f; val d = sqrt(dx * dx + dy * dy)
                        if (d < 0.035f) { val k = 1f - d / 0.035f; c = mix(c, if (pid < 0.45f) Col.rgb(0x40FFB0) else Col.rgb(0xFFB040), k); glow = k; h += k * 0.2f }
                    }
                    if (wall) c = Col.darken(c, 0.48f)
                    c = mix(Col.rgb(0x141A1E), c, panel)
                    c = mix(c, Col.darken(c, 0.25f), 1f - inset)
                    if (scratch > 0.95f) { c = Col.lighten(c, 0.3f); sp = 1.2f }
                    // smudges and oxidation along the seams
                    val smudge = ss(0.62f, 0.8f, Noise.fbm(u, v, 5, 4, 39))
                    c = mix(c, Col.darken(c, 0.2f), smudge * 0.4f); sp *= 1f - smudge * 0.5f
                    c = mix(c, Col.rgb(0x3A5A50), ss(0.62f, 0.8f, Noise.fbm(u, v, 3, 4, 37)) * 0.3f * (1f - bevel * 0.7f))
                    m.height[i] = h; m.glow[i] = glow
                    spec[i] = sp * (if (wall) 0.5f else 1f)
                    alb[i] = c
                }
                light(m, alb, if (wall) 3f else 6f, 0.55f, 48f, spec, cavity = 3f)
            }
            "wood" -> {
                // crate planks: grain, knots, nails and worn edges
                val planks = 4
                for (y in 0 until n) for (x in 0 until n) {
                    val u = x / n.toFloat(); val v = y / n.toFloat(); val i = y * n + x
                    val pv = v * planks; val plank = floor(pv).toInt(); val fv = pv - plank
                    val gap = ss(0.0f, 0.06f, min(fv, 1f - fv))
                    val grain = Noise.fbm(u * 0.15f, v * 1f, 32, 3, 71 + plank)
                    val rings = 0.5f + 0.5f * kotlin.math.sin((u * 40f + grain * 12f + plank * 3f))
                    var c = mix(Col.rgb(0x8A5A30), Col.rgb(0xC08A50), rings * 0.6f + grain * 0.4f)
                    c = mix(Col.rgb(0x3A2410), c, gap)
                    val nailX = if (u < 0.5f) 0.09f else 0.91f
                    val nd = sqrt((u - nailX) * (u - nailX) + (fv - 0.5f) * (fv - 0.5f) / (planks * planks))
                    var nail = 0f
                    if (nd < 0.025f) { nail = 1f - nd / 0.025f; c = mix(c, Col.rgb(0x9A9AA0), 0.8f) }
                    val wear = ss(0.6f, 0.8f, Noise.fbm(u, v, 6, 3, 79))
                    c = mix(c, Col.darken(c, 0.35f), wear * 0.5f)
                    m.height[i] = gap * 0.6f + rings * 0.08f + nail * 0.5f
                    alb[i] = c
                }
                light(m, alb, 5f, 0.1f)
            }
            "steel" -> {
                // heavy crate: diamond tread plate
                for (y in 0 until n) for (x in 0 until n) {
                    val u = x / n.toFloat(); val v = y / n.toFloat(); val i = y * n + x
                    val a = ((u + v) * 10f) % 1f; val b = ((u - v + 1f) * 10f) % 1f
                    val tread = if (((u * 10f).toInt() + (v * 10f).toInt()) % 2 == 0) ss(0.35f, 0.5f, 1f - abs(a - 0.5f) * 2f) else ss(0.35f, 0.5f, 1f - abs(b - 0.5f) * 2f)
                    val f = Noise.fbm(u, v, 8, 4, 81)
                    m.height[i] = tread * 0.35f + f * 0.2f
                    var c = mix(Col.rgb(0x4A5260), Col.rgb(0x7A8494), f)
                    val rust = ss(0.62f, 0.78f, Noise.fbm(u, v, 4, 4, 83))
                    c = mix(c, Col.rgb(0x7A4A2A), rust * 0.5f)
                    alb[i] = c
                }
                light(m, alb, 4f, 0.4f, 30f)
            }
            else -> {
                // "plate": generic riveted metal for platforms and doors
                for (y in 0 until n) for (x in 0 until n) {
                    val u = x / n.toFloat(); val v = y / n.toFloat(); val i = y * n + x
                    val brushed = Noise.fbm(u * 0.2f, v, 48, 3, 91)
                    val f = Noise.fbm(u, v, 6, 3, 93)
                    m.height[i] = brushed * 0.2f + f * 0.15f
                    alb[i] = mix(Col.rgb(0x6A7488), Col.rgb(0xA8B2C4), brushed * 0.6f + f * 0.4f)
                }
                light(m, alb, 3f, 0.45f, 36f)
            }
        }
        return m
    }
}

/**
 * Builds the per-level rock layer pixel by pixel: textured stone with bevels,
 * rounded anti-aliased outer corners, deep-rock occlusion and a textured back
 * wall with contact shadows.
 */
object TileBaker {
    /** How deep floors reach "into" the screen (their visible top face, in tiles) — the 2.5D camera. */
    const val FACE = 0.26f
    private fun ss(e0: Float, e1: Float, x: Float): Float { val t = ((x - e0) / (e1 - e0)).coerceIn(0f, 1f); return t * t * (3 - 2 * t) }
    // fake floors are baked exactly like rock: that is the trick
    private fun solidish(t: Int) = t == T.SOLID || t == T.CONV_L || t == T.CONV_R || t == T.FAKE

    /** The rock layer composited over the back wall (one image). */
    fun bake(level: Level, ppt: Int): IntArray {
        val (back, rock) = bakeLayers(level, ppt)
        for (i in back.indices) { val r = rock[i]; val a = (r ushr 24) and 255; if (a >= 255) back[i] = r else if (a > 0) back[i] = blend(back[i], r or (0xFF shl 24), a / 255f) }
        return back
    }

    /**
     * Two depth layers: the back wall (opaque-ish, behind) and the rock in front with
     * anti-aliased alpha edges. Kept apart so the back wall can move with parallax.
     */
    fun bakeLayers(level: Level, ppt: Int): Array<IntArray> {
        val W = level.cols * ppt; val H = level.rows * ppt
        val px = IntArray(W * H)
        val rk = IntArray(W * H)
        val world = level.world.coerceIn(0, 4)
        val th = Pal.THEMES[world]
        val rock = Materials.get("rock$world", TEX)
        val wall = Materials.get("wall$world", TEX)
        val tex = rock.size
        val texScale = tex / (ppt * 5f) // one texture repeat spans 5 tiles
        fun solid(cx: Int, cy: Int) = if (cx < 0 || cy < 0 || cx >= level.cols || cy >= level.rows) true else solidish(level.tiles[cy * level.cols + cx])
        // distance into the rock (for occlusion) and out into the air (for soft shadows on the back wall)
        fun bfs(seedSolid: Boolean): IntArray {
            val d = IntArray(level.cols * level.rows) { 9 }
            val q = ArrayDeque<Int>()
            for (i in d.indices) if (solidish(level.tiles[i]) == seedSolid) { d[i] = 0; q.add(i) }
            while (q.isNotEmpty()) {
                val c = q.removeFirst(); val cx = c % level.cols; val cy = c / level.cols
                for (k in 0..3) {
                    val nx = cx + DX[k]; val ny = cy + DY[k]
                    if (nx !in 0 until level.cols || ny !in 0 until level.rows) continue
                    val n = ny * level.cols + nx
                    if (d[n] > d[c] + 1) { d[n] = d[c] + 1; q.add(n) }
                }
            }
            return d
        }
        val depth = bfs(false)
        val air = bfs(true)
        fun field(f: IntArray, fx: Float, fy: Float, outside: Float): Float = fieldAt(f, fx, fy, outside, level.cols, level.rows)
        // irregular natural outline: a smooth 1D noise along every rock edge
        fun edgeNoise(t: Float, line: Int, side: Int): Float =
            Noise.value(t * 2.3f, (line * 4 + side).toFloat(), 4096, 501) * 0.65f + Noise.value(t * 7.1f, (line * 4 + side).toFloat(), 4096, 502) * 0.35f
        val fog = Col.mix(th.bgBottom, th.far, 0.5f)
        // low-frequency variation fields, sampled on a coarse grid and interpolated
        val GS = 4; val gw = level.cols * GS + 2; val gh = level.rows * GS + 2
        val bigR = FloatArray(gw * gh); val bigW = FloatArray(gw * gh)
        for (j in 0 until gh) for (i in 0 until gw) {
            val wx = i / GS.toFloat(); val wy = j / GS.toFloat()
            bigR[j * gw + i] = Noise.value(wx * 0.35f, wy * 0.35f, 4096, 504) * 0.6f + Noise.value(wx * 0.9f, wy * 0.9f, 4096, 505) * 0.4f
            bigW[j * gw + i] = Noise.value(wx * 0.25f, wy * 0.25f, 4096, 506)
        }
        fun grid(f: FloatArray, wx: Float, wy: Float): Float {
            val x = wx * GS; val y = wy * GS; val i = x.toInt(); val j = y.toInt(); val tx = x - i; val ty = y - j
            val k = j * gw + i
            return f[k] * (1 - tx) * (1 - ty) + f[k + 1] * tx * (1 - ty) + f[k + gw] * (1 - tx) * ty + f[k + gw + 1] * tx * ty
        }
        val r = 0.24f
        val lightTop = Col.argb(255, 255, 250, 240)
        // Pick the floor tint once for all pixels in the map.
        val (floorTint, floorMix) = when (world) {
            0 -> Col.rgb(0x2E5A48) to 0.45f
            1 -> Col.rgb(0x3E3632) to 0.55f
            3 -> Col.rgb(0x3E7034) to 0.75f
            4 -> Col.rgb(0x3A2E52) to 0.4f
            else -> Col.rgb(0x5A6E78) to 0.15f
        }
        // rows of tiles are independent: bake them on all cores
        java.util.stream.IntStream.range(0, level.rows).parallel().forEach { cy -> for (cx in 0 until level.cols) {
            val isSolid = solid(cx, cy)
            val up = !solid(cx, cy - 1); val dn = !solid(cx, cy + 1); val lf = !solid(cx - 1, cy); val rt = !solid(cx + 1, cy)
            // neighbours of air tiles for outward bulges (ceilings and walls, never floors)
            val ceil = !isSolid && solid(cx, cy - 1) && cy > 0
            val wallL = !isSolid && solid(cx - 1, cy) && cx > 0
            val wallR = !isSolid && solid(cx + 1, cy) && cx < level.cols - 1
            for (py in 0 until ppt) for (pxl in 0 until ppt) {
                val gx = cx * ppt + pxl; val gy = cy * ppt + py
                val fx = (pxl + 0.5f) / ppt; val fy = (py + 0.5f) / ppt
                val wx = cx + fx; val wy = cy + fy
                // distance to the free side(s), measured from the displaced outline
                var ed = 9f; var edUp = 9f; var edDn = 9f; var edL = 9f; var edR = 9f
                var rockPx = isSolid
                if (isSolid) {
                    if (up) { edUp = fy - 0.02f * edgeNoise(wx, cy, 0); ed = min(ed, edUp) }
                    if (dn) { edDn = (1f - fy) - (0.02f + 0.06f * edgeNoise(wx, cy + 1, 1)); ed = min(ed, edDn) }
                    if (lf) { edL = fx - (0.015f + 0.06f * edgeNoise(wy, cx, 2)); ed = min(ed, edL) }
                    if (rt) { edR = (1f - fx) - (0.015f + 0.06f * edgeNoise(wy, cx + 1, 3)); ed = min(ed, edR) }
                    if (ed < 0f) rockPx = false
                } else {
                    // rock bulging out of ceilings and side walls
                    if (ceil) { val b = 0.07f * edgeNoise(wx, cy, 1) - 0.03f; if (fy < b) { rockPx = true; edDn = b - fy; ed = min(ed, edDn) } }
                    if (wallL) { val b = 0.06f * edgeNoise(wy, cx, 3) - 0.025f; if (fx < b) { rockPx = true; edR = b - fx; ed = min(ed, edR) } }
                    if (wallR) { val b = 0.06f * edgeNoise(wy, cx + 1, 2) - 0.025f; if (1f - fx < b) { rockPx = true; edL = b - (1f - fx); ed = min(ed, edL) } }
                }
                var cover = 1f
                if (rockPx && isSolid) {
                    // rounded outer corners (anti-aliased)
                    var ccx = -1f; var ccy = -1f
                    if (up && lf && fx < r && fy < r) { ccx = r; ccy = r }
                    else if (up && rt && fx > 1 - r && fy < r) { ccx = 1 - r; ccy = r }
                    else if (dn && lf && fx < r && fy > 1 - r) { ccx = r; ccy = 1 - r }
                    else if (dn && rt && fx > 1 - r && fy > 1 - r) { ccx = 1 - r; ccy = 1 - r }
                    if (ccx >= 0f) { val ddx = fx - ccx; val ddy = fy - ccy; cover = ((r - sqrt(ddx * ddx + ddy * ddy)) * ppt + 0.5f).coerceIn(0f, 1f) }
                }
                // anti-aliased outline
                if (rockPx && ed < 9f) cover = min(cover, (ed * ppt + 0.5f).coerceIn(0f, 1f))
                // ---- back wall (also behind the anti-aliased rim); only computed where it shows
                var back = 0
                if (!rockPx || cover < 1f) {
                    var c = wall.sample(gx * texScale * 0.6f, gy * texScale * 0.6f)
                    val big = grid(bigW, wx, wy)
                    c = if (big > 0.5f) Col.lighten(c, (big - 0.5f) * 0.2f) else Col.darken(c, (0.5f - big) * 0.3f)
                    c = Col.mix(c, fog, 0.3f)
                    // light from above fades with depth into the cave
                    c = Col.mix(c, Col.lighten(c, 0.15f), (1f - wy / level.rows) * 0.4f)
                    // soft contact occlusion near rock, and a shadow cast down-right
                    val near = field(air, wx, wy, 0f)
                    val occ = (1f - (near - 0.5f) / 1.4f).coerceIn(0f, 1f) * 0.5f
                    val sh = (1f - (field(air, wx - 0.22f, wy - 0.3f, 0f) - 0.5f) / 0.8f).coerceIn(0f, 1f) * 0.35f
                    c = Col.darken(c, max(occ, sh))
                    back = Col.withA(c, 175)
                }
                // ---- 2.5D: the top face of the floor, seen from slightly above, receding to the back wall
                val faceT = when {
                    !isSolid && !rockPx && solid(cx, cy + 1) && fy > 1f - FACE -> (fy - (1f - FACE)) / FACE
                    isSolid && up && !rockPx && edUp < 0f && fy < 0.15f -> 1f
                    else -> -1f
                }
                if (faceT >= 0f) {
                    val t = faceT
                    // open ends: the face stops where the floor below it stops, slightly narrower far away
                    val lOpen = !solid(cx - 1, cy + (if (isSolid) 0 else 1)); val rOpen = !solid(cx + 1, cy + (if (isSolid) 0 else 1))
                    val lE = 0.015f + 0.06f * edgeNoise(cy + 1f, cx, 2) + (1f - t) * 0.07f
                    val rE = 0.015f + 0.06f * edgeNoise(cy + 1f, cx + 1, 3) + (1f - t) * 0.07f
                    val inL = if (lOpen) fx - lE else 9f; val inR = if (rOpen) (1f - fx) - rE else 9f
                    val side = min(inL, inR)
                    if (side > 0f) {
                        val dep = 1f - t
                        var c = Col.lighten(rock.sample(gx * texScale, ((cy + 1) * ppt + dep * ppt * 2.4f) * texScale + 41f), 0.08f + 0.1f * t)
                        val big = grid(bigR, wx, cy + 1f - dep * 0.5f)
                        c = if (big > 0.5f) Col.lighten(c, (big - 0.5f) * 0.25f) else Col.darken(c, (0.5f - big) * 0.35f)
                        // what lies on the floor: moss and damp in the caves, ash in the forge, grass in the garden…
                        val cov = Noise.value(wx * 3.1f, dep * 3f + cy * 7.3f, 4096, 507) * 0.6f + Noise.value(wx * 9f, dep * 7f + cy * 3.1f, 4096, 508) * 0.4f
                        c = Col.mix(c, floorTint, ss(0.35f, 0.75f, cov) * floorMix)
                        // grit and pebbles
                        val hsh = hash(gx / 2, gy / 2, 509)
                        if (hsh > 0.994f) c = Col.lighten(c, 0.35f) else if (hsh < 0.006f) c = Col.darken(c, 0.4f)
                        // perspective light: far away is darker (the back wall's shadow), the near lip catches the light
                        c = Col.darken(c, dep * dep * 0.5f)
                        if (t > 0.88f) c = Col.lighten(c, (t - 0.88f) / 0.12f * 0.2f)
                        // the ends of the face are bevelled and slightly shaded
                        if (side < 0.06f) c = Col.darken(c, (1f - side / 0.06f) * 0.3f)
                        val fa = min(((fy - (1f - FACE)) * ppt + 0.5f).coerceIn(0f, 1f).let { if (isSolid) 1f else it }, (side * ppt + 0.5f).coerceIn(0f, 1f))
                        rk[gy * W + gx] = if (fa >= 1f) c else Col.withA(c, (fa * 255).toInt())
                        px[gy * W + gx] = back
                        continue
                    }
                }
                if (!rockPx || cover <= 0f) { px[gy * W + gx] = back; continue }
                if (back == 0) px[gy * W + gx] = 0 else px[gy * W + gx] = back
                // ---- rock face
                var c = Col.lighten(rock.sample(gx * texScale, gy * texScale), 0.06f)
                // large-scale variation hides the texture repeat
                val big = grid(bigR, wx, wy)
                c = if (big > 0.5f) Col.lighten(c, (big - 0.5f) * 0.25f) else Col.darken(c, (0.5f - big) * 0.35f)
                val glow = rock.glowSample(gx * texScale, gy * texScale)
                val dep = field(depth, wx, wy, 4f)
                c = Col.darken(c, ((dep - 1f) / 3f).coerceIn(0f, 1f) * 0.55f * (1f - glow))
                // rounded rims catch the light from above; undersides fall into shadow
                if (edUp < 0.14f) c = Col.mix(c, lightTop, 0.22f * (1f - edUp / 0.14f).let { it * it })
                if (edUp < 0.07f && world != 2) {
                    // what settles on top: damp moss in caves, soil in the garden, ash in the forge
                    val k = (1f - edUp / 0.07f) * (0.4f + 0.6f * Noise.value(wx * 6f, 0.5f, 4096, 503))
                    val cover2 = when (world) { 0 -> Col.rgb(0x2E5A48); 1 -> Col.rgb(0x2A2420); 3 -> Col.rgb(0x3A6A34); else -> Col.rgb(0x3A2E52) }
                    c = Col.mix(c, cover2, k * 0.55f)
                }
                if (edL < 0.1f) c = Col.lighten(c, 0.1f * (1f - edL / 0.1f))
                if (edR < 0.12f) c = Col.darken(c, 0.28f * (1f - edR / 0.12f))
                if (edDn < 0.16f) c = Col.darken(c, 0.45f * (1f - edDn / 0.16f))
                if (ed < 1.4f / ppt) c = Col.darken(c, 0.3f)
                val a = (255 * cover).toInt()
                rk[gy * W + gx] = if (a >= 255) c else Col.withA(c, a)
                // behind a solid face the back wall is never seen; behind edges it is the wall's own colour
                if (a >= 255) px[gy * W + gx] = if (back != 0) back else Col.withA(fog, 175)
            }
            if (isSolid && up) {
                val tile = level.tiles[cy * level.cols + cx]
                if (tile == T.SOLID || tile == T.FAKE) dressLedge(rk, W, ppt, cx, cy, world)
            }
        } }
        return arrayOf(px, rk)
    }

    /** Weathering below exposed lips. Only touch opaque pixels in this worker's own tile. */
    internal fun dressLedge(rock: IntArray, stride: Int, ppt: Int, cx: Int, cy: Int, world: Int) {
        val metal = world == 1 || world == 2
        if (hash(cx, cy, 510) < (if (metal) 0.6f else 0.42f)) return
        val seed = hash(cx, cy, 511)
        val centre = if (world == 2) 0.5f else 0.36f + 0.28f * hash(cx, cy, 512)
        val flip = if (seed < 0.5f) -1f else 1f
        val left = ((centre - 0.34f) * ppt).toInt()
        val right = ((centre + 0.34f) * ppt).toInt()
        for (py in max(1, ppt / 16)..ppt / 2) {
            val row = (cy * ppt + py) * stride + cx * ppt
            val y = (py + 0.5f) / ppt
            for (px in left..right) {
                val c = rock[row + px]
                if (Col.a(c) != 255) continue
                val x = ((px + 0.5f) / ppt - centre) * flip
                rock[row + px] = when (world) {
                    1, 2 -> metalInset(c, x, y, world == 2, ppt)
                    3 -> ivy(c, x, y, seed, ppt)
                    else -> mineralSeam(c, x, y, seed, world == 4, ppt)
                }
            }
        }
    }

    /** Positive distance inside a shape. Fade its boundary over one output pixel. */
    private fun ink(c: Int, rgb: Int, d: Float, ppt: Int, opacity: Float): Int {
        val coverage = d * ppt + 0.5f
        return if (coverage <= 0f) c else Col.mix(c, Col.rgb(rgb), opacity * min(1f, coverage))
    }

    private fun mineralSeam(c: Int, x: Float, y: Float, seed: Float, dark: Boolean, ppt: Int): Int {
        if (dark) {
            // A fork in the volcanic glass, with an amethyst core.
            val fork = 0.17f + 0.12f * seed
            val u = x + (0.4f + 0.6f * seed) * abs(y - fork) - 0.06f
            val branch = max(abs(u - 1.4f * (y - fork)), abs(y - fork - 0.06f) - 0.06f)
            val d = min(abs(u), branch) + 0.12f * abs(y - 0.22f)
            val edge = min(y - 0.06f, 0.45f - y)
            val rim = ink(c, 0x693393, min(edge, 0.045f - d), ppt, 0.6f)
            return ink(rim, 0xC799F9, min(edge, 0.024f - d), ppt, 0.7f)
        }
        // Two tapering quartz layers along a fault in the cave rock.
        val v = y - 0.19f - seed * 0.1f + 0.18f * x - 0.42f * abs(x + 0.06f)
        val thickness = 0.032f - abs(x) * 0.12f
        val shade = ink(c, 0x172D47, min(0.29f - abs(x), thickness + 0.02f - abs(v - 0.025f)), ppt, 0.62f)
        val vein = ink(shade, 0x88C4C8, min(0.27f - abs(x), thickness - abs(v)), ppt, 0.65f)
        return ink(vein, 0xBCE7DF, min(0.17f - abs(x), thickness * 0.5f - abs(v + 0.055f)), ppt, 0.52f)
    }

    private fun metalInset(c: Int, x: Float, y: Float, lab: Boolean, ppt: Int): Int {
        val v = y - 0.25f
        val d = min(min(0.25f - abs(x), 0.12f - abs(v)), 0.31f - abs(x) - abs(v))
        if (d < -0.012f - 0.5f / ppt) return c
        val rim = ink(c, 0x12171C, d + 0.012f, ppt, 0.8f)
        val edge = if (lab) 0x98B7BD else 0xCC945D
        val plate = ink(rim, edge, min(d, -v), ppt, 0.72f)
        val body = ink(plate, if (lab) 0x445C65 else 0x65402D, d - 0.024f, ppt, 0.95f)
        if (lab) {
            // Slanted louvres with light on the lower bevel.
            val slot = abs(x + v * 0.35f) * 14f
            val dist = min(0.065f - abs(v), (0.25f - abs(slot - kotlin.math.round(slot))) / 14f)
            val bevel = ink(body, 0xABDFE3, min(d - 0.05f, dist + 0.014f), ppt, 0.5f)
            return ink(bevel, 0x0B2229, min(d - 0.055f, dist), ppt, 0.95f)
        }
        // A forged tie with two domed copper rivets.
        val u = abs(x) - 0.14f
        val radius = sqrt(u * u + v * v)
        val ring = ink(body, 0x251810, 0.067f - radius, ppt, 0.9f)
        return ink(ring, if (v + u * 0.4f < 0f) 0xE7B97D else 0xA9693C, 0.046f - radius, ppt, 0.9f)
    }

    private fun ivy(c: Int, x: Float, y: Float, seed: Float, ppt: Int): Int {
        val u = x + (0.25f + seed * 0.25f) * (abs(y - 0.24f) - 0.09f)
        val stalk = ink(c, 0x365735, min(0.014f - abs(u), 0.43f - y), ppt, 0.95f)
        val v = y - 0.45f * abs(u) - (if (u < 0f) 0.05f else 0f)
        val lower = v > 0.225f
        val midrib = v - (if (lower) 0.31f else 0.14f)
        val along = abs(u) / (if (lower) 0.15f else 0.21f)
        val blade = 0.21f * along * (1f - along) - abs(midrib)
        val leaf = ink(stalk, if (midrib > 0f) 0x35623D else 0x6C9F49, blade, ppt, 0.92f)
        return ink(leaf, 0xAFCD74, min(blade, 0.009f - abs(midrib)), ppt, 0.8f)
    }

    private fun fieldAt(f: IntArray, fx: Float, fy: Float, outside: Float, cols: Int, rows: Int): Float {
        val x = fx - 0.5f; val y = fy - 0.5f
        val x0 = floor(x).toInt(); val y0 = floor(y).toInt(); val tx = x - x0; val ty = y - y0
        val a = cell(f, x0, y0, outside, cols, rows); val b = cell(f, x0 + 1, y0, outside, cols, rows); val c = cell(f, x0, y0 + 1, outside, cols, rows); val e = cell(f, x0 + 1, y0 + 1, outside, cols, rows)
        return a + (b - a) * tx + (c - a) * ty + (a - b - c + e) * tx * ty
    }
    private fun cell(f: IntArray, cx: Int, cy: Int, outside: Float, cols: Int, rows: Int): Float =
        if (cx < 0 || cy < 0 || cx >= cols || cy >= rows) outside else min(f[cy * cols + cx], 4).toFloat()

    private fun blend(under: Int, over: Int, k: Float): Int {
        val ua = ((under ushr 24) and 255) / 255f
        val a = k + ua * (1f - k)
        if (a <= 0f) return 0
        fun ch(sh: Int): Int { val o = (over shr sh) and 255; val u = (under shr sh) and 255; return ((o * k + u * ua * (1f - k)) / a).toInt().coerceIn(0, 255) }
        return ((a * 255).toInt() shl 24) or (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
    }

    /** A weathered wooden plank (one tile long): grain, growth rings, a knot, worn top, nails and bevels. */
    fun plankPixels(w: Int, h: Int, seed: Int): IntArray {
        val out = IntArray(w * h)
        val knotX = 0.25f + 0.5f * hash(seed, 1); val knotY = 0.35f + 0.3f * hash(seed, 2)
        for (y in 0 until h) for (x in 0 until w) {
            val fu = (x + 0.5f) / w; val fv = (y + 0.5f) / h
            // grain flows around the knot
            val kdx = (fu - knotX) * 4f; val kdy = (fv - knotY) * 1.2f
            val kd = sqrt(kdx * kdx + kdy * kdy)
            val warp = 0.25f / (0.3f + kd * 3f)
            val grain = Noise.fbm(fu * 0.3f + seed * 0.13f, fv * 0.9f, 16, 3, 700 + seed)
            val rings = 0.5f + 0.5f * kotlin.math.sin((fv * 34f + grain * 9f + warp * 12f))
            var c = Col.mix(Col.rgb(0x5E3C1E), Col.rgb(0xB0804A), rings * 0.45f + grain * 0.55f)
            c = Col.mix(c, Col.rgb(0x7A5A3A), Noise.fbm(fu, fv, 4, 3, 710 + seed) * 0.3f)
            // the knot
            if (kd < 0.18f) c = Col.mix(c, Col.rgb(0x3A2410), (1f - kd / 0.18f) * 0.85f)
            // fine fibres and pores
            c = Col.darken(c, Noise.value(fu * 220f, fv * 14f, 4096, 720 + seed) * 0.18f)
            // worn, lighter top where feet rub; dark weathered ends
            if (fv < 0.3f) c = Col.lighten(c, 0.12f * (1f - fv / 0.3f))
            val endD = min(fu, 1f - fu)
            if (endD < 0.04f) c = Col.darken(c, 0.4f * (1f - endD / 0.04f))
            // bevels: light top edge, shadowed underside
            if (fv < 0.12f) c = Col.lighten(c, 0.25f * (1f - fv / 0.12f))
            if (fv > 0.78f) c = Col.darken(c, 0.5f * ((fv - 0.78f) / 0.22f))
            // two nails with a rusty halo
            for (nx in floatArrayOf(0.09f, 0.91f)) {
                val ndx = (fu - nx) * w; val ndy = (fv - 0.42f) * h
                val nd = sqrt(ndx * ndx + ndy * ndy) / (h * 0.11f)
                if (nd < 2.2f) c = Col.mix(c, Col.rgb(0x5A3418), (1f - nd / 2.2f) * 0.5f)
                if (nd < 1f) { c = Col.mix(Col.rgb(0x8A8E96), Col.rgb(0x3A3C42), nd); if (nd < 0.45f && ndx < 0f && ndy < 0f) c = Col.rgb(0xD8DCE4) }
            }
            // rounded ends (anti-aliased)
            var a = 1f
            val rr = h * 0.18f
            for ((cx0, cy0) in arrayOf(rr to rr, w - rr to rr, rr to h - rr, w - rr to h - rr)) {
                val px = x + 0.5f; val py = y + 0.5f
                if ((px < rr && cx0 < w / 2 || px > w - rr && cx0 > w / 2) && (py < rr && cy0 < h / 2 || py > h - rr && cy0 > h / 2)) {
                    val d = sqrt((px - cx0) * (px - cx0) + (py - cy0) * (py - cy0)); a = min(a, (rr - d + 0.5f).coerceIn(0f, 1f))
                }
            }
            out[y * w + x] = Col.withA(c, (a * 255).toInt())
        }
        return out
    }

    const val TEX = 512
    private val DX = intArrayOf(1, -1, 0, 0); private val DY = intArrayOf(0, 0, 1, -1)

    private val objCache = HashMap<String, IntArray>()

    /** Square object texture (box, crate…) cut from a material at the given size. */
    fun objectPixels(name: String, size: Int): IntArray = synchronized(objCache) {
        objCache.getOrPut("$name:$size") {
            val m = Materials.get(name, 128)
            IntArray(size * size) { i -> val x = i % size; val y = i / size; m.at(x * 128 / size, y * 128 / size) }
        }
    }
}
