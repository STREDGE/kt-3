package kt3

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/** Table sine: cheap enough to call tens of thousands of times per frame on a phone. */
object FastSin {
    private const val N = 4096
    private const val K = N / 6.2831855f
    private val t = FloatArray(N + 1) { kotlin.math.sin(it / K) }
    fun sin(x: Float): Float {
        var f = x * K
        f -= kotlin.math.floor(f / N) * N
        val i = f.toInt(); val r = f - i
        return t[i] + (t[i + 1] - t[i]) * r
    }
    fun cos(x: Float): Float = sin(x + 1.5707964f)
}

/**
 * A pool rendered per pixel, like a fragment shader, at a fraction of screen
 * resolution: the surface is a plane seen from slightly above (2.5D) with a
 * moving height field — its normals give Fresnel reflection of the cave,
 * specular glints of the key light, and a far bank that darkens with depth.
 * Below the near edge the volume absorbs light with depth, carries caustics
 * and slanting rays; plasma crackles with filaments of charge, goo is thick
 * and lazy, the void is full of slowly turning stars.
 */
object LiquidShader {
    /** How deep the surface plane reaches "into" the screen, in tiles of screen height. */
    const val SHEET = 0.26f

    private fun r(c: Int) = ((c shr 16) and 255) / 255f
    private fun g(c: Int) = ((c shr 8) and 255) / 255f
    private fun b(c: Int) = (c and 255) / 255f
    private fun ss(e0: Float, e1: Float, x: Float): Float { val t = ((x - e0) / (e1 - e0)).coerceIn(0f, 1f); return t * t * (3 - 2 * t) }

    /**
     * Renders into [out] (w × h pixels, [ppt] pixels per tile) a pool from [x0] spanning the image,
     * whose image top is at world y [top]. [near] holds the near-edge surface height for every column.
     */
    fun render(out: IntArray, w: Int, h: Int, ppt: Int, x0: Float, top: Float, near: FloatArray, bottom: Float,
               kind: Int, time: Float, topC: Int, midC: Int, deepC: Int, light: Float = 1f) {
        val sin = FastSin
        val tr = r(topC); val tg = g(topC); val tb = b(topC)
        val mr = r(midC); val mg = g(midC); val mb = b(midC)
        val dr = r(deepC); val dg = g(deepC); val db = b(deepC)
        val spd = when (kind) { T.GOO -> 0.45f; T.VOID -> 0.35f; else -> 1f }
        val amp = when (kind) { T.GOO -> 0.6f; T.VOID -> 0.5f; else -> 1f }
        val t = time * spd
        // view looks slightly down onto the plane; key light from upper left, a little behind
        val sT = 0.3f; val cT = 0.954f
        val lx = -0.42f; val ly = 0.72f; val lz = 0.55f
        val px1 = 1f / ppt
        val wTiles = w * px1
        for (px in 0 until w) {
            val x = x0 + (px + 0.5f) * px1
            val yN = near[px]
            val yF = yN - SHEET + (yN - (near[0] + near[w - 1]) * 0.5f) * -0.4f
            // basin walls: the liquid is darker where the light path to the wall is long
            val edge = min(x - x0, x0 + wTiles - x)
            val wallK = 1f - ss(0f, 0.4f, edge)
            for (py in 0 until h) {
                val y = top + (py + 0.5f) * px1
                val i = py * w + px
                if (y < yF - px1) { out[i] = 0; continue }
                var cr: Float; var cg: Float; var cb: Float; var a: Float
                if (y < yN) {
                    // ---- the surface plane: z 0 near .. 1 far
                    val z = ((yN - y) / max(yN - yF, 1e-3f)).coerceIn(0f, 1f)
                    val X = x; val Z = z * 1.3f
                    // height field gradient (sum of travelling waves), analytic
                    val p1 = X * 2.3f + Z * 1.1f - t * 1.7f; val p2 = X * 3.7f - Z * 2.3f + t * 1.3f
                    val p3 = (X + Z) * 6.1f - t * 2.9f; val p4 = X * 13f + Z * 9f - t * 4.7f
                    val c1 = sin.cos(p1); val c2 = sin.cos(p2); val c3 = sin.cos(p3); val c4 = sin.cos(p4)
                    val gx = (0.12f * 2.3f * c1 + 0.08f * 3.7f * c2 + 0.035f * 6.1f * c3 + 0.012f * 13f * c4) * amp
                    val gz = (0.12f * 1.1f * c1 - 0.08f * 2.3f * c2 + 0.035f * 6.1f * c3 + 0.012f * 9f * c4) * amp
                    var nx = -gx; var ny = 1f; var nz = -gz
                    val nl = 1f / sqrt(nx * nx + ny * ny + nz * nz); nx *= nl; ny *= nl; nz *= nl
                    // view direction (0, -sT, cT): reflect it about the normal
                    val dn = -sT * ny + cT * nz
                    val rx = -2f * dn * nx; val ry = -sT - 2f * dn * ny; val rz = cT - 2f * dn * nz
                    val fres = 0.03f + 0.97f * (1f - abs(dn)).let { val q = it * it; q * q * it }
                    // environment: a dark cave, lit from above, a bright patch where the light is
                    val up = ry.coerceIn(0f, 1f)
                    var er = 0.05f + 0.22f * up; var eg = 0.06f + 0.25f * up; var eb = 0.09f + 0.32f * up
                    val rl = rx * lx + ry * ly + rz * lz
                    val win = ss(0.8f, 0.96f, rl)
                    er += win * 0.75f; eg += win * 0.78f; eb += win * 0.82f
                    // a second, cooler light from the other side: the surface reads as a mirror
                    val rl2 = rx * 0.5f + ry * 0.6f + rz * 0.62f
                    val win2 = ss(0.9f, 0.98f, rl2) * 0.35f
                    er += win2 * tr; eg += win2 * tg; eb += win2 * tb
                    // sharp sun glints that sparkle as the waves move
                    val sp = if (rl > 0.985f) ((rl - 0.985f) / 0.015f).let { it * it } * 2.2f * light else 0f
                    // what is seen through the surface: the liquid's own colour, darker far away
                    val far = 1f - 0.45f * z
                    val sr = (tr * 0.55f + mr * 0.45f) * far; val sg = (tg * 0.55f + mg * 0.45f) * far; val sb = (tb * 0.55f + mb * 0.45f) * far
                    cr = sr * (1f - fres) + er * fres + sp; cg = sg * (1f - fres) + eg * fres + sp; cb = sb * (1f - fres) + eb * fres + sp
                    // the far bank is in shade
                    val bank = ss(0.75f, 1f, z) * 0.45f
                    cr *= 1f - bank; cg *= 1f - bank; cb *= 1f - bank
                    a = 0.86f + 0.12f * fres
                    // where the surface meets the far bank: a thin bright meniscus line
                    val fe = (y - yF) / px1
                    if (fe < 1.6f) { val m = (1f - abs(fe - 0.5f) / 1.1f).coerceIn(0f, 1f) * 0.55f; cr += m * (0.5f + tr * 0.5f); cg += m * (0.5f + tg * 0.5f); cb += m * (0.5f + tb * 0.5f) }
                    // soften the far edge to the pixel
                    a *= ((y - (yF - px1)) / px1).coerceIn(0f, 1f)
                    when (kind) {
                        T.PLASMA -> { val e = 0.25f + 0.1f * sin.sin(X * 5f + t * 3f); cr += tr * e * 0.5f; cg += tg * e * 0.5f; cb += tb * e * 0.6f }
                        T.VOID -> { cr += 0.05f * fres; cb += 0.12f * fres }
                    }
                } else if (y <= bottom) {
                    // ---- the volume below the near edge
                    val d = y - yN
                    val k = 1f - exp(-d * (if (kind == T.GOO) 4f else 2.6f))
                    cr = mr + (dr - mr) * k; cg = mg + (dg - mg) * k; cb = mb + (db - mb) * k
                    // a bright skin just under the surface (forward scattering)
                    val skin = exp(-d * 18f) * 0.55f
                    cr += tr * skin; cg += tg * skin; cb += tb * skin
                    // caustics: light focused by the waves into wandering bright webs
                    val ca1 = sin.sin(x * 7.1f + t * 1.3f + 1.8f * sin.sin(x * 2.9f - t * 0.9f + d * 4f))
                    val ca2 = sin.sin(x * 5.3f - t * 1.1f + d * 7f + 1.4f * sin.sin(x * 3.7f + t * 0.7f))
                    val caus = (ca1 * ca2).let { val q = it * it; q * q } * exp(-d * 3.2f) * (if (kind == T.GOO) 0.5f else 1f)
                    cr += tr * caus * 1.1f; cg += tg * caus * 1.1f; cb += tb * caus * 1.2f
                    // light shafts slanting down from the surface
                    val shaft = (0.5f + 0.5f * sin.sin(x * 2.2f + d * 1.6f + t * 0.35f)).let { it * it * it } * exp(-d * 1.8f) * 0.18f
                    cr += tr * shaft; cg += tg * shaft; cb += tb * shaft
                    when (kind) {
                        T.PLASMA -> {
                            // filaments of charge: thin bright threads that writhe
                            var fil = 0f
                            for (q in 0 until 3) {
                                val ph = x * (7f + q * 2.3f) + sin.sin(d * (11f + q * 3f) + t * (3f + q)) * 1.8f + t * (2f + q * 0.7f) + q * 2.1f
                                val v = abs(sin.sin(ph))
                                if (v < 0.06f) fil += (1f - v / 0.06f) * (0.5f + 0.5f * sin.sin(t * 9f + q * 4f + x * 3f))
                            }
                            fil *= (1f - k * 0.6f)
                            cr += fil * 0.7f; cg += fil * 0.85f; cb += fil
                        }
                        T.GOO -> {
                            // lazy convection cells in the thick liquid
                            val cell = sin.sin(x * 4.3f + t * 0.5f) * sin.sin(d * 9f - t * 0.6f + x * 1.3f)
                            val v = cell * cell * 0.12f
                            cr += tr * v; cg += tg * v; cb += tb * v * 0.5f
                        }
                        else -> {
                            // stars turning slowly in the dark
                            val gx = ((x * 9f + sin.sin(t * 0.3f + d * 2f) * 0.6f)).toInt(); val gy = ((d * 9f + t * 0.15f)).toInt()
                            val hsh = hash(gx, gy, 77)
                            if (hsh > 0.93f) {
                                val tw = (0.5f + 0.5f * sin.sin(t * 4f + hsh * 40f))
                                val fx = (x * 9f + sin.sin(t * 0.3f + d * 2f) * 0.6f) % 1f - 0.5f; val fy = (d * 9f + t * 0.15f) % 1f - 0.5f
                                val s = max(0f, 1f - (fx * fx + fy * fy) * 14f) * tw
                                cr += s * 0.8f; cg += s * 0.6f; cb += s
                            }
                        }
                    }
                    // longer light path near the basin walls
                    val wd = 1f - wallK * 0.45f
                    cr *= wd; cg *= wd; cb *= wd
                    a = (if (kind == T.GOO) 0.95f else 0.84f) + 0.15f * k
                    // fade into the basin floor
                    a *= ((bottom - y) / (px1 * 1.5f)).coerceIn(0f, 1f)
                } else { out[i] = 0; continue }
                val ai = (a.coerceIn(0f, 1f) * 255f).toInt()
                val ri = (cr.coerceIn(0f, 1f) * 255f).toInt(); val gi = (cg.coerceIn(0f, 1f) * 255f).toInt(); val bi = (cb.coerceIn(0f, 1f) * 255f).toInt()
                out[i] = (ai shl 24) or (ri shl 16) or (gi shl 8) or bi
            }
        }
    }
}
