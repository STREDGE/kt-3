package kt3

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Realistic characters: every body part is modelled as a set of 2.5D
 * primitives (tapered capsules and ellipsoids) and rendered per pixel with
 * physically-inspired shading — normals, bump-mapped materials, key + sky +
 * rim light, specular with Fresnel, subsurface scattering, contact occlusion
 * and emission. Parts are baked once and posed with a skeleton at runtime.
 */

/** One pixel's material response; colours in sRGB 0..1. */
class Surf {
    var r = 0.5f; var g = 0.5f; var b = 0.5f
    var er = 0f; var eg = 0f; var eb = 0f
    var rough = 0.5f; var metal = 0f; var sss = 0f; var spec = 0.5f
    var bump = 0f; var alpha = 1f

    fun reset() { r = 0.5f; g = 0.5f; b = 0.5f; er = 0f; eg = 0f; eb = 0f; rough = 0.5f; metal = 0f; sss = 0f; spec = 0.5f; bump = 0f; alpha = 1f }
    fun set(hex: Int) { r = ((hex shr 16) and 255) / 255f; g = ((hex shr 8) and 255) / 255f; b = (hex and 255) / 255f }
    fun mix(hex: Int, t: Float) {
        val k = t.coerceIn(0f, 1f); if (k <= 0f) return
        r += (((hex shr 16) and 255) / 255f - r) * k; g += (((hex shr 8) and 255) / 255f - g) * k; b += ((hex and 255) / 255f - b) * k
    }
    fun mul(k: Float) { r *= k; g *= k; b *= k }
    fun emit(hex: Int, k: Float) {
        if (k <= 0f) return
        er += ((hex shr 16) and 255) / 255f * k; eg += ((hex shr 8) and 255) / 255f * k; eb += (hex and 255) / 255f * k
    }
}

/** x, y: part space (tiles); u: along the shape 0..1; v: across -1..1; w: bulge 0 (silhouette) .. 1 (faces the camera). */
fun interface Mat { fun eval(s: Surf, x: Float, y: Float, u: Float, v: Float, w: Float) }

/** Tapered capsule (ell = false: a → b, radii r0 → r1) or rotated ellipsoid (ell = true: centre a, radii b, rotation r0). */
class Prim(val ell: Boolean, val ax: Float, val ay: Float, val bx: Float, val by: Float, val r0: Float, val r1: Float,
           val z: Float, val depth: Float, val mat: Mat, val cut: Float, val box: Boolean = false)

internal fun cap(ax: Float, ay: Float, bx: Float, by: Float, r0: Float, r1: Float, z: Float, mat: Mat, depth: Float = 1f, cut: Float = 9f) =
    Prim(false, ax, ay, bx, by, r0, r1, z, depth, mat, cut)
internal fun ell(cx: Float, cy: Float, rx: Float, ry: Float, z: Float, mat: Mat, rot: Float = 0f, depth: Float = 1f, cut: Float = 9f) =
    Prim(true, cx, cy, rx, ry, rot, 0f, z, depth, mat, cut)

/** Rounded box with a bevelled (pillow) profile: centre, half sizes, corner radius, bevel width. */
internal fun box(cx: Float, cy: Float, hx: Float, hy: Float, r: Float, bevel: Float, z: Float, mat: Mat, depth: Float = 1f, cut: Float = 9f) =
    Prim(false, cx, cy, hx, hy, r, bevel, z, depth, mat, cut, box = true)

/** Additive light drawn over a part at runtime (cores, visors, eyes). */
class Glow(val part: Int, val x: Float, val y: Float, val r: Float, val color: Int, val pulse: Float, val kind: Int = 0)

/** style 1 = cute (head tilt, hands together when idle). */
class Rig(val parts: Array<List<Prim>>, val rim: Int, val glows: List<Glow>, val style: Int = 0,
          /** A creature (no skeleton): body, topper, little arms and feet; anchors in body space. */
          val creature: Boolean = false, val anchors: FloatArray = FloatArray(0))

class Baked(val w: Int, val h: Int, val left: Float, val top: Float, val ppt: Int, val px: IntArray)

object CharArt {
    const val TORSO = 0; const val HEAD = 1; const val UARM = 2; const val FARM = 3; const val THIGH = 4; const val SHIN = 5
    /** Drawn over the legs, attached to the hips (skirts). */
    const val OVER = 6
    const val PARTS = 7

    // skeleton (tiles); facing +x, y down, origin at the feet
    const val THIGH_L = 0.225f
    const val LOWER_L = 0.245f       // knee to sole
    const val HIP = 0.47f
    const val UARM_L = 0.145f
    val NECK = floatArrayOf(0.012f, -0.312f)
    val SH_NEAR = floatArrayOf(0.02f, -0.272f)
    val SH_FAR = floatArrayOf(-0.045f, -0.268f)
    val HIP_NEAR = floatArrayOf(0.025f, -0.02f)
    val HIP_FAR = floatArrayOf(-0.03f, -0.025f)
    const val ELBOW = 0.145f

    /** Pose slots. */
    const val P_HX = 0; const val P_HY = 1; const val P_TORSO = 2; const val P_HEAD = 3
    const val P_THN = 4; const val P_KNN = 5; const val P_THF = 6; const val P_KNF = 7
    const val P_SHN = 8; const val P_ELN = 9; const val P_SHF = 10; const val P_ELF = 11
    /** Swing of skirts and other hanging cloth (trails behind the motion). */
    const val P_SWAY = 12
    const val POSE = 13

    const val PPT = 300

    private val rigs = HashMap<Int, Rig>()
    fun rig(who: Int, skin: Int): Rig = synchronized(rigs) {
        rigs.getOrPut(who * 8 + skin) {
            when {
                who == ION && skin == 1 -> novaCreature()
                who == ION && skin == 2 -> voltCreature()
                who == ION && skin == 3 -> volt()
                who == ION -> ionCreature()
                skin == 1 -> lianaCreature()
                skin == 2 -> jellyCreature()
                skin == 3 -> spore()
                else -> sporeCreature()
            }
        }
    }

    private val baked = HashMap<String, Baked>()
    fun part(who: Int, skin: Int, part: Int, far: Boolean): Baked = synchronized(baked) {
        val key = "$who/$skin/$part/$far"
        baked[key] ?: run {
            val near = baked.getOrPut("$who/$skin/$part/false") { bake(rig(who, skin).parts[part], PPT, rig(who, skin).rim) }
            if (!far) near else {
                val px = IntArray(near.px.size) { i ->
                    val c = near.px[i]
                    val r = (((c shr 16) and 255) * 0.56f).toInt(); val g = (((c shr 8) and 255) * 0.58f).toInt(); val b = ((c and 255) * 0.66f).toInt()
                    (c and -0x1000000) or (r shl 16) or (g shl 8) or b
                }
                Baked(near.w, near.h, near.left, near.top, near.ppt, px).also { baked[key] = it }
            }
        }
    }

    // ------------------------------------------------------------------ pose

    /** Fills [out] with the target pose for the given movement state. */
    fun pose(out: FloatArray, vx: Float, walk: Float, grounded: Boolean, vy: Float, push: Boolean, time: Float, seed: Int, style: Int = 0) {
        val a = (abs(vx) / Phys.RUN).coerceIn(0f, 1f)
        out[P_HX] = 0f
        out[P_SWAY] = 0.18f * a + 0.05f * a * sin(walk * 2f) + 0.02f * sin(time * 1.3f + seed) + (if (!grounded) (if (vy > 0f) -0.08f else 0.06f) else 0f)
        if (!grounded) {
            if (vy < 0f) {
                out[P_TORSO] = 0.12f; out[P_HEAD] = -0.1f
                out[P_THN] = -1.05f; out[P_KNN] = 1.55f; out[P_THF] = 0.3f; out[P_KNF] = 0.95f
                out[P_SHN] = -2.5f; out[P_ELN] = -0.35f; out[P_SHF] = -1.8f; out[P_ELF] = -0.6f
            } else {
                val fl = sin(time * 13f + seed) * 0.18f
                out[P_TORSO] = 0.05f; out[P_HEAD] = 0.05f
                out[P_THN] = -0.5f; out[P_KNN] = 0.75f; out[P_THF] = 0.22f; out[P_KNF] = 0.45f
                out[P_SHN] = -2.1f + fl; out[P_ELN] = -0.55f; out[P_SHF] = -2.7f - fl; out[P_ELF] = -0.4f
            }
            out[P_HY] = HIP + HIP_NEAR[1]
        } else {
            if (a > 0.04f) {
                val s = sin(walk); val c = cos(walk)
                val amp = 0.25f + 0.4f * a
                out[P_THN] = -amp * s; out[P_THF] = amp * s
                out[P_KNN] = a * 0.15f + (0.3f + 1.1f * a) * max(0f, c)
                out[P_KNF] = a * 0.15f + (0.3f + 1.1f * a) * max(0f, -c)
                out[P_SHN] = (0.3f + 0.45f * a) * s; out[P_SHF] = -(0.3f + 0.45f * a) * s
                out[P_ELN] = -(0.35f + 0.9f * a); out[P_ELF] = -(0.35f + 0.9f * a)
                out[P_TORSO] = 0.04f + 0.14f * a + 0.025f * sin(walk * 2f); out[P_HEAD] = -0.1f * a
            } else {
                val br = sin(time * 2.1f + seed * 1.3f)
                out[P_THN] = -0.1f; out[P_KNN] = 0.1f; out[P_THF] = 0.13f; out[P_KNF] = 0.06f
                out[P_SHN] = -0.08f + 0.02f * br; out[P_ELN] = -0.2f - 0.03f * br; out[P_SHF] = 0.1f - 0.02f * br; out[P_ELF] = -0.16f
                out[P_TORSO] = 0.015f + 0.012f * br; out[P_HEAD] = -0.02f + 0.02f * sin(time * 0.7f + seed)
                if (style == 1) {
                    // shy and sweet: hands together in front, one knee bent inwards, head tilted
                    out[P_THN] = -0.04f; out[P_KNN] = 0.22f; out[P_THF] = 0.06f; out[P_KNF] = 0.04f
                    out[P_SHN] = -0.22f + 0.02f * br; out[P_ELN] = -0.42f; out[P_SHF] = -0.16f - 0.02f * br; out[P_ELF] = -0.5f
                    out[P_HEAD] = 0.1f + 0.04f * sin(time * 0.8f + seed)
                }
            }
            if (push) {
                out[P_TORSO] += 0.3f; out[P_HEAD] -= 0.25f
                out[P_SHN] = -1.45f; out[P_ELN] = -0.15f; out[P_SHF] = -1.3f; out[P_ELF] = -0.2f
            }
            // plant the lowest foot on the ground
            plant(out)
        }
    }

    private fun legReach(th: Float, kn: Float) = THIGH_L * cos(th) + LOWER_L * cos(th + kn)

    /** Sets the hip height so the lowest foot stands on the ground. */
    fun plant(p: FloatArray) {
        p[P_HY] = max(legReach(p[P_THN], p[P_KNN]) + HIP_NEAR[1], legReach(p[P_THF], p[P_KNF]) + HIP_FAR[1])
    }

    // ------------------------------------------------------------------ baking

    private class Geo { var e = 0f; var z = 0f; var zTop = 0f; var nx = 0f; var ny = 0f; var nz = 1f; var u = 0f; var v = 0f; var w = 0f }

    private fun sdBox(p: Prim, x: Float, y: Float): Float {
        val qx = abs(x - p.ax) - (p.bx - p.r0); val qy = abs(y - p.ay) - (p.by - p.r0)
        val ox = max(qx, 0f); val oy = max(qy, 0f)
        return sqrt(ox * ox + oy * oy) + min(max(qx, qy), 0f) - p.r0
    }

    private fun geo(p: Prim, x: Float, y: Float, o: Geo) {
        if (p.box) {
            val d = sdBox(p, x, y)
            val eps = 0.002f
            var gx = sdBox(p, x + eps, y) - sdBox(p, x - eps, y); var gy = sdBox(p, x, y + eps) - sdBox(p, x, y - eps)
            val gl = sqrt(gx * gx + gy * gy).coerceAtLeast(1e-6f); gx /= gl; gy /= gl
            val inset = -d; val b = p.r1
            o.e = inset
            val t = (1f - inset / b).coerceIn(0f, 1f)
            val hh = b * sqrt(max(0f, 1f - t * t))
            val slope = t / max(sqrt(max(0f, 1f - t * t)), 0.06f)
            val nx = gx * slope * p.depth; val ny = gy * slope * p.depth
            val nl = sqrt(nx * nx + ny * ny + 1f)
            o.nx = nx / nl; o.ny = ny / nl; o.nz = 1f / nl
            o.z = p.z + p.depth * hh; o.zTop = p.z + p.depth * b
            o.u = ((y - (p.ay - p.by)) / (2f * p.by)).coerceIn(0f, 1f); o.v = ((x - p.ax) / p.bx).coerceIn(-1f, 1f); o.w = hh / b
            o.e = min(o.e, p.cut - y)
            return
        }
        if (!p.ell) {
            val dx0 = p.bx - p.ax; val dy0 = p.by - p.ay
            val l2 = dx0 * dx0 + dy0 * dy0
            val t = if (l2 < 1e-9f) 0f else (((x - p.ax) * dx0 + (y - p.ay) * dy0) / l2).coerceIn(0f, 1f)
            val qx = p.ax + dx0 * t; val qy = p.ay + dy0 * t
            val r = p.r0 + (p.r1 - p.r0) * t
            val dx = x - qx; val dy = y - qy
            val d2 = dx * dx + dy * dy
            o.e = r - sqrt(d2)
            val hh = sqrt(max(0f, r * r - d2))
            o.z = p.z + p.depth * hh
            o.zTop = p.z + p.depth * max(p.r0, p.r1)
            val nx = p.depth * dx; val ny = p.depth * dy
            val nl = sqrt(nx * nx + ny * ny + hh * hh).coerceAtLeast(1e-6f)
            o.nx = nx / nl; o.ny = ny / nl; o.nz = hh / nl
            o.u = t
            o.v = if (l2 < 1e-9f) dx / r else ((dx0 * dy - dy0 * dx) / sqrt(l2)) / r
            o.w = hh / r
        } else {
            val c = cos(p.r0); val sn = sin(p.r0)
            val px = x - p.ax; val py = y - p.ay
            val lx = px * c + py * sn; val ly = -px * sn + py * c
            val ex = lx / p.bx; val ey = ly / p.by
            val q = ex * ex + ey * ey
            val gx = ex / p.bx; val gy = ey / p.by
            val gl = sqrt(gx * gx + gy * gy).coerceAtLeast(1e-3f)
            o.e = (1f - q) / (2f * gl)
            val hh = sqrt(max(0f, 1f - q))
            val dd = p.depth * min(p.bx, p.by)
            o.z = p.z + dd * hh; o.zTop = p.z + dd
            val nlx = dd * gx; val nly = dd * gy
            val wx = nlx * c - nly * sn; val wy = nlx * sn + nly * c
            val nl = sqrt(wx * wx + wy * wy + hh * hh).coerceAtLeast(1e-6f)
            o.nx = wx / nl; o.ny = wy / nl; o.nz = hh / nl
            o.u = (ey + 1f) / 2f; o.v = ex; o.w = hh
        }
        o.e = min(o.e, p.cut - y)
    }

    private val L = norm(0.35f, -0.75f, 0.56f)
    private val H = norm(L[0], L[1], L[2] + 1f)
    private fun norm(x: Float, y: Float, z: Float): FloatArray { val l = sqrt(x * x + y * y + z * z); return floatArrayOf(x / l, y / l, z / l) }

    fun bake(prims: List<Prim>, ppt: Int, rim: Int): Baked {
        if (prims.isEmpty()) return Baked(1, 1, 0f, 0f, ppt, IntArray(1))
        var x0 = 9f; var y0 = 9f; var x1 = -9f; var y1 = -9f
        for (p in prims) {
            val r = if (p.box) 0f else if (p.ell) max(p.bx, p.by) else max(p.r0, p.r1)
            val bx0 = if (p.box) p.ax - p.bx else if (p.ell) p.ax else min(p.ax, p.bx); val bx1 = if (p.box) p.ax + p.bx else if (p.ell) p.ax else max(p.ax, p.bx)
            val by0 = if (p.box) p.ay - p.by else if (p.ell) p.ay else min(p.ay, p.by); val by1 = if (p.box) p.ay + p.by else if (p.ell) p.ay else max(p.ay, p.by)
            x0 = min(x0, bx0 - r); x1 = max(x1, bx1 + r); y0 = min(y0, by0 - r); y1 = max(y1, by1 + r)
        }
        val pad = 2f / ppt
        x0 -= pad; y0 -= pad; x1 += pad; y1 += pad
        val w = ((x1 - x0) * ppt).toInt() + 1; val h = ((y1 - y0) * ppt).toInt() + 1
        val out = IntArray(w * h)
        val n = prims.size
        val gs = Array(n) { Geo() }
        val tmp = Geo()
        val s = Surf(); val sb = Surf()
        val px1 = 1f / ppt
        val rimR = ((rim shr 16) and 255) / 255f; val rimG = ((rim shr 8) and 255) / 255f; val rimB = (rim and 255) / 255f
        val col = FloatArray(4); val col2 = FloatArray(4)

        fun shade(i: Int, x: Float, y: Float, o: FloatArray) {
            val p = prims[i]; val gg = gs[i]
            s.reset(); p.mat.eval(s, x, y, gg.u, gg.v, gg.w)
            // bump-mapped normal from the material's height
            geo(p, x + px1, y, tmp); sb.reset(); p.mat.eval(sb, x + px1, y, tmp.u, tmp.v, tmp.w); val b1 = sb.bump
            geo(p, x, y + px1, tmp); sb.reset(); p.mat.eval(sb, x, y + px1, tmp.u, tmp.v, tmp.w); val b2 = sb.bump
            var nx = gg.nx - (b1 - s.bump) * ppt * gg.nz
            var ny = gg.ny - (b2 - s.bump) * ppt * gg.nz
            var nz = gg.nz
            val nl = sqrt(nx * nx + ny * ny + nz * nz).coerceAtLeast(1e-6f); nx /= nl; ny /= nl; nz /= nl
            // contact occlusion from neighbouring primitives in front
            var occ = 0f
            for (j in 0 until n) {
                if (j == i) continue
                val o2 = gs[j]
                if (o2.e < 0f) {
                    val dz = o2.zTop - gg.z
                    if (dz > 0.002f) occ += exp(-(-o2.e) / 0.02f) * (dz / 0.05f).coerceIn(0f, 1f) * 0.55f
                } else if (o2.z < gg.z) {
                    occ += exp(-(gg.z - o2.z) / 0.008f) * 0.35f
                }
            }
            val ao = (1f - occ).coerceIn(0.3f, 1f) * (0.8f + 0.2f * nz)
            // linear albedo
            val ar = s.r * s.r; val ag = s.g * s.g; val ab = s.b * s.b
            val ndl = nx * L[0] + ny * L[1] + nz * L[2]
            val wrap = s.sss * 0.6f
            val diff = max(0f, (ndl + wrap) / (1f + wrap))
            val up = 0.5f - 0.5f * ny
            val ambR = 0.05f + 0.15f * up; val ambG = 0.05f + 0.18f * up; val ambB = 0.07f + 0.26f * up
            val kd = (1f - s.metal)
            var r = ar * kd * (1.25f * diff + ambR * (0.6f + 0.4f * nz)) * ao
            var g = ag * kd * (1.2f * diff + ambG * (0.6f + 0.4f * nz)) * ao
            var b = ab * kd * (1.12f * diff + ambB * (0.6f + 0.4f * nz)) * ao
            // specular (Blinn-Phong) with Fresnel
            val nh = max(0f, nx * H[0] + ny * H[1] + nz * H[2])
            val rough = s.rough.coerceIn(0.03f, 1f)
            val shin = 2f / (rough * rough * rough + 0.004f)
            val sp = nh.pow(min(shin, 600f)) * (1f - rough * 0.75f) * s.spec * 1.6f * (if (ndl > 0f) 1f else 0.2f)
            val fres = (1f - nz).pow(4f)
            val f0r = 0.04f + (ar - 0.04f) * s.metal; val f0g = 0.04f + (ag - 0.04f) * s.metal; val f0b = 0.04f + (ab - 0.04f) * s.metal
            val fr = f0r + (1f - f0r) * fres; val fg = f0g + (1f - f0g) * fres; val fb = f0b + (1f - f0b) * fres
            val sao = sqrt(ao)
            r += sp * (s.metal * ar + (1f - s.metal)) * 1.1f * sao
            g += sp * (s.metal * ag + (1f - s.metal)) * 1.05f * sao
            b += sp * (s.metal * ab + (1f - s.metal)) * 1.0f * sao
            // environment reflection (dark cave below, cool light above)
            val env = (0.03f + 0.25f * up) * (1f - rough) * s.spec
            r += env * fr * sao; g += env * fg * 1.05f * sao; b += env * fb * 1.2f * sao
            // metals reflect their surroundings with their own colour
            r += s.metal * ar * (0.08f + 0.3f * up) * (1f - rough * 0.5f) * sao
            g += s.metal * ag * (0.08f + 0.3f * up) * (1f - rough * 0.5f) * sao
            b += s.metal * ab * (0.1f + 0.34f * up) * (1f - rough * 0.5f) * sao
            // rim light from the level's glow behind the character
            val rk = (1f - nz).pow(2.5f) * (0.35f + 0.65f * up) * 0.6f * (0.4f + 0.6f * s.spec)
            r += rimR * rimR * rk; g += rimG * rimG * rk; b += rimB * rimB * rk
            // subsurface: light leaking through thin edges in the material's own colour
            if (s.sss > 0f) {
                val t = s.sss * (0.25f + 0.75f * (1f - nz) * (1f - nz)) * 0.35f
                r += ar * t; g += ag * t; b += ab * t
            }
            // filmic shoulder, back to sRGB, add emission
            r = r / (1f + 0.25f * r); g = g / (1f + 0.25f * g); b = b / (1f + 0.25f * b)
            o[0] = sqrt(r) * 1.12f + s.er; o[1] = sqrt(g) * 1.12f + s.eg; o[2] = sqrt(b) * 1.12f + s.eb
            o[3] = (s.alpha + (1f - s.alpha) * (1f - nz).pow(2f)).coerceIn(0f, 1f)
        }

        for (py in 0 until h) for (pxi in 0 until w) {
            val x = x0 + (pxi + 0.5f) * px1; val y = y0 + (py + 0.5f) * px1
            var cov = -9f; var best = -1; var bz = -9f; var bestE = -9f; var bestEi = -1
            for (i in 0 until n) {
                val gg = gs[i]; geo(prims[i], x, y, gg)
                if (gg.e > cov) cov = gg.e
                if (gg.e > bestE) { bestE = gg.e; bestEi = i }
                if (gg.e > -0.5f * px1 && gg.z > bz) { bz = gg.z; best = i }
            }
            val ca = (cov * ppt + 0.5f).coerceIn(0f, 1f)
            if (ca <= 0f) continue
            if (best < 0) best = bestEi
            shade(best, x, y, col)
            var a = ca * col[3]
            val be = gs[best].e * ppt
            if (be < 0.5f) {
                // edge of the front primitive over another one: blend for clean inner edges
                var second = -1; var sz = -9f
                for (i in 0 until n) if (i != best && gs[i].e > 0f && gs[i].z > sz) { sz = gs[i].z; second = i }
                if (second >= 0) {
                    shade(second, x, y, col2)
                    val k = (be + 0.5f).coerceIn(0f, 1f)
                    for (c in 0..2) col[c] = col2[c] + (col[c] - col2[c]) * k
                    a = col2[3] + (col[3] - col2[3]) * k
                }
            }
            val ri = (col[0] * 255f).toInt().coerceIn(0, 255); val gi = (col[1] * 255f).toInt().coerceIn(0, 255); val bi = (col[2] * 255f).toInt().coerceIn(0, 255)
            out[py * w + pxi] = ((a * 255f).toInt().coerceIn(0, 255) shl 24) or (ri shl 16) or (gi shl 8) or bi
        }
        return Baked(w, h, x0, y0, ppt, out)
    }

    // ------------------------------------------------------------------ materials

    private fun vn(x: Float, y: Float, s: Int) = Noise.value(x + 517f, y + 733f, 1 shl 14, s)
    private fun fbm(x: Float, y: Float, s: Int, o: Int = 3): Float {
        var sum = 0f; var a = 1f; var f = 1f; var nn = 0f
        for (i in 0 until o) { sum += vn(x * f, y * f, s + i * 31) * a; nn += a; a *= 0.5f; f *= 2.03f }
        return sum / nn
    }
    private fun ridge(x: Float, y: Float, s: Int): Float { val k = 1f - abs(fbm(x, y, s) * 2f - 1f); return k * k }
    private fun sm(e0: Float, e1: Float, x: Float): Float { val t = ((x - e0) / (e1 - e0)).coerceIn(0f, 1f); return t * t * (3 - 2 * t) }
    private fun frac(x: Float) = x - floor(x)
    private val wor = FloatArray(3)
    private fun worley(x: Float, y: Float, k: Float, seed: Int): FloatArray { Noise.worley((x + 16f) * k / 256f, (y + 16f) * k / 256f, 256, seed, wor); return wor }

    /** Woven technical fabric with soft folds. */
    private fun fabric(hex: Int, seed: Int, folds: Float = 1f) = Mat { s, x, y, _, _, _ ->
        s.set(hex)
        val n = fbm(x * 45f, y * 45f, seed)
        s.mul(0.84f + 0.26f * n)
        val weave = (sin(x * 700f) * sin(y * 700f)) * 0.5f + 0.5f
        s.mul(0.95f + 0.07f * weave)
        s.bump = 0.0012f * fbm(x * 140f, y * 140f, seed + 9, 2) + 0.0045f * folds * fbm(x * 10f, y * 26f, seed + 5)
        s.rough = 0.85f; s.spec = 0.28f
    }

    /** Painted / ceramic armour plate with seams, wear and an optional light strip. */
    private fun plate(hex: Int, glow: Int, seed: Int, seams: Float, glowV: Float = 0.45f, rough: Float = 0.3f) = Mat { s, x, y, u, v, _ ->
        s.set(hex)
        s.mul(0.93f + 0.1f * fbm(x * 30f, y * 30f, seed))
        val wear = ridge(x * 26f, y * 64f, seed + 3)
        if (wear > 0.78f) s.mix(0xFFFFFF, (wear - 0.78f) * 1.4f)
        s.mul(1f - 0.14f * sm(0.55f, 1f, u))
        s.bump = 0.0006f * fbm(x * 90f, y * 90f, seed + 7, 2)
        if (seams > 0f) {
            val f = frac(u * seams); val d = min(f, 1f - f)
            val seam = 1f - sm(0f, 0.06f, d)
            s.bump -= 0.0022f * seam; s.mul(1f - 0.5f * seam)
        }
        if (glow != 0) {
            val k = (1f - sm(0.035f, 0.08f, abs(v - glowV))) * sm(0.12f, 0.22f, u) * (1f - sm(0.78f, 0.88f, u))
            s.mix(glow, k); s.emit(glow, k * 0.95f); s.bump -= 0.001f * k
        }
        s.rough = rough; s.spec = 0.8f
    }

    /** Brushed / machined metal. */
    private fun metal(hex: Int, seed: Int, rough: Float, brushed: Float = 1f) = Mat { s, x, y, u, v, _ ->
        s.set(hex)
        val br = fbm(u * 5f + x * 3f, v * 22f + y * 3f, seed, 3)
        s.mul(0.86f + 0.24f * br * brushed + 0.06f * fbm(x * 60f, y * 60f, seed + 2))
        s.bump = 0.0005f * br
        s.metal = 0.92f; s.rough = rough; s.spec = 1f
    }

    private fun rubber(hex: Int, seed: Int) = Mat { s, x, y, u, _, _ ->
        s.set(hex); s.mul(0.9f + 0.15f * fbm(x * 60f, y * 60f, seed))
        s.bump = 0.0015f * (0.5f + 0.5f * sin(u * 70f)) + 0.0006f * fbm(x * 120f, y * 120f, seed)
        s.rough = 0.7f; s.spec = 0.35f
    }

    private fun emissive(hex: Int, k: Float, core: Int = 0xFFFFFF) = Mat { s, _, _, u, v, w ->
        s.set(hex); s.emit(hex, k * (0.6f + 0.4f * w)); s.emit(core, max(0f, w - 0.55f) * 1.6f * k)
        s.rough = 0.1f; s.spec = 1f
    }

    // ================================================================== chain links
    private val linkCache = HashMap<Boolean, Baked>()

    /** One forged steel link, face-on (an open oval ring) or edge-on (a thick bar), shaded like the characters. */
    fun chainLink(face: Boolean): Baked = synchronized(linkCache) {
        linkCache.getOrPut(face) {
            val steel = Mat { s, x, y, u, v, w ->
                s.set(0x8E96A2); s.mix(0xD8DEE8, w * 0.25f)
                s.mul(0.88f + 0.2f * fbm(x * 90f, y * 90f, 171))
                // pitting, rust in the crevices and a worn bright band where links rub
                val rust = fbm(x * 40f + 3f, y * 40f, 172)
                if (rust > 0.7f) { val k = sm(0.7f, 0.8f, rust); s.mix(0x7A4424, k * 0.7f); s.metal = 0.9f - k * 0.7f; s.rough = 0.3f + k * 0.5f } else { s.metal = 0.9f; s.rough = 0.26f }
                s.bump = 0.0004f * fbm(x * 200f, y * 200f, 173)
                s.spec = 1f
            }
            val r = 0.03f
            val prims = ArrayList<Prim>()
            if (face) {
                val hx = 0.055f; val hy = 0.05f
                prims += cap(-hx, -hy, hx, -hy, r, r, 0f, steel)
                prims += cap(-hx, hy, hx, hy, r, r, 0f, steel)
                for (side in arrayOf(-1f, 1f)) {
                    val n = 6
                    for (k in 0 until n) {
                        val a0 = (-PI / 2 + PI * k / n).toFloat(); val a1 = (-PI / 2 + PI * (k + 1) / n).toFloat()
                        prims += cap(side * (hx + cos(a0) * hy), sin(a0) * hy, side * (hx + cos(a1) * hy), sin(a1) * hy, r, r, 0f, steel)
                    }
                }
            } else {
                prims += cap(-0.105f, 0f, 0.105f, 0f, r * 1.05f, r * 1.05f, 0f, steel)
            }
            bake(prims, 640, 0xB8C8E0)
        }
    }

    // ================================================================== the original creatures (cute, plush, squishable)

    // anchors: topper x, y; near arm x, y; far arm x; near foot x; far foot x; body lift
    private fun anchors(topX: Float, topY: Float, armX: Float, armY: Float, armFar: Float, footX: Float, footFar: Float, lift: Float = 0.05f) =
        floatArrayOf(topX, topY, armX, armY, armFar, footX, footFar, lift)

    private fun creature(body: ArrayList<Prim>, top: ArrayList<Prim>, arm: ArrayList<Prim>, foot: ArrayList<Prim>, rim: Int, glows: List<Glow>, a: FloatArray, style: Int = 0): Rig {
        val parts = Array<List<Prim>>(PARTS) { emptyList() }
        parts[TORSO] = body; parts[HEAD] = top; parts[UARM] = arm; parts[SHIN] = foot
        return Rig(parts, rim, glows, style, creature = true, anchors = a)
    }

    /** Soft, velvety plush: smooth colour, a lighter belly, a fuzzy sheen at the rim, light passing through. */
    private fun plush(s: Surf, x: Float, y: Float, w: Float, base: Int, light: Int, seed: Int) {
        s.set(base); s.mix(light, w * w * 0.5f)
        s.mul(0.97f + 0.05f * fbm(x * 14f, y * 14f, seed))
        s.mix(Col.lighten(Col.rgb(light), 0.3f) and 0xFFFFFF, (1f - w).pow(3f) * 0.35f)      // velvet sheen at the silhouette
        s.bump = 0.0002f * fbm(x * 120f, y * 120f, seed + 1)
        s.rough = 0.55f; s.spec = 0.5f; s.sss = 1f
    }

    /** Big, glossy, friendly eyes: a soft dark outline, a huge iris with a glow at the bottom, two big catch-lights. */
    private fun cuteEye(s: Surf, x: Float, y: Float, ex: Float, ey: Float, rx: Float, ry: Float, iris: Int, irisDark: Int): Boolean {
        val dx = (x - ex) / rx; val dy = (y - ey) / ry
        val d = sqrt(dx * dx + dy * dy)
        if (d >= 1.07f) return false
        if (d > 0.95f) { s.set(0x22161E); s.rough = 0.5f; s.spec = 0.4f; s.sss = 0f; return true }
        s.set(0xFFFFFF); s.mul(1f - 0.25f * sm(0f, -0.9f, dy)); s.sss = 0f
        val ix = (x - (ex + 0.1f * rx)) / rx; val iy = (y - (ey + 0.06f * ry)) / ry
        val di = sqrt(ix * ix + iy * iy)
        if (di < 0.76f) {
            val t = di / 0.76f
            s.set(iris)
            s.mix(irisDark, sm(0.2f, -0.7f, iy) * 0.75f)                   // darker under the upper lid
            s.mix(Col.lighten(Col.rgb(iris), 0.5f) and 0xFFFFFF, sm(0.15f, 0.7f, iy) * 0.6f)  // glow pooling at the bottom
            if (t > 0.88f) s.mix(irisDark, (t - 0.88f) / 0.12f * 0.7f)
            if (di < 0.36f) { s.set(0x0A0810); s.mix(irisDark, sm(0.36f, 0.2f, di) * 0.0f) }
        }
        // catch-lights: a big soft one up-left, a small round one below
        val h1 = ((ix + 0.3f) / 0.3f).let { it * it } + ((iy + 0.32f) / 0.26f).let { it * it }
        if (h1 < 1f) { s.set(0xFFFFFF); s.emit(0xFFFFFF, 0.9f * (1f - h1 * 0.4f)) }
        val h2 = ((ix - 0.3f) / 0.13f).let { it * it } + ((iy - 0.33f) / 0.12f).let { it * it }
        if (h2 < 1f) { s.set(0xFFFFFF); s.emit(0xFFFFFF, 0.7f) }
        s.rough = 0.05f; s.spec = 1.3f
        return true
    }

    /** Rosy cheeks and a tiny smile. */
    private fun cuteFace(s: Surf, x: Float, y: Float, cheeks: FloatArray, my: Float, mx: Float, blush: Int = 0xFF7A9A) {
        for (k in 0 until cheeks.size / 2) {
            val cx = cheeks[k * 2]; val cy = cheeks[k * 2 + 1]
            val d = sqrt(((x - cx) / 0.06f).let { it * it } + ((y - cy) / 0.035f).let { it * it })
            if (d < 1f) s.mix(blush, 0.55f * (1f - d * d))
        }
        // a little "w" smile
        val dx = x - mx
        val ly = my + 0.012f * abs(sin(dx / 0.022f * PI.toFloat() / 2f))
        if (abs(dx) < 0.03f && abs(y - ly) < 0.0045f) { s.set(0x3A1420); s.rough = 0.4f; s.sss = 0f }
    }

    private fun face(s: Surf, x: Float, y: Float, ey: Float, iris: Int, irisDark: Int, big: Float = 1f): Boolean {
        cuteFace(s, x, y, floatArrayOf(0.21f, ey + 0.1f, -0.13f, ey + 0.1f), ey + 0.1f, 0.05f)
        return cuteEye(s, x, y, 0.13f, ey, 0.085f * big, 0.1f * big, iris, irisDark) || cuteEye(s, x, y, -0.07f, ey, 0.072f * big, 0.1f * big, iris, irisDark)
    }

    private fun nub(base: Int, light: Int, seed: Int) = Mat { s, x, y, _, _, w -> plush(s, x, y, w, base, light, seed) }

    /** Ion: a round, squishy ball of friendly plasma that glows softly from inside, with one curly tuft. */
    private fun ionCreature(): Rig {
        val skin = Mat { s, x, y, u, v, w ->
            plush(s, x, y, w, 0x2A7CE8, 0xA8E4FF, 101)
            val d = sqrt((x - 0.02f) * (x - 0.02f) + (y + 0.3f) * (y + 0.3f)) / 0.3f
            if (d < 1f) s.emit(0xBFF0FF, (1f - d) * (1f - d) * 0.35f)
            s.rough = 0.35f; s.spec = 0.8f
            face(s, x, y, -0.4f, 0x2A6AE0, 0x0A1A4A)
        }
        val tuft = Mat { s, x, y, _, _, w -> plush(s, x, y, w, 0x4A9CFF, 0xD8F4FF, 102); s.emit(0x9FE4FF, 0.25f * w) }
        val body = arrayListOf(ell(0f, -0.36f, 0.37f, 0.36f, 0f, skin, depth = 0.95f))
        val top = arrayListOf(cap(0f, 0.04f, 0.05f, -0.1f, 0.06f, 0.035f, 0f, tuft), cap(0.05f, -0.1f, 0.12f, -0.12f, 0.035f, 0.018f, 0.01f, tuft))
        return creature(body, top, arrayListOf(ell(0f, 0.05f, 0.055f, 0.07f, 0f, nub(0x2A7CE8, 0x8FD4FF, 103))),
            arrayListOf(ell(0.02f, 0.035f, 0.1f, 0.05f, 0f, nub(0x1E64C8, 0x7FC4FF, 104))), 0x7FD8FF, listOf(
                Glow(TORSO, 0.02f, -0.3f, 0.34f, 0x7FE8FF, 2.6f),
                Glow(TORSO, 0.13f, -0.4f, 0.085f, 0x3A8AF0, 0f, 4),
                Glow(TORSO, -0.07f, -0.4f, 0.072f, 0x3A8AF0, 0f, 4),
            ), anchors(0f, -0.7f, 0.33f, -0.26f, -0.31f, 0.13f, -0.12f), style = 4)
    }

    /** Nova: a smooth, rounded crystal friend with soft facets and a little crystal sprout on top. */
    private fun novaCreature(): Rig {
        val skin = Mat { s, x, y, u, v, w ->
            plush(s, x, y, w, 0x7EC8F8, 0xEAF8FF, 111)
            val c = worley(x, y, 7f, 112)
            val ax = (hash((c[2] * 9973f).toInt(), 112, 1) - 0.5f) * 0.25f; val ay = (hash((c[2] * 9973f).toInt(), 112, 2) - 0.5f) * 0.25f
            s.bump = x * ax + y * ay
            s.mix(0xF4FCFF, (1f - sm(0f, 0.03f, c[1] - c[0])) * 0.12f)
            s.rough = 0.12f; s.spec = 1.2f; s.alpha = 0.97f
            face(s, x, y, -0.4f, 0x3A90E8, 0x0E2A5A)
        }
        val sprout = crystal(0xBFE8FF, 0x7FC8FF, 113, 0.92f, cells = 14f, edgeK = 0.2f)
        val body = arrayListOf(ell(0f, -0.36f, 0.37f, 0.36f, 0f, skin, depth = 0.95f))
        val top = arrayListOf(cap(0f, 0.04f, 0.05f, -0.16f, 0.06f, 0.012f, 0f, sprout), cap(0.06f, 0.04f, 0.14f, -0.06f, 0.035f, 0.008f, 0.01f, sprout))
        return creature(body, top, arrayListOf(ell(0f, 0.05f, 0.055f, 0.07f, 0f, nub(0x7EC8F8, 0xD8F2FF, 114))),
            arrayListOf(ell(0.02f, 0.035f, 0.1f, 0.05f, 0f, nub(0x5AA8E0, 0xB8E4FF, 115))), 0x9FDBFF, listOf(
                Glow(TORSO, 0.02f, -0.32f, 0.32f, 0xBFE8FF, 2.2f),
                Glow(HEAD, 0.02f, -0.1f, 0.22f, 0xFFF0B0, 2.5f, 7),
                Glow(TORSO, 0.13f, -0.4f, 0.085f, 0x8ACFF8, 0f, 4),
                Glow(TORSO, -0.07f, -0.4f, 0.072f, 0x8ACFF8, 0f, 4),
            ), anchors(-0.06f, -0.7f, 0.33f, -0.26f, -0.31f, 0.13f, -0.12f))
    }

    /** Volt: a little rounded robot of glossy white plastic with big LED eyes and pink LED cheeks. */
    private fun voltCreature(): Rig {
        val shell = Mat { s, x, y, u, v, w ->
            s.set(0xE6ECF4); s.mix(0xFFFFFF, w * 0.3f); s.mul(0.97f + 0.04f * fbm(x * 20f, y * 20f, 121))
            s.rough = 0.25f; s.spec = 0.9f; s.sss = 0.2f
            if (abs(y + 0.18f) < 0.003f) { s.mul(0.7f); s.bump -= 0.001f }
        }
        val visor = Mat { s, x, y, u, v, _ ->
            s.set(0x0A0E18); s.rough = 0.04f; s.spec = 1.3f
            for ((ex, er) in arrayOf(0.12f to 0.07f, -0.06f to 0.058f)) {
                val dx = (x - ex) / er; val dy = (y + 0.4f) / 0.075f
                val d = dx * dx + dy * dy
                if (d < 1f) {
                    s.set(0x7FEFFF); s.emit(0x7FEFFF, 1.1f * (1f - d * 0.4f))
                    if ((dx + 0.35f) * (dx + 0.35f) + (dy + 0.35f) * (dy + 0.35f) < 0.08f) { s.set(0xFFFFFF); s.emit(0xFFFFFF, 1f) }
                }
            }
            for (cx in floatArrayOf(0.2f, -0.12f)) { val d = ((x - cx) / 0.035f).let { it * it } + ((y + 0.3f) / 0.02f).let { it * it }; if (d < 1f) { s.emit(0xFF7AA8, 0.8f * (1f - d)) } }
            val dx = x - 0.04f; if (abs(dx) < 0.03f && abs(y - (-0.3f + 0.012f * abs(sin(dx / 0.022f * PI.toFloat() / 2f)))) < 0.005f) s.emit(0x7FEFFF, 0.9f)
            val st = v * 0.5f + u; if (st in 0.08f..0.2f) s.emit(0xFFFFFF, 0.1f)
        }
        val grey = Mat { s, x, y, _, _, w -> s.set(0x8A96A8); s.mix(0xD8E0EA, w * 0.4f); s.rough = 0.3f; s.spec = 0.8f; s.metal = 0.4f }
        val body = arrayListOf(
            box(0f, -0.36f, 0.35f, 0.34f, 0.18f, 0.12f, 0f, shell),
            box(0.03f, -0.37f, 0.27f, 0.15f, 0.1f, 0.05f, 0.1f, visor),
        )
        val top = arrayListOf(cap(0f, 0.02f, 0.02f, -0.14f, 0.012f, 0.01f, 0f, grey), ell(0.022f, -0.17f, 0.045f, 0.045f, 0.01f, emissive(0xFF8A5A, 0.9f, 0xFFE0C8)))
        return creature(body, top, arrayListOf(ell(0f, 0.05f, 0.05f, 0.065f, 0f, shell)),
            arrayListOf(box(0.02f, 0.04f, 0.1f, 0.042f, 0.04f, 0.025f, 0f, grey)), 0x8FD8FF, listOf(
                Glow(TORSO, 0.03f, -0.37f, 0.26f, 0x7FEFFF, 1.2f),
                Glow(HEAD, 0.022f, -0.17f, 0.08f, 0xFF8A5A, 4f, 2),
            ), anchors(-0.04f, -0.7f, 0.35f, -0.28f, -0.33f, 0.13f, -0.12f), style = 4)
    }

    /** Spore: a chubby little mushroom — a soft green body under a big rounded cap with glowing spots. */
    private fun sporeCreature(): Rig {
        val lime = 0xD8FF8A
        val skin = Mat { s, x, y, u, v, w ->
            plush(s, x, y, w, 0x4EC038, 0xC8FA98, 131)
            s.mul(1f - 0.25f * sm(-0.44f, -0.6f, y))     // soft shade under the cap
            face(s, x, y, -0.3f, 0x2A2418, 0x0A0806, big = 1.05f)
        }
        val capM = Mat { s, x, y, u, v, w ->
            plush(s, x, y, w, 0x177A54, 0x52C892, 132)
            s.rough = 0.4f; s.spec = 0.7f
            // big soft glowing spots
            for ((sx0, sy0, r) in arrayOf(Triple(-0.2f, -0.18f, 0.075f), Triple(0.06f, -0.27f, 0.085f), Triple(0.25f, -0.14f, 0.065f), Triple(-0.02f, -0.1f, 0.05f), Triple(0.3f, -0.06f, 0.04f), Triple(-0.33f, -0.06f, 0.045f))) {
                val d = sqrt((x - sx0) * (x - sx0) + (y - sy0) * (y - sy0)) / r
                if (d < 1.15f) { val k = sm(1.15f, 0.8f, d); s.mix(0xEFFFD0, k * 0.9f); s.emit(lime, k * 0.45f); s.bump += 0.0015f * sm(1f, 0.5f, d) }
            }
        }
        val rimM = Mat { s, x, y, _, _, w -> plush(s, x, y, w, 0x0E4A34, 0x2A7A58, 133) }
        val body = arrayListOf(ell(0f, -0.29f, 0.33f, 0.29f, 0f, skin, depth = 0.95f))
        val top = arrayListOf(
            ell(0f, 0.0f, 0.42f, 0.055f, -0.02f, rimM),
            ell(0f, -0.04f, 0.45f, 0.32f, 0f, capM, depth = 0.8f, cut = 0.0f),
        )
        return creature(body, top, arrayListOf(ell(0f, 0.04f, 0.05f, 0.065f, 0f, nub(0x4EC038, 0xB8F08A, 134))),
            arrayListOf(ell(0.02f, 0.035f, 0.1f, 0.05f, 0f, nub(0x2E8A28, 0x7AD050, 135))), 0x9BEA6C, listOf(
                Glow(HEAD, 0.02f, -0.18f, 0.45f, lime, 1.3f),
                Glow(TORSO, 0.13f, -0.3f, 0.089f, 0x6ACC50, 0f, 4),
                Glow(TORSO, -0.07f, -0.3f, 0.076f, 0x6ACC50, 0f, 4),
            ), anchors(0f, -0.5f, 0.31f, -0.2f, -0.29f, 0.12f, -0.11f), style = 4)
    }

    /** Liana: a round little seedling with two leaves sprouting from its head and a flower. */
    private fun lianaCreature(): Rig {
        val skin = Mat { s, x, y, u, v, w ->
            plush(s, x, y, w, 0x6AC848, 0xD8FAA8, 141)
            face(s, x, y, -0.38f, 0x6A4418, 0x241406)
        }
        val leaf = leafMat(0x4EB038, 142)
        val stem = Mat { s, x, y, u, v, w -> plush(s, x, y, w, 0x3A8A2A, 0x8FD060, 143) }
        val petal = Mat { s, x, y, u, v, w -> s.set(0xFF8AC0); s.mix(0xFFE8F4, (1f - u) * 0.55f); s.rough = 0.4f; s.spec = 0.5f; s.sss = 0.9f }
        val body = arrayListOf(ell(0f, -0.35f, 0.37f, 0.35f, 0f, skin, depth = 0.95f))
        val top = arrayListOf(
            cap(0f, 0.04f, 0.01f, -0.08f, 0.025f, 0.02f, 0f, stem),
            ell(-0.12f, -0.12f, 0.15f, 0.075f, 0.02f, leaf, rot = -0.5f),
            ell(0.13f, -0.13f, 0.15f, 0.075f, 0.03f, leafMat(0x5AC040, 144), rot = 0.55f),
        )
        val fx = 0.24f; val fy = -0.56f
        for (k in 0 until 5) { val a = k * 2f * PI.toFloat() / 5f; body += ell(fx + cos(a) * 0.035f, fy + sin(a) * 0.035f, 0.035f, 0.022f, 0.1f, petal, rot = a) }
        body += ell(fx, fy, 0.02f, 0.02f, 0.11f, emissive(0xFFD84A, 0.5f))
        return creature(body, top, arrayListOf(ell(0f, 0.05f, 0.05f, 0.065f, 0f, nub(0x6AC848, 0xC8F09A, 145))),
            arrayListOf(ell(0.02f, 0.035f, 0.1f, 0.05f, 0f, nub(0x4A9A34, 0x9AD870, 146))), 0xA8E870, listOf(
                Glow(TORSO, fx, fy, 0.07f, 0xFF8AC0, 0.8f),
                Glow(TORSO, 0.13f, -0.38f, 0.085f, 0x7AD858, 0f, 4),
                Glow(TORSO, -0.07f, -0.38f, 0.072f, 0x7AD858, 0f, 4),
            ), anchors(0f, -0.69f, 0.33f, -0.25f, -0.31f, 0.13f, -0.12f), style = 4)
    }

    /** Jelly: a squishy cube of glossy gelatine with bubbles and a glowing heart. */
    private fun jellyCreature(): Rig {
        val gelM = Mat { s, x, y, u, v, w ->
            s.set(0x62D84A); s.mix(0xC8FFB0, w * w * 0.3f)
            val d = sqrt(x * x + (y + 0.28f) * (y + 0.28f))
            if (d < 0.1f) { val k = 1f - d / 0.1f; s.mix(0x3A9A20, k * 0.5f); s.emit(0xD8FF8A, k * k * 0.6f) }
            val c = worley(x, y, 26f, 151)
            if (c[2] > 0.55f) { val ring = abs(c[0] - 0.12f); if (ring < 0.035f) s.emit(0xF0FFE8, (1f - ring / 0.035f) * 0.3f) }
            s.rough = 0.06f; s.spec = 1.3f; s.sss = 1f
            s.alpha = if (face(s, x, y, -0.4f, 0x1A5A12, 0x06200A)) 1f else 0.86f
        }
        val nubM = Mat { s, x, y, u, v, w -> s.set(0x52C83A); s.mix(0xB8FF9A, w * 0.35f); s.rough = 0.08f; s.spec = 1.2f; s.sss = 1f; s.alpha = 0.9f }
        val body = arrayListOf(box(0f, -0.35f, 0.36f, 0.34f, 0.2f, 0.18f, 0f, gelM))
        return creature(body, arrayListOf(), arrayListOf(ell(0f, 0.04f, 0.05f, 0.06f, 0f, nubM)),
            arrayListOf(ell(0.02f, 0.035f, 0.1f, 0.048f, 0f, nubM)), 0xB8FF8A, listOf(
                Glow(TORSO, 0f, -0.28f, 0.24f, 0xC8FF6A, 2f),
                Glow(TORSO, 0f, -0.25f, 0.02f, 0xE8FFD8, 0.6f, 3),
                Glow(TORSO, 0.13f, -0.4f, 0.085f, 0x6ADC52, 0f, 4),
                Glow(TORSO, -0.07f, -0.4f, 0.072f, 0x6ADC52, 0f, 4),
            ), anchors(0f, -0.69f, 0.34f, -0.26f, -0.32f, 0.13f, -0.12f), style = 2)
    }

    /** Pose of a creature: feet shuffle, the body bobs and leans, little arms swing, the topper lags behind. */
    fun creaturePose(out: FloatArray, vx: Float, walk: Float, grounded: Boolean, vy: Float, push: Boolean, time: Float, seed: Int) {
        val a = (abs(vx) / Phys.RUN).coerceIn(0f, 1f)
        out.fill(0f)
        if (grounded) {
            if (a > 0.04f) {
                val ph = walk * 1.7f
                val s = sin(ph); val c = cos(ph)
                out[P_THN] = 0.11f * a * s; out[P_KNN] = 0.07f * a * max(0f, c)
                out[P_THF] = -0.11f * a * s; out[P_KNF] = 0.07f * a * max(0f, -c)
                out[P_HY] = 0.035f * a * abs(c)
                out[P_HEAD] = 0.045f * a * cos(ph * 2f)           // squish on every step
                out[P_TORSO] = 0.13f * a + 0.03f * sin(ph * 2f) * a
                out[P_SHN] = 0.8f * a * s; out[P_SHF] = -0.8f * a * s
            } else {
                val br = sin(time * 2.1f + seed * 1.3f)
                out[P_HY] = 0.004f * (br + 1f)
                out[P_HEAD] = 0.022f * br                          // breathing: a soft squish in and out
                out[P_SHN] = 0.1f + 0.05f * br; out[P_SHF] = -0.1f - 0.05f * br
                out[P_TORSO] = 0.012f * sin(time * 0.9f + seed)
            }
            if (push) { out[P_TORSO] = 0.28f; out[P_SHN] = -1.4f; out[P_SHF] = -1.2f }
            out[P_SWAY] = 0.18f * a + 0.03f * sin(time * 1.3f + seed)
        } else {
            if (vy < 0f) {
                out[P_KNN] = 0.06f; out[P_KNF] = 0.07f; out[P_THN] = 0.03f; out[P_THF] = -0.02f
                out[P_SHN] = -2.3f; out[P_SHF] = -2.0f; out[P_TORSO] = 0.06f; out[P_SWAY] = 0.12f
            } else {
                val fl = sin(time * 13f + seed) * 0.2f
                out[P_THN] = 0.04f; out[P_THF] = -0.04f
                out[P_SHN] = -2.6f + fl; out[P_SHF] = -2.4f - fl; out[P_SWAY] = -0.15f
            }
        }
    }

    // ------------------------------------------------------------------ shared body

    private class Slots(val body: Mat, val abd: Mat, val plate: Mat?, val joint: Mat, val hand: Mat, val boot: Mat, val sole: Mat, val belt: Mat?,
                        val bulk: Float = 1.25f, val forearm: Mat? = null, val shin: Mat? = null, val chest: Mat? = null)

    private fun body(m: Slots): Array<ArrayList<Prim>> {
        val b = m.bulk
        val torso = arrayListOf(
            ell(0f, -0.025f, 0.094f * b, 0.064f, 0f, m.body, depth = 0.9f),
            cap(0f, -0.05f, 0.006f, -0.16f, 0.074f * b, 0.083f * b, 0f, m.abd),
            cap(0.004f, -0.135f, 0.012f, -0.225f, 0.074f * b, 0.09f * b, 0.006f, m.chest ?: m.plate ?: m.body, depth = 0.9f),
            cap(0.012f, -0.29f, 0.012f, -0.322f, 0.034f, 0.032f, -0.005f, m.joint),
            ell(0.012f, -0.288f, 0.056f, 0.022f, 0.02f, m.plate ?: m.body),
        )
        if (m.belt != null) torso += cap(-0.088f * b, -0.062f, 0.09f * b, -0.066f, 0.019f, 0.019f, 0.066f, m.belt, depth = 0.9f)
        val uarm = arrayListOf(cap(0f, 0f, 0f, UARM_L, 0.035f * b, 0.03f * b, 0f, m.body))
        if (m.plate != null) uarm += ell(0f, 0.006f, 0.048f * b, 0.042f, 0.01f, m.plate)
        val farm = arrayListOf(
            cap(0f, 0f, 0f, 0.118f, 0.031f * b, 0.027f * b, 0f, m.forearm ?: m.plate ?: m.body),
            ell(0f, 0f, 0.03f * b, 0.03f * b, -0.004f, m.joint),
            ell(0.004f, 0.15f, 0.026f, 0.033f, 0.005f, m.hand),
            cap(0.022f, 0.132f, 0.03f, 0.158f, 0.009f, 0.008f, 0.02f, m.hand),
        )
        val thigh = arrayListOf(cap(0f, 0f, 0f, THIGH_L, 0.051f * b, 0.041f * b, 0f, m.body))
        if (m.plate != null) thigh += ell(0.012f, 0.218f, 0.036f, 0.034f, 0.012f, m.plate)
        val shin = arrayListOf(
            cap(0f, 0f, 0f, 0.17f, 0.039f * b, 0.034f * b, 0f, m.shin ?: m.plate ?: m.body),
            cap(-0.008f, 0.165f, 0f, 0.2f, 0.036f, 0.036f, -0.002f, m.boot),
            cap(-0.022f, 0.207f, 0.072f, 0.212f, 0.03f, 0.025f, 0.004f, m.boot),
            cap(-0.045f, 0.235f, 0.094f, 0.235f, 0.009f, 0.009f, 0.012f, m.sole),
        )
        return arrayOf(torso, arrayListOf(), uarm, farm, thigh, shin)
    }

    private fun rig(p: Array<ArrayList<Prim>>, rim: Int, glows: List<Glow>, style: Int = 0) =
        Rig(Array(PARTS) { if (it < p.size) p[it] else emptyList() }, rim, glows, style)

    // ------------------------------------------------------------------ Ion: energy engineer in a ceramic exosuit

    private fun ion(): Rig {
        val cy = 0x3FD8FF
        val suit = fabric(0x1B2437, 11)
        val rib = Mat { s, x, y, u, v, w -> suit.eval(s, x, y, u, v, w); val k = abs(sin(u * PI.toFloat() * 6f)); s.bump += 0.003f * k; s.mul(0.78f + 0.28f * k) }
        val armor = plate(0xDDE3EB, cy, 12, 2f, 0.5f)
        val armorPlain = plate(0xDDE3EB, 0, 13, 1f)
        val gun = metal(0x3A414C, 14, 0.38f)
        val glove = rubber(0x23272F, 15)
        val boot = plate(0x2C323C, 0, 16, 2f, rough = 0.45f)
        val sole = rubber(0x101114, 17)
        val belt = Mat { s, x, y, _, _, _ ->
            s.set(0x2A2622); s.mul(0.85f + 0.25f * fbm(x * 80f, y * 80f, 18)); s.rough = 0.55f; s.spec = 0.4f
            if (abs(x - 0.06f) < 0.016f) { s.set(0xA9B3C0); s.metal = 0.9f; s.rough = 0.25f; s.spec = 1f }
        }
        val p = body(Slots(suit, rib, armor, gun, glove, boot, sole, belt, forearm = armor, shin = armor, chest = armor))
        // backpack capacitor with glowing coils
        val pack = Mat { s, x, y, u, v, w ->
            gun.eval(s, x, y, u, v, w)
            val f = frac(u * 7f)
            if (f < 0.32f && abs(v) < 0.65f) { s.bump = -0.0025f; s.mul(0.4f) }
        }
        val coil = Mat { s, _, _, u, _, _ ->
            s.set(0xB8743A); s.metal = 0.95f; s.rough = 0.28f; s.spec = 1f
            val ring = 0.5f + 0.5f * sin(u * 70f)
            s.bump = 0.0016f * ring
            if (ring < 0.3f) { s.set(0x0A2A33); s.emit(cy, 1.1f * (0.3f - ring) / 0.3f) }
        }
        val core = Mat { s, _, _, u, v, w ->
            val d = sqrt((u * 2f - 1f) * (u * 2f - 1f) + v * v)
            s.set(0x0A1A26); s.rough = 0.05f; s.spec = 1f
            s.emit(cy, (1f - d).coerceAtLeast(0f).pow(1.2f) * 1.5f); s.emit(0xFFFFFF, max(0f, 1f - d * 2.6f) * 0.9f)
            val ring = abs(d - 0.82f); if (ring < 0.08f) { s.set(0xC8D0DA); s.metal = 0.9f; s.er *= 0.3f; s.eg *= 0.3f; s.eb *= 0.3f }
        }
        p[TORSO] += cap(-0.1f, -0.255f, -0.106f, -0.11f, 0.05f, 0.056f, -0.07f, pack)
        p[TORSO] += cap(-0.142f, -0.235f, -0.146f, -0.13f, 0.018f, 0.018f, -0.03f, coil)
        p[TORSO] += ell(0.062f, -0.205f, 0.027f, 0.03f, 0.075f, core)
        // helmet
        val helmet = Mat { s, x, y, u, v, w ->
            armorPlain.eval(s, x, y, u, v, w)
            if (abs(x + 0.012f) < 0.011f && y < -0.105f) { s.set(0x1B2437); s.mul(0.9f + 0.2f * fbm(x * 50f, y * 50f, 3)) }
            val seam = abs(y + 0.045f); if (seam < 0.004f) { s.mul(0.45f); s.bump -= 0.002f }
        }
        val visor = Mat { s, _, _, u, v, _ ->
            s.set(0x04070C); s.rough = 0.04f; s.spec = 1.2f
            s.emit(cy, 0.22f + 0.35f * (1f - abs(v)) * (1f - abs(u * 2f - 1f)))
            if (abs(u - 0.58f) < 0.05f && abs(v) < 0.8f) s.emit(cy, 0.55f)
            val st = v * 0.7f + u; if (st in 0.12f..0.27f) s.emit(0xFFFFFF, 0.16f)
        }
        val ledPod = Mat { s, x, y, u, v, w ->
            gun.eval(s, x, y, u, v, w)
            val d = (u * 2f - 1f) * (u * 2f - 1f) + v * v
            if (d < 0.12f) { s.set(0x0A2A33); s.emit(cy, 1.2f * (1f - d / 0.12f)) } else if (d < 0.3f) { s.mul(0.5f); s.bump = -0.002f }
        }
        p[HEAD] += ell(0f, -0.088f, 0.078f, 0.09f, 0f, helmet)
        p[HEAD] += cap(0.03f, -0.168f, -0.062f, -0.156f, 0.013f, 0.011f, 0.045f, armorPlain)
        p[HEAD] += ell(0.036f, -0.083f, 0.052f, 0.037f, 0.052f, visor, rot = -0.08f)
        p[HEAD] += ell(-0.026f, -0.074f, 0.024f, 0.028f, 0.058f, ledPod)
        p[HEAD] += cap(-0.04f, -0.15f, -0.076f, -0.208f, 0.0065f, 0.0045f, 0f, metal(0x9AA4B2, 19, 0.25f))
        p[HEAD] += ell(-0.077f, -0.21f, 0.011f, 0.011f, 0.01f, emissive(cy, 1.3f))
        return rig(p, 0x5FC8FF, listOf(
            Glow(TORSO, 0.062f, -0.205f, 0.085f, cy, 3.2f),
            Glow(TORSO, -0.146f, -0.18f, 0.06f, cy, 9f, 1),
            Glow(HEAD, 0.04f, -0.083f, 0.07f, cy, 0.8f),
            Glow(HEAD, -0.077f, -0.21f, 0.03f, cy, 5f),
        ))
    }

    // ------------------------------------------------------------------ Nova: crystal knight

    private fun crystal(hex: Int, inner: Int, seed: Int, alpha: Float = 0.86f, cells: Float = 26f, edgeK: Float = 0.45f) = Mat { s, x, y, _, _, w ->
        val c = worley(x, y, cells, seed)
        val f1 = c[0]; val f2 = c[1]; val id = c[2]
        s.set(hex); s.mix(inner, (1f - w) * 0.3f + id * 0.25f)
        // flat facets: a constant tilt per Voronoi cell
        val ax = (hash((id * 9973f).toInt(), seed, 1) - 0.5f) * 0.7f; val ay = (hash((id * 9973f).toInt(), seed, 2) - 0.5f) * 0.7f
        s.bump = x * ax + y * ay
        val edge = 1f - sm(0f, 0.06f, f2 - f1)
        s.emit(0xE8FBFF, edge * edgeK); s.emit(inner, (0.15f + 0.25f * w) * (0.6f + 0.4f * id))
        s.rough = 0.05f; s.spec = 1.3f; s.sss = 0.6f; s.alpha = alpha
    }

    private fun nova(): Rig {
        val ice = 0xBFE9FF; val inner = 0x5FB8FF
        val suit = fabric(0x231C40, 21, 0.8f)
        val rib = Mat { s, x, y, u, v, w -> suit.eval(s, x, y, u, v, w); val k = abs(sin(u * PI.toFloat() * 5f)); s.bump += 0.0025f * k; s.mul(0.8f + 0.25f * k) }
        val cr = crystal(ice, inner, 22)
        val dark = metal(0x4A4F6A, 23, 0.3f)
        val p = body(Slots(suit, rib, cr, dark, crystal(0xD8F2FF, inner, 24, 0.92f), crystal(0x9FD8F8, inner, 25, 0.95f), rubber(0x141022, 26), null, chest = cr))
        val heart = Mat { s, _, _, u, v, w ->
            val d = sqrt((u * 2f - 1f) * (u * 2f - 1f) + v * v)
            s.set(0xE8F6FF); s.emit(0xBFE8FF, (1f - d).coerceAtLeast(0f) * 1.3f); s.emit(0xFFFFFF, max(0f, 1f - d * 2f)); s.rough = 0.05f; s.spec = 1f
        }
        p[TORSO] += ell(0.05f, -0.21f, 0.03f, 0.036f, 0.08f, heart, rot = 0.78f)
        // shoulder shards
        p[UARM] += cap(-0.01f, -0.01f, -0.045f, -0.07f, 0.02f, 0.004f, 0.02f, cr)
        p[UARM] += cap(0.015f, -0.015f, 0.01f, -0.06f, 0.016f, 0.003f, 0.03f, cr)
        // helm: crystal with a glowing slit and a crown of shards
        val helm = crystal(0xCFEFFF, inner, 27, 0.93f)
        val slit = Mat { s, _, _, u, v, _ ->
            s.set(0x0A1230); s.rough = 0.05f; s.spec = 1f
            s.emit(0xBFF0FF, 0.6f + 0.6f * (1f - abs(v)) * (1f - abs(u * 2f - 1f)))
        }
        p[HEAD] += ell(0f, -0.088f, 0.076f, 0.088f, 0f, helm)
        p[HEAD] += ell(0.04f, -0.085f, 0.046f, 0.014f, 0.06f, slit, rot = -0.05f)
        p[HEAD] += cap(-0.01f, -0.16f, -0.02f, -0.25f, 0.022f, 0.003f, 0.02f, cr)
        p[HEAD] += cap(0.03f, -0.155f, 0.06f, -0.22f, 0.016f, 0.003f, 0.03f, cr)
        p[HEAD] += cap(-0.045f, -0.145f, -0.09f, -0.205f, 0.016f, 0.003f, 0.01f, cr)
        return rig(p, 0x9FDBFF, listOf(
            Glow(TORSO, 0.05f, -0.21f, 0.1f, 0xBFE8FF, 2.4f),
            Glow(HEAD, 0.04f, -0.085f, 0.06f, 0xBFF0FF, 1.5f),
            Glow(HEAD, -0.02f, -0.25f, 0.035f, 0xFFFFFF, 3f, 2),
        ))
    }

    // ------------------------------------------------------------------ Volt: service android

    private fun volt(): Rig {
        val alu = metal(0xC9CFD8, 31, 0.3f)
        val aluPlate = Mat { s, x, y, u, v, w ->
            alu.eval(s, x, y, u, v, w)
            val f = frac(u * 2f); val seam = 1f - sm(0f, 0.05f, min(f, 1f - f))
            s.bump -= 0.002f * seam; s.mul(1f - 0.55f * seam)
            // screws
            val sx = frac(u * 2f) - 0.18f; val sv = abs(v) - 0.62f
            if (sx * sx * 20f + sv * sv * 6f < 0.012f) { s.set(0x6A727E); s.bump -= 0.0008f }
        }
        val hazard = Mat { s, x, y, u, v, w ->
            aluPlate.eval(s, x, y, u, v, w)
            if (u < 0.45f) { s.metal = 0.1f; s.rough = 0.45f; s.set(if (frac((x - y) * 28f) < 0.5f) 0xE88A1C else 0x1A1A1E); s.mul(0.85f + 0.2f * fbm(x * 50f, y * 50f, 3)) }
        }
        val carbon = Mat { s, x, y, u, v, _ ->
            s.set(0x1C1F25); val wv = (sin(x * 420f + y * 420f) * sin(x * 420f - y * 420f)) * 0.5f + 0.5f
            s.mul(0.8f + 0.35f * wv); s.bump = 0.0006f * wv
            val ring = frac(u * 6f); if (ring < 0.2f) { s.mul(0.55f); s.bump -= 0.0015f }
            s.rough = 0.42f; s.spec = 0.7f
        }
        val chrome = metal(0xE6EBF2, 32, 0.12f, 0.3f)
        val chest = Mat { s, x, y, u, v, w ->
            aluPlate.eval(s, x, y, u, v, w)
            // ventilation grille and a status display
            if (v > -0.1f && v < 0.7f && u > 0.55f && u < 0.85f) {
                if (frac(u * 26f) < 0.45f) { s.set(0x15181C); s.metal = 0.3f; s.bump -= 0.0015f }
            }
            if (v > -0.55f && v < 0.15f && u > 0.25f && u < 0.45f) {
                s.set(0x061014); s.metal = 0f; s.rough = 0.05f
                val bar = frac(v * 6f); if (bar < 0.6f && (u - 0.25f) / 0.2f > 0.35f + 0.5f * hash((v * 6f).toInt() + 9, 4)) s.emit(0x5FFFD0, 0.9f)
            }
        }
        val p = body(Slots(carbon, carbon, aluPlate, metal(0x50565F, 33, 0.35f), carbon, aluPlate, rubber(0x121316, 34), null, bulk = 1.3f, chest = chest))
        p[UARM].removeAt(1); p[UARM] += ell(0f, 0.004f, 0.058f, 0.05f, 0.012f, hazard)
        // hydraulic pistons
        p[THIGH] += cap(0.04f, 0.04f, 0.035f, 0.19f, 0.008f, 0.008f, 0.04f, chrome)
        p[FARM] += cap(-0.028f, 0.02f, -0.024f, 0.11f, 0.006f, 0.006f, 0.03f, chrome)
        p[TORSO] += cap(-0.12f, -0.24f, -0.12f, -0.12f, 0.038f, 0.038f, -0.06f, metal(0x6A727E, 35, 0.35f))
        // head: machined skull, dark glass face plate, LED eye bar, antenna
        val skull = Mat { s, x, y, u, v, w ->
            alu.eval(s, x, y, u, v, w)
            val seam = abs(x + 0.02f); if (seam < 0.003f && y < -0.04f) { s.mul(0.45f); s.bump -= 0.0015f }
        }
        val face = Mat { s, _, _, u, v, _ ->
            s.set(0x05080C); s.rough = 0.05f; s.spec = 1.2f
            if (abs(u - 0.42f) < 0.07f && v > -0.65f && v < 0.85f) {
                val seg = frac((v + 1f) * 5f)
                s.emit(0x7FF4FF, if (seg < 0.8f) 1.25f else 0.3f)
            }
            if (abs(u - 0.78f) < 0.035f && abs(v) < 0.4f) s.emit(0x7FF4FF, 0.35f)
            val st = v * 0.6f + u; if (st in 0.05f..0.17f) s.emit(0xFFFFFF, 0.14f)
        }
        val ear = Mat { s, x, y, u, v, w ->
            metal(0x50565F, 36, 0.3f).eval(s, x, y, u, v, w)
            val d = sqrt((u * 2f - 1f) * (u * 2f - 1f) + v * v); if (abs(d - 0.6f) < 0.1f) { s.mul(0.4f); s.bump -= 0.0015f }
        }
        p[HEAD] += ell(0f, -0.086f, 0.075f, 0.08f, 0f, skull)
        p[HEAD] += cap(-0.04f, -0.03f, 0.05f, -0.03f, 0.022f, 0.02f, 0.02f, aluPlate)
        p[HEAD] += ell(0.036f, -0.088f, 0.046f, 0.05f, 0.036f, face)
        p[HEAD] += ell(-0.026f, -0.082f, 0.025f, 0.025f, 0.06f, ear)
        p[HEAD] += cap(-0.02f, -0.155f, -0.03f, -0.205f, 0.006f, 0.005f, 0f, chrome)
        p[HEAD] += ell(-0.031f, -0.21f, 0.011f, 0.011f, 0.005f, emissive(0xFF5A3A, 1.1f, 0xFFD0B0))
        return rig(p, 0x8FD8FF, listOf(
            Glow(HEAD, 0.05f, -0.09f, 0.065f, 0x7FF4FF, 1.2f),
            Glow(HEAD, -0.031f, -0.21f, 0.045f, 0xFF5A3A, 4f, 2),
        ))
    }

    // ------------------------------------------------------------------ Spore: a sweet mushroom girl

    /** A realistic, cute eye painted on the face: lash line, glossy sclera, layered iris, two catch-lights. */
    private fun paintEye(s: Surf, x: Float, y: Float, ex: Float, ey: Float, rx: Float, ry: Float, iris: Int = 0x34A27C, irisDark: Int = 0x0C3426, lash: Boolean = true): Boolean {
        val dx = (x - ex) / rx; val dy = (y - ey) / ry
        val d = sqrt(dx * dx + dy * dy)
        // upper lid lash line, thicker towards the outer corner
        if (dy < 0.15f && d > 0.86f && d < (if (lash) 1.14f + 0.18f * max(0f, dx) else 1.05f)) { s.set(if (lash) 0x2E1C18 else 0x1A1418); s.rough = 0.6f; s.spec = 0.3f; s.sss = 0f; return true }
        if (d >= 1f) return false
        s.set(0xFDFBFF); s.mul(1f - 0.3f * sm(-0.1f, -0.95f, dy)); s.sss = 0f
        val ix = (x - (ex + 0.22f * rx)) / rx; val iy = (y - (ey + 0.06f * ry)) / ry
        val di = sqrt(ix * ix + iy * iy)
        if (di < 0.7f) {
            val t = di / 0.7f
            s.set(iris)
            s.mix(0xFFFFFF, (1f - t) * 0.3f * sm(-0.2f, 0.6f, iy))
            s.mix(irisDark, t * t * 0.85f)
            s.mix(irisDark, sm(0f, -0.7f, iy) * 0.45f)
            s.mul(0.82f + 0.3f * vn(ix * 9f + 40f, iy * 9f + 40f, 91))
            val ang = kotlin.math.atan2(iy, ix)
            s.mul(0.88f + 0.2f * vn(ang * 6f + 30f, di * 3f, 93))                 // radial fibres
            if (t > 0.86f) s.mix(irisDark, (t - 0.86f) / 0.14f * 0.8f)            // dark limbal ring
            if (di < 0.3f) s.set(0x060A08)
        }
        if ((ix + 0.27f) * (ix + 0.27f) + (iy + 0.3f) * (iy + 0.3f) < 0.055f) { s.set(0xFFFFFF); s.emit(0xFFFFFF, 0.9f) }
        if ((ix - 0.26f) * (ix - 0.26f) + (iy - 0.3f) * (iy - 0.3f) < 0.014f) { s.set(0xFFFFFF); s.emit(0xFFFFFF, 0.6f) }
        s.rough = 0.06f; s.spec = 1.3f
        return true
    }

    private fun spore(): Rig {
        val mint = 0x7FDCC0
        val skin = Mat { s, x, y, _, _, _ ->
            s.set(0xFFC6A8)
            val f = vn(x * 140f, y * 12f, 81)
            s.mul(0.95f + 0.07f * f); s.bump = 0.0003f * f + 0.00015f * vn(x * 900f, y * 900f, 89)
            s.rough = 0.5f; s.spec = 0.45f; s.sss = 0.85f
        }
        // knees and elbows are a little rosier, like real skin
        fun rosy(at: Float) = Mat { s, x, y, u, v, w -> skin.eval(s, x, y, u, v, w); s.mix(0xF59A98, 0.35f * (1f - sm(0f, 0.16f, abs(u - at)))) }
        val nail = Mat { s, x, y, u, v, w -> skin.eval(s, x, y, u, v, w); if (u > 0.72f && v > -0.2f) { s.set(0xFFC8D0); s.rough = 0.12f; s.spec = 1.1f } }
        val pearl = Mat { s, _, _, u, v, w ->
            s.set(0xFFF8F0); s.mix(0xE8D8FF, (1f - w) * 0.5f); s.mix(0xFFE0E8, abs(v) * 0.3f)
            s.rough = 0.12f; s.spec = 1.2f; s.sss = 0.3f
        }
        val dew = Mat { s, _, _, u, v, w ->
            s.set(0xC8F8E8); s.mix(0xFFFFFF, (1f - w) * 0.4f); s.alpha = 0.85f; s.rough = 0.02f; s.spec = 1.6f; s.sss = 0.6f
            if ((u - 0.3f) * (u - 0.3f) + (v + 0.35f) * (v + 0.35f) < 0.05f) s.emit(0xFFFFFF, 1.2f)
        }
        val gold = metal(0xF0C860, 90, 0.18f, 0.2f)
        val dress = Mat { s, x, y, u, v, w ->
            s.set(0xF08CB2)
            s.mul(0.88f + 0.18f * fbm(x * 50f, y * 50f, 82))
            // princess seam with stitching
            val sd = abs(x - 0.03f)
            if (y < -0.06f && sd < 0.0025f) { s.mul(0.72f); s.bump -= 0.0006f; if (sd < 0.0009f && frac(y * 260f) < 0.5f) s.mix(0xFFE8F0, 0.7f) }
            val weave = sin(x * 700f) * sin(y * 700f) * 0.5f + 0.5f
            s.mul(0.96f + 0.06f * weave)
            // tiny cream polka dots
            val c = worley(x, y, 70f, 83)
            if (c[0] < 0.17f) s.mix(0xFFF2E6, (1f - c[0] / 0.17f) * 1.6f)
            s.bump = 0.0035f * fbm(x * 10f, y * 24f, 84)
            s.rough = 0.62f; s.spec = 0.45f; s.sss = 0.25f
        }
        val skirt = Mat { s, x, y, u, v, w ->
            dress.eval(s, x, y, u, v, w)
            val pleat = sin(v * 15f)
            s.bump += 0.0012f * pleat * u; s.mul(0.95f + 0.07f * pleat * u)
            // hem stitching just above the frill
            val hd = abs(y - 0.096f)
            if (hd < 0.0011f && frac(x * 260f) < 0.55f) s.mix(0xFFEAF2, 0.8f)
        }
        val frill = Mat { s, x, y, _, _, _ ->
            s.set(0xFBE8DA); val l = 0.5f + 0.5f * sin(x * 420f)
            s.mul(0.82f + 0.2f * l); s.bump = 0.0009f * l
            s.rough = 0.55f; s.spec = 0.45f; s.sss = 0.8f
            // lace: a fine pattern of little openings
            val c = worley(x, y, 520f, 92)
            if (c[0] < 0.14f) { s.alpha = 0.55f; s.mul(0.88f) } else if (c[0] < 0.2f) { s.mix(0xFFFFFF, 0.35f); s.bump += 0.0003f }
        }
        val ribbon = Mat { s, _, _, u, v, _ ->
            s.set(mint); s.mul(0.82f + 0.3f * abs(v)); s.mix(0xFFFFFF, max(0f, 0.5f - abs(v - 0.25f)) * 0.5f)
            val fold = sin(u * 38f); s.bump = 0.0007f * fold; s.mul(0.94f + 0.08f * fold)
            s.rough = 0.2f; s.spec = 0.9f; s.sss = 0.3f
        }
        val boot = Mat { s, x, y, u, _, _ ->
            // patent leather
            s.set(0xB45A6C); s.mul(0.9f + 0.12f * fbm(x * 40f, y * 40f, 85))
            s.rough = 0.16f; s.spec = 1.1f
        }
        val sole = Mat { s, x, y, _, _, _ -> s.set(0x6A4034); s.mul(0.9f + 0.15f * fbm(x * 80f, y * 80f, 86)); s.rough = 0.7f; s.spec = 0.3f }
        val glowDot = emissive(0xC8FFE8, 0.9f, 0xFFFFFF)
        val torso = arrayListOf(
            ell(0f, -0.03f, 0.068f, 0.05f, 0f, dress, depth = 0.9f),
            cap(0f, -0.05f, 0.004f, -0.15f, 0.05f, 0.06f, 0f, dress),
            cap(0.004f, -0.14f, 0.01f, -0.222f, 0.06f, 0.07f, 0.004f, dress, depth = 0.9f),
            cap(0.012f, -0.27f, 0.012f, -0.322f, 0.025f, 0.024f, -0.005f, skin),
            ell(0.012f, -0.284f, 0.052f, 0.02f, 0.03f, frill),
            ell(0.06f, -0.215f, 0.0065f, 0.0065f, 0.062f, pearl),
            ell(0.062f, -0.19f, 0.0065f, 0.0065f, 0.064f, pearl),
            ell(0.062f, -0.165f, 0.0065f, 0.0065f, 0.062f, pearl),
            ell(0.028f, -0.236f, 0.007f, 0.007f, 0.07f, glowDot),
            // crossbody strap of the little purse
            cap(0.05f, -0.255f, -0.055f, -0.07f, 0.0045f, 0.0045f, 0.074f, Mat { s, x, y, u, _, _ -> s.set(0xB45A6C); s.mul(0.9f + 0.1f * sin(u * 80f)); s.rough = 0.25f; s.spec = 0.9f }),
        )
        // a fine gold chain with a glowing mushroom pendant
        for (k in 0..10) {
            val t = k / 10f
            val cxk = -0.005f + 0.06f * t; val cyk = -0.282f + 0.03f * kotlin.math.sin(t * PI.toFloat()) + 0.004f * t
            torso += ell(cxk, cyk, 0.0028f, 0.0022f, 0.074f, gold)
        }
        torso += ell(0.034f, -0.246f, 0.006f, 0.0045f, 0.08f, emissive(0xB8FFE0, 0.9f), cut = -0.244f)
        torso += cap(0.034f, -0.246f, 0.034f, -0.238f, 0.0022f, 0.0022f, 0.078f, gold)
        // skirt with a scalloped frill hem, sash and a bow at the back
        val hem = 0.115f
        val over = arrayListOf(
            cap(0.004f, -0.095f, 0.01f, 0.1f, 0.054f, 0.112f, 0f, skirt, depth = 0.55f, cut = hem),
            cap(-0.062f, -0.082f, 0.066f, -0.086f, 0.013f, 0.013f, 0.05f, ribbon, depth = 0.9f),
        )
        for (k in 0 until 7) {
            val fx = -0.105f + k * 0.035f
            over += ell(fx, hem - 0.004f, 0.024f, 0.017f, 0.05f, frill, depth = 0.7f)
        }
        over += ell(-0.088f, -0.1f, 0.03f, 0.018f, 0.075f, ribbon, rot = -0.7f)
        over += ell(-0.09f, -0.066f, 0.028f, 0.017f, 0.075f, ribbon, rot = 0.6f)
        over += cap(-0.072f, -0.08f, -0.1f, -0.01f, 0.009f, 0.006f, 0.07f, ribbon)
        over += cap(-0.07f, -0.078f, -0.075f, 0.0f, 0.008f, 0.006f, 0.072f, ribbon)
        over += ell(-0.072f, -0.083f, 0.012f, 0.012f, 0.085f, ribbon)
        val purse = Mat { s, x, y, u, v, w -> s.set(0xE86C94); s.mix(0xFFC0D4, (1f - u) * 0.3f * w); s.mul(0.92f + 0.1f * fbm(x * 120f, y * 120f, 95)); s.rough = 0.18f; s.spec = 1.1f }
        over += ell(-0.064f, -0.03f, 0.016f, 0.016f, 0.09f, purse, rot = 0.6f)
        over += ell(-0.046f, -0.03f, 0.016f, 0.016f, 0.09f, purse, rot = -0.6f)
        over += cap(-0.055f, -0.026f, -0.055f, -0.002f, 0.021f, 0.003f, 0.09f, purse)
        over += ell(-0.055f, -0.037f, 0.004f, 0.004f, 0.105f, gold)
        // slender limbs with puff sleeves and round little boots
        val uarm = arrayListOf(
            cap(0f, 0f, 0f, UARM_L, 0.026f, 0.022f, 0f, skin),
            ell(0f, 0.012f, 0.044f, 0.04f, 0.012f, Mat { s, x, y, u, v, w -> dress.eval(s, x, y, u, v, w); val pl = sin(v * 14f); s.bump += 0.0012f * pl; s.mul(0.93f + 0.08f * pl) }),
            cap(-0.036f, 0.044f, 0.036f, 0.044f, 0.008f, 0.008f, 0.04f, frill),
        )
        val farm = arrayListOf(
            cap(0f, 0f, 0f, 0.122f, 0.022f, 0.019f, 0f, rosy(0f)),
            ell(0.003f, 0.141f, 0.017f, 0.02f, 0.004f, skin),
            cap(0.018f, 0.132f, 0.025f, 0.155f, 0.0062f, 0.0052f, 0.016f, nail),
        )
        // four slender fingers, the nearest one in front
        for (k in 0 until 4) {
            val fx = -0.01f + k * 0.0068f
            farm += cap(fx, 0.15f, fx + 0.003f, 0.172f - abs(k - 1.5f) * 0.003f, 0.0052f, 0.0044f, 0.006f + k * 0.002f, nail)
        }
        val thigh = arrayListOf(cap(0f, 0f, 0f, THIGH_L, 0.04f, 0.031f, 0f, rosy(1f)))
        val shin = arrayListOf(
            cap(0f, 0f, 0f, 0.165f, 0.031f, 0.026f, 0f, rosy(0f)),
            cap(-0.008f, 0.16f, 0f, 0.2f, 0.034f, 0.036f, -0.002f, boot),
            cap(-0.018f, 0.205f, 0.068f, 0.21f, 0.033f, 0.03f, 0.004f, boot),
            ell(-0.002f, 0.163f, 0.04f, 0.014f, 0.03f, frill),
            cap(-0.042f, 0.235f, 0.092f, 0.235f, 0.01f, 0.01f, 0.012f, sole),
            cap(-0.004f, 0.19f, 0.042f, 0.186f, 0.0055f, 0.0055f, 0.03f, sole),
            ell(0.046f, 0.187f, 0.0065f, 0.0065f, 0.034f, gold),
        )
        // head: soft face with big glossy eyes, blush and a smile; gill bangs; a polka-dot cap with a baby mushroom
        val face = Mat { s, x, y, u, v, w ->
            skin.eval(s, x, y, u, v, w)
            // rosy cheeks
            for ((cx, cy) in arrayOf(0.062f to -0.05f, 0.004f to -0.052f)) {
                val d = sqrt((x - cx) * (x - cx) + (y - cy) * (y - cy)) / 0.021f
                if (d < 1f) s.mix(0xF4889E, 0.55f * (1f - d) * (1f - d))
            }
            // a light dusting of freckles over the nose and cheeks
            val fr = worley(x, y, 900f, 94)
            if (fr[0] < 0.1f && fr[2] > 0.55f && y > -0.066f && y < -0.044f && x > 0.0f && x < 0.072f) s.mix(0xC8806A, 0.4f * (1f - fr[0] / 0.1f))
            // button nose: a soft highlight with a hint of shade below
            val nd = sqrt((x - 0.052f) * (x - 0.052f) + (y + 0.054f) * (y + 0.054f)) / 0.006f
            if (nd < 1f) { s.mix(0xFFF0E6, 0.35f * (1f - nd)); s.bump += 0.0012f * (1f - nd * nd) }
            // small glossy lips and a smile line
            val ld = ((x - 0.036f) / 0.0075f).let { it * it } + ((y + 0.0352f) / 0.0032f).let { it * it }
            if (ld < 1f) { s.mix(0xE8788E, 0.75f * (1f - ld * 0.5f)); s.rough = 0.2f; s.spec = 0.9f; s.bump += 0.0005f * (1f - ld) }
            val mdx = x - 0.036f; val my = -0.0385f - 70f * mdx * mdx
            if (abs(mdx) < 0.008f && abs(y - my) < 0.0015f) { s.set(0xA03C5E); s.rough = 0.35f }
            // eyelid creases and soft lower lashes
            for ((ex, rx) in arrayOf(0.046f to 0.017f, 0.008f to 0.0135f)) {
                val dx = (x - ex) / rx; val dy = (y + 0.074f) / 0.021f; val d = sqrt(dx * dx + dy * dy)
                if (dy < -0.3f && abs(d - 1.38f) < 0.07f) s.mix(0xC07868, 0.45f)
                if (dy > 0.5f && abs(d - 1.06f) < 0.06f && (dx * 7f).toInt() % 2 == 0) s.mix(0x6A4038, 0.5f)
            }
            // thin arched brows
            for ((bx, bw) in arrayOf(0.047f to 0.017f, 0.008f to 0.013f)) {
                val dx = x - bx; val by = -0.1f + 45f * dx * dx
                if (abs(dx) < bw && abs(y - by) < 0.0016f * (1f - abs(dx) / bw * 0.6f)) { s.set(0x9A6458); s.rough = 0.7f }
            }
            if (!paintEye(s, x, y, 0.046f, -0.074f, 0.017f, 0.021f)) paintEye(s, x, y, 0.008f, -0.074f, 0.0135f, 0.0205f)
        }
        val gill = Mat { s, x, y, u, _, _ ->
            s.set(0xF2AFC0); s.mix(0xFFE0E8, (1f - u) * 0.4f)
            val l = 0.5f + 0.5f * sin(x * 380f); s.mul(0.8f + 0.22f * l); s.bump = 0.0008f * l
            s.rough = 0.5f; s.spec = 0.5f; s.sss = 0.85f
        }
        val hair = Mat { s, x, y, u, v, _ ->
            s.set(0xEFA6B8); val l = 0.5f + 0.5f * sin(v * 22f + u * 3f) * (0.7f + 0.3f * sin(v * 61f)); s.mul(0.8f + 0.25f * l); s.bump = 0.0007f * l
            s.mix(0xFFE4EC, (1f - sm(0f, 0.09f, abs(u - 0.28f))) * 0.45f)   // sheen band across the strands
            s.rough = 0.35f; s.spec = 0.7f; s.sss = 0.7f
        }
        val capM = Mat { s, x, y, u, v, w ->
            s.set(0x5CC8A2); s.mix(0xB8F4DC, (1f - u) * 0.55f * w); s.mix(0x2E8A70, sm(0.7f, 1f, u) * 0.5f)
            s.mul(0.94f + 0.08f * fbm(x * 40f, y * 40f, 87))
            val c = worley(x, y, 30f, 88)
            if (c[0] < 0.22f) {
                // raised cream dots; some of them glow softly
                val k = 1f - c[0] / 0.22f
                s.mix(0xFFF6E8, sm(0f, 0.35f, k)); s.bump = 0.0012f * sm(0f, 0.5f, k)
                if (c[2] > 0.6f) s.emit(0xC8FFE8, sm(0.2f, 1f, k) * 0.55f)
            }
            s.rough = 0.28f; s.spec = 0.8f; s.sss = 0.45f
        }
        val lash = Mat { s, _, _, _, _, _ -> s.set(0x2E1C18); s.rough = 0.6f; s.spec = 0.3f }
        val head = arrayListOf(
            cap(0f, 0f, 0.004f, -0.025f, 0.023f, 0.025f, 0f, skin),
            cap(-0.058f, -0.118f, -0.086f, 0.005f, 0.03f, 0.012f, -0.03f, hair),
            cap(-0.07f, -0.06f, -0.094f, 0.02f, 0.016f, 0.008f, -0.02f, hair),
            ell(0.01f, -0.072f, 0.078f, 0.076f, 0f, face),
            ell(-0.052f, -0.066f, 0.012f, 0.018f, 0.03f, Mat { s, x, y, u, v, w -> skin.eval(s, x, y, u, v, w); if (u in 0.25f..0.8f && abs(v) < 0.45f) { s.mul(0.78f); s.mix(0xF09090, 0.25f) } }),
            cap(-0.036f, -0.122f, -0.046f, -0.04f, 0.013f, 0.006f, 0.07f, hair),
            cap(0.061f, -0.084f, 0.072f, -0.094f, 0.0028f, 0.0018f, 0.072f, lash),
            cap(0.063f, -0.079f, 0.076f, -0.083f, 0.0028f, 0.0018f, 0.072f, lash),
            cap(-0.004f, -0.086f, -0.012f, -0.095f, 0.0025f, 0.0016f, 0.072f, lash),
            ell(0.005f, -0.124f, 0.13f, 0.017f, -0.004f, gill),
            ell(0.012f, -0.13f, 0.08f, 0.026f, 0.044f, gill),
        )
        for (k in 0 until 5) head += ell(-0.04f + k * 0.026f, -0.116f + abs(k - 2f) * -0.002f, 0.019f, 0.014f, 0.05f, gill)
        // long wavy hair down the back and a pigtail with a mint scrunchie
        head += cap(-0.04f, -0.12f, -0.08f, 0.02f, 0.042f, 0.03f, -0.06f, hair)
        head += cap(-0.08f, 0.02f, -0.09f, 0.075f, 0.03f, 0.014f, -0.065f, hair)
        head += cap(-0.02f, -0.11f, -0.045f, 0.03f, 0.03f, 0.02f, -0.05f, hair)
        head += ell(-0.088f, -0.07f, 0.016f, 0.02f, 0.02f, Mat { s, x, y, u, v, w -> ribbon.eval(s, x, y, u, v, w); val r = sin(v * 18f); s.bump += 0.0009f * r; s.mul(0.9f + 0.12f * r) })
        head += cap(-0.095f, -0.06f, -0.12f, 0.01f, 0.017f, 0.009f, 0.005f, hair)
        head += ell(-0.121f, 0.016f, 0.01f, 0.012f, 0.01f, hair)
        val petalM = Mat { s, x, y, u, v, w -> s.set(0xFFB8D0); s.mix(0xFFFFFF, (1f - u) * 0.4f); s.rough = 0.3f; s.spec = 0.6f; s.sss = 0.8f }
        for (k in 0 until 5) { val a = k * 2f * PI.toFloat() / 5f; head += ell(0.06f + cos(a) * 0.008f, -0.118f + sin(a) * 0.008f, 0.0075f, 0.0048f, 0.075f, petalM, rot = a) }
        head += ell(0.06f, -0.118f, 0.0042f, 0.0042f, 0.082f, emissive(0xFFE070, 0.4f))
        head += ell(0.0f, -0.148f, 0.138f, 0.09f, 0f, capM, rot = -0.1f, depth = 0.75f, cut = -0.124f)
        head += cap(-0.064f, -0.21f, -0.07f, -0.238f, 0.0075f, 0.0065f, 0.02f, skin)
        head += ell(-0.071f, -0.241f, 0.022f, 0.015f, 0.024f, capM, cut = -0.237f)
        for ((dx, dy) in arrayOf(0.05f to -0.205f, -0.015f to -0.228f, 0.092f to -0.168f, -0.095f to -0.17f)) head += ell(dx, dy, 0.006f, 0.0055f, 0.075f, dew)
        val parts = arrayOf(torso, head, uarm, farm, thigh, shin, over)
        return rig(parts, 0xB8F0D8, listOf(
            Glow(HEAD, 0.0f, -0.17f, 0.16f, 0xA8FFD8, 1.2f),
            Glow(TORSO, 0.028f, -0.236f, 0.03f, 0xC8FFE8, 2.2f),
            Glow(HEAD, 0.046f, -0.074f, 0.017f, 0xF0B496, 0f, 4),
            Glow(HEAD, 0.008f, -0.074f, 0.0135f, 0xE8AC90, 0f, 4),
        ), style = 1)
    }

    // ------------------------------------------------------------------ Liana: woodland dryad

    private fun leafMat(hex: Int, seed: Int) = Mat { s, x, y, u, v, w ->
        s.set(hex); s.mix(0xA8E070, (1f - abs(v)) * 0.25f)
        val mid = 1f - sm(0.03f, 0.08f, abs(v))
        val side = 1f - sm(0f, 0.08f, abs(frac(u * 5f + abs(v) * 0.6f) - 0.5f) * 2f - 0.9f)
        s.mix(0xD8F0A0, mid * 0.6f + side * 0.25f); s.bump = 0.0012f * (mid + side * 0.5f)
        s.mul(0.85f + 0.2f * fbm(x * 60f, y * 60f, seed))
        s.rough = 0.4f; s.spec = 0.55f; s.sss = 0.75f
    }

    private fun liana(): Rig {
        val bark = Mat { s, x, y, _, _, _ ->
            s.set(0x5E4430)
            val r = ridge(x * 18f, y * 5f, 61)
            s.mul(0.55f + 0.6f * r); s.bump = 0.0035f * r + 0.0008f * fbm(x * 120f, y * 120f, 62)
            val lichen = fbm(x * 14f, y * 14f, 63); if (lichen > 0.66f) s.mix(0x8AA060, sm(0.66f, 0.72f, lichen) * 0.7f)
            s.rough = 0.85f; s.spec = 0.2f
        }
        val vine = Mat { s, x, y, u, v, _ ->
            s.set(0x3E7A2E); s.mix(0x8FCF5A, (1f - abs(v)) * 0.35f)
            val st = 0.5f + 0.5f * sin(v * 9f); s.mul(0.85f + 0.2f * st); s.bump = 0.0006f * st
            s.rough = 0.45f; s.spec = 0.5f; s.sss = 0.5f
        }
        val wood = Mat { s, x, y, u, v, w ->
            s.set(0x8A6440); val g = sin((x * 0.3f + y) * 300f + fbm(x * 20f, y * 20f, 64) * 6f) * 0.5f + 0.5f
            s.mul(0.82f + 0.2f * g); s.bump = 0.0006f * g; s.rough = 0.55f; s.spec = 0.4f; s.sss = 0.15f
        }
        val leaf = leafMat(0x3F8A2C, 65)
        val p = body(Slots(bark, bark, null, vine, wood, bark, wood, vine))
        // vines wrapping torso and limbs
        p[TORSO] += cap(-0.1f, -0.06f, 0.11f, -0.26f, 0.014f, 0.012f, 0.072f, vine, depth = 0.9f)
        p[TORSO] += cap(0.1f, -0.12f, -0.06f, -0.29f, 0.011f, 0.01f, 0.08f, vine, depth = 0.9f)
        p[THIGH] += cap(-0.05f, 0.05f, 0.05f, 0.16f, 0.01f, 0.009f, 0.04f, vine)
        p[SHIN] += cap(0.04f, 0.02f, -0.04f, 0.13f, 0.009f, 0.008f, 0.035f, vine)
        p[FARM] += cap(-0.03f, 0.02f, 0.03f, 0.1f, 0.008f, 0.007f, 0.03f, vine)
        p[UARM] += ell(-0.01f, -0.005f, 0.055f, 0.022f, 0.03f, leaf, rot = -0.5f)
        p[UARM] += ell(0.02f, 0.01f, 0.045f, 0.018f, 0.035f, leafMat(0x4E9A34, 66), rot = 0.4f)
        // head: carved wood, leaf hood, amber eyes, a flower
        val eye = emissive(0xFFC24A, 1.2f, 0xFFF2C0)
        val petal = Mat { s, x, y, u, v, w ->
            s.set(0xF07AB8); s.mix(0xFFE0F0, (1f - u) * 0.6f); s.mul(0.9f + 0.15f * vn(x * 300f, y * 300f, 67))
            s.rough = 0.35f; s.spec = 0.5f; s.sss = 0.9f; s.emit(0xF07AB8, 0.12f)
        }
        p[HEAD] += cap(0f, 0f, 0.006f, -0.04f, 0.03f, 0.034f, 0f, bark)
        p[HEAD] += ell(0.006f, -0.088f, 0.066f, 0.08f, 0f, wood)
        p[HEAD] += ell(0.046f, -0.09f, 0.0095f, 0.012f, 0.058f, eye)
        p[HEAD] += ell(0.016f, -0.09f, 0.0085f, 0.011f, 0.062f, eye)
        p[HEAD] += ell(-0.05f, -0.14f, 0.065f, 0.026f, 0.03f, leaf, rot = -0.7f)
        p[HEAD] += ell(-0.012f, -0.168f, 0.06f, 0.024f, 0.04f, leafMat(0x4E9A34, 68), rot = -1.45f)
        p[HEAD] += ell(-0.07f, -0.09f, 0.06f, 0.022f, 0.035f, leafMat(0x35782A, 69), rot = -0.15f)
        p[HEAD] += ell(0.03f, -0.16f, 0.05f, 0.02f, 0.05f, leaf, rot = -2.1f)
        val fx = -0.035f; val fy = -0.125f
        for (k in 0 until 5) {
            val a = k * 2f * PI.toFloat() / 5f
            p[HEAD] += ell(fx + cos(a) * 0.016f, fy + sin(a) * 0.016f, 0.015f, 0.009f, 0.085f, petal, rot = a)
        }
        p[HEAD] += ell(fx, fy, 0.008f, 0.008f, 0.095f, emissive(0xFFD84A, 0.6f))
        return rig(p, 0xA8E870, listOf(
            Glow(HEAD, 0.031f, -0.09f, 0.045f, 0xFFC24A, 1.1f),
            Glow(HEAD, fx, fy, 0.04f, 0xF07AB8, 0.7f),
        ))
    }

    // ------------------------------------------------------------------ Jelly: gel being with a living nucleus

    private fun gel(hex: Int, seed: Int, eyes: Boolean = false, nucleus: Boolean = false) = Mat { s, x, y, u, v, w ->
        s.set(hex); s.mix(0x1F6A1A, w * 0.35f)
        if (nucleus) {
            val dx = x - 0.025f; val dy = y + 0.19f; val d = sqrt(dx * dx + dy * dy)
            if (d < 0.055f) { val k = 1f - d / 0.055f; s.mix(0x2A5A10, k * 0.8f); s.emit(0xC8FF6A, k * k * 0.9f) }
        }
        var opaque = false
        if (eyes) {
            for (ex in floatArrayOf(0.044f, 0.014f)) {
                val dx = x - ex; val dy = (y + 0.093f) * 0.8f; val d = sqrt(dx * dx + dy * dy)
                if (d < 0.013f) { s.set(0x061206); opaque = true; val hl = sqrt((dx + 0.004f) * (dx + 0.004f) + (dy + 0.004f) * (dy + 0.004f)); if (hl < 0.0035f) s.emit(0xFFFFFF, 1f) }
            }
        }
        val c = worley(x, y, 40f, seed)
        if (c[2] > 0.55f) {
            val ring = abs(c[0] - 0.11f)
            if (c[0] < 0.11f) { s.mix(0xD8FFC0, 0.15f) }
            if (ring < 0.03f) s.emit(0xE8FFD8, (1f - ring / 0.03f) * 0.35f)
        }
        s.bump = 0.0008f * fbm(x * 30f, y * 30f, seed + 1)
        s.rough = 0.05f; s.spec = 1.4f; s.sss = 1f
        s.alpha = if (opaque) 1f else 0.8f
    }

    private fun jelly(): Rig {
        val g = gel(0x63D84C, 71)
        val p = body(Slots(g, g, null, gel(0x54C840, 72), g, g, gel(0x3EA030, 73), null, bulk = 1.38f, chest = gel(0x63D84C, 74, nucleus = true)))
        p[TORSO] += ell(0.07f, -0.06f, 0.02f, 0.016f, 0.065f, g)
        p[FARM] += ell(0.004f, 0.19f, 0.012f, 0.016f, 0f, g)
        p[HEAD] += cap(0f, 0f, 0.006f, -0.04f, 0.038f, 0.042f, 0f, g)
        p[HEAD] += ell(0.006f, -0.09f, 0.076f, 0.086f, 0f, gel(0x6FE058, 75, eyes = true))
        p[HEAD] += ell(-0.03f, -0.16f, 0.022f, 0.03f, 0.01f, g, rot = -0.5f)
        return rig(p, 0xB8FF8A, listOf(
            Glow(TORSO, 0.025f, -0.19f, 0.11f, 0xC8FF6A, 2f),
            Glow(TORSO, 0.0f, -0.12f, 0.02f, 0xE8FFD8, 0.6f, 3),
            Glow(HEAD, 0.044f, -0.093f, 0.013f, 0x5CC846, 0f, 4),
            Glow(HEAD, 0.014f, -0.093f, 0.013f, 0x54C040, 0f, 4),
        ))
    }
}
