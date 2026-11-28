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
    fun glowAt(x: Int, y: Int) = glow[Math.floorMod(y, size) * size + Math.floorMod(x, size)]
}

object Materials {
    private fun mix(a: Int, b: Int, t: Float) = Col.mix(a, b, t)
    private fun ss(e0: Float, e1: Float, x: Float): Float { val t = ((x - e0) / (e1 - e0)).coerceIn(0f, 1f); return t * t * (3 - 2 * t) }

    /** Bakes lambert + specular lighting from the height map into the colour. */
    private fun light(m: Material, albedo: IntArray, strength: Float, spec: Float = 0f, shininess: Float = 24f) {
        val n = m.size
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
            val c = albedo[i]
            var r = Col.r(c) * s; var g = Col.g(c) * s; var b = Col.b(c) * s
            if (spec > 0f) {
                // Blinn half-vector with the viewer straight ahead
                val hx = lx; val hy = ly; val hz = lz + 1f
                val hlen = sqrt(hx * hx + hy * hy + hz * hz)
                val sp = max(0f, (nx * hx + ny * hy + nz * hz) / hlen).pow(shininess) * spec * 255f
                r += sp; g += sp; b += sp
            }
            val gl = m.glow[i]
            if (gl > 0f) { r = r + (Col.r(c) * 1.3f - r) * gl; g = g + (Col.g(c) * 1.3f - g) * gl; b = b + (Col.b(c) * 1.3f - b) * gl }
            m.color[i] = Col.argb(255, r.toInt(), g.toInt(), b.toInt())
        }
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
            "rock0", "rock3", "wall0", "wall3" -> {
                val world = name.last() - '0'
                val wall = name.startsWith("wall")
                val base = th(world).stone
                for (y in 0 until n) for (x in 0 until n) {
                    val u = x / n.toFloat(); val v = y / n.toFloat(); val i = y * n + x
                    Noise.worley(u, v, if (wall) 5 else 7, 11 + world, w)
                    val edge = w[1] - w[0]
                    val cob = ss(0.02f, 0.16f, edge)
                    val f = Noise.fbm(u, v, 8, 5, 3 + world)
                    val crack = Noise.ridged(u, v, 4, 3, 7 + world)
                    var hgt = cob * (0.55f + 0.45f * w[0].let { 1f - it }) * 0.7f + f * 0.3f
                    if (crack > 0.9f) hgt -= (crack - 0.9f) * 3f
                    m.height[i] = hgt
                    var c = mix(Col.darken(base, 0.25f), Col.lighten(base, 0.18f), f)
                    c = mix(c, Col.lighten(base, 0.1f), (w[2] - 0.5f).coerceAtLeast(0f))
                    c = mix(Col.darken(base, 0.7f), c, 0.3f + 0.7f * cob)
                    if (crack > 0.9f) c = Col.darken(c, ((crack - 0.9f) * 6f).coerceAtMost(0.6f))
                    if (world == 3) {
                        // moss growing in the gaps and on top of stones
                        val moss = ss(0.55f, 0.7f, Noise.fbm(u, v, 4, 4, 41)) * (0.4f + 0.6f * (1f - cob))
                        c = mix(c, mix(Col.rgb(0x3A6A3A), Col.rgb(0x7AA84A), f), moss * 0.8f)
                    } else {
                        val wet = ss(0.6f, 0.75f, Noise.fbm(u, v, 3, 3, 51))
                        c = mix(c, Col.rgb(0x2A4A6A), wet * 0.25f)
                    }
                    if (wall) c = Col.darken(c, 0.35f)
                    alb[i] = c
                }
                light(m, alb, if (wall) 4f else 7f, if (world == 0) 0.12f else 0.05f)
            }
            "rock1", "wall1" -> {
                // forge: soot-covered bricks with glowing lava cracks
                val wall = name.startsWith("wall")
                val base = th(1).stone
                val rows = 8; val cols = 4
                for (y in 0 until n) for (x in 0 until n) {
                    val u = x / n.toFloat(); val v = y / n.toFloat(); val i = y * n + x
                    val ry = v * rows; val row = floor(ry).toInt()
                    val rx = u * cols + (if (row % 2 == 0) 0f else 0.5f); val col = floor(rx).toInt()
                    val fy = ry - row; val fx = rx - col
                    val mortar = min(min(fy, 1f - fy) * 0.5f, min(fx, 1f - fx)) * 2f
                    val brick = ss(0.03f, 0.09f, mortar)
                    val bid = Noise.value(col.toFloat() * 3.1f, row.toFloat() * 7.3f, 1000, 5)
                    val f = Noise.fbm(u, v, 8, 5, 9)
                    val soot = Noise.fbm(u, v, 3, 4, 13)
                    m.height[i] = brick * 0.7f + f * 0.3f - (1f - brick) * 0.2f
                    var c = mix(Col.rgb(0x6A3A28), Col.rgb(0x9A5A3A), bid)
                    c = mix(c, Col.lighten(base, 0.1f), 0.35f)
                    c = mix(c, Col.darken(c, 0.4f), f)
                    c = mix(Col.rgb(0x2A221E), c, brick)
                    c = mix(c, Col.rgb(0x141010), ss(0.45f, 0.8f, soot) * 0.75f)
                    if (!wall) {
                        val lava = Noise.ridged(u, v, 3, 3, 21)
                        if (lava > 0.93f && brick < 0.9f || lava > 0.97f) {
                            val k = ss(0.93f, 0.99f, lava)
                            c = mix(c, Col.rgb(0xFF8A2A), k); m.glow[i] = k
                        }
                    }
                    if (wall) c = Col.darken(c, 0.4f)
                    alb[i] = c
                }
                light(m, alb, if (wall) 4f else 6f)
            }
            "rock2", "wall2" -> {
                // lab: brushed steel panels with seams, rivets and scratches
                val wall = name.startsWith("wall")
                for (y in 0 until n) for (x in 0 until n) {
                    val u = x / n.toFloat(); val v = y / n.toFloat(); val i = y * n + x
                    val pu = (u * 2f) % 1f; val pv = (v * 2f) % 1f
                    val seam = min(min(pu, 1f - pu), min(pv, 1f - pv))
                    val panel = ss(0.006f, 0.02f, seam)
                    val brushed = Noise.fbm(u * 0.25f + v * 0.0f, v, 64, 3, 31) * 0.5f + Noise.fbm(u, v, 8, 3, 33) * 0.5f
                    val scratch = Noise.ridged(u * 1f, v * 1f, 8, 2, 35)
                    // rivets at panel corners
                    var rivet = 0f
                    for (cy in 0..1) for (cx in 0..1) {
                        val dx = pu - (0.07f + cx * 0.86f); val dy = pv - (0.07f + cy * 0.86f)
                        val d = sqrt(dx * dx + dy * dy)
                        if (d < 0.03f) rivet = max(rivet, 1f - d / 0.03f)
                    }
                    m.height[i] = panel * 0.5f + brushed * 0.15f + rivet * 0.6f
                    var c = mix(Col.rgb(0x5A6E78), Col.rgb(0x8AA0AA), brushed)
                    if (wall) c = Col.darken(c, 0.45f)
                    c = mix(Col.rgb(0x1E262A), c, panel)
                    if (scratch > 0.95f) c = Col.lighten(c, 0.25f)
                    val ox = ss(0.62f, 0.8f, Noise.fbm(u, v, 3, 4, 37))
                    c = mix(c, Col.rgb(0x3A5A50), ox * 0.35f)
                    alb[i] = c
                }
                light(m, alb, if (wall) 3f else 5f, 0.35f, 40f)
            }
            "rock4", "wall4" -> {
                // obsidian with violet veins and glossy highlights
                val wall = name.startsWith("wall")
                for (y in 0 until n) for (x in 0 until n) {
                    val u = x / n.toFloat(); val v = y / n.toFloat(); val i = y * n + x
                    Noise.worley(u, v, 4, 61, w)
                    val facet = w[0]
                    val f = Noise.fbm(u, v, 6, 4, 63)
                    val vein = Noise.ridged(u, v, 3, 4, 65)
                    m.height[i] = (1f - facet) * 0.6f + f * 0.25f
                    var c = mix(Col.rgb(0x15111E), Col.rgb(0x3A3048), f * 0.8f + w[2] * 0.2f)
                    if (vein > 0.9f) { val k = ss(0.9f, 0.98f, vein); c = mix(c, Col.rgb(0xA070FF), k * 0.8f); m.glow[i] = k * 0.6f }
                    if (wall) c = Col.darken(c, 0.4f)
                    alb[i] = c
                }
                light(m, alb, if (wall) 3f else 6f, 0.55f, 60f)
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
    private fun solidish(t: Int) = t == T.SOLID || t == T.CONV_L || t == T.CONV_R

    fun bake(level: Level, ppt: Int): IntArray {
        val W = Level.W * ppt; val H = Level.H * ppt
        val px = IntArray(W * H)
        val world = level.world.coerceIn(0, 4)
        val rock = Materials.get("rock$world")
        val wall = Materials.get("wall$world")
        val tex = rock.size
        var ar = 0L; var ag = 0L; var ab = 0L
        for (c in wall.color) { ar += Col.r(c); ag += Col.g(c); ab += Col.b(c) }
        val cnt = wall.color.size
        val wallAvg = Col.argb(255, (ar / cnt).toInt(), (ag / cnt).toInt(), (ab / cnt).toInt())
        val texScale = tex / (ppt * 4f) // one texture repeat spans 4 tiles
        fun solid(cx: Int, cy: Int) = if (cx < 0 || cy < 0 || cx >= Level.W || cy >= Level.H) true else solidish(level.tiles[cy * Level.W + cx])
        // depth from open air for occlusion
        val depth = IntArray(Level.W * Level.H) { 9 }
        val q = ArrayDeque<Int>()
        for (i in depth.indices) if (!solidish(level.tiles[i])) { depth[i] = 0; q.add(i) }
        while (q.isNotEmpty()) {
            val c = q.removeFirst(); val cx = c % Level.W; val cy = c / Level.W
            for (d in 0..3) {
                val nx = cx + intArrayOf(1, -1, 0, 0)[d]; val ny = cy + intArrayOf(0, 0, 1, -1)[d]
                if (nx !in 0 until Level.W || ny !in 0 until Level.H) continue
                val n = ny * Level.W + nx
                if (depth[n] > depth[c] + 1) { depth[n] = depth[c] + 1; q.add(n) }
            }
        }
        fun depthAt(fx: Float, fy: Float): Float {
            // bilinear depth for smooth occlusion
            val x = fx - 0.5f; val y = fy - 0.5f
            val x0 = floor(x).toInt(); val y0 = floor(y).toInt(); val tx = x - x0; val ty = y - y0
            fun d(cx: Int, cy: Int) = if (cx < 0 || cy < 0 || cx >= Level.W || cy >= Level.H) 4f else min(depth[cy * Level.W + cx], 4).toFloat()
            val a = d(x0, y0); val b = d(x0 + 1, y0); val c = d(x0, y0 + 1); val e = d(x0 + 1, y0 + 1)
            return a + (b - a) * tx + (c - a) * ty + (a - b - c + e) * tx * ty
        }
        val r = 0.24f
        for (cy in 0 until Level.H) for (cx in 0 until Level.W) {
            val isSolid = solid(cx, cy)
            val up = !solid(cx, cy - 1); val dn = !solid(cx, cy + 1); val lf = !solid(cx - 1, cy); val rt = !solid(cx + 1, cy)
            for (py in 0 until ppt) for (pxl in 0 until ppt) {
                val gx = cx * ppt + pxl; val gy = cy * ppt + py
                val fx = (pxl + 0.5f) / ppt; val fy = (py + 0.5f) / ppt
                val tu = (gx * texScale).toInt(); val tv = (gy * texScale).toInt()
                if (isSolid) {
                    // rounded outer corners (anti-aliased)
                    var cover = 1f
                    fun corner(ccx: Float, ccy: Float) {
                        val dx = fx - ccx; val dy = fy - ccy
                        val d = sqrt(dx * dx + dy * dy)
                        cover = min(cover, ((r - d) * ppt + 0.5f).coerceIn(0f, 1f))
                    }
                    if (up && lf && fx < r && fy < r) corner(r, r)
                    if (up && rt && fx > 1 - r && fy < r) corner(1 - r, r)
                    if (dn && lf && fx < r && fy > 1 - r) corner(r, 1 - r)
                    if (dn && rt && fx > 1 - r && fy > 1 - r) corner(1 - r, 1 - r)
                    if (cover <= 0f) continue
                    var c = Col.lighten(rock.at(tu, tv), 0.08f)
                    val glow = rock.glowAt(tu, tv)
                    // occlusion deeper inside the rock mass
                    val dep = depthAt(cx + fx, cy + fy)
                    val occ = ((dep - 1f) / 3f).coerceIn(0f, 1f) * 0.55f * (1f - glow)
                    c = Col.darken(c, occ)
                    // bevels along exposed edges
                    val bw = 0.13f
                    if (up && fy < bw) c = Col.lighten(c, 0.35f * (1f - fy / bw))
                    if (lf && fx < bw * 0.7f) c = Col.lighten(c, 0.15f * (1f - fx / (bw * 0.7f)))
                    if (rt && fx > 1f - bw * 0.7f) c = Col.darken(c, 0.3f * ((fx - (1f - bw * 0.7f)) / (bw * 0.7f)))
                    if (dn && fy > 1f - bw) c = Col.darken(c, 0.45f * ((fy - (1f - bw)) / bw))
                    // thin dark outline at exposed borders
                    val o = 1.2f / ppt
                    if ((up && fy < o) || (dn && fy > 1 - o) || (lf && fx < o) || (rt && fx > 1 - o)) c = Col.darken(c, 0.5f)
                    px[gy * W + gx] = Col.withA(c, (255 * cover).toInt())
                } else {
                    // textured back wall: farther away (bigger, calmer, darker) so the rock reads clearly
                    var c = wall.at((tu * 0.7f).toInt(), (tv * 0.7f).toInt())
                    c = Col.darken(Col.mix(c, wallAvg, 0.45f), 0.25f)
                    var sh = 0f
                    if (solid(cx, cy - 1)) sh = max(sh, 0.55f * (1f - fy / 0.7f).coerceIn(0f, 1f))
                    if (solid(cx - 1, cy)) sh = max(sh, 0.4f * (1f - fx / 0.55f).coerceIn(0f, 1f))
                    if (solid(cx + 1, cy)) sh = max(sh, 0.25f * ((fx - 0.6f) / 0.4f).coerceIn(0f, 1f))
                    // drop shadow cast down-right by rock
                    if (solid(cx - 1, cy - 1) && fx < 0.2f && fy < 0.25f) sh = max(sh, 0.35f)
                    c = Col.darken(c, sh)
                    px[gy * W + gx] = Col.withA(c, 130)
                }
            }
        }
        return px
    }

    private val objCache = HashMap<String, IntArray>()

    /** Square object texture (box, crate…) cut from a material at the given size. */
    fun objectPixels(name: String, size: Int): IntArray = synchronized(objCache) {
        objCache.getOrPut("$name:$size") {
            val m = Materials.get(name, 128)
            IntArray(size * size) { i -> val x = i % size; val y = i / size; m.at(x * 128 / size, y * 128 / size) }
        }
    }
}
