package kt3

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/** Depth of the 3D slice the game is played in: the open front of the rock and the back wall. */
object Z3 {
    /** Where the rock is cut open towards the camera. */
    const val ZF = 0.9f
    /** The back wall of the corridor. */
    const val ZB = 1.2f
    /** Boards, doors and bridges span this much of the corridor depth. */
    const val ZW = 0.86f
}

/** A light that belongs to the level: lamps, crystals, lava. */
class Light3(val x: Float, val y: Float, val z: Float, val col: Int, val k: Float, val r: Float, val flicker: Int = 0)

/** How a world looks in 3D. Colours are 0xRRGGBB. */
class Style3(
    val rockLayer: Int, val rockCol: Int, val topLayer: Int, val topCol: Int, val backLayer: Int, val backCol: Int,
    /** The cut face of the rock towards the camera, and the far cavern wall around the level. */
    val cliffLayer: Int, val cliffCol: Int,
    val accent: Int,
    /** Hemisphere light from above / below, the key light and its strength. */
    val sky: Int, val ground: Int, val sun: Int, val sunK: Float,
    val fog: Int, val fogD: Float,
    /** The backdrop: colour high up and deep down (the fog colour sits at the horizon); [skyKind] picks its features. */
    val skyTop: Int, val skyLow: Int, val skyKind: Int,
    val rockMetal: Float = 0f, val rockRough: Float = 0.95f,
    /** How much the rock bulges (0 for built walls). */
    val relief: Float = 1f,
) {
    companion object {
        val ALL = arrayOf(
            // caves: blue-grey stone, teal crystals; warm lantern light against cool shadow
            Style3(Lay.ROCK, 0x7480A8, Lay.ROCK, 0x6C8E92, Lay.STRATA, 0x434C70, Lay.CLIFF, 0x5E6A92, 0x6FF2D0,
                sky = 0x2C3C6E, ground = 0x121A30, sun = 0xFFE4C4, sunK = 0.95f, fog = 0x111A3A, fogD = 0.03f,
                skyTop = 0x04070F, skyLow = 0x070C1E, skyKind = 0),
            // forge: basalt and brick, molten orange from far below
            Style3(Lay.BASALT, 0x8A6A58, Lay.BRICK, 0x8E6A52, Lay.BRICK, 0x5A3E30, Lay.CLIFF, 0x6E5244, 0xFF8A3A,
                sky = 0x4A2C1C, ground = 0x1E0C06, sun = 0xFFC48E, sunK = 0.85f, fog = 0x24130C, fogD = 0.034f,
                skyTop = 0x0A0604, skyLow = 0x8A3410, skyKind = 1),
            // lab: tiled panels, cyan neon
            Style3(Lay.TILES, 0x7898A2, Lay.METAL, 0x8CA8B0, Lay.TILES, 0x3A5660, Lay.TILES, 0x5E7C86, 0x3CEBFF,
                sky = 0x1E4A56, ground = 0x08181C, sun = 0xD8F6FF, sunK = 0.8f, fog = 0x0A1D24, fogD = 0.026f,
                skyTop = 0x020A0E, skyLow = 0x06161C, skyKind = 2, rockMetal = 0.25f, rockRough = 0.7f, relief = 0f),
            // garden: mossy stone, pink blossoms, a warm evening
            Style3(Lay.ROCK, 0x7C6E92, Lay.MOSS, 0x5E9A58, Lay.STRATA, 0x4A3C60, Lay.CLIFF, 0x6A5C80, 0xFF8AD8,
                sky = 0x4E3A70, ground = 0x1A1226, sun = 0xFFE2C4, sunK = 0.95f, fog = 0x22143A, fogD = 0.03f,
                skyTop = 0x0C0618, skyLow = 0x2A1030, skyKind = 3),
            // darkness: obsidian, violet runes
            Style3(Lay.BASALT, 0x544A66, Lay.BASALT, 0x4E4660, Lay.ROCK, 0x2C2438, Lay.BASALT, 0x403850, 0xA77DFF,
                sky = 0x22163A, ground = 0x0A080E, sun = 0x9A88E0, sunK = 0.4f, fog = 0x08060E, fogD = 0.045f,
                skyTop = 0x020104, skyLow = 0x0A0614, skyKind = 4),
        )
        fun of(world: Int) = ALL[world.coerceIn(0, ALL.size - 1)]
    }
}

/**
 * Builds the static 3D geometry of a level: rock blocks with rounded-looking edges, a
 * craggy cliff face where the rock is cut open, the back wall, boards, spikes, gratings,
 * conveyors, ice, the fixed parts of machines — and decorations with their lights.
 * Everything is grouped into chunks of [CH]x[CH] cells for culling.
 */
class World3(val level: Level, val diff: Int) {
    companion object {
        const val CH = 16
        /** Rock drawn around the map so the camera never looks into the void. */
        const val M = 8
    }

    val style = Style3.of(level.world)
    val cols = level.cols; val rows = level.rows
    private val ew = cols + 2 * M; private val eh = rows + 2 * M
    private val ncx = (ew + CH - 1) / CH; private val ncy = (eh + CH - 1) / CH
    val chunks = Array(ncx * ncy) { MeshBuilder() }
    val lights = ArrayList<Light3>()

    /** Cells that look like solid rock (illusions included). */
    private fun rockish(t: Int) = t == T.SOLID || t == T.FAKE
    /** Static cells that hide the faces next to them. */
    private fun opaque(cx: Int, cy: Int): Boolean { val t = level.tile(cx, cy); return t == T.SOLID || t == T.ICE || t == T.CONV_L || t == T.CONV_R }
    private fun tileAt(cx: Int, cy: Int) = level.tile(cx, cy)

    /** Chebyshev distance from each extended cell to the nearest open (non-rock) cell, capped. */
    private val distOpen = IntArray(ew * eh)
    /** Distance from each extended cell to the nearest rock cell, capped. */
    private val distRock = IntArray(ew * eh)

    private fun chunkOf(cx: Int, cy: Int): MeshBuilder {
        val ex = (cx + M).coerceIn(0, ew - 1); val ey = (cy + M).coerceIn(0, eh - 1)
        return chunks[(ey / CH) * ncx + ex / CH]
    }

    private fun h2(x: Int, y: Int, s: Int): Float {
        var h = x * 374761393 + y * 668265263 + s * 1442695041 + level.index * 977
        h = (h xor (h ushr 13)) * 1274126177
        h = h xor (h ushr 16)
        return (h and 0xFFFFFF) / 16777215f
    }
    private fun vnoise(x: Float, y: Float, s: Int): Float {
        val xi = floor(x).toInt(); val yi = floor(y).toInt()
        val fx = x - xi; val fy = y - yi
        val ux = fx * fx * (3 - 2 * fx); val uy = fy * fy * (3 - 2 * fy)
        val a = h2(xi, yi, s); val b = h2(xi + 1, yi, s); val c = h2(xi, yi + 1, s); val d = h2(xi + 1, yi + 1, s)
        return a + (b - a) * ux + (c - a) * uy + (a - b - c + d) * ux * uy
    }
    private fun ss(e0: Float, e1: Float, x: Float): Float { val t = ((x - e0) / (e1 - e0)).coerceIn(0f, 1f); return t * t * (3 - 2 * t) }

    /** Rock relief at corner (i, j): the cliff bulges towards the camera away from the corridor. */
    private val reliefF = FloatArray((ew + 1) * (eh + 1))
    private val reliefB = FloatArray((ew + 1) * (eh + 1))
    private fun rf(i: Int, j: Int): Float = reliefF[((j + M).coerceIn(0, eh)) * (ew + 1) + (i + M).coerceIn(0, ew)]
    private fun rb(i: Int, j: Int): Float = reliefB[((j + M).coerceIn(0, eh)) * (ew + 1) + (i + M).coerceIn(0, ew)]

    init {
        // distance fields over the extended grid
        val big = 99
        for (ey in 0 until eh) for (ex in 0 until ew) {
            val r = rockish(tileAt(ex - M, ey - M))
            distOpen[ey * ew + ex] = if (r) big else 0
            distRock[ey * ew + ex] = if (r) 0 else big
        }
        chebyshev(distOpen); chebyshev(distRock)
        for (j in 0..eh) for (i in 0..ew) {
            var dO = big; var dR = big
            for (dj in -1..0) for (di in -1..0) {
                val ex = (i + di).coerceIn(0, ew - 1); val ey = (j + dj).coerceIn(0, eh - 1)
                dO = min(dO, distOpen[ey * ew + ex]); dR = min(dR, distRock[ey * ew + ex])
            }
            val n = vnoise(i * 0.31f, j * 0.31f, 5) * 0.7f + vnoise(i * 0.9f, j * 0.9f, 9) * 0.3f
            reliefF[j * (ew + 1) + i] = ss(1.5f, 4.5f, dO.toFloat()) * (0.15f + 0.85f * n) * 0.62f * style.relief
            val nb = vnoise(i * 0.4f, j * 0.4f, 21)
            reliefB[j * (ew + 1) + i] = ss(0.5f, 3.5f, dR.toFloat()) * (0.25f + 0.75f * nb) * 0.85f * style.relief
        }
    }

    private fun chebyshev(d: IntArray) {
        // two-pass chamfer with diagonal steps of cost 1
        for (ey in 0 until eh) for (ex in 0 until ew) {
            var v = d[ey * ew + ex]
            if (ex > 0) v = min(v, d[ey * ew + ex - 1] + 1)
            if (ey > 0) { v = min(v, d[(ey - 1) * ew + ex] + 1); if (ex > 0) v = min(v, d[(ey - 1) * ew + ex - 1] + 1); if (ex < ew - 1) v = min(v, d[(ey - 1) * ew + ex + 1] + 1) }
            d[ey * ew + ex] = v
        }
        for (ey in eh - 1 downTo 0) for (ex in ew - 1 downTo 0) {
            var v = d[ey * ew + ex]
            if (ex < ew - 1) v = min(v, d[ey * ew + ex + 1] + 1)
            if (ey < eh - 1) { v = min(v, d[(ey + 1) * ew + ex] + 1); if (ex < ew - 1) v = min(v, d[(ey + 1) * ew + ex + 1] + 1); if (ex > 0) v = min(v, d[(ey + 1) * ew + ex - 1] + 1) }
            d[ey * ew + ex] = v
        }
        for (k in d.indices) d[k] = min(d[k], 8)
    }

    // ================================================================ build
    private fun build() {
        val st = style
        for (cy in -M until rows + M) for (cx in -M until cols + M) {
            val inside = cx in 0 until cols && cy in 0 until rows
            val t = if (inside) level.tiles[cy * cols + cx] else T.SOLID
            val mb = chunkOf(cx, cy)
            when {
                t == T.SOLID || t == T.FAKE -> rockCell(mb, cx, cy, t == T.FAKE)
                t == T.ICE -> blockCell(mb, cx, cy, Lay.ICE, 0xC8ECFF, 0.18f, 0.06f, 0f, Mode.ICE)
                t == T.CONV_L || t == T.CONV_R -> conveyor(mb, cx, cy, t == T.CONV_L)
            }
            if (!inside) continue
            if (!rockish(t) && !opaque(cx, cy)) backCell(mb, cx, cy)
            if (t == T.FAKE) backCell(mb, cx, cy)
            when (t) {
                T.ONEWAY -> board(mb, cx, cy)
                T.SPIKE -> spikes(mb, cx, cy, false)
                T.HSPIKE -> if (diff != Diff.NORMAL) spikes(mb, cx, cy, false)
                T.CEIL_SPIKE -> spikes(mb, cx, cy, true)
                T.TRAP -> grate(mb, cx, cy)
                T.SHOCK -> shockPlate(mb, cx, cy)
                T.FIELD_ION, T.FIELD_SPORE -> fieldFrame(mb, cx, cy, t == T.FIELD_ION)
            }
        }
        props()
        decor()
        farCliff()
    }

    /** The cavern wall around the level: the same cliff, curving towards the camera further out. */
    val far = MeshBuilder()

    /** Unit steps over [lo]..[hi], then steps growing outwards for [ext] more on each side. */
    private fun gradedAxis(lo: Int, hi: Int, ext: Float): FloatArray {
        val below = ArrayList<Float>()
        var st = 1f; var p = lo.toFloat()
        while (p - st > lo - ext) { p -= st; below += p; st = min(st * 1.4f, 9f) }
        below.reverse()
        val l = ArrayList<Float>(below)
        for (k in lo..hi) l += k.toFloat()
        st = 1f; p = hi.toFloat()
        while (p + st < hi + ext) { p += st; l += p; st = min(st * 1.4f, 9f) }
        return l.toFloatArray()
    }

    private fun farZ(x: Float, y: Float): Float {
        val x0 = -M.toFloat(); val x1 = (cols + M).toFloat(); val yB = -(rows + M).toFloat(); val yT = M.toFloat()
        val dx = max(0f, max(x0 - x, x - x1)); val dy = max(0f, max(yB - y, y - yT))
        val d = sqrt(dx * dx + dy * dy)
        // on the boundary this is exactly the relief of the outermost rock cells
        val base = rf(Math.round(x), Math.round(-y))
        val bulge = (vnoise(x * 0.11f, y * 0.11f, 61) * 2.2f + vnoise(x * 0.37f, y * 0.37f, 67) * 0.7f) * ss(0f, 5f, d) * style.relief
        return Z3.ZF + base + bulge + d * d * 0.011f
    }

    private fun farCliff() {
        val st = style
        val xs = gradedAxis(-M, cols + M, 70f)
        val ys = gradedAxis(-(rows + M), M, 45f)
        val nx = xs.size; val ny = ys.size
        val x0 = -M.toFloat(); val x1 = (cols + M).toFloat(); val yB = -(rows + M).toFloat(); val yT = M.toFloat()
        val uvs = if (st.cliffLayer == Lay.CLIFF) 0.25f else 0.34f
        far.color(st.cliffCol).mat(st.cliffLayer, st.rockRough, 0f, st.rockMetal, Mode.CLIFF)
        val base = far.verts
        val e = 0.35f
        for (j in 0 until ny) for (i in 0 until nx) {
            val x = xs[i]; val y = ys[j]
            val z = farZ(x, y)
            var gx = (farZ(x + e, y) - farZ(x - e, y)) / (2 * e); var gy = (farZ(x, y + e) - farZ(x, y - e)) / (2 * e)
            val len = sqrt(gx * gx + gy * gy + 1f)
            far.color(mulC(st.cliffCol, 0.86f + 0.2f * vnoise(x * 0.2f, y * 0.2f, 71)))
            far.vert(x, y, z, -gx / len, -gy / len, 1f / len, x * uvs, y * uvs)
        }
        for (j in 0 until ny - 1) for (i in 0 until nx - 1) {
            if (xs[i] >= x0 && xs[i + 1] <= x1 && ys[j] >= yB && ys[j + 1] <= yT) continue
            val a = base + j * nx + i
            far.quad(a, a + 1, a + nx + 1, a + nx)
        }
    }

    // ---------------------------------------------------------------- rock
    private val xsB = FloatArray(4); private val ysB = FloatArray(4)
    private val bend = 0.07f

    private fun rockCell(mb: MeshBuilder, cx: Int, cy: Int, fake: Boolean) {
        val st = style
        val x0 = cx.toFloat(); val x1 = x0 + 1f; val yT = -cy.toFloat(); val yB = yT - 1f
        // which edges face open space (rock shows its faces into fake rock; fake cells hide nothing from each other)
        fun open(nx: Int, ny: Int): Boolean {
            if (opaque(nx, ny)) return false
            return if (tileAt(nx, ny) == T.FAKE) !fake else true
        }
        val oL = open(cx - 1, cy); val oR = open(cx + 1, cy); val oU = open(cx, cy - 1); val oD = open(cx, cy + 1)
        val tint = st.rockCol
        val shade = 0.88f + 0.12f * h2(cx, cy, 3)
        mb.color(mulC(st.cliffCol, shade)).mat(st.cliffLayer, st.rockRough, 0f, st.rockMetal, Mode.CLIFF)
        val uvs = if (st.cliffLayer == Lay.CLIFF) 0.25f else 0.34f
        // ---- front face (the cut): a grid that is subdivided only where an edge is exposed
        var nx = 0; var ny = 0
        xsB[nx++] = x0; if (oL) xsB[nx++] = x0 + bend; if (oR) xsB[nx++] = x1 - bend; xsB[nx++] = x1
        ysB[ny++] = yB; if (oD) ysB[ny++] = yB + bend; if (oU) ysB[ny++] = yT - bend; ysB[ny++] = yT
        val base = mb.verts
        for (j in 0 until ny) for (i in 0 until nx) {
            val x = xsB[i]; val y = ysB[j]
            val atL = i == 0; val atR = i == nx - 1; val atB = j == 0; val atT = j == ny - 1
            // relief only on the true cell corners (exposed cells are flat anyway)
            val ci = if (atL) cx else if (atR) cx + 1 else -9999
            val cj = if (atT) cy else if (atB) cy + 1 else -9999
            var z = Z3.ZF
            var fnx = 0f; var fny = 0f; var fnz = 1f
            if (ci != -9999 && cj != -9999) {
                z += rf(ci, cj)
                // normal from the relief heightfield
                fnx = -(rf(ci + 1, cj) - rf(ci - 1, cj)) * 0.5f
                fny = (rf(ci, cj + 1) - rf(ci, cj - 1)) * 0.5f
            }
            if (atL && oL) fnx -= 1f; if (atR && oR) fnx += 1f
            if (atB && oD) fny -= 1f; if (atT && oU) fny += 1f
            val aoV = 1f
            mb.vert(x, y, z, fnx, fny, fnz, x * uvs, y * uvs, aoV)
        }
        for (j in 0 until ny - 1) for (i in 0 until nx - 1) {
            val a = base + j * nx + i
            mb.quad(a, a + 1, a + nx + 1, a + nx)
        }
        // ---- side faces into the corridor
        if (oU) sideFace(mb, cx, cy, 0, st.topLayer, st.topCol, fake)
        if (oD) sideFace(mb, cx, cy, 1, st.rockLayer, mulC(st.rockCol, 0.8f), fake)
        if (oL) sideFace(mb, cx, cy, 2, st.rockLayer, tint, fake)
        if (oR) sideFace(mb, cx, cy, 3, st.rockLayer, tint, fake)
    }

    /** A face of a rock cell towards open space: 0 top, 1 bottom, 2 left, 3 right. */
    private fun sideFace(mb: MeshBuilder, cx: Int, cy: Int, side: Int, layer: Int, col: Int, fake: Boolean) {
        val st = style
        val x0 = cx.toFloat(); val x1 = x0 + 1f; val yT = -cy.toFloat(); val yB = yT - 1f
        mb.color(mulC(col, 0.9f + 0.1f * h2(cx, cy, 7 + side))).mat(layer, if (layer == Lay.METAL) 0.5f else st.rockRough, 0f, if (layer == Lay.METAL) 0.6f else st.rockMetal)
        val zs = floatArrayOf(-Z3.ZB, -Z3.ZB + 0.3f, Z3.ZF - bend, Z3.ZF)
        val aoZ = floatArrayOf(0.42f, 0.82f, 1f, 1f)
        // along the face: is each end a convex edge (bevel) or a concave corner (shadowed)?
        val ends = BooleanArray(2); val conc = BooleanArray(2)
        when (side) {
            0, 1 -> { // top/bottom: ends at x0 (left) and x1 (right)
                val dy = if (side == 0) -1 else 1
                for (e in 0..1) {
                    val sx = if (e == 0) cx - 1 else cx + 1
                    ends[e] = !opaque(sx, cy) && !rockish(tileAt(sx, cy))
                    conc[e] = rockish(tileAt(sx, cy + dy)) || opaque(sx, cy + dy)
                }
            }
            else -> { // left/right: ends at yB (bottom) and yT (top)
                val dx = if (side == 2) -1 else 1
                for (e in 0..1) {
                    val sy = if (e == 0) cy + 1 else cy - 1
                    ends[e] = !opaque(cx, sy) && !rockish(tileAt(cx, sy))
                    conc[e] = rockish(tileAt(cx + dx, sy)) || opaque(cx + dx, sy)
                }
            }
        }
        val us = ArrayList<Float>(4)
        val a0: Float; val a1: Float
        if (side <= 1) { a0 = x0; a1 = x1 } else { a0 = yB; a1 = yT }
        us += a0; if (ends[0]) us += a0 + bend; if (ends[1]) us += a1 - bend; us += a1
        val nu = us.size
        val base = mb.verts
        for (k in 0 until 4) for (i in 0 until nu) {
            val u = us[i]; val z = zs[k]
            var nx: Float; var ny: Float; var nz = 0f
            val px: Float; val py: Float
            when (side) {
                0 -> { nx = 0f; ny = 1f; px = u; py = yT }
                1 -> { nx = 0f; ny = -1f; px = u; py = yB }
                2 -> { nx = -1f; ny = 0f; px = x0; py = u }
                else -> { nx = 1f; ny = 0f; px = x1; py = u }
            }
            if (k == 3) nz = 1f
            // convex ends bend towards the neighbouring face
            if (i == 0 && ends[0]) { if (side <= 1) nx -= 1f else ny -= 1f }
            if (i == nu - 1 && ends[1]) { if (side <= 1) nx += 1f else ny += 1f }
            var ao = aoZ[k]
            if ((i == 0 && conc[0]) || (i == nu - 1 && conc[1])) ao *= 0.55f
            // floors: a touch darker towards the back
            val uu: Float; val vv: Float
            when (side) { 0 -> { uu = px; vv = -z }; 1 -> { uu = px; vv = z }; 2 -> { uu = z; vv = py }; else -> { uu = -z; vv = py } }
            mb.vert(px, py, z, nx, ny, nz, uu * 0.34f, vv * 0.34f, ao)
        }
        for (k in 0 until 3) for (i in 0 until nu - 1) {
            val a = base + k * nu + i; val b = a + 1; val c = a + nu + 1; val d = a + nu
            // orientation: the grid runs along u then towards +z
            when (side) {
                0 -> mb.quad(a, d, c, b)    // top: +x then +z is clockwise seen from above
                1 -> mb.quad(a, b, c, d)
                2 -> mb.quad(a, d, c, b)    // left: +y then +z is clockwise seen from -x
                else -> mb.quad(a, b, c, d)
            }
        }
    }

    /** A cube cell of a special material (ice), with all exposed faces. */
    private fun blockCell(mb: MeshBuilder, cx: Int, cy: Int, layer: Int, col: Int, rough: Float, emis: Float, metal: Float, mode: Int) {
        mb.color(col).mat(layer, rough, emis, metal, mode)
        val x0 = cx.toFloat(); val yT = -cy.toFloat()
        mb.push().translate(x0 + 0.5f, yT - 0.5f, (Z3.ZF - Z3.ZB) / 2)
        mb.bevelBox(0f, 0f, 0f, 0.5f, 0.5f, (Z3.ZF + Z3.ZB) / 2, 0.06f, 0.5f)
        mb.pop()
    }

    private fun conveyor(mb: MeshBuilder, cx: Int, cy: Int, left: Boolean) {
        val x0 = cx.toFloat(); val yT = -cy.toFloat()
        mb.color(0x5A6270).mat(Lay.METAL, 0.45f, 0f, 0.8f)
        mb.push().translate(x0 + 0.5f, yT - 0.55f, (Z3.ZF - Z3.ZB) / 2)
        mb.bevelBox(0f, 0f, 0f, 0.5f, 0.45f, (Z3.ZF + Z3.ZB) / 2, 0.05f)
        mb.pop()
        // the belt: rubber with ridges, its texture scrolls in the shader
        mb.color(0x2A2C30).mat(Lay.GRATE, 0.8f, 0f, 0f, Mode.SCROLL)
        val y = yT - 0.04f
        val z0 = -Z3.ZB + 0.05f; val z1 = Z3.ZF - 0.02f
        val s = if (left) -1f else 1f
        val a = mb.vert(x0, y, z1, 0f, 1f, 0f, s * x0 * 0.5f, -z1 * 0.5f); val b = mb.vert(x0 + 1f, y, z1, 0f, 1f, 0f, s * (x0 + 1f) * 0.5f, -z1 * 0.5f)
        val c = mb.vert(x0 + 1f, y, z0, 0f, 1f, 0f, s * (x0 + 1f) * 0.5f, -z0 * 0.5f); val d = mb.vert(x0, y, z0, 0f, 1f, 0f, s * x0 * 0.5f, -z0 * 0.5f)
        mb.quad(a, b, c, d)
        // arrows of light on the front
        mb.color(0xFFC040).mat(Lay.SMOOTH, 0.5f, 0.6f, 0f, Mode.UNLIT)
        val ax = x0 + 0.5f; val ay = yT - 0.5f; val az = Z3.ZF + 0.003f
        val p = mb.vert(ax + s * 0.18f, ay, az, 0f, 0f, 1f, 0f, 0f)
        val q = mb.vert(ax - s * 0.12f, ay + 0.14f, az, 0f, 0f, 1f, 0f, 0f)
        val r = mb.vert(ax - s * 0.12f, ay - 0.14f, az, 0f, 0f, 1f, 0f, 0f)
        if (left) mb.tri(p, r, q) else mb.tri(p, q, r)
    }

    // ---------------------------------------------------------------- back wall
    private fun backCell(mb: MeshBuilder, cx: Int, cy: Int) {
        val st = style
        mb.color(mulC(st.backCol, 0.92f + 0.16f * vnoise(cx * 0.5f, cy * 0.5f, 31))).mat(st.backLayer, 0.95f, 0f, if (st.backLayer == Lay.TILES) 0.2f else 0f)
        val base = mb.verts
        for (j in 0..1) for (i in 0..1) {
            val ci = cx + i; val cj = cy + 1 - j
            val z = -Z3.ZB - rb(ci, cj)
            // ambient occlusion: darker where rock meets the wall
            var n = 0
            for (dj in -1..0) for (di in -1..0) if (opaque(ci + di, cj + dj) || rockish(tileAt(ci + di, cj + dj))) n++
            val ao = when (n) { 0 -> 1f; 1 -> 0.66f; 2 -> 0.52f; else -> 0.42f }
            val nx = (rb(ci + 1, cj) - rb(ci - 1, cj)) * 0.5f
            val ny = -(rb(ci, cj + 1) - rb(ci, cj - 1)) * 0.5f
            mb.vert(ci.toFloat(), -cj.toFloat(), z, nx, ny, 1f, ci * 0.3f, -cj * 0.3f, ao)
        }
        mb.quad(base, base + 1, base + 3, base + 2)
    }

    // ---------------------------------------------------------------- small static things
    private fun board(mb: MeshBuilder, cx: Int, cy: Int) {
        val x0 = cx.toFloat(); val yT = -cy.toFloat()
        val leftEnd = tileAt(cx - 1, cy) != T.ONEWAY; val rightEnd = tileAt(cx + 1, cy) != T.ONEWAY
        // two planks per cell, slightly uneven
        for (k in 0..1) {
            val px0 = x0 + k * 0.5f + 0.01f; val px1 = px0 + 0.48f
            val sag = 0.01f * h2(cx, k, 5)
            mb.color(mulC(0x9A6A42, 0.85f + 0.3f * h2(cx, cy, k))).mat(Lay.WOOD, 0.75f)
            mb.push().translate((px0 + px1) / 2, yT - 0.075f - sag, 0f)
            mb.bevelBox(0f, 0f, 0f, (px1 - px0) / 2, 0.07f, Z3.ZW, 0.025f, 0.6f)
            mb.pop()
        }
        // iron straps across the planks
        mb.color(0x3A3C42).mat(Lay.METAL, 0.5f, 0f, 0.9f)
        for (zz in floatArrayOf(-Z3.ZW + 0.12f, Z3.ZW - 0.12f)) mb.box(x0, yT - 0.155f, zz - 0.04f, x0 + 1f, yT + 0.008f, zz + 0.04f)
        // brackets into the wall at the ends of a run
        if (leftEnd && opaque(cx - 1, cy)) bracket(mb, x0, yT, 1f)
        if (rightEnd && opaque(cx + 1, cy)) bracket(mb, x0 + 1f, yT, -1f)
    }

    private fun bracket(mb: MeshBuilder, x: Float, yT: Float, dir: Float) {
        mb.color(0x34363C).mat(Lay.METAL, 0.45f, 0f, 0.9f)
        for (zz in floatArrayOf(-Z3.ZW + 0.12f, Z3.ZW - 0.12f)) {
            mb.push().translate(x + dir * 0.16f, yT - 0.32f, zz).rotZ(dir * 0.78f)
            mb.box(-0.03f, -0.2f, -0.03f, 0.03f, 0.2f, 0.03f)
            mb.pop()
        }
    }

    private fun spikes(mb: MeshBuilder, cx: Int, cy: Int, ceiling: Boolean) {
        val x0 = cx.toFloat(); val yT = -cy.toFloat(); val yB = yT - 1f
        mb.color(0x4A4E58).mat(Lay.METAL, 0.4f, 0f, 0.9f)
        val baseY = if (ceiling) yT else yB
        val dir = if (ceiling) -1f else 1f
        // a steel strip with the spikes bolted on
        if (ceiling) mb.box(x0 + 0.04f, yT - 0.07f, -Z3.ZW, x0 + 0.96f, yT, Z3.ZW) else mb.box(x0 + 0.04f, yB, -Z3.ZW, x0 + 0.96f, yB + 0.07f, Z3.ZW)
        for (iz in 0 until 3) for (ix in 0 until 3) {
            val sx = x0 + 0.2f + ix * 0.3f + (if (iz == 1) 0.0f else 0f)
            val sz = -0.6f + iz * 0.6f + (h2(cx * 3 + ix, iz, 11) - 0.5f) * 0.1f
            val len = 0.38f + 0.06f * h2(cx * 3 + ix, iz, 13)
            mb.color(0x8A8E98).mat(Lay.METAL, 0.25f, 0f, 1f)
            mb.push().translate(sx, baseY + dir * 0.06f, sz)
            if (ceiling) mb.rotX(PI.toFloat())
            mb.cone(0.1f, 0f, len, 6)
            mb.pop()
        }
    }

    private fun grate(mb: MeshBuilder, cx: Int, cy: Int) {
        val x0 = cx.toFloat(); val yB = -cy.toFloat() - 1f
        mb.color(0x3A3E46).mat(Lay.METAL, 0.5f, 0f, 0.8f)
        mb.box(x0 + 0.02f, yB, -Z3.ZW - 0.05f, x0 + 0.98f, yB + 0.06f, Z3.ZW + 0.05f)
        mb.color(0x707680).mat(Lay.GRATE, 0.5f, 0f, 0.7f)
        mb.box(x0 + 0.08f, yB + 0.06f, -Z3.ZW + 0.05f, x0 + 0.92f, yB + 0.075f, Z3.ZW - 0.05f, 0.5f)
        // warning stripes on the front edge
        for (k in 0 until 4) {
            mb.color(if (k % 2 == 0) 0xE0B020 else 0x202020).mat(Lay.SMOOTH, 0.6f)
            mb.box(x0 + 0.02f + k * 0.24f, yB, Z3.ZW + 0.05f, x0 + 0.26f + k * 0.24f, yB + 0.06f, Z3.ZW + 0.07f)
        }
    }

    private fun shockPlate(mb: MeshBuilder, cx: Int, cy: Int) {
        val x0 = cx.toFloat(); val yB = -cy.toFloat() - 1f
        mb.color(0x30343C).mat(Lay.METAL, 0.4f, 0f, 0.9f)
        mb.push().translate(x0 + 0.5f, yB + 0.05f, 0f); mb.bevelBox(0f, 0f, 0f, 0.47f, 0.05f, Z3.ZW, 0.02f); mb.pop()
        mb.color(0xC08A3A).mat(Lay.METAL, 0.3f, 0f, 1f)
        for (k in 0 until 3) mb.box(x0 + 0.1f, yB + 0.1f, -0.7f + k * 0.7f - 0.04f, x0 + 0.9f, yB + 0.115f, -0.7f + k * 0.7f + 0.04f)
    }

    private fun fieldFrame(mb: MeshBuilder, cx: Int, cy: Int, ion: Boolean) {
        // emitters only where the barrier meets rock (top and bottom of a column)
        val x0 = cx.toFloat(); val yT = -cy.toFloat(); val yB = yT - 1f
        val c = if (ion) 0x3FD8FF else 0x9BEA4C
        val t = if (ion) T.FIELD_ION else T.FIELD_SPORE
        for (e in 0..1) {
            val ny = if (e == 0) cy - 1 else cy + 1
            if (tileAt(cx, ny) == t) continue
            val y = if (e == 0) yT else yB
            val s = if (e == 0) -1f else 1f
            mb.color(0x3A3E48).mat(Lay.METAL, 0.4f, 0f, 0.9f)
            mb.box(x0 + 0.05f, min(y, y + s * 0.12f), -Z3.ZW, x0 + 0.95f, max(y, y + s * 0.12f), Z3.ZW)
            mb.color(c).mat(Lay.SMOOTH, 0.3f, 0.7f, 0f, Mode.UNLIT)
            mb.box(x0 + 0.1f, min(y + s * 0.12f, y + s * 0.15f), -Z3.ZW + 0.05f, x0 + 0.9f, max(y + s * 0.12f, y + s * 0.15f), Z3.ZW - 0.05f)
        }
    }

    // ---------------------------------------------------------------- fixed parts of machines
    private fun props() {
        val lv = level
        // saw rails
        for (o in lv.saws) {
            if (o.dx == 0f && o.dy == 0f) continue
            val mb = chunkOf(o.x.toInt(), o.y.toInt())
            mb.color(0x3C3E44).mat(Lay.METAL, 0.45f, 0f, 0.9f)
            val ax = o.x; val ay = -o.y; val bx = o.x + o.dx; val by = -(o.y + o.dy)
            for (zz in floatArrayOf(-0.16f, 0.16f)) mb.tube(floatArrayOf(ax, ay, zz, bx, by, zz), 0.035f, 6)
            mb.color(0x2A2C30)
            for (p in arrayOf(ax to ay, bx to by)) { mb.push().translate(p.first, p.second, 0f).rotX(PI.toFloat() / 2); mb.cylinder(0.09f, 0.09f, -0.25f, 0.25f, 10); mb.pop() }
        }
        // pendulum pivots
        for (o in lv.pendulums) {
            val mb = chunkOf(o.x.toInt(), o.y.toInt())
            mb.color(0x34363C).mat(Lay.METAL, 0.4f, 0f, 0.9f)
            mb.push().translate(o.x, -o.y, 0f).rotX(PI.toFloat() / 2); mb.cylinder(0.16f, 0.16f, -0.4f, 0.4f, 12); mb.pop()
            mb.box(o.x - 0.3f, -o.y, -0.5f, o.x + 0.3f, -o.y + 0.5f, 0.5f)
        }
        // wall guns: a plate on the face of their rock cell, barrels towards their direction
        for (o in lv.turrets) {
            val mb = chunkOf(o.x.toInt(), o.y.toInt())
            val cx = o.x + 0.5f; val cy = -(o.y + 0.5f)
            val n = if (o.type == O.SPREAD) o.need.coerceAtLeast(1) else 1
            val base = dirAngle(o.dir)
            val ax0 = cos(base); val ay0 = -sin(base)
            val fx = if (abs(ax0) >= abs(ay0)) kotlin.math.sign(ax0) else 0f
            val fy = if (abs(ay0) > abs(ax0)) kotlin.math.sign(ay0) else 0f
            mb.color(0x4A4E56).mat(Lay.METAL, 0.35f, 0f, 0.9f)
            mb.push().translate(cx + fx * 0.5f, cy + fy * 0.5f, 0f).rotZ(kotlin.math.atan2(fy, fx))
            mb.bevelBox(0f, 0f, 0f, 0.09f, 0.42f, 0.42f, 0.035f)
            mb.color(0xE0A020).mat(Lay.SMOOTH, 0.5f)
            mb.box(0.09f, -0.42f, 0.36f, 0.1f, 0.42f, 0.42f)
            mb.pop()
            for (k in 0 until n) {
                val a = if (n == 1) base else base - o.range / 2 + o.range * k / (n - 1)
                val wx = cos(a); val wy = -sin(a)
                val off = 0.5f / max(abs(wx), abs(wy)) + 0.1f
                mb.color(0x26282E).mat(Lay.METAL, 0.3f, 0f, 1f)
                mb.push().translate(cx, cy, 0f).rotZ(kotlin.math.atan2(wy, wx) - PI.toFloat() / 2)
                mb.cylinder(0.1f, 0.085f, 0.3f, off, 10)
                mb.color(0x101114)
                mb.translate(0f, off, 0f); mb.cylinder(0.05f, 0.05f, -0.02f, 0.002f, 8, false, true)
                mb.pop()
            }
        }
        // sentries: a column from the back wall (the turning head is drawn live)
        for (o in lv.sentries) {
            val mb = chunkOf(o.x.toInt(), o.y.toInt())
            mb.color(0x3A3E46).mat(Lay.METAL, 0.4f, 0f, 0.9f)
            mb.push().translate(o.x + 0.5f, -(o.y + 0.5f), 0f).rotX(PI.toFloat() / 2)
            mb.cylinder(0.16f, 0.16f, -Z3.ZB - 0.1f, -0.25f, 10, false, false)
            mb.cylinder(0.36f, 0.3f, -0.32f, -0.2f, 16)
            mb.pop()
        }
        for (o in lv.rockets) {
            val mb = chunkOf(o.x.toInt(), o.y.toInt())
            mb.color(0x4E4A40).mat(Lay.METAL, 0.4f, 0f, 0.8f)
            mb.push().translate(o.x + 0.5f, -(o.y + 0.5f), 0f); mb.bevelBox(0f, 0f, 0f, 0.45f, 0.45f, 0.45f, 0.06f); mb.pop()
            mb.color(0xE0A020).mat(Lay.SMOOTH, 0.5f)
            for (k in 0 until 3) mb.box(o.x + 0.1f + k * 0.28f, -(o.y + 0.95f), 0.45f, o.x + 0.24f + k * 0.28f, -(o.y + 0.05f), 0.47f)
        }
        // hubs of the turning hazards
        for (o in lv.firebars + lv.spinLasers + lv.sawArms) {
            val mb = chunkOf(o.x.toInt(), o.y.toInt())
            mb.color(0x3A3C42).mat(Lay.METAL, 0.35f, 0f, 0.95f)
            mb.push().translate(o.x, -o.y, 0f).rotX(PI.toFloat() / 2)
            mb.cylinder(0.3f, 0.3f, -0.45f, 0.1f, 14)
            mb.cylinder(0.2f, 0.12f, 0.1f, 0.3f, 12)
            mb.pop()
            // a column to the back wall
            mb.push().translate(o.x, -o.y, -Z3.ZB / 2 - 0.2f).rotX(PI.toFloat() / 2); mb.cylinder(0.12f, 0.12f, -0.6f, 0.6f, 8, false, false); mb.pop()
        }
        // laser emitters and receivers
        for (o in lv.lasers) emitterBox(o.x.toInt(), o.y.toInt(), o.dir, 0xFF3B5C)
        for (o in lv.receivers) {
            val mb = chunkOf(o.x.toInt(), o.y.toInt())
            mb.color(0x3A3E46).mat(Lay.METAL, 0.4f, 0f, 0.9f)
            mb.push().translate(o.x + 0.5f, -(o.y + 0.5f), 0f); mb.bevelBox(0f, 0f, 0f, 0.32f, 0.32f, 0.3f, 0.05f); mb.pop()
        }
        // fans: housing
        for (o in lv.fans) {
            val mb = chunkOf(o.x.toInt(), o.y.toInt())
            mb.color(0x40444C).mat(Lay.METAL, 0.4f, 0f, 0.9f)
            val x = o.x + 0.5f; val y = -(o.y + 1f)
            mb.push().translate(x, y + 0.12f, 0f); mb.cylinder(0.48f, 0.48f, -0.12f, 0.12f, 20); mb.pop()
            mb.color(0x22242A)
            mb.push().translate(x, y + 0.25f, 0f); mb.torus(0.46f, 0.045f, 20, 6); mb.pop()
        }
        // exits: stone arches with the element's colour
        for (o in lv.exits) arch(o.x, o.y, if (o.element == ION) 0x3FD8FF else 0x9BEA4C)
        for (o in lv.teleports) {
            if (o.kind == 3) continue
            if (o.kind == 1 || o.kind == 2) { arch(o.x, o.y - 1f, if (o.kind == 1) 0x3FD8FF else 0x9BEA4C); continue }
            val mb = chunkOf(o.x.toInt(), o.y.toInt())
            mb.color(0x3E4250).mat(Lay.METAL, 0.35f, 0f, 0.9f)
            mb.push().translate(o.x + 0.5f, -(o.y + 1f) + 0.05f, 0f); mb.cylinder(0.48f, 0.44f, -0.05f, 0.05f, 20); mb.pop()
        }
        // checkpoints: the pole (the banner moves)
        for (o in lv.checkpoints) {
            val mb = chunkOf(o.x.toInt(), o.y.toInt())
            mb.color(0x8A8E98).mat(Lay.METAL, 0.3f, 0f, 1f)
            val x = o.x + 0.3f; val y = -(o.y + 1f)
            mb.push().translate(x, y, -0.3f); mb.cylinder(0.035f, 0.03f, 0f, 1.6f, 8); mb.pop()
            mb.color(0x4A4E58)
            mb.push().translate(x, y, -0.3f); mb.cylinder(0.12f, 0.1f, 0f, 0.08f, 10); mb.pop()
            mb.color(0xFFD860).mat(Lay.SMOOTH, 0.3f, 0.2f, 1f)
            mb.push().translate(x, y + 1.62f, -0.3f); mb.sphere(0.06f, 8, 5); mb.pop()
        }
    }

    private fun emitterBox(cx: Int, cy: Int, dir: Int, col: Int) {
        val mb = chunkOf(cx, cy)
        mb.color(0x3A3E46).mat(Lay.METAL, 0.35f, 0f, 0.9f)
        mb.push().translate(cx + 0.5f, -(cy + 0.5f), 0f).rotZ(-dir * PI.toFloat() / 2)
        mb.bevelBox(-0.12f, 0f, 0f, 0.3f, 0.3f, 0.3f, 0.05f)
        mb.color(0x22242A)
        mb.push().translate(0.2f, 0f, 0f).rotZ(-PI.toFloat() / 2); mb.cylinder(0.14f, 0.1f, 0f, 0.18f, 12); mb.pop()
        mb.color(col).mat(Lay.SMOOTH, 0.3f, 0.8f, 0f, Mode.UNLIT)
        mb.push().translate(0.39f, 0f, 0f).rotZ(-PI.toFloat() / 2); mb.cylinder(0.07f, 0.07f, 0f, 0.015f, 10); mb.pop()
        mb.pop()
    }

    private fun arch(x: Float, y: Float, col: Int) {
        // the exit occupies (x, y) .. (x+1, y+2) in map cells
        val mb = chunkOf(x.toInt(), y.toInt() + 1)
        val st = style
        val cx = x + 0.5f; val yB = -(y + 2f)
        mb.color(mulC(st.rockCol, 1.1f)).mat(st.rockLayer, 0.8f, 0f, st.rockMetal)
        for (s in arrayOf(-1f, 1f)) {
            mb.push().translate(cx + s * 0.62f, yB + 0.95f, -0.35f); mb.bevelBox(0f, 0f, 0f, 0.14f, 0.95f, 0.22f, 0.04f, 0.5f); mb.pop()
        }
        // the arch itself: a half ring of stones
        for (k in 0 until 9) {
            val a = PI.toFloat() * k / 8
            mb.push().translate(cx + cos(a) * 0.62f, yB + 1.9f + sin(a) * 0.5f, -0.35f).rotZ(a)
            mb.bevelBox(0f, 0f, 0f, 0.15f, 0.1f, 0.22f, 0.03f, 0.5f)
            mb.pop()
        }
        // glowing runes on the posts
        mb.color(col).mat(Lay.SMOOTH, 0.3f, 0.9f, 0f, Mode.UNLIT)
        for (s in arrayOf(-1f, 1f)) for (k in 0 until 3) mb.box(cx + s * 0.62f - 0.05f, yB + 0.4f + k * 0.45f, -0.12f, cx + s * 0.62f + 0.05f, yB + 0.6f + k * 0.45f, -0.115f)
        mb.color(0x2A2C34).mat(Lay.METAL, 0.5f, 0f, 0.6f)
        mb.box(cx - 0.8f, yB, -0.6f, cx + 0.8f, yB + 0.06f, -0.1f)
    }

    // ---------------------------------------------------------------- decoration and level lights
    private fun decor() {
        val st = style
        val lastLight = HashMap<Int, Int>()
        for (cy in 0 until rows) for (cx in 0 until cols) {
            val t = level.tiles[cy * cols + cx]
            if (rockish(t) || opaque(cx, cy) || T.isPool(t)) continue
            val below = tileAt(cx, cy + 1); val above = tileAt(cx, cy - 1)
            val floor = (below == T.SOLID) && t == T.EMPTY
            val ceil = above == T.SOLID && t == T.EMPTY
            val h = h2(cx, cy, 101)
            val mb = chunkOf(cx, cy)
            val x = cx + 0.5f; val yT = -cy.toFloat(); val yB = yT - 1f
            if (floor && h < 0.34f) floorDecor(mb, cx, cy, x, yB, h)
            if (ceil && h2(cx, cy, 103) < 0.32f) ceilDecor(mb, cx, cy, x, yT)
            // a lamp every few cells along walls/floors, never too close to another
            val k = cy / 5 * 1000 + cx / 7
            if (h2(cx, cy, 107) < 0.16f && !lastLight.containsKey(k) && (floor || ceil || h2(cx, cy, 109) < 0.3f)) {
                lastLight[k] = 1
                lamp(mb, cx, cy, x, if (floor) yB else if (ceil) yT else yT - 0.5f, if (floor) 0 else if (ceil) 1 else 2)
            }
        }
    }

    private fun floorDecor(mb: MeshBuilder, cx: Int, cy: Int, x: Float, y: Float, h: Float) {
        val st = style
        val z = -Z3.ZB + 0.25f + h2(cx, cy, 5) * 0.4f
        val ox = (h2(cx, cy, 6) - 0.5f) * 0.6f
        when (level.world.coerceIn(0, 4)) {
            0, 4 -> crystals(mb, x + ox, y, z, 0.5f + h2(cx, cy, 8) * 0.6f, st.accent, cx, cy)
            1 -> { // forge: scrap and ingots
                mb.color(0x5A4A40).mat(Lay.METAL, 0.5f, 0f, 0.7f)
                mb.push().translate(x + ox, y + 0.08f, z).rotY(h * 6f); mb.bevelBox(0f, 0f, 0f, 0.22f, 0.08f, 0.12f, 0.02f); mb.pop()
                mb.color(0xFF9A40).mat(Lay.SMOOTH, 0.4f, 0.5f, 0f, Mode.UNLIT)
                mb.push().translate(x + ox, y + 0.17f, z).rotY(h * 6f); mb.box(-0.15f, 0f, -0.05f, 0.15f, 0.015f, 0.05f); mb.pop()
            }
            2 -> { // lab: canisters
                mb.color(0x8A9AA4).mat(Lay.METAL, 0.3f, 0f, 0.9f)
                mb.push().translate(x + ox, y, z); mb.cylinder(0.14f, 0.14f, 0f, 0.42f, 12); mb.pop()
                mb.color(st.accent).mat(Lay.SMOOTH, 0.3f, 0.7f, 0f, Mode.UNLIT)
                mb.push().translate(x + ox, y + 0.18f, z); mb.cylinder(0.145f, 0.145f, 0f, 0.05f, 12, false, false); mb.pop()
            }
            else -> { // garden: glowing mushrooms and grass
                for (k in 0 until 3) {
                    val mx = x + ox + (h2(cx, k, 9) - 0.5f) * 0.4f; val mz = z + (h2(cy, k, 10) - 0.5f) * 0.3f
                    val s = 0.6f + h2(cx + k, cy, 11) * 0.7f
                    mb.color(0xE8E0D0).mat(Lay.SKIN, 0.7f)
                    mb.push().translate(mx, y, mz).scale(s); mb.cylinder(0.03f, 0.025f, 0f, 0.22f, 6, false, false)
                    mb.color(if (k == 1) 0x9AF0FF else st.accent).mat(Lay.SMOOTH, 0.5f, 0.45f, 0f, Mode.CORE)
                    mb.translate(0f, 0.2f, 0f); mb.lathe(floatArrayOf(0.0f, 0.0f, 0.12f, 0.0f, 0.1f, 0.05f, 0.0f, 0.09f), 10); mb.pop()
                }
                grass(mb, x + ox * 0.5f, y, z + 0.2f, cx, cy)
            }
        }
    }

    private fun crystals(mb: MeshBuilder, x: Float, y: Float, z: Float, s: Float, col: Int, cx: Int, cy: Int) {
        mb.color(col).mat(Lay.ICE, 0.15f, 0.35f, 0f, Mode.CORE)
        for (k in 0 until 4) {
            val a = (h2(cx, cy, 20 + k) - 0.5f) * 1.2f
            val b = (h2(cx, cy, 30 + k) - 0.5f) * 1.2f
            val len = (0.25f + h2(cx, cy, 40 + k) * 0.35f) * s
            val r = (0.05f + h2(cx, cy, 50 + k) * 0.04f) * s
            mb.push().translate(x + (h2(cx, cy, 60 + k) - 0.5f) * 0.25f * s, y, z).rotZ(a).rotX(b)
            mb.lathe(floatArrayOf(r * 0.8f, 0f, r, len * 0.7f, 0f, len), 6, smooth = false)
            mb.pop()
        }
    }

    private fun grass(mb: MeshBuilder, x: Float, y: Float, z: Float, cx: Int, cy: Int) {
        mb.color(0x6AB858).mat(Lay.SMOOTH, 0.8f, 0f, 0f, Mode.SWAY)
        for (k in 0 until 6) {
            val bx = x + (h2(cx, cy, 70 + k) - 0.5f) * 0.6f; val bz = z + (h2(cx, cy, 80 + k) - 0.5f) * 0.3f
            val hgt = 0.15f + h2(cx, cy, 90 + k) * 0.2f
            val a = mb.vert(bx - 0.025f, y, bz, 0f, 0f, 1f, 0f, 0f); val b = mb.vert(bx + 0.025f, y, bz, 0f, 0f, 1f, 0f, 0f)
            val c = mb.vert(bx + (h2(cx, k, 3) - 0.5f) * 0.1f, y + hgt, bz, 0f, 0.3f, 1f, 0f, 1f)
            mb.tri(a, b, c); mb.tri(a, c, b)
        }
    }

    private fun ceilDecor(mb: MeshBuilder, cx: Int, cy: Int, x: Float, y: Float) {
        val st = style
        val z = -Z3.ZB + 0.3f + h2(cx, cy, 15) * 0.5f
        val ox = (h2(cx, cy, 16) - 0.5f) * 0.6f
        when (level.world.coerceIn(0, 4)) {
            3 -> { // hanging vines with leaves
                mb.color(0x3E7A3A).mat(Lay.SMOOTH, 0.8f, 0f, 0f, Mode.SWAY)
                val len = 0.5f + h2(cx, cy, 17) * 0.9f
                val pts = FloatArray(5 * 3)
                for (k in 0 until 5) { pts[k * 3] = x + ox + sin(k * 1.3f) * 0.05f; pts[k * 3 + 1] = y - len * k / 4; pts[k * 3 + 2] = z }
                mb.tube(pts, 0.02f, 5)
                mb.color(0x58A850)
                for (k in 1 until 5) {
                    val lx = pts[k * 3]; val ly = pts[k * 3 + 1]
                    val a = mb.vert(lx, ly, z, 0f, 0f, 1f, 0f, k / 4f); val b = mb.vert(lx + 0.14f * (if (k % 2 == 0) 1 else -1), ly - 0.05f, z + 0.03f, 0f, 0.2f, 1f, 0f, k / 4f)
                    val c = mb.vert(lx, ly - 0.12f, z, 0f, 0f, 1f, 0f, k / 4f)
                    mb.tri(a, b, c); mb.tri(a, c, b)
                }
            }
            2 -> { // lab: cable bundles
                mb.color(0x202428).mat(Lay.SMOOTH, 0.6f)
                val pts = floatArrayOf(x - 0.5f, y - 0.02f, z, x, y - 0.25f, z, x + 0.5f, y - 0.02f, z)
                mb.tube(pts, 0.025f, 5)
            }
            else -> { // stalactites
                mb.color(mulC(st.rockCol, 0.95f)).mat(st.rockLayer, 0.9f, 0f, st.rockMetal)
                val len = 0.25f + h2(cx, cy, 18) * 0.5f
                mb.push().translate(x + ox, y, z).rotX(PI.toFloat()); mb.cone(0.09f + len * 0.12f, 0f, len, 7); mb.pop()
                if (level.world == 0 || level.world == 4) {
                    mb.color(style.accent).mat(Lay.ICE, 0.15f, 0.35f, 0f, Mode.CORE)
                    mb.push().translate(x + ox + 0.12f, y, z + 0.1f).rotX(PI.toFloat()); mb.cone(0.04f, 0f, len * 0.5f, 6); mb.pop()
                }
            }
        }
    }

    /** A light fitting of the world's kind; registers its light. where: 0 floor, 1 ceiling, 2 wall. */
    private fun lamp(mb: MeshBuilder, cx: Int, cy: Int, x: Float, y: Float, where: Int) {
        val st = style
        val z = -Z3.ZB + 0.08f
        when (level.world.coerceIn(0, 4)) {
            1 -> { // brazier
                val by = if (where == 1) y - 0.6f else if (where == 0) y else y - 0.2f
                mb.color(0x2A2420).mat(Lay.METAL, 0.6f, 0f, 0.8f)
                mb.push().translate(x, by, z + 0.25f)
                mb.cylinder(0.05f, 0.05f, 0f, 0.35f, 6)
                mb.translate(0f, 0.35f, 0f)
                mb.lathe(floatArrayOf(0.05f, 0f, 0.22f, 0.08f, 0.25f, 0.18f), 10)
                mb.color(0xFF7A20).mat(Lay.SMOOTH, 0.5f, 1f, 0f, Mode.UNLIT)
                mb.translate(0f, 0.12f, 0f); mb.sphere(0.17f, 8, 4)
                mb.pop()
                lights += Light3(x, by + 0.6f, z + 0.3f, 0xFF8A30, 2.4f, 6f, 1)
            }
            2 -> { // panel light
                val ly = if (where == 0) y + 0.5f else if (where == 1) y - 0.35f else y
                mb.color(0x2E3A40).mat(Lay.METAL, 0.4f, 0f, 0.8f)
                mb.box(x - 0.4f, ly - 0.12f, z - 0.02f, x + 0.4f, ly + 0.12f, z + 0.06f)
                mb.color(0xD8FCFF).mat(Lay.SMOOTH, 0.3f, 1f, 0f, Mode.UNLIT)
                mb.box(x - 0.34f, ly - 0.06f, z + 0.06f, x + 0.34f, ly + 0.06f, z + 0.08f)
                lights += Light3(x, ly, z + 0.6f, 0xBFF6FF, 2.0f, 6.5f)
            }
            3 -> { // a lantern flower
                val ly = if (where == 1) y - 0.5f else if (where == 0) y + 0.45f else y
                mb.color(0x3E6A3A).mat(Lay.SMOOTH, 0.7f)
                if (where == 1) { mb.push().translate(x, ly, z + 0.3f); mb.cylinder(0.012f, 0.012f, 0f, y - ly, 4, false, false); mb.pop() }
                mb.color(0xFFB0E8).mat(Lay.SMOOTH, 0.5f, 0.9f, 0f, Mode.CORE)
                mb.push().translate(x, ly, z + 0.3f); mb.sphere(0.13f, 10, 6); mb.pop()
                lights += Light3(x, ly, z + 0.5f, 0xFF9AE0, 1.8f, 5f, 2)
            }
            4 -> { // a violet rune stone
                val ly = if (where == 0) y + 0.4f else if (where == 1) y - 0.4f else y
                mb.color(0x2A2236).mat(Lay.BASALT, 0.8f)
                mb.push().translate(x, ly, z + 0.05f); mb.bevelBox(0f, 0f, 0f, 0.22f, 0.3f, 0.08f, 0.03f); mb.pop()
                mb.color(st.accent).mat(Lay.SMOOTH, 0.3f, 1f, 0f, Mode.UNLIT)
                mb.box(x - 0.03f, ly - 0.2f, z + 0.13f, x + 0.03f, ly + 0.2f, z + 0.14f)
                mb.box(x - 0.13f, ly - 0.03f, z + 0.13f, x + 0.13f, ly + 0.03f, z + 0.14f)
                lights += Light3(x, ly, z + 0.5f, 0x9A70FF, 1.6f, 4.5f, 2)
            }
            else -> { // caves: a big crystal growing out of the wall
                val ly = if (where == 0) y else if (where == 1) y else y - 0.3f
                val up = where != 1
                mb.color(st.accent).mat(Lay.ICE, 0.12f, 0.6f, 0f, Mode.CORE)
                for (k in 0 until 3) {
                    mb.push().translate(x + (k - 1) * 0.12f, ly, z + 0.25f).rotZ((k - 1) * 0.4f)
                    if (!up) mb.rotX(PI.toFloat())
                    val len = 0.5f - abs(k - 1) * 0.15f
                    mb.lathe(floatArrayOf(0.07f, 0f, 0.09f, len * 0.75f, 0f, len), 6, smooth = false)
                    mb.pop()
                }
                lights += Light3(x, ly + (if (up) 0.4f else -0.4f), z + 0.5f, 0x7FF2D8, 1.7f, 5f, 2)
            }
        }
    }

    private fun mulC(c: Int, k: Float): Int {
        val r = (((c shr 16) and 255) * k).toInt().coerceIn(0, 255); val g = (((c shr 8) and 255) * k).toInt().coerceIn(0, 255); val b = ((c and 255) * k).toInt().coerceIn(0, 255)
        return (r shl 16) or (g shl 8) or b
    }

    /** Liquid geometry: per pool run a wavy surface grid and the glassy front of the volume. */
    fun liquids(): MeshBuilder {
        val mb = MeshBuilder()
        for (cy in 0 until rows) {
            var cx = 0
            while (cx < cols) {
                val t = level.tiles[cy * cols + cx]
                if (!T.isPool(t)) { cx++; continue }
                var e = cx
                while (e + 1 < cols && level.tiles[cy * cols + e + 1] == t) e++
                // only the topmost pool row gets a surface; lower rows are volume
                val top = !T.isPool(level.tile(cx, cy - 1))
                val kind = when (t) { T.PLASMA -> 0; T.GOO -> 1; else -> 2 }
                val col = when (t) { T.PLASMA -> 0x8AF0FF; T.GOO -> 0xD6FF6E; else -> 0xC77DFF }
                mb.color(col).mat(kind, 0.1f, when (t) { T.PLASMA -> 0.12f; T.GOO -> 0.05f; else -> 0.1f })
                val x0 = cx.toFloat(); val x1 = e + 1f
                val ys = -cy.toFloat() - (if (top) Phys.POOL_TOP else 0f)
                // depth of the whole pool below this row
                var bottom = cy; while (T.isPool(level.tile(cx, bottom + 1))) bottom++
                val yBot = -(bottom + 1f)
                if (top) {
                    val nxs = ((x1 - x0) * 3).toInt().coerceAtLeast(2); val nzs = 6
                    val base = mb.verts
                    for (j in 0..nzs) for (i in 0..nxs) {
                        val x = x0 + (x1 - x0) * i / nxs; val z = -Z3.ZB + (Z3.ZF + Z3.ZB) * j / nzs
                        mb.vert(x, ys, z, 0f, 1f, 0f, x, -z)
                    }
                    for (j in 0 until nzs) for (i in 0 until nxs) {
                        val a = base + j * (nxs + 1) + i
                        mb.quad(a + (nxs + 1), a + (nxs + 1) + 1, a + 1, a)
                    }
                    // front: from the surface down to the bottom of the pool, uv.y = depth below the surface
                    val nf = nxs
                    val fb = mb.verts
                    for (i in 0..nf) {
                        val x = x0 + (x1 - x0) * i / nf
                        mb.vert(x, ys, Z3.ZF, 0f, 0f, 1f, x, 0f)
                        mb.vert(x, yBot, Z3.ZF, 0f, 0f, 1f, x, ys - yBot)
                    }
                    for (i in 0 until nf) { val a = fb + i * 2; mb.quad(a + 1, a + 3, a + 2, a) }
                }
                cx = e + 1
            }
        }
        return mb
    }

    // last: every field above is initialised by now
    init { build() }
}
