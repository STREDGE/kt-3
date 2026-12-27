package kt3

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/** The band the 3D mode is played across: rock, machines and hazards span -H..H in depth. */
object Z3 {
    const val H = Band.HALF
    /** Boards, gates, lifts and plates: a hair short of the rock face. */
    const val ZW = Band.HALF - 0.1f
    /** Where the copies of a band-wide hazard sit across the band. */
    @JvmField val ROW7 = floatArrayOf(-3.3f, -2.2f, -1.1f, 0f, 1.1f, 2.2f, 3.3f)
    @JvmField val ROW5 = floatArrayOf(-3.2f, -1.6f, 0f, 1.6f, 3.2f)
    @JvmField val ROW3 = floatArrayOf(-2.7f, 0f, 2.7f)
}

/** A light that belongs to the level: lamps, crystals, lava. */
class Light3(val x: Float, val y: Float, val z: Float, val col: Int, val k: Float, val r: Float, val flicker: Int = 0)

/** A soft glow far out in the view (a crater, a beacon, a big crystal). */
class Glow3(val x: Float, val y: Float, val z: Float, val r: Float, val col: Int)

/** How a world looks in 3D. Colours are 0xRRGGBB. */
class Style3(
    val rockLayer: Int, val rockCol: Int, val topLayer: Int, val topCol: Int, val backLayer: Int, val backCol: Int,
    /** The outer face of the cliff towards the valley. */
    val cliffLayer: Int, val cliffCol: Int,
    val accent: Int,
    /** Hemisphere light from above / below, the key light and its strength. */
    val sky: Int, val ground: Int, val sun: Int, val sunK: Float,
    /** Haze (its colour is also the horizon) and how thick it is per unit of distance. */
    val fog: Int, val fogD: Float,
    /** The sky high up and deep down; [skyKind] picks its features. */
    val skyTop: Int, val skyLow: Int, val skyKind: Int,
    /** The valley below the cliff: its ground, the far mountains, the water (or lava) and how much it glows. */
    val landLayer: Int, val landCol: Int, val peakCol: Int, val lakeCol: Int, val lakeGlow: Float,
    val rockMetal: Float = 0f, val rockRough: Float = 0.95f,
    /** How much the rock bulges (0 for built walls). */
    val relief: Float = 1f,
    /**
     * The relief carved from Blender's maps ([Relief3], -1 for none) into the back cliff and the
     * outer face, and how deep it goes (metres; the back only recedes, the face only comes out).
     */
    val backMap: Int = -1, val backAmp: Float = 0f, val faceMap: Int = -1, val faceAmp: Float = 0f,
) {
    companion object {
        val ALL = arrayOf(
            // caves: a cavern of blue stone above an underground lake, teal crystals everywhere
            Style3(Lay.ROCK, 0x7480A8, Lay.ROCK, 0x6C8E92, Lay.STRATA, 0x485278, Lay.CLIFF, 0x5E6A92, 0x6FF2D0,
                sky = 0x3C5088, ground = 0x141C34, sun = 0xD6ECFF, sunK = 0.8f, fog = 0x18294A, fogD = 0.0075f,
                skyTop = 0x03060E, skyLow = 0x0A1A2C, skyKind = 0,
                landLayer = Lay.ROCK, landCol = 0x4A5676, peakCol = 0x2A3452, lakeCol = 0x0E4650, lakeGlow = 0.9f,
                backMap = Relief3.STRATA, backAmp = 0.32f, faceMap = Relief3.LUMPS, faceAmp = 0.45f),
            // forge: basalt and brick above a valley of lava and smoking cones
            Style3(Lay.BASALT, 0x8A6A58, Lay.BRICK, 0x8E6A52, Lay.BRICK, 0x5E4232, Lay.CLIFF, 0x6E5244, 0xFF8A3A,
                sky = 0x6A3C26, ground = 0x261008, sun = 0xFFB878, sunK = 0.95f, fog = 0x4A2516, fogD = 0.008f,
                skyTop = 0x0C0605, skyLow = 0x9A3A12, skyKind = 1,
                landLayer = Lay.BASALT, landCol = 0x3E302A, peakCol = 0x2A1F1C, lakeCol = 0xFF5214, lakeGlow = 0.55f,
                faceMap = Relief3.COLUMNS, faceAmp = 0.4f),
            // lab: tiled terraces over a city at night, cyan neon
            Style3(Lay.TILES, 0x7898A2, Lay.METAL, 0x8CA8B0, Lay.TILES, 0x3E5A64, Lay.TILES, 0x5E7C86, 0x3CEBFF,
                sky = 0x2C5C6C, ground = 0x0A1C22, sun = 0xD8F6FF, sunK = 0.75f, fog = 0x0F2B38, fogD = 0.007f,
                skyTop = 0x01060A, skyLow = 0x082028, skyKind = 2,
                landLayer = Lay.TILES, landCol = 0x26363E, peakCol = 0x18262E, lakeCol = 0x0B3A4A, lakeGlow = 1f,
                rockMetal = 0.25f, rockRough = 0.7f, relief = 0f),
            // garden: mossy stone above a green valley at sunset
            Style3(Lay.ROCK, 0x7C6E92, Lay.MOSS, 0x5E9A58, Lay.STRATA, 0x4E4064, Lay.CLIFF, 0x6A5C80, 0xFF8AD8,
                sky = 0x6E528E, ground = 0x22182C, sun = 0xFFD2A2, sunK = 1.05f, fog = 0x7A4C70, fogD = 0.0062f,
                skyTop = 0x1A1038, skyLow = 0x3A2040, skyKind = 3,
                landLayer = Lay.MOSS, landCol = 0x4E7E46, peakCol = 0x4C3C68, lakeCol = 0x6E8EDC, lakeGlow = 0.06f,
                backMap = Relief3.STRATA, backAmp = 0.28f, faceMap = Relief3.LUMPS, faceAmp = 0.4f),
            // darkness: obsidian over the void, violet runes, floating islands
            Style3(Lay.BASALT, 0x544A66, Lay.BASALT, 0x4E4660, Lay.ROCK, 0x302840, Lay.BASALT, 0x403850, 0xA77DFF,
                sky = 0x2E2050, ground = 0x0C0A12, sun = 0xA494F2, sunK = 0.5f, fog = 0x140C26, fogD = 0.0085f,
                skyTop = 0x020104, skyLow = 0x0A0618, skyKind = 4,
                landLayer = Lay.BASALT, landCol = 0x342C48, peakCol = 0x1E1830, lakeCol = 0x5A2AD8, lakeGlow = 0.4f,
                backMap = Relief3.LUMPS, backAmp = 0.35f, faceMap = Relief3.COLUMNS, faceAmp = 0.45f),
        )
        fun of(world: Int) = ALL[world.coerceIn(0, ALL.size - 1)]
    }
}

/**
 * Builds the static 3D geometry of a level as a walkway along a cliff: every rock cell is a
 * shelf that spans the band, the back cliff rises behind it, the open side has a curb and a
 * railing and looks out over a valley with far mountains. Machines and decorations come with
 * their lights. Everything near is grouped into chunks of [CH]x[CH] cells for culling; the
 * valley, the ridge above and the cliff below go to [far] (drawn with cheap lighting).
 */
class World3(val level: Level, val diff: Int) {
    companion object {
        const val CH = 16
        /** Mountain drawn left and right of the map (cells). */
        const val M = 22
        /** Back cliff drawn above the map (rows). */
        const val U = 12
        /** Rock below the map in the chunks (rows); the cliff goes on down in [far]. */
        const val D = 3
        private const val H = Z3.H
    }

    val style = Style3.of(level.world)
    val cols = level.cols; val rows = level.rows
    private val world = level.world.coerceIn(0, 4)
    private val ew = cols + 2 * M; private val eh = rows + U + D
    private val ncx = (ew + CH - 1) / CH; private val ncy = (eh + CH - 1) / CH
    val chunks = Array(ncx * ncy) { MeshBuilder() }
    /**
     * Per chunk, what the level is dressed with: crystals, plants, lamps, posts and rails, the
     * fittings of machines, the exit (the kit modelled in Blender, or simple shapes without it).
     * Lit by the probe grid of the baked light rather than by charts of its own, so it never
     * changes the light atlas of [chunks].
     */
    val deco = Array(ncx * ncy) { MeshBuilder() }
    /**
     * Per chunk, the small dressing (pebbles, grass, scrap, what grows on the walls and hangs
     * from the ceilings): drawn only near the camera, it dissolves further out, where it would
     * be a few pixels; not in the baked light either.
     */
    val fine = Array(ncx * ncy) { MeshBuilder() }
    private val kit = Kit3.pack("kit")
    val lights = ArrayList<Light3>()
    /** The valley, the ridge above and the cliff below: far away, lit by sun and sky only. */
    val far = MeshBuilder()
    /**
     * What depends on the difficulty (spikes that only appear on hard): kept out of [chunks], so
     * the chunks are the same on every difficulty and the light baked for them fits.
     */
    val extra = MeshBuilder()
    /** Big soft lights out in the valley (x, y, z, radius, colour): craters, beacons, crystals. */
    val farGlows = ArrayList<Glow3>()
    /** The floor of the valley under the cliff. */
    val valleyY = -(rows + D + 14f)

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
    private fun lerp(a: Float, b: Float, t: Float) = a + (b - a) * t

    // ================================================================ what is rock
    /** Height (cells above the map) of the mountain in each margin column: left 0..M-1, right M..2M-1. */
    private val spurH = IntArray(2 * M)

    init {
        for (k in 0 until 2 * M) {
            val d = if (k < M) M - k else k - M + 1
            val cx = if (k < M) k - M else cols + (k - M)
            val n = vnoise(cx * 0.21f, 3.7f, 41) * 0.7f + vnoise(cx * 0.6f, 1.3f, 43) * 0.3f
            spurH[k] = (1.2f + d * 0.42f + n * 3.2f).toInt().coerceIn(0, U - 1)
        }
    }

    private fun tileIn(cx: Int, cy: Int) = level.tiles[cy * cols + cx]
    private fun inMap(cx: Int, cy: Int) = cx in 0 until cols && cy in 0 until rows

    /** Looks like rock: the map, the mountains left and right, everything below; open sky above the map. */
    private fun solidX(cx: Int, cy: Int): Boolean {
        if (cx < -M || cx >= cols + M || cy >= rows) return true
        if (cy < -U) return false
        if (cx in 0 until cols) { if (cy < 0) return false; val t = tileIn(cx, cy); return t == T.SOLID || t == T.FAKE }
        if (cy >= 0) return true
        return -cy <= spurH[if (cx < 0) cx + M else M + cx - cols]
    }
    private fun isFake(cx: Int, cy: Int) = inMap(cx, cy) && tileIn(cx, cy) == T.FAKE
    /** Hides the faces next to it (illusions hide nothing). */
    private fun opq(cx: Int, cy: Int): Boolean {
        if (inMap(cx, cy)) { val t = tileIn(cx, cy); return t == T.SOLID || t == T.ICE || t == T.CONV_L || t == T.CONV_R }
        return solidX(cx, cy)
    }
    private fun tileAt(cx: Int, cy: Int) = if (inMap(cx, cy)) tileIn(cx, cy) else if (solidX(cx, cy)) T.SOLID else T.EMPTY

    private fun chunkOf(cx: Int, cy: Int): MeshBuilder {
        val ex = (cx + M).coerceIn(0, ew - 1); val ey = (cy + U).coerceIn(0, eh - 1)
        return chunks[(ey / CH) * ncx + ex / CH]
    }
    private fun decoOf(cx: Int, cy: Int): MeshBuilder {
        val ex = (cx + M).coerceIn(0, ew - 1); val ey = (cy + U).coerceIn(0, eh - 1)
        return deco[(ey / CH) * ncx + ex / CH]
    }
    private fun fineOf(cx: Int, cy: Int): MeshBuilder {
        val ex = (cx + M).coerceIn(0, ew - 1); val ey = (cy + U).coerceIn(0, eh - 1)
        return fine[(ey / CH) * ncx + ex / CH]
    }

    /**
     * Puts the kit's piece [name] at (x, y, z), turned ([ry] about y, then [rx], [rz]) and scaled;
     * [tint] multiplies its colours, [layer] >= 0 gives it that texture. False without the kit.
     */
    private fun piece(mb: MeshBuilder, name: String, x: Float, y: Float, z: Float, ry: Float = 0f, sx: Float = 1f, sy: Float = sx, sz: Float = sx,
                      tint: Int = 0xFFFFFF, layer: Int = -1, emis: Float = -1f, rx: Float = 0f, rz: Float = 0f): Boolean {
        val k = kit?.get(name) ?: return false
        pieceTris?.let { it[name] = (it[name] ?: 0) + k.tris }
        mb.push().translate(x, y, z)
        if (ry != 0f) mb.rotY(ry)
        if (rx != 0f) mb.rotX(rx)
        if (rz != 0f) mb.rotZ(rz)
        if (sx != 1f || sy != 1f || sz != 1f) mb.scale(sx, sy, sz)
        mb.kit(k, tint, emis, layer)
        mb.pop()
        return true
    }
    private val TAU = 2f * PI.toFloat()
    /** With WORLDSTATS: triangles of each kit piece placed (for budgets). */
    val pieceTris: HashMap<String, Int>? = if (System.getenv("WORLDSTATS") != null) HashMap() else null

    // ================================================================ relief
    private val distOpen = IntArray(ew * eh)
    private val distRock = IntArray(ew * eh)
    /** Bulge of the outer cliff (towards the valley) and of the back cliff (away from the band) at each cell corner. */
    private val reliefF = FloatArray((ew + 1) * (eh + 1))
    private val reliefB = FloatArray((ew + 1) * (eh + 1))
    private fun rf(ci: Int, cj: Int): Float = reliefF[(cj + U).coerceIn(0, eh) * (ew + 1) + (ci + M).coerceIn(0, ew)]
    private fun rb(ci: Int, cj: Int): Float = reliefB[(cj + U).coerceIn(0, eh) * (ew + 1) + (ci + M).coerceIn(0, ew)]
    /**
     * How deep Blender's relief ([Relief3]) carves at each cell corner: into the back cliff, out
     * of the outer face (metres at full depth of the map). None at the edges of the grid, where
     * the ridge and the cliff in [far] join the chunks.
     */
    private val detB = FloatArray((ew + 1) * (eh + 1))
    private val detF = FloatArray((ew + 1) * (eh + 1))
    private fun cv(a: FloatArray, ci: Int, cj: Int) = a[(cj + U).coerceIn(0, eh) * (ew + 1) + (ci + M).coerceIn(0, ew)]
    private fun cornerMax(a: FloatArray, cx: Int, cy: Int) = max(max(cv(a, cx, cy), cv(a, cx + 1, cy)), max(cv(a, cx, cy + 1), cv(a, cx + 1, cy + 1)))
    /** A field given at the cell corners, at (x, y): bilinear inside each cell. */
    private fun atCorners(a: FloatArray, x: Float, y: Float): Float {
        val ci = floor(x).toInt(); val cj = floor(-y).toInt()
        val fx = x - ci; val fy = -y - cj
        val top = lerp(cv(a, ci, cj), cv(a, ci + 1, cj), fx); val bot = lerp(cv(a, ci, cj + 1), cv(a, ci + 1, cj + 1), fx)
        return lerp(top, bot, fy)
    }
    /** Slope (d/dx, d/dy) of a corner field at (x, y): the corners' central differences, bilinear between them. */
    private fun slope(a: FloatArray, x: Float, y: Float, out: FloatArray) {
        val ci = floor(x).toInt(); val cj = floor(-y).toInt()
        val fx = x - ci; val fy = -y - cj
        var sx = 0f; var sy = 0f
        for (q in 0..3) {
            val i = ci + (q and 1); val j = cj + (q shr 1)
            val w = (if (q and 1 == 1) fx else 1f - fx) * (if (q shr 1 == 1) fy else 1f - fy)
            sx += w * (cv(a, i + 1, j) - cv(a, i - 1, j)) * 0.5f
            sy -= w * (cv(a, i, j + 1) - cv(a, i, j - 1)) * 0.5f
        }
        out[0] = sx; out[1] = sy
    }
    /** Where this level's piece of the (tiling) maps starts, so levels do not all look alike. */
    private val relOx = h2(7, 61, 3) * 9f; private val relOy = h2(9, 63, 5) * 9f
    /** Blender's map [m] at (x, y): 0..1, 1 = carved deepest ([out] false) or standing out furthest ([out] true). */
    private fun carve(m: Int, x: Float, y: Float, out: Boolean): Float {
        val X = x + relOx; val Y = -y + relOy
        val h = when (m) {
            // beds lie flat: stretched across, about 0.9 m apart
            Relief3.STRATA -> Relief3.h(m, X / 8f, Y / 10f)
            // bosses of a metre or so, with smaller ones over them
            Relief3.LUMPS -> 0.7f * Relief3.h(m, X / 9f, Y / 9f) + 0.3f * Relief3.h(m, X / 5.3f + 0.37f, Y / 5.3f + 0.61f)
            else -> Relief3.h(m, X / 10f, Y / 10f)
        }
        // strata: 1 = worn deep; bosses and columns: 1 = stand out
        val deep = if (m == Relief3.STRATA) h else 1f - h
        return if (out) 1f - deep else deep
    }
    /** The carved relief at (x, y): metres into the back cliff ([back]), or out of the outer face. */
    private fun carveAt(back: Boolean, x: Float, y: Float): Float {
        val w = atCorners(if (back) detB else detF, x, y)
        return if (w <= 0f) 0f else w * carve(if (back) style.backMap else style.faceMap, x, y, !back)
    }
    /** Depth of the back cliff's face at (x, y) (where it has receded behind the band). */
    private fun backZ(x: Float, y: Float): Float = -H - atCorners(reliefB, x, y) - carveAt(true, x, y)
    /** The back cliff's face nearest the band within [r] of (x, y): a flat thing hung there rests on the bumps. */
    private fun backZnear(x: Float, y: Float, r: Float): Float =
        max(max(backZ(x, y), max(backZ(x - r, y), backZ(x + r, y))), max(backZ(x, y - r), backZ(x, y + r)))

    init {
        val big = 99
        for (ey in 0 until eh) for (ex in 0 until ew) {
            val r = solidX(ex - M, ey - U)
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
            reliefF[j * (ew + 1) + i] = ss(1.2f, 4.5f, dO.toFloat()) * (0.15f + 0.85f * n) * 1.35f * style.relief
            val nb = vnoise(i * 0.4f, j * 0.4f, 21)
            reliefB[j * (ew + 1) + i] = ss(0.5f, 3.5f, dR.toFloat()) * (0.25f + 0.75f * nb) * 0.9f * style.relief
            // Blender's relief: on the face only deep in the rock (the edges round the walks stay
            // as they are); in the back cliff everywhere, less where shelves run into it (they are
            // tucked 0.6 m into it), none at the edges of the grid
            val edge = i <= 1 || i >= ew - 1 || j <= 1 || j >= eh - 1
            if (Relief3.ok && !edge) {
                if (style.faceMap >= 0) detF[j * (ew + 1) + i] = ss(1.5f, 3.5f, dO.toFloat()) * style.faceAmp * style.relief
                if (style.backMap >= 0) detB[j * (ew + 1) + i] = (0.4f + 0.6f * ss(0f, 2.5f, dR.toFloat())) * style.backAmp * style.relief
            }
        }
    }

    private fun chebyshev(d: IntArray) {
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
        for (cy in -U until rows + D) for (cx in -M until cols + M) {
            val inside = inMap(cx, cy)
            val t = tileAt(cx, cy)
            val mb = chunkOf(cx, cy)
            when (t) {
                T.SOLID, T.FAKE -> rockCell(mb, cx, cy, t == T.FAKE)
                T.ICE -> iceCell(mb, cx, cy)
                T.CONV_L, T.CONV_R -> conveyor(mb, cx, cy, t == T.CONV_L)
            }
            if (t != T.SOLID && t != T.ICE && t != T.CONV_L && t != T.CONV_R) backCell(mb, cx, cy)
            if (!inside) continue
            when (t) {
                T.ONEWAY -> board(mb, cx, cy)
                T.SPIKE -> spikes(mb, cx, cy, false)
                T.HSPIKE -> if (diff != Diff.NORMAL) spikes(extra, cx, cy, false)
                T.CEIL_SPIKE -> spikes(mb, cx, cy, true)
                T.TRAP -> grate(mb, cx, cy)
                T.SHOCK -> shockPlate(mb, cx, cy)
                T.FIELD_ION, T.FIELD_SPORE -> fieldFrame(mb, cx, cy, t == T.FIELD_ION)
            }
        }
        rims()
        props()
        decor()
        vista()
    }

    private fun quads(mb: MeshBuilder, base: Int, nu: Int, nv: Int, flip: Boolean) {
        for (j in 0 until nv - 1) for (i in 0 until nu - 1) {
            val a = base + j * nu + i; val b = a + 1; val c = a + nu + 1; val d = a + nu
            if (flip) mb.quad(a, d, c, b) else mb.quad(a, b, c, d)
        }
    }

    // ---------------------------------------------------------------- rock shelves
    private val xsB = FloatArray(4); private val ysB = FloatArray(4)
    private val bend = 0.07f
    /** Across the band: tucked into the back cliff, the walk, the curb at the open edge. */
    private val zTop = floatArrayOf(-H - 0.6f, -H + 0.9f, -H + 2.6f, H - 2.4f, H - 0.75f, H - 0.3f, H - bend, H)
    private val aoTop = floatArrayOf(0.4f, 0.8f, 1f, 1f, 0.97f, 0.8f, 0.8f, 0.84f)
    private val zBot = floatArrayOf(-H - 0.6f, -H + 0.9f, -H + 2.6f, H - 2.4f, H - bend, H)
    private val aoBot = floatArrayOf(0.42f, 0.78f, 0.95f, 1f, 1f, 1f)
    private val zSide = floatArrayOf(-H - 0.6f, -H + 0.9f, -H + 2.6f, H - bend, H)
    private val aoSide = floatArrayOf(0.42f, 0.8f, 1f, 1f, 1f)

    private fun rockCell(mb: MeshBuilder, cx: Int, cy: Int, fake: Boolean) {
        fun open(nx: Int, ny: Int): Boolean { if (opq(nx, ny)) return false; return if (isFake(nx, ny)) !fake else true }
        val oL = open(cx - 1, cy); val oR = open(cx + 1, cy); val oU = open(cx, cy - 1); val oD = open(cx, cy + 1)
        frontFace(mb, cx, cy, oL, oR, oU, oD)
        if (oU) shelfFace(mb, cx, cy, true)
        if (oD) shelfFace(mb, cx, cy, false)
        if (oL) sideFace(mb, cx, cy, -1)
        if (oR) sideFace(mb, cx, cy, 1)
    }

    /** The outer face of the cliff, bulging towards the valley deep in the rock. */
    private fun frontFace(mb: MeshBuilder, cx: Int, cy: Int, oL: Boolean, oR: Boolean, oU: Boolean, oD: Boolean) {
        val st = style
        val x0 = cx.toFloat(); val x1 = x0 + 1f; val yT = -cy.toFloat(); val yB = yT - 1f
        mb.color(mulC(st.cliffCol, 0.86f + 0.16f * h2(cx, cy, 3))).mat(st.cliffLayer, st.rockRough, 0f, st.rockMetal)
        val uvs = if (st.cliffLayer == Lay.CLIFF) 0.25f else 0.34f
        // deep in the rock (never next to a walk, so no bevels here): carved by Blender's relief
        if (cornerMax(detF, cx, cy) > 0f) { carved(mb, cx, cy, false, uvs, null); return }
        var nx = 0; var ny = 0
        xsB[nx++] = x0; if (oL) xsB[nx++] = x0 + bend; if (oR) xsB[nx++] = x1 - bend; xsB[nx++] = x1
        ysB[ny++] = yB; if (oD) ysB[ny++] = yB + bend; if (oU) ysB[ny++] = yT - bend; ysB[ny++] = yT
        val base = mb.verts
        for (j in 0 until ny) for (i in 0 until nx) {
            val x = xsB[i]; val y = ysB[j]
            val atL = i == 0; val atR = i == nx - 1; val atB = j == 0; val atT = j == ny - 1
            var z = H; var fnx = 0f; var fny = 0f
            if ((atL || atR) && (atT || atB)) {
                val ci = if (atL) cx else cx + 1; val cj = if (atT) cy else cy + 1
                z += rf(ci, cj)
                fnx = -(rf(ci + 1, cj) - rf(ci - 1, cj)) * 0.5f
                fny = (rf(ci, cj + 1) - rf(ci, cj - 1)) * 0.5f
            }
            if (atL && oL) fnx -= 1f; if (atR && oR) fnx += 1f
            if (atB && oD) fny -= 1f; if (atT && oU) fny += 1f
            mb.vert(x, y, z, fnx, fny, 1f, x * uvs, y * uvs)
        }
        quads(mb, base, nx, ny, false)
    }

    /** A floor (top) or a ceiling (bottom) across the whole band. */
    private fun shelfFace(mb: MeshBuilder, cx: Int, cy: Int, top: Boolean) {
        val st = style
        val x0 = cx.toFloat(); val x1 = x0 + 1f
        val y = if (top) -cy.toFloat() else -cy - 1f
        val dy = if (top) -1 else 1
        // ends along x: a bevel where the shelf ends in the air, shadow where a wall meets it
        val endL = !opq(cx - 1, cy) && !solidX(cx - 1, cy); val endR = !opq(cx + 1, cy) && !solidX(cx + 1, cy)
        val wallL = solidX(cx - 1, cy + dy) || opq(cx - 1, cy + dy); val wallR = solidX(cx + 1, cy + dy) || opq(cx + 1, cy + dy)
        var nu = 0
        xsB[nu++] = x0; if (endL) xsB[nu++] = x0 + bend; if (endR) xsB[nu++] = x1 - bend; xsB[nu++] = x1
        val zs = if (top) zTop else zBot; val aos = if (top) aoTop else aoBot
        val layer = if (top) st.topLayer else st.rockLayer
        val metal = layer == Lay.METAL
        val col = if (top) st.topCol else mulC(st.rockCol, 0.8f)
        val ny = if (top) 1f else -1f
        val base = mb.verts
        for (k in zs.indices) for (i in 0 until nu) {
            val x = xsB[i]; val z = zs[k]
            var nx = 0f; val nz = if (k == zs.size - 1) 1f else 0f
            if (i == 0 && endL) nx = -1f; if (i == nu - 1 && endR) nx = 1f
            var ao = aos[k]
            if ((i == 0 && wallL) || (i == nu - 1 && wallR)) ao *= 0.6f
            val sh = 0.86f + 0.24f * vnoise(x * 0.7f, z * 0.45f + cy * 3.1f, if (top) 13 else 15)
            mb.color(mulC(col, sh)).mat(layer, if (metal) 0.5f else st.rockRough, 0f, if (metal) 0.6f else st.rockMetal)
            mb.vert(x, y, z, nx, ny, nz, x * 0.34f, (if (top) -z else z) * 0.34f, ao)
        }
        quads(mb, base, nu, zs.size, top)
    }

    /** A wall of a shelf facing along x (-1 left, +1 right), across the whole band. */
    private fun sideFace(mb: MeshBuilder, cx: Int, cy: Int, dir: Int) {
        val st = style
        val x = if (dir < 0) cx.toFloat() else cx + 1f
        val yT = -cy.toFloat(); val yB = yT - 1f
        val endB = !opq(cx, cy + 1) && !solidX(cx, cy + 1); val endT = !opq(cx, cy - 1) && !solidX(cx, cy - 1)
        val concB = solidX(cx + dir, cy + 1) || opq(cx + dir, cy + 1); val concT = solidX(cx + dir, cy - 1) || opq(cx + dir, cy - 1)
        var nu = 0
        ysB[nu++] = yB; if (endB) ysB[nu++] = yB + bend; if (endT) ysB[nu++] = yT - bend; ysB[nu++] = yT
        val base = mb.verts
        for (k in zSide.indices) for (i in 0 until nu) {
            val y = ysB[i]; val z = zSide[k]
            var ny = 0f; val nz = if (k == zSide.size - 1) 1f else 0f
            if (i == 0 && endB) ny = -1f; if (i == nu - 1 && endT) ny = 1f
            var ao = aoSide[k]
            if ((i == 0 && concB) || (i == nu - 1 && concT)) ao *= 0.6f
            mb.color(mulC(st.rockCol, 0.86f + 0.2f * vnoise(z * 0.5f + cx * 1.7f, y * 0.6f, 17))).mat(st.rockLayer, st.rockRough, 0f, st.rockMetal)
            mb.vert(x, y, z, dir.toFloat(), ny, nz, -dir * z * 0.34f, y * 0.34f, ao)
        }
        quads(mb, base, nu, zSide.size, dir < 0)
    }

    private fun iceCell(mb: MeshBuilder, cx: Int, cy: Int) {
        mb.color(0x9CCCE6).mat(Lay.ICE, 0.18f, 0.04f, 0f, Mode.ICE)
        mb.push().translate(cx + 0.5f, -cy - 0.5f, -0.3f)
        mb.bevelBox(0f, 0f, 0f, 0.5f, 0.5f, H + 0.3f, 0.06f, 0.5f)
        mb.pop()
    }

    private fun conveyor(mb: MeshBuilder, cx: Int, cy: Int, left: Boolean) {
        val x0 = cx.toFloat(); val yT = -cy.toFloat()
        mb.color(0x5A6270).mat(Lay.METAL, 0.45f, 0f, 0.8f)
        mb.push().translate(x0 + 0.5f, yT - 0.55f, -0.3f); mb.bevelBox(0f, 0f, 0f, 0.5f, 0.45f, H + 0.3f, 0.05f); mb.pop()
        // the belt: rubber with ridges, its texture scrolls in the shader
        mb.color(0x2A2C30).mat(Lay.GRATE, 0.8f, 0f, 0f, Mode.SCROLL)
        val y = yT - 0.04f
        val z0 = -H + 0.05f; val z1 = H - 0.02f
        val s = if (left) -1f else 1f
        val a = mb.vert(x0, y, z1, 0f, 1f, 0f, s * x0 * 0.5f, -z1 * 0.5f); val b = mb.vert(x0 + 1f, y, z1, 0f, 1f, 0f, s * (x0 + 1f) * 0.5f, -z1 * 0.5f)
        val c = mb.vert(x0 + 1f, y, z0, 0f, 1f, 0f, s * (x0 + 1f) * 0.5f, -z0 * 0.5f); val d = mb.vert(x0, y, z0, 0f, 1f, 0f, s * x0 * 0.5f, -z0 * 0.5f)
        mb.quad(a, b, c, d)
        // arrows of light along the belt edge and on the outer face
        mb.color(0xFFC040).mat(Lay.SMOOTH, 0.5f, 0.6f, 0f, Mode.UNLIT)
        val ax = x0 + 0.5f; val ay = yT - 0.5f; val az = H + 0.003f
        val p = mb.vert(ax + s * 0.18f, ay, az, 0f, 0f, 1f, 0f, 0f)
        val q = mb.vert(ax - s * 0.12f, ay + 0.14f, az, 0f, 0f, 1f, 0f, 0f)
        val r = mb.vert(ax - s * 0.12f, ay - 0.14f, az, 0f, 0f, 1f, 0f, 0f)
        if (left) mb.tri(p, r, q) else mb.tri(p, q, r)
        for (zz in floatArrayOf(-H + 0.25f, H - 0.25f)) {
            val e = mb.vert(ax + s * 0.18f, yT - 0.02f, zz, 0f, 1f, 0f, 0f, 0f)
            val f = mb.vert(ax - s * 0.12f, yT - 0.02f, zz - 0.14f, 0f, 1f, 0f, 0f, 0f)
            val g = mb.vert(ax - s * 0.12f, yT - 0.02f, zz + 0.14f, 0f, 1f, 0f, 0f, 0f)
            if (left) mb.tri(e, f, g) else mb.tri(e, g, f)
        }
    }

    // ---------------------------------------------------------------- back cliff
    private fun backCell(mb: MeshBuilder, cx: Int, cy: Int) {
        val st = style
        mb.color(mulC(st.backCol, 0.9f + 0.18f * vnoise(cx * 0.5f, cy * 0.5f, 31))).mat(st.backLayer, 0.95f, 0f, if (st.backLayer == Lay.TILES) 0.2f else 0f)
        val carve = cornerMax(detB, cx, cy) > 0f
        val base = mb.verts
        for (j in 0..1) for (i in 0..1) {
            val ci = cx + i; val cj = cy + 1 - j
            var n = 0
            for (dj in -1..0) for (di in -1..0) if (solidX(ci + di, cj + dj) || opq(ci + di, cj + dj)) n++
            val ao = when (n) { 0 -> 1f; 1 -> 0.66f; 2 -> 0.52f; else -> 0.42f }
            if (carve) { cAo[j * 2 + i] = ao; continue }
            val z = -H - rb(ci, cj)
            val nx = (rb(ci + 1, cj) - rb(ci - 1, cj)) * 0.5f
            val ny = -(rb(ci, cj + 1) - rb(ci, cj - 1)) * 0.5f
            mb.vert(ci.toFloat(), -cj.toFloat(), z, nx, ny, 1f, ci * 0.3f, -cj * 0.3f, ao)
        }
        if (carve) carved(mb, cx, cy, true, 0.3f, cAo) else mb.quad(base, base + 1, base + 3, base + 2)
    }

    // ---------------------------------------------------------------- carved relief
    private val RN = 4
    private val cIdx = IntArray((RN + 1) * (RN + 1))
    private val slp = FloatArray(2)
    /** Light let in at the corners of a back cell: bottom left, bottom right, top left, top right. */
    private val cAo = FloatArray(4)

    /**
     * A cell of the back cliff ([back]) or of the outer face carved with Blender's relief: a grid
     * of [RN] x [RN] quads on the bulge of the rock. The points of an edge with no relief at
     * either end fold into its corners, as the flat cell next to it has only those, so no cracks
     * open between cells; [ao] (back) is the light at the corners.
     */
    private fun carved(mb: MeshBuilder, cx: Int, cy: Int, back: Boolean, uvs: Float, ao: FloatArray?) {
        val det = if (back) detB else detF
        val bulge = if (back) reliefB else reliefF
        val eB = cv(det, cx, cy + 1) > 0f || cv(det, cx + 1, cy + 1) > 0f
        val eT = cv(det, cx, cy) > 0f || cv(det, cx + 1, cy) > 0f
        val eL = cv(det, cx, cy) > 0f || cv(det, cx, cy + 1) > 0f
        val eR = cv(det, cx + 1, cy) > 0f || cv(det, cx + 1, cy + 1) > 0f
        val n = RN; val nu = n + 1; val e = 0.125f
        val sgn = if (back) -1f else 1f
        for (pass in 0..1) for (j in 0..n) for (i in 0..n) {
            var ti = i; var tj = j
            if (i in 1 until n && ((j == 0 && !eB) || (j == n && !eT))) ti = if (i * 2 <= n) 0 else n
            if (j in 1 until n && ((i == 0 && !eL) || (i == n && !eR))) tj = if (j * 2 <= n) 0 else n
            val folded = ti != i || tj != j
            if (pass == 1) { if (folded) cIdx[j * nu + i] = cIdx[tj * nu + ti]; continue }
            if (folded) continue
            val fx = i / n.toFloat(); val fy = j / n.toFloat()
            val x = cx + fx; val y = -cy - 1f + fy
            val d = carveAt(back, x, y)
            slope(bulge, x, y, slp)
            val dx = (carveAt(back, x + e, y) - carveAt(back, x - e, y)) / (2f * e)
            val dy = (carveAt(back, x, y + e) - carveAt(back, x, y - e)) / (2f * e)
            val z = sgn * (H + atCorners(bulge, x, y) + d)
            var a: Float
            if (ao != null) {
                a = lerp(lerp(ao[0], ao[1], fx), lerp(ao[2], ao[3], fx), fy)
                a *= (1f - 0.9f * d).coerceAtLeast(0.6f)
            } else {
                // the cracks between the bosses
                a = (1f - 0.8f * (atCorners(det, x, y) - d)).coerceAtLeast(0.6f)
            }
            cIdx[j * nu + i] = mb.vert(x, y, z, -sgn * (slp[0] + dx), -sgn * (slp[1] + dy), 1f, x * uvs, y * uvs, a)
        }
        for (j in 0 until n) for (i in 0 until n) {
            val a = cIdx[j * nu + i]; val b = cIdx[j * nu + i + 1]; val c = cIdx[(j + 1) * nu + i + 1]; val d = cIdx[(j + 1) * nu + i]
            if (a != b && b != c && a != c) mb.tri(a, b, c)
            if (a != c && c != d && a != d) mb.tri(a, c, d)
        }
    }

    // ---------------------------------------------------------------- small static things
    private fun board(mb: MeshBuilder, cx: Int, cy: Int) {
        val x0 = cx.toFloat(); val yT = -cy.toFloat()
        val leftEnd = tileAt(cx - 1, cy) != T.ONEWAY; val rightEnd = tileAt(cx + 1, cy) != T.ONEWAY
        // planks laid across the band, slightly uneven
        for (k in 0..1) {
            val px0 = x0 + k * 0.5f + 0.01f; val px1 = px0 + 0.48f
            val sag = 0.012f * h2(cx, k, 5)
            mb.color(mulC(0x9A6A42, 0.85f + 0.3f * h2(cx, cy, k))).mat(Lay.WOOD, 0.75f)
            mb.push().translate((px0 + px1) / 2, yT - 0.075f - sag, 0f)
            mb.bevelBox(0f, 0f, 0f, (px1 - px0) / 2, 0.07f, Z3.ZW, 0.025f, 0.6f)
            mb.pop()
        }
        mb.color(0x3A3C42).mat(Lay.METAL, 0.5f, 0f, 0.9f)
        for (zz in floatArrayOf(-Z3.ZW + 0.15f, 0f, Z3.ZW - 0.15f)) mb.box(x0, yT - 0.155f, zz - 0.05f, x0 + 1f, yT + 0.008f, zz + 0.05f)
        if (leftEnd && opq(cx - 1, cy)) bracket(mb, x0, yT, 1f)
        if (rightEnd && opq(cx + 1, cy)) bracket(mb, x0 + 1f, yT, -1f)
    }

    private fun bracket(mb: MeshBuilder, x: Float, yT: Float, dir: Float) {
        mb.color(0x34363C).mat(Lay.METAL, 0.45f, 0f, 0.9f)
        for (zz in floatArrayOf(-Z3.ZW + 0.15f, 0f, Z3.ZW - 0.15f)) {
            mb.push().translate(x + dir * 0.16f, yT - 0.32f, zz).rotZ(dir * 0.78f)
            mb.box(-0.035f, -0.2f, -0.035f, 0.035f, 0.2f, 0.035f)
            mb.pop()
        }
    }

    private fun spikes(mb: MeshBuilder, cx: Int, cy: Int, ceiling: Boolean) {
        val x0 = cx.toFloat(); val yT = -cy.toFloat(); val yB = yT - 1f
        mb.color(0x4A4E58).mat(Lay.METAL, 0.4f, 0f, 0.9f)
        val baseY = if (ceiling) yT else yB
        val dir = if (ceiling) -1f else 1f
        if (ceiling) mb.box(x0 + 0.04f, yT - 0.07f, -Z3.ZW, x0 + 0.96f, yT, Z3.ZW) else mb.box(x0 + 0.04f, yB, -Z3.ZW, x0 + 0.96f, yB + 0.07f, Z3.ZW)
        mb.color(0x8A8E98).mat(Lay.METAL, 0.25f, 0f, 1f)
        for (iz in 0 until 9) for (ix in 0 until 3) {
            val sx = x0 + 0.2f + ix * 0.3f + (if (iz % 2 == 1) 0.08f else 0f)
            val sz = -3.6f + iz * 0.9f + (h2(cx * 3 + ix, iz, 11) - 0.5f) * 0.12f
            val len = 0.38f + 0.06f * h2(cx * 3 + ix, iz, 13)
            mb.push().translate(sx, baseY + dir * 0.06f, sz)
            if (ceiling) mb.rotX(PI.toFloat())
            mb.cone(0.1f, 0f, len, 6)
            mb.pop()
        }
    }

    private fun grate(mb: MeshBuilder, cx: Int, cy: Int) {
        val x0 = cx.toFloat(); val yB = -cy.toFloat() - 1f
        mb.color(0x3A3E46).mat(Lay.METAL, 0.5f, 0f, 0.8f)
        mb.box(x0 + 0.02f, yB, -Z3.ZW, x0 + 0.98f, yB + 0.06f, Z3.ZW)
        mb.color(0x707680).mat(Lay.GRATE, 0.5f, 0f, 0.7f)
        mb.box(x0 + 0.08f, yB + 0.06f, -Z3.ZW + 0.08f, x0 + 0.92f, yB + 0.075f, Z3.ZW - 0.08f, 0.5f)
        for (k in 0 until 4) {
            mb.color(if (k % 2 == 0) 0xE0B020 else 0x202020).mat(Lay.SMOOTH, 0.6f)
            mb.box(x0 + 0.02f + k * 0.24f, yB, Z3.ZW, x0 + 0.26f + k * 0.24f, yB + 0.06f, Z3.ZW + 0.03f)
        }
    }

    private fun shockPlate(mb: MeshBuilder, cx: Int, cy: Int) {
        val x0 = cx.toFloat(); val yB = -cy.toFloat() - 1f
        mb.color(0x30343C).mat(Lay.METAL, 0.4f, 0f, 0.9f)
        mb.push().translate(x0 + 0.5f, yB + 0.05f, 0f); mb.bevelBox(0f, 0f, 0f, 0.47f, 0.05f, Z3.ZW, 0.02f); mb.pop()
        mb.color(0xC08A3A).mat(Lay.METAL, 0.3f, 0f, 1f)
        for (z in Z3.ROW5) mb.box(x0 + 0.1f, yB + 0.1f, z - 0.05f, x0 + 0.9f, yB + 0.115f, z + 0.05f)
    }

    private fun fieldFrame(mb: MeshBuilder, cx: Int, cy: Int, ion: Boolean) {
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

    // ---------------------------------------------------------------- the open edge: curb and railing
    private fun floorTop(cx: Int, cy: Int): Boolean {
        if (!inMap(cx, cy) || tileIn(cx, cy) != T.SOLID) return false
        val up = tileAt(cx, cy - 1)
        return !opq(cx, cy - 1) && !T.isPool(up) && up != T.FAKE
    }

    private fun rims() {
        for (cy in 1 until rows) {
            var cx = 0
            while (cx < cols) {
                if (!floorTop(cx, cy)) { cx++; continue }
                var e = cx
                while (e + 1 < cols && floorTop(e + 1, cy) && (e + 1 + M) % CH != 0) e++
                rimRun(cx, e, cy)
                cx = e + 1
            }
        }
    }

    private fun rimRun(c0: Int, c1: Int, cy: Int) {
        val st = style
        val cb = chunkOf(c0, cy)
        val mb = decoOf(c0, cy)
        val y = -cy.toFloat()
        val xa = c0.toFloat(); val xb = c1 + 1f
        val len = xb - xa
        // the curb (part of the rock: it has its baked light)
        when (world) {
            1 -> cb.color(mulC(0x8E6A52, 0.9f)).mat(Lay.BRICK, 0.9f)
            2 -> cb.color(0x6A808A).mat(Lay.METAL, 0.45f, 0f, 0.7f)
            4 -> cb.color(0x3A3248).mat(Lay.BASALT, 0.7f)
            else -> cb.color(mulC(st.rockCol, 1.05f)).mat(st.rockLayer, 0.9f)
        }
        cb.push().translate((xa + xb) / 2, y + 0.11f, H - 0.15f); cb.bevelBox(0f, 0f, 0f, len / 2, 0.11f, 0.15f, 0.04f, 0.6f); cb.pop()
        // posts along it
        val posts = ArrayList<Float>()
        var px = xa + 0.3f
        while (px < xb - 0.2f) { posts += px; px += 2f }
        if (posts.isEmpty() || xb - 0.3f - posts.last() > 0.8f) posts += xb - 0.3f
        val zp = H - 0.15f
        for ((k, x) in posts.withIndex()) {
            val turn = (h2(x.toInt(), cy, 155) - 0.5f) * 0.5f
            val made = when (world) {
                0 -> piece(mb, "post.0", x, y + 0.2f, zp, ry = turn, tint = mulC(st.rockCol, 0.95f), layer = st.rockLayer) &&
                    (k % 2 != 0 || piece(mb, "postCrystal", x, y + 0.82f, zp, ry = turn, tint = st.accent))
                1 -> piece(mb, "post.1", x, y + 0.2f, zp, ry = turn)
                2 -> piece(mb, "post.2", x, y + 0.2f, zp)
                3 -> piece(mb, "post.3", x, y + 0.2f, zp, ry = turn) &&
                    (k % 2 != 1 || piece(mb, "flower", x + 0.16f, y + 0.215f, zp - 0.12f, ry = turn * 4f, sx = 1.3f, tint = st.accent))
                else -> piece(mb, "post.4", x, y + 0.2f, zp) && piece(mb, "rune", x, y + 0.2f, zp, tint = st.accent)
            }
            if (made) {
                if (k % 4 == 1 && h2(x.toInt(), cy, 151) < 0.75f) rimLantern(mb, x, y, zp)
                continue
            }
            when (world) {
                0 -> { // stone posts, a crystal on every other one
                    mb.color(mulC(st.rockCol, 0.95f)).mat(st.rockLayer, 0.9f)
                    mb.push().translate(x, y + 0.5f, zp); mb.bevelBox(0f, 0f, 0f, 0.1f, 0.3f, 0.1f, 0.03f, 0.6f); mb.pop()
                    if (k % 2 == 0) { mb.color(st.accent).mat(Lay.ICE, 0.15f, 0.5f, 0f, Mode.CORE); mb.push().translate(x, y + 0.8f, zp); mb.lathe(floatArrayOf(0.06f, 0f, 0.07f, 0.16f, 0f, 0.3f), 6, smooth = false); mb.pop() }
                }
                1 -> { // iron posts with spikes
                    mb.color(0x2E2A28).mat(Lay.METAL, 0.5f, 0f, 0.85f)
                    mb.push().translate(x, y + 0.2f, zp); mb.cylinder(0.045f, 0.04f, 0f, 0.72f, 6); mb.translate(0f, 0.72f, 0f); mb.cone(0.06f, 0f, 0.14f, 6); mb.pop()
                }
                2 -> { // slim metal posts
                    mb.color(0x9AB0BA).mat(Lay.METAL, 0.3f, 0f, 1f)
                    mb.push().translate(x, y + 0.2f, zp); mb.cylinder(0.03f, 0.03f, 0f, 0.7f, 6); mb.pop()
                }
                3 -> { // wooden posts with a flower at the foot
                    mb.color(0x6A4A32).mat(Lay.WOOD, 0.85f)
                    mb.push().translate(x, y + 0.2f, zp); mb.cylinder(0.06f, 0.055f, 0f, 0.68f, 6); mb.pop()
                    if (k % 2 == 1) { mb.color(st.accent).mat(Lay.SKIN, 0.5f, 0.25f); mb.push().translate(x + 0.16f, y + 0.27f, zp - 0.12f); mb.sphere(0.07f, 6, 4); mb.pop() }
                }
                else -> { // obsidian posts with a rune
                    mb.color(0x2A2236).mat(Lay.BASALT, 0.6f)
                    mb.push().translate(x, y + 0.55f, zp); mb.bevelBox(0f, 0f, 0f, 0.09f, 0.35f, 0.09f, 0.03f); mb.pop()
                    mb.color(st.accent).mat(Lay.SMOOTH, 0.3f, 1f, 0f, Mode.UNLIT)
                    mb.box(x - 0.025f, y + 0.4f, zp - 0.095f, x + 0.025f, y + 0.72f, zp - 0.09f)
                }
            }
            // a lantern now and then: it lights the open side of the walkway
            if (k % 4 == 1 && h2(x.toInt(), cy, 151) < 0.75f) rimLantern(mb, x, y, zp)
        }
        // rails between the posts
        if (posts.size >= 2) when (world) {
            1 -> { mb.color(0x2E2A28).mat(Lay.METAL, 0.5f, 0f, 0.85f); for (hh in floatArrayOf(0.5f, 0.82f)) mb.tube(floatArrayOf(posts.first(), y + hh, zp, posts.last(), y + hh, zp), 0.025f, 5) }
            2 -> {
                mb.color(0x9AB0BA).mat(Lay.METAL, 0.3f, 0f, 1f); mb.tube(floatArrayOf(posts.first(), y + 0.9f, zp, posts.last(), y + 0.9f, zp), 0.03f, 6)
                mb.color(st.accent).mat(Lay.SMOOTH, 0.3f, 0.8f, 0f, Mode.UNLIT); mb.box(posts.first(), y + 0.235f, zp - 0.01f, posts.last(), y + 0.25f, zp + 0.01f)
                mb.color(0x9ADCF0).mat(Lay.SMOOTH, 0.1f, 0.05f, 0f, Mode.ICE); mb.box(posts.first(), y + 0.3f, zp - 0.008f, posts.last(), y + 0.85f, zp + 0.008f)
            }
            3 -> { // a sagging rope from post to post
                mb.color(0xB89A6A).mat(Lay.WOOD, 0.9f)
                for (i in 1 until posts.size) {
                    val a = posts[i - 1]; val b = posts[i]
                    val pts = FloatArray(5 * 3)
                    for (q in 0 until 5) { val t = q / 4f; pts[q * 3] = a + (b - a) * t; pts[q * 3 + 1] = y + 0.82f - 0.14f * 4f * t * (1f - t); pts[q * 3 + 2] = zp }
                    mb.tube(pts, 0.02f, 4)
                }
            }
            0 -> { mb.color(0x8A8E98).mat(Lay.METAL, 0.35f, 0f, 1f); mb.tube(floatArrayOf(posts.first(), y + 0.7f, zp, posts.last(), y + 0.7f, zp), 0.02f, 4) }
        }
    }

    /** A lantern on top of a post of the rail (the walk at [rimY]); registers its light. */
    private fun rimLantern(mb: MeshBuilder, x: Float, rimY: Float, z: Float) {
        val st = style
        // each sits on its own world's post: the light hangs just above it, towards the walk
        val ly = rimY + when (world) { 0 -> 0.87f; 1 -> 0.94f; 2 -> 1.03f; 3 -> 1.03f; else -> 0.99f }
        val made = when (world) {
            1 -> piece(mb, "lantern.1", x, ly, z, ry = PI.toFloat() / 4)
            2 -> piece(mb, "lantern.2", x, ly, z)
            3 -> piece(mb, "lantern.3", x, ly, z)
            4 -> piece(mb, "lantern.4", x, ly, z, tint = st.accent)
            else -> piece(mb, "lantern.0", x, ly, z, tint = st.accent)
        }
        if (made) {
            when (world) {
                1 -> lights += Light3(x, ly + 0.2f, z - 0.4f, 0xFF8A30, 1.7f, 5.5f, 1)
                2 -> lights += Light3(x, ly + 0.2f, z - 0.4f, 0xBFF6FF, 1.5f, 5.5f)
                3 -> lights += Light3(x, ly + 0.2f, z - 0.4f, 0xFF9AE0, 1.6f, 5.5f, 2)
                4 -> lights += Light3(x, ly + 0.2f, z - 0.4f, 0x9A70FF, 1.3f, 5f, 2)
                else -> lights += Light3(x, ly + 0.2f, z - 0.4f, 0x7FF2D8, 1.4f, 5.5f, 2)
            }
            return
        }
        val y = rimY + 0.9f
        when (world) {
            1 -> { mb.color(0xFF7A20).mat(Lay.SMOOTH, 0.5f, 1f, 0f, Mode.UNLIT); mb.push().translate(x, y - 0.02f, z); mb.sphere(0.1f, 7, 4); mb.pop(); lights += Light3(x, y + 0.2f, z - 0.4f, 0xFF8A30, 1.7f, 5.5f, 1) }
            2 -> { mb.color(0xD8FCFF).mat(Lay.SMOOTH, 0.3f, 1f, 0f, Mode.UNLIT); mb.box(x - 0.06f, y - 0.06f, z - 0.06f, x + 0.06f, y + 0.06f, z + 0.06f); lights += Light3(x, y + 0.2f, z - 0.4f, 0xBFF6FF, 1.5f, 5.5f) }
            3 -> { mb.color(0xFFB0E8).mat(Lay.SMOOTH, 0.5f, 0.9f, 0f, Mode.CORE); mb.push().translate(x, y, z); mb.sphere(0.11f, 8, 5); mb.pop(); lights += Light3(x, y + 0.2f, z - 0.4f, 0xFF9AE0, 1.6f, 5.5f, 2) }
            4 -> { mb.color(st.accent).mat(Lay.SMOOTH, 0.3f, 1f, 0f, Mode.UNLIT); mb.push().translate(x, y, z); mb.sphere(0.07f, 6, 4); mb.pop(); lights += Light3(x, y + 0.2f, z - 0.4f, 0x9A70FF, 1.3f, 5f, 2) }
            else -> { mb.color(st.accent).mat(Lay.ICE, 0.12f, 0.6f, 0f, Mode.CORE); mb.push().translate(x, y - 0.05f, z); mb.lathe(floatArrayOf(0.05f, 0f, 0.06f, 0.2f, 0f, 0.34f), 6, smooth = false); mb.pop(); lights += Light3(x, y + 0.2f, z - 0.4f, 0x7FF2D8, 1.4f, 5.5f, 2) }
        }
    }

    // ---------------------------------------------------------------- fixed parts of machines
    private fun axle(mb: MeshBuilder, x: Float, y: Float, r: Float) {
        mb.push().translate(x, y, 0f).rotX(PI.toFloat() / 2); mb.cylinder(r, r, -H + 0.1f, H - 0.1f, 10, false, false); mb.pop()
        for (zz in floatArrayOf(-H + 0.12f, H - 0.12f)) { mb.push().translate(x, y, zz); mb.bevelBox(0f, 0f, 0f, r + 0.1f, r + 0.1f, 0.1f, 0.03f); mb.pop() }
    }

    private fun props() {
        val lv = level
        // saw rollers: rails at both edges of the band carry the ends of the axle
        for (o in lv.saws) {
            val mb = decoOf(o.x.toInt(), o.y.toInt())
            val ax = o.x; val ay = -o.y; val bx = o.x + o.dx; val by = -(o.y + o.dy)
            val moving = o.dx != 0f || o.dy != 0f
            mb.color(0x3C3E44).mat(Lay.METAL, 0.45f, 0f, 0.9f)
            for (zz in floatArrayOf(-H + 0.12f, H - 0.12f)) {
                if (moving) mb.tube(floatArrayOf(ax, ay, zz, bx, by, zz), 0.05f, 6)
                for (p in 0..(if (moving) 1 else 0)) {
                    val px = if (p == 0) ax else bx; val py = if (p == 0) ay else by
                    if (!piece(mb, "bearing", px, py, zz)) { mb.color(0x3C3E44).mat(Lay.METAL, 0.45f, 0f, 0.9f); mb.push().translate(px, py, zz); mb.bevelBox(0f, 0f, 0f, 0.15f, 0.15f, 0.1f, 0.03f); mb.pop() }
                }
            }
        }
        // pendulum pivots: an axle across the band hung from the rock
        for (o in lv.pendulums) {
            val mb = decoOf(o.x.toInt(), o.y.toInt())
            mb.color(0x34363C).mat(Lay.METAL, 0.4f, 0f, 0.9f)
            axle(mb, o.x, -o.y, 0.14f)
            for (zz in floatArrayOf(-H + 0.12f, H - 0.12f)) if (!piece(mb, "hanger", o.x, -o.y, zz)) {
                mb.color(0x34363C).mat(Lay.METAL, 0.4f, 0f, 0.9f); mb.box(o.x - 0.22f, -o.y, zz - 0.1f, o.x + 0.22f, -o.y + 0.55f, zz + 0.1f)
            }
        }
        // wall guns: a plate across the band, a row of barrels
        for (o in lv.turrets) {
            val mb = decoOf(o.x.toInt(), o.y.toInt())
            val cx = o.x + 0.5f; val cy = -(o.y + 0.5f)
            val n = if (o.type == O.SPREAD) o.need.coerceAtLeast(1) else 1
            val base = dirAngle(o.dir)
            val ax0 = cos(base); val ay0 = -sin(base)
            val fx = if (abs(ax0) >= abs(ay0)) kotlin.math.sign(ax0) else 0f
            val fy = if (abs(ay0) > abs(ax0)) kotlin.math.sign(ay0) else 0f
            mb.color(0x4A4E56).mat(Lay.METAL, 0.35f, 0f, 0.9f)
            mb.push().translate(cx + fx * 0.5f, cy + fy * 0.5f, 0f).rotZ(kotlin.math.atan2(fy, fx))
            mb.bevelBox(0f, 0f, 0f, 0.09f, 0.42f, Z3.ZW, 0.035f)
            mb.color(0xE0A020).mat(Lay.SMOOTH, 0.5f)
            mb.box(0.09f, 0.34f, -Z3.ZW, 0.1f, 0.42f, Z3.ZW)
            mb.pop()
            for (k in 0 until n) {
                val a = if (n == 1) base else base - o.range / 2 + o.range * k / (n - 1)
                val wx = cos(a); val wy = -sin(a)
                val off = 0.5f / max(abs(wx), abs(wy)) + 0.1f
                for (z in Z3.ROW5) {
                    mb.color(0x26282E).mat(Lay.METAL, 0.3f, 0f, 1f)
                    mb.push().translate(cx, cy, z).rotZ(kotlin.math.atan2(wy, wx) - PI.toFloat() / 2)
                    mb.cylinder(0.1f, 0.085f, 0.3f, off, 8)
                    mb.color(0x101114); mb.translate(0f, off, 0f); mb.cylinder(0.05f, 0.05f, -0.02f, 0.002f, 6, false, true)
                    mb.pop()
                }
            }
        }
        // sentries: a rail across the band between two bearings; the gun rides it to line up with you
        for (o in lv.sentries) {
            val mb = decoOf(o.x.toInt(), o.y.toInt())
            val x = o.x + 0.5f; val y = -(o.y + 0.5f)
            // (the striped faces look into the band)
            val kitted = piece(mb, "sentryBearing", x, y, -H + 0.14f) && piece(mb, "sentryBearing", x, y, H - 0.14f, ry = PI.toFloat())
            if (!kitted) {
                mb.color(0x3A3E46).mat(Lay.METAL, 0.4f, 0f, 0.9f)
                for (zz in floatArrayOf(-H + 0.14f, H - 0.14f)) { mb.push().translate(x, y, zz); mb.bevelBox(0f, 0f, 0f, 0.3f, 0.3f, 0.12f, 0.04f); mb.pop() }
                // hazard stripes on the bearings so the rail reads from afar
                mb.color(0xE0B020).mat(Lay.SMOOTH, 0.5f)
                for (zz in floatArrayOf(-H + 0.27f, H - 0.27f)) { mb.push().translate(x, y, zz); mb.box(-0.31f, -0.31f, -0.012f, 0.31f, 0.31f, 0.012f); mb.pop() }
            }
            mb.color(0x8A9098).mat(Lay.METAL, 0.22f, 0f, 1f)
            mb.push().translate(x, y, 0f).rotX(PI.toFloat() / 2); mb.cylinder(0.075f, 0.075f, -H + 0.2f, H - 0.2f, 12, false, false); mb.pop()
        }
        // rocket launchers: a block across the band with a row of hatches
        for (o in lv.rockets) {
            val mb = decoOf(o.x.toInt(), o.y.toInt())
            if (piece(mb, "launcher", o.x + 0.5f, -(o.y + 0.5f), 0f)) continue
            mb.color(0x4E4A40).mat(Lay.METAL, 0.4f, 0f, 0.8f)
            mb.push().translate(o.x + 0.5f, -(o.y + 0.5f), 0f); mb.bevelBox(0f, 0f, 0f, 0.45f, 0.45f, Z3.ZW, 0.06f); mb.pop()
            mb.color(0x1C1C20).mat(Lay.METAL, 0.5f, 0f, 0.6f)
            for (z in Z3.ROW5) { mb.push().translate(o.x + 0.5f, -o.y + 0.002f, z); mb.cylinder(0.16f, 0.16f, -0.01f, 0f, 10, false, true); mb.pop() }
            mb.color(0xE0A020).mat(Lay.SMOOTH, 0.5f)
            for (k in 0 until 3) mb.box(o.x + 0.1f + k * 0.28f, -(o.y + 0.95f), Z3.ZW, o.x + 0.24f + k * 0.28f, -(o.y + 0.05f), Z3.ZW + 0.02f)
        }
        // hubs of the turning hazards: an axle across the band, a drum at each arm
        for (o in lv.firebars + lv.spinLasers + lv.sawArms) {
            val mb = decoOf(o.x.toInt(), o.y.toInt())
            mb.color(0x3A3C42).mat(Lay.METAL, 0.35f, 0f, 0.95f)
            axle(mb, o.x, -o.y, 0.16f)
            val zs = if (o in lv.firebars) Z3.ROW5 else Z3.ROW3
            for (z in zs) if (!piece(mb, "hubDrum", o.x, -o.y, z)) {
                mb.color(0x3A3C42).mat(Lay.METAL, 0.35f, 0f, 0.95f)
                mb.push().translate(o.x, -o.y, z).rotX(PI.toFloat() / 2); mb.cylinder(0.3f, 0.3f, -0.12f, 0.12f, 12); mb.pop()
            }
        }
        // laser emitters and receivers: housings across the band
        for (o in lv.lasers) emitterBox(o.x.toInt(), o.y.toInt(), o.dir, 0xFF3B5C)
        for (o in lv.receivers) {
            val mb = decoOf(o.x.toInt(), o.y.toInt())
            if (piece(mb, "receiver", o.x + 0.5f, -(o.y + 0.5f), 0f)) continue
            mb.color(0x3A3E46).mat(Lay.METAL, 0.4f, 0f, 0.9f)
            mb.push().translate(o.x + 0.5f, -(o.y + 0.5f), 0f); mb.bevelBox(0f, 0f, 0f, 0.32f, 0.32f, Z3.ZW, 0.05f); mb.pop()
        }
        // fans: a housing across the band with three rotors
        for (o in lv.fans) {
            val mb = decoOf(o.x.toInt(), o.y.toInt())
            val x = o.x + 0.5f; val y = -(o.y + 1f)
            if (piece(mb, "fanHousing", x, y, 0f)) continue
            mb.color(0x40444C).mat(Lay.METAL, 0.4f, 0f, 0.9f)
            mb.push().translate(x, y + 0.08f, 0f); mb.bevelBox(0f, 0f, 0f, 0.5f, 0.08f, Z3.ZW, 0.03f); mb.pop()
            mb.color(0x22242A)
            for (z in Z3.ROW3) { mb.push().translate(x, y + 0.2f, z); mb.torus(0.46f, 0.045f, 18, 5); mb.pop() }
        }
        // exits: a stone doorway in the middle of the band, open along x
        for (o in lv.exits) arch(o.x, o.y, if (o.element == ION) 0x3FD8FF else 0x9BEA4C)
        for (o in lv.teleports) {
            if (o.kind == 3) continue
            val mb = decoOf(o.x.toInt(), o.y.toInt())
            if (o.kind == 1 || o.kind == 2) {
                // a gate frame across the band
                val col = if (o.kind == 1) 0x3FD8FF else 0x9BEA4C
                val cx = o.x + 0.5f; val yB = -(o.y + 1f)
                mb.color(0x3E4250).mat(Lay.METAL, 0.35f, 0f, 0.9f)
                for (zz in floatArrayOf(-Z3.ZW, Z3.ZW)) { mb.push().translate(cx, yB + 1f, zz); mb.bevelBox(0f, 0f, 0f, 0.16f, 1f, 0.12f, 0.04f); mb.pop() }
                mb.push().translate(cx, yB + 2.05f, 0f); mb.bevelBox(0f, 0f, 0f, 0.18f, 0.1f, Z3.ZW + 0.12f, 0.04f); mb.pop()
                mb.color(col).mat(Lay.SMOOTH, 0.3f, 0.9f, 0f, Mode.UNLIT)
                mb.box(cx - 0.17f, yB + 1.93f, -Z3.ZW, cx - 0.16f, yB + 1.99f, Z3.ZW)
                continue
            }
            mb.color(0x3E4250).mat(Lay.METAL, 0.35f, 0f, 0.9f)
            mb.push().translate(o.x + 0.5f, -(o.y + 1f) + 0.05f, 0f); mb.bevelBox(0f, 0f, 0f, 0.47f, 0.05f, Z3.ZW, 0.03f); mb.pop()
        }
        // checkpoints: a tall mast at the back of the band (the banner moves)
        for (o in lv.checkpoints) {
            val mb = decoOf(o.x.toInt(), o.y.toInt())
            val x = o.x + 0.5f; val y = -(o.y + 1f); val z = -H + 0.45f
            if (piece(mb, "mastCheckpoint", x, y, z)) continue
            mb.color(0x8A8E98).mat(Lay.METAL, 0.3f, 0f, 1f)
            mb.push().translate(x, y, z); mb.cylinder(0.05f, 0.04f, 0f, 2.5f, 8); mb.pop()
            mb.color(0x4A4E58)
            mb.push().translate(x, y, z); mb.cylinder(0.18f, 0.14f, 0f, 0.1f, 10); mb.pop()
            mb.color(0xFFD860).mat(Lay.SMOOTH, 0.3f, 0.2f, 1f)
            mb.push().translate(x, y + 2.52f, z); mb.sphere(0.08f, 8, 5); mb.pop()
        }
    }

    private fun emitterBox(cx: Int, cy: Int, dir: Int, col: Int) {
        val mb = decoOf(cx, cy)
        val turn = -dir * PI.toFloat() / 2
        if (piece(mb, "emitterBox", cx + 0.5f, -(cy + 0.5f), 0f, rz = turn) && piece(mb, "emitterLens", cx + 0.5f, -(cy + 0.5f), 0f, rz = turn, tint = col)) return
        mb.color(0x3A3E46).mat(Lay.METAL, 0.35f, 0f, 0.9f)
        mb.push().translate(cx + 0.5f, -(cy + 0.5f), 0f).rotZ(turn)
        mb.bevelBox(-0.12f, 0f, 0f, 0.3f, 0.3f, Z3.ZW, 0.05f)
        // one lens slit across the whole band: the beam is a single wall of light
        mb.color(0x22242A).mat(Lay.METAL, 0.35f, 0f, 0.9f)
        mb.bevelBox(0.27f, 0f, 0f, 0.1f, 0.15f, Z3.ZW - 0.06f, 0.03f)
        for (k in -5..5) mb.box(0.17f, -0.19f, k * 0.7f - 0.035f, 0.385f, 0.19f, k * 0.7f + 0.035f)
        mb.color(col).mat(Lay.SMOOTH, 0.3f, 0.8f, 0f, Mode.UNLIT)
        mb.box(0.37f, -0.055f, -Z3.ZW + 0.1f, 0.38f, 0.055f, Z3.ZW - 0.1f)
        mb.pop()
    }

    /** The way out: a stone doorway standing across the middle of the band, walked through along x. */
    private fun arch(x: Float, y: Float, col: Int) {
        val mb = decoOf(x.toInt(), y.toInt() + 1)
        val st = style
        val cx = x + 0.5f; val yB = -(y + 2f)
        if (piece(mb, "exitArch", cx, yB, 0f, tint = mulC(st.rockCol, 1.1f), layer = st.rockLayer) &&
            piece(mb, "exitSill", cx, yB, 0f) && piece(mb, "exitGlow", cx, yB, 0f, tint = col)) return
        val w = Band.EXIT + 0.22f
        mb.color(mulC(st.rockCol, 1.1f)).mat(st.rockLayer, 0.8f, 0f, st.rockMetal)
        for (s in arrayOf(-1f, 1f)) { mb.push().translate(cx, yB + 0.95f, s * w); mb.bevelBox(0f, 0f, 0f, 0.2f, 0.95f, 0.14f, 0.04f, 0.5f); mb.pop() }
        for (k in 0 until 9) {
            val a = PI.toFloat() * k / 8
            mb.push().translate(cx, yB + 1.9f + sin(a) * 0.55f, cos(a) * w).rotX(-a + PI.toFloat() / 2)
            mb.bevelBox(0f, 0f, 0f, 0.22f, 0.1f, 0.16f, 0.03f, 0.5f)
            mb.pop()
        }
        mb.color(col).mat(Lay.SMOOTH, 0.3f, 0.9f, 0f, Mode.UNLIT)
        for (s in arrayOf(-1f, 1f)) for (side in arrayOf(-1f, 1f)) for (k in 0 until 3)
            mb.box(cx + side * 0.2f - (if (side < 0) 0.005f else 0f), yB + 0.4f + k * 0.45f, s * w - 0.05f, cx + side * 0.2f + (if (side > 0) 0.005f else 0f), yB + 0.6f + k * 0.45f, s * w + 0.05f)
        // a threshold glowing with the element's colour
        mb.color(0x2A2C34).mat(Lay.METAL, 0.5f, 0f, 0.6f)
        mb.box(cx - 0.45f, yB, -w - 0.2f, cx + 0.45f, yB + 0.06f, w + 0.2f)
        mb.color(col).mat(Lay.SMOOTH, 0.3f, 0.8f, 0f, Mode.UNLIT)
        mb.box(cx - 0.3f, yB + 0.06f, -w + 0.05f, cx + 0.3f, yB + 0.065f, w - 0.05f)
    }

    // ---------------------------------------------------------------- decoration and level lights
    /**
     * Low relief along the two edges of the walk. Keep the centre clear, use the
     * existing near mesh and probe lighting, and leave the baked atlas untouched.
     */
    private fun trimWalk(mb: MeshBuilder, cx: Int, cy: Int, y: Float) {
        val x = cx + 0.5f
        val choice = h2(cx, cy, 421)
        if (world == 1 || world == 2) {
            // Runs of paired copper pipes or enamel cable trays against the wall.
            // Terminate each run in a collar, including at a step or a pool.
            val lab = world == 2
            val z = -H + 0.105f
            val base = y + if (lab) 0.48f else 0.36f
            val metal = if (lab) 0x7EA4BA else 0xD48850
            mb.color(metal).mat(Lay.METAL, 0.31f, 0f, 0.72f)
            if (lab) {
                mb.box(x - 0.5f, base - 0.09f, z - 0.09f, x + 0.5f, base + 0.09f, z)
                mb.color(0x58CAE8).mat(Lay.SMOOTH, 0.33f, 0.09f, 0f, Mode.UNLIT)
                mb.box(x - 0.5f, base - 0.016f, z, x + 0.5f, base + 0.016f, z + 0.008f)
            } else {
                for (i in 0..1) {
                    val h = base + (i * 2 - 1) * 0.075f
                    mb.tube(floatArrayOf(x - 0.5f, h, z, x + 0.5f, h, z), if (i == 0) 0.039f else 0.063f, 8)
                }
            }
            mb.color(0x465059).mat(Lay.METAL, 0.47f, 0f, 0.54f)
            for (s in -1..1 step 2) {
                val n = cx + s
                if (tileAt(n, cy) == T.EMPTY && tileAt(n, cy + 1) == T.SOLID) {
                    if (s < 0 || cx % 2 == 0) continue
                }
                val xx = x + s * 0.472f
                mb.box(xx - 0.04f, base - 0.18f, z - 0.16f, xx + 0.04f, base + 0.18f, z + 0.08f)
            }
            // Small inset ties on the front lip, well below a character's feet.
            val p = Z3.H
            mb.box(x - 0.08f, y + 0.025f, p - 0.315f, x + 0.08f, y + 0.23f, p + 0.012f)
            mb.color(metal).mat(Lay.METAL, 0.3f, 0f, 0.62f)
            mb.box(x - 0.037f, y + 0.085f, p + 0.01f, x + 0.037f, y + 0.157f, p + 0.033f)
            return
        }

        for (edge in 0..1) {
            val front = edge == 1
            if (front && choice > (if (world == 3) 0.67f else 0.41f)) continue
            if (!front && choice < 0.21f) continue
            val px = x + (h2(cx, cy, 422 + edge) - 0.5f) * 0.46f
            val z = if (front) H - 0.45f else -H + 0.18f
            val size = (if (front) 0.29f else 0.61f) * (0.65f + 0.6f * h2(cx, cy, 424 + edge))
            if (world == 3) {
                // A rosette of bent, ridged leaves. Only the tips move in the wind.
                mb.mat(Lay.SMOOTH, 0.56f, 0f, 0f, Mode.SWAY)
                for (i in 0..7) {
                    val a = i * 2.4f + choice * 5f
                    val dx = cos(a); val dz = sin(a)
                    val reach = size * (0.25f + 0.075f * i)
                    val h = size * (1f - 0.075f * i)
                    val w = size * 0.125f
                    mb.color(0x1B593D)
                    val b = mb.vert(px, y - 0.016f, z, dx, 0.4f, dz, 0.5f, 0f, 0.55f)
                    mb.color(if (i % 2 == 0) 0x61B671 else 0x4A9680)
                    val u = px + dx * reach * 0.48f; val v = z + dz * reach * 0.48f
                    val l = mb.vert(u - dz * w, y + h * 0.72f, v + dx * w, -dz, 1f, dx, 0f, 0.47f)
                    val r = mb.vert(u + dz * w, y + h * 0.72f, v - dx * w, dz, 1f, -dx, 1f, 0.47f)
                    mb.color(if (i == 0) 0xF9B8C5 else 0xBADD79)
                    val t = mb.vert(px + dx * reach, y + h, z + dz * reach, dx, 1f, dz, 0.5f, 1f)
                    mb.tri(b, l, t); mb.tri(b, t, r)
                    mb.tri(t, l, b); mb.tri(r, t, b)
                }
            } else {
                // A fan of short, light-catching prisms distinct from collectible gems.
                val night = world == 4
                for (i in -1..1) {
                    val h = size * (if (i == 0) 1f else 0.45f + 0.32f * h2(cx, cy, 427 + i))
                    val r = size * (if (i == 0) 0.14f else 0.1f)
                    val tint = if (night) 0x8870D0 else 0x4187B3
                    mb.color(mixC(tint, style.accent, h2(cx, cy, 430 + i) * 0.63f))
                    mb.mat(Lay.ICE, 0.27f, if (night) 0.06f else 0.025f, 0.11f, Mode.CORE)
                    mb.push().translate(px + i * r, y - 0.025f, z).rotZ(-i * 0.62f + choice * 0.25f)
                        .rotX(if (front) -0.32f else 0.23f)
                    mb.lathe(floatArrayOf(r, 0f, r * 0.86f, h * 0.69f, 0f, h), 5, smooth = false)
                    mb.pop()
                }
            }
        }
    }

    private fun decor() {
        val lastLight = HashMap<Int, Int>()
        for (cy in 0 until rows) for (cx in 0 until cols) {
            val t = level.tiles[cy * cols + cx]
            if (t == T.SOLID || t == T.FAKE || opq(cx, cy) || T.isPool(t)) continue
            val floor = tileAt(cx, cy + 1) == T.SOLID && t == T.EMPTY
            val ceil = tileAt(cx, cy - 1) == T.SOLID && t == T.EMPTY
            val mb = decoOf(cx, cy)
            // small things go to the near-only layer; the glowing crystals of the caves and the
            // dark stay in sight further out
            val mf = fineOf(cx, cy)
            val x = cx + 0.5f; val yT = -cy.toFloat(); val yB = yT - 1f
            if (floor) {
                trimWalk(mf, cx, cy, yB)
                if (h2(cx, cy, 101) < 0.5f) floorDecor(if (world == 0 || world == 4) mb else mf, cx, cy, x + (h2(cx, cy, 6) - 0.5f) * 0.6f, yB, -H + 0.3f + h2(cx, cy, 5) * 1.0f, 1f)
                if (h2(cx, cy, 111) < 0.3f) pebbles(mf, cx, cy, yB)
            }
            if (ceil) {
                if (h2(cx, cy, 103) < 0.42f) ceilDecor(mf, cx, cy, x + (h2(cx, cy, 16) - 0.5f) * 0.6f, yT, -H + 0.35f + h2(cx, cy, 15) * 1.2f, true)
                if (h2(cx, cy, 113) < 0.25f) ceilDecor(mf, cx, cy, x + (h2(cx, cy, 26) - 0.5f) * 0.6f, yT, -H + 2f + h2(cx, cy, 25) * 5f, false)
            }
            if (h2(cx, cy, 121) < 0.13f) wallDecor(mf, cx, cy, x, yT - 0.5f)
            // a lamp on the back cliff every few cells, never too close to another
            val k = cy / 4 * 1000 + cx / 6
            if (h2(cx, cy, 107) < 0.2f && !lastLight.containsKey(k) && (floor || ceil || h2(cx, cy, 109) < 0.35f)) {
                lastLight[k] = 1
                lamp(mb, x, if (floor) yB else if (ceil) yT else yT - 0.5f, if (floor) 0 else if (ceil) 1 else 2)
            }
        }
        // the tops of the mountain: the slab over the level and the spurs either side
        for (cx in -M until cols + M) {
            var cy = -U
            while (cy < rows && !solidX(cx, cy)) cy++
            if (cy >= rows || cy > 0) continue
            if (h2(cx, cy, 131) < 0.32f) topDecor(decoOf(cx, cy), cx, cy, cx + 0.5f + (h2(cx, cy, 133) - 0.5f) * 0.5f, -cy.toFloat(), -H + 0.6f + h2(cx, cy, 135) * (2 * H - 1.4f))
        }
    }

    private fun floorDecor(mb: MeshBuilder, cx: Int, cy: Int, x: Float, y: Float, z: Float, s: Float) {
        val st = style
        val h = h2(cx, cy, 101)
        when (world) {
            0, 4 -> crystals(mb, x, y, z, (0.6f + h2(cx, cy, 8) * 0.7f) * s, st.accent, cx, cy)
            1 -> { // scrap and glowing ingots, a barrel beside them (on the side away from a wall)
                val sideR = !opq(cx + 1, cy); val sideL = !opq(cx - 1, cy)
                val bx = if (sideR) x + 0.42f else if (sideL) x - 0.42f else x
                val bz = if (sideR || sideL) z + 0.25f else z + 0.5f
                if (piece(mb, "scrap", x, y, z, ry = h * 6f) && piece(mb, "barrel", bx, y, bz, ry = h * 9f)) return
                mb.color(0x5A4A40).mat(Lay.METAL, 0.5f, 0f, 0.7f)
                mb.push().translate(x, y + 0.08f, z).rotY(h * 6f); mb.bevelBox(0f, 0f, 0f, 0.22f, 0.08f, 0.12f, 0.02f); mb.pop()
                mb.color(0xFF9A40).mat(Lay.SMOOTH, 0.4f, 0.5f, 0f, Mode.UNLIT)
                mb.push().translate(x, y + 0.17f, z).rotY(h * 6f); mb.box(-0.15f, 0f, -0.05f, 0.15f, 0.015f, 0.05f); mb.pop()
                mb.color(0x4A3C34).mat(Lay.METAL, 0.6f, 0f, 0.6f)
                mb.push().translate(x + 0.3f, y, z + 0.25f); mb.cylinder(0.16f, 0.16f, 0f, 0.4f, 10); mb.pop()
            }
            2 -> { // canisters
                if (piece(mb, "canister", x, y, z, ry = h * 6f) && piece(mb, "canisterBand", x, y, z, tint = st.accent)) return
                mb.color(0x8A9AA4).mat(Lay.METAL, 0.3f, 0f, 0.9f)
                mb.push().translate(x, y, z); mb.cylinder(0.14f, 0.14f, 0f, 0.42f, 10); mb.pop()
                mb.color(st.accent).mat(Lay.SMOOTH, 0.3f, 0.7f, 0f, Mode.UNLIT)
                mb.push().translate(x, y + 0.18f, z); mb.cylinder(0.145f, 0.145f, 0f, 0.05f, 10, false, false); mb.pop()
            }
            else -> { // garden: glowing mushrooms and grass
                val ry = h * TAU; val sc = (0.8f + h2(cx, cy, 11) * 0.6f) * s
                if (piece(mb, "mushStems", x, y, z, ry = ry, sx = sc)) {
                    piece(mb, "mushCaps", x, y, z, ry = ry, sx = sc, tint = if (h2(cx, cy, 12) < 0.3f) 0x9AF0FF else st.accent)
                    piece(mb, "grass", x, y, z + 0.3f, ry = h2(cx, cy, 13) * TAU)
                    return
                }
                for (k in 0 until 3) {
                    val mx = x + (h2(cx, k, 9) - 0.5f) * 0.5f; val mz = z + (h2(cy, k, 10) - 0.5f) * 0.5f
                    val sk = (0.6f + h2(cx + k, cy, 11) * 0.8f) * s
                    mb.color(0xE8E0D0).mat(Lay.SKIN, 0.7f)
                    mb.push().translate(mx, y, mz).scale(sk); mb.cylinder(0.03f, 0.025f, 0f, 0.22f, 6, false, false)
                    mb.color(if (k == 1) 0x9AF0FF else st.accent).mat(Lay.SMOOTH, 0.5f, 0.45f, 0f, Mode.CORE)
                    mb.translate(0f, 0.2f, 0f); mb.lathe(floatArrayOf(0.0f, 0.0f, 0.12f, 0.0f, 0.1f, 0.05f, 0.0f, 0.09f), 8); mb.pop()
                }
                grass(mb, x, y, z + 0.3f, cx, cy, 8)
            }
        }
    }

    /** Small stones and tufts scattered over the walk (too low to look like an obstacle). */
    private fun pebbles(mb: MeshBuilder, cx: Int, cy: Int, y: Float) {
        val st = style
        if (kit != null) {
            for (k in 0 until 2) {
                val px = cx + 0.25f + h2(cx, cy, 140 + k) * 0.5f
                val pz = -H + 1.4f + h2(cx, cy, 150 + k) * (2 * H - 2.2f)
                val ry = h2(cx, k, 161) * TAU
                if (world == 3 && k == 0) { piece(mb, "grass", px, y, pz, ry = ry, sx = 0.75f); continue }
                piece(mb, if ((cx + k) % 2 == 0) "pebbles.0" else "pebbles.1", px, y, pz, ry = ry, sx = 0.8f + 0.45f * h2(cx, k, 162),
                    tint = mulC(st.topCol, 0.75f + 0.3f * h2(cx, k, 160)), layer = st.topLayer)
            }
            return
        }
        for (k in 0 until 3) {
            val px = cx + 0.15f + h2(cx, cy, 140 + k) * 0.7f
            val pz = -H + 1.4f + h2(cx, cy, 150 + k) * (2 * H - 2.2f)
            if (world == 3 && k == 0) { grass(mb, px, y, pz, cx + k, cy, 5); continue }
            mb.color(mulC(st.topCol, 0.75f + 0.3f * h2(cx, k, 160))).mat(st.topLayer, 0.9f)
            mb.push().translate(px, y, pz).rotY(h2(cx, k, 161) * 6f).scale(1f, 0.55f, 0.8f); mb.sphere(0.06f + 0.05f * h2(cx, k, 162), 6, 3); mb.pop()
        }
    }

    private fun crystals(mb: MeshBuilder, x: Float, y: Float, z: Float, s: Float, col: Int, cx: Int, cy: Int) {
        val v = (h2(cx, cy, 19) * 2.999f).toInt()
        if (piece(mb, "crystals.$v", x, y, z, ry = h2(cx, cy, 18) * TAU, sx = s, tint = col)) return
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

    private fun grass(mb: MeshBuilder, x: Float, y: Float, z: Float, cx: Int, cy: Int, n: Int) {
        mb.color(0x6AB858).mat(Lay.SMOOTH, 0.8f, 0f, 0f, Mode.SWAY)
        for (k in 0 until n) {
            val bx = x + (h2(cx, cy, 70 + k) - 0.5f) * 0.6f; val bz = z + (h2(cx, cy, 80 + k) - 0.5f) * 0.5f
            val hgt = 0.15f + h2(cx, cy, 90 + k) * 0.22f
            val rot = h2(cx, k, 95) * 3f
            val dx = cos(rot) * 0.025f; val dz = sin(rot) * 0.025f
            val a = mb.vert(bx - dx, y, bz - dz, -dz, 0f, dx, 0f, 0f); val b = mb.vert(bx + dx, y, bz + dz, -dz, 0f, dx, 0f, 0f)
            val c = mb.vert(bx + (h2(cx, k, 3) - 0.5f) * 0.1f, y + hgt, bz, -dz, 0.3f, dx, 0f, 1f)
            mb.tri(a, b, c); mb.tri(a, c, b)
        }
    }

    /** Hanging things: long ones near the back cliff, short ones over the walk. */
    private fun ceilDecor(mb: MeshBuilder, cx: Int, cy: Int, x: Float, y: Float, z: Float, long: Boolean) {
        val st = style
        val kLen = if (long) 1f else 0.45f
        when (world) {
            3 -> { // vines with leaves
                val len = (0.5f + h2(cx, cy, 17) * 1.1f) * kLen
                if (piece(mb, "vine", x, y + 0.01f, z, ry = h2(cx, cy, 27) * TAU, sx = 0.75f + 0.25f * min(len, 1f), sy = len)) return
                mb.color(0x3E7A3A).mat(Lay.SMOOTH, 0.8f, 0f, 0f, Mode.SWAY)
                val pts = FloatArray(5 * 3)
                for (k in 0 until 5) { pts[k * 3] = x + sin(k * 1.3f) * 0.05f; pts[k * 3 + 1] = y - len * k / 4; pts[k * 3 + 2] = z }
                mb.tube(pts, 0.02f, 4)
                mb.color(0x58A850)
                for (k in 1 until 5) {
                    val lx = pts[k * 3]; val ly = pts[k * 3 + 1]
                    val a = mb.vert(lx, ly, z, 0f, 0f, 1f, 0f, k / 4f); val b = mb.vert(lx + 0.14f * (if (k % 2 == 0) 1 else -1), ly - 0.05f, z + 0.03f, 0f, 0.2f, 1f, 0f, k / 4f)
                    val c = mb.vert(lx, ly - 0.12f, z, 0f, 0f, 1f, 0f, k / 4f)
                    mb.tri(a, b, c); mb.tri(a, c, b)
                }
            }
            2 -> { // cable bundles across the band
                if (piece(mb, "cable", x, y, z, sy = kLen)) return
                mb.color(0x202428).mat(Lay.SMOOTH, 0.6f)
                val sag = 0.25f * kLen
                mb.tube(floatArrayOf(x, y - 0.02f, z - 0.8f, x, y - sag, z, x, y - 0.02f, z + 0.8f), 0.025f, 5)
            }
            1 -> { // chains
                val len = (0.4f + h2(cx, cy, 19) * 0.9f) * kLen
                // the chain is 1.1 long: what is not hanging is up in the rock
                if (piece(mb, "chain", x, y + 1.1f - len, z, ry = h2(cx, cy, 29) * TAU)) return
                mb.color(0x3A3634).mat(Lay.METAL, 0.45f, 0f, 0.9f)
                mb.push().translate(x, y, z); mb.cylinder(0.02f, 0.02f, -len, 0f, 4, false, false); mb.translate(0f, -len, 0f); mb.torus(0.06f, 0.018f, 8, 4); mb.pop()
            }
            else -> { // stalactites
                val len = (0.25f + h2(cx, cy, 18) * 0.6f) * kLen
                val r = (0.09f + len * 0.12f) / 0.17f
                if (piece(mb, if (h2(cx, cy, 28) < 0.5f) "stalactite.0" else "stalactite.1", x, y + 0.02f, z, ry = h2(cx, cy, 38) * TAU, sx = r, sy = len + 0.02f, sz = r,
                        tint = mulC(st.rockCol, 0.95f), layer = st.rockLayer)) {
                    if (world == 0 || world == 4) piece(mb, "stalCrystal", x + 0.12f, y + 0.01f, z + 0.1f, sx = 0.9f, sy = len * 0.5f, sz = 0.9f, tint = st.accent)
                    return
                }
                mb.color(mulC(st.rockCol, 0.95f)).mat(st.rockLayer, 0.9f, 0f, st.rockMetal)
                mb.push().translate(x, y, z).rotX(PI.toFloat()); mb.cone(0.09f + len * 0.12f, 0f, len, 7); mb.pop()
                if (world == 0 || world == 4) {
                    mb.color(style.accent).mat(Lay.ICE, 0.15f, 0.35f, 0f, Mode.CORE)
                    mb.push().translate(x + 0.12f, y, z + 0.1f).rotX(PI.toFloat()); mb.cone(0.04f, 0f, len * 0.5f, 6); mb.pop()
                }
            }
        }
    }

    /** Something growing on, or fixed to, the back cliff. */
    private fun wallDecor(mb: MeshBuilder, cx: Int, cy: Int, x: Float, y: Float) {
        val st = style
        val z = backZ(x, y) + 0.02f
        // flat things rest on the bumps of the carved cliff; crystals grow out of where they are
        val zFlat = backZnear(x, y, 0.35f) + 0.02f
        val made = when (world) {
            0, 4 -> piece(mb, "wallCrystals", x, y, z - 0.03f, rz = (h2(cx, cy, 175) - 0.5f) * 0.8f, tint = st.accent)
            1 -> piece(mb, "pipeValve", x, y, zFlat - 0.01f)
            2 -> piece(mb, "panel", x, y, zFlat) && piece(mb, "panelBars", x, y, zFlat, tint = st.accent)
            else -> piece(mb, "ivy", x, y, zFlat - 0.01f, rz = (h2(cx, cy, 176) - 0.5f) * 0.3f)
        }
        if (made) return
        when (world) {
            0, 4 -> { // a crystal cluster growing out of the cliff
                mb.color(st.accent).mat(Lay.ICE, 0.15f, 0.4f, 0f, Mode.CORE)
                for (k in 0 until 3) {
                    mb.push().translate(x + (k - 1) * 0.14f, y + (h2(cx, k, 171) - 0.5f) * 0.3f, z).rotX(PI.toFloat() / 2 - 0.3f).rotZ((k - 1) * 0.5f)
                    mb.lathe(floatArrayOf(0.06f, 0f, 0.07f, 0.25f, 0f, 0.4f + 0.2f * h2(cx, k, 172)), 6, smooth = false)
                    mb.pop()
                }
            }
            1 -> { // a pipe running along the cliff with a valve wheel
                mb.color(0x6A4E3E).mat(Lay.METAL, 0.45f, 0f, 0.8f)
                mb.tube(floatArrayOf(x - 0.6f, y, z + 0.15f, x + 0.6f, y, z + 0.15f), 0.07f, 6)
                mb.color(0xB03A2A).mat(Lay.METAL, 0.4f, 0f, 0.7f)
                mb.push().translate(x, y, z + 0.27f).rotX(PI.toFloat() / 2); mb.torus(0.12f, 0.02f, 12, 4); mb.pop()
            }
            2 -> { // a lit panel
                mb.color(0x24303A).mat(Lay.METAL, 0.4f, 0f, 0.8f)
                mb.box(x - 0.35f, y - 0.25f, z, x + 0.35f, y + 0.25f, z + 0.06f)
                mb.color(st.accent).mat(Lay.SMOOTH, 0.3f, 0.7f, 0f, Mode.UNLIT)
                for (k in 0 until 3) mb.box(x - 0.28f, y - 0.16f + k * 0.12f, z + 0.06f, x - 0.28f + 0.2f + 0.3f * h2(cx, k, 173), y - 0.12f + k * 0.12f, z + 0.065f)
            }
            else -> { // roots and a curtain of ivy
                mb.color(0x3E6A34).mat(Lay.SMOOTH, 0.8f, 0f, 0f, Mode.SWAY)
                for (k in 0 until 4) {
                    val vx = x + (k - 1.5f) * 0.18f; val len = 0.5f + h2(cx, k, 174) * 0.7f
                    mb.tube(floatArrayOf(vx, y + 0.5f, z + 0.03f, vx + 0.04f, y + 0.5f - len * 0.5f, z + 0.06f, vx, y + 0.5f - len, z + 0.04f), 0.018f, 4)
                }
            }
        }
    }

    /** On top of the mountain: boulders, trees, crystals or masts, seen from afar. */
    private fun topDecor(mb: MeshBuilder, cx: Int, cy: Int, x: Float, y: Float, z: Float) {
        val st = style
        val s = 0.8f + h2(cx, cy, 137) * 0.9f
        val ry = h2(cx, cy, 138) * TAU
        when (world) {
            3 -> {
                val pink = h2(cx, cy, 139) < 0.5f
                if (piece(mb, if (pink) "tree.0" else "tree.1", x, y - 0.03f, z, ry = ry, sx = s)) return
                mb.color(0x5A3E2E).mat(Lay.WOOD, 0.9f)
                mb.push().translate(x, y, z); mb.cylinder(0.12f * s, 0.08f * s, 0f, 1.4f * s, 6, false, false)
                mb.color(if (pink) 0xF08AC8 else 0x5E9E50).mat(if (pink) Lay.SKIN else Lay.MOSS, 0.85f)
                mb.translate(0f, 1.5f * s, 0f); mb.scale(1f, 0.8f, 1f); mb.sphere(0.75f * s, 8, 5); mb.pop()
            }
            0, 4 -> crystals(mb, x, y, z, 1.6f * s, st.accent, cx, cy)
            2 -> {
                if (!piece(mb, "mast", x, y, z, ry = ry, sx = s)) { mb.color(0x8A9AA4).mat(Lay.METAL, 0.35f, 0f, 0.9f); mb.push().translate(x, y, z); mb.cylinder(0.05f, 0.04f, 0f, 2.2f * s, 6); mb.pop() }
                farGlows += Glow3(x, y + 2.25f * s, z, 0.5f, 0xFF4040)
            }
            else -> {
                if (piece(mb, if (h2(cx, cy, 139) < 0.5f) "boulder.0" else "boulder.1", x, y - 0.04f, z, ry = ry, sx = s, tint = mulC(st.rockCol, 0.9f), layer = st.rockLayer)) return
                mb.color(mulC(st.rockCol, 0.9f)).mat(st.rockLayer, 0.95f); mb.push().translate(x, y - 0.1f, z).scale(1f * s, 0.7f * s, 0.9f * s); mb.sphere(0.45f, 7, 4); mb.pop()
            }
        }
    }

    /** A light fitting on the back cliff of the world's kind; registers its light. where: 0 floor, 1 ceiling, 2 wall. */
    private fun lamp(mb: MeshBuilder, x: Float, y: Float, where: Int) {
        val st = style
        val z = -H + 0.08f
        when (world) {
            1 -> { // a brazier on the floor; elsewhere an iron lantern on a chain or a bracket
                if (kit != null) {
                    if (where == 0) {
                        piece(mb, "brazier", x, y, z + 0.35f, ry = h2(x.toInt(), y.toInt(), 177) * TAU)
                        lights += Light3(x, y + 0.6f, z + 0.7f, 0xFF8A30, 2.6f, 7f, 1)
                    } else {
                        val ly = if (where == 1) y - 0.6f else y - 0.1f
                        // the chain's hook (1.1 below its top) holds the lantern's roof; the rest is up in the rock
                        if (where == 1) piece(mb, "chain", x, ly + 0.23f + 1.1f, z + 0.35f)
                        else lanternArm(mb, x, ly + 0.25f, z + 0.35f)
                        piece(mb, "lantern.1", x, ly, z + 0.35f, ry = PI.toFloat() / 4, sx = 1.35f)
                        lights += Light3(x, ly + 0.1f, z + 0.7f, 0xFF8A30, 2.6f, 7f, 1)
                    }
                    return
                }
                val by = if (where == 1) y - 0.6f else if (where == 0) y else y - 0.2f
                mb.color(0x2A2420).mat(Lay.METAL, 0.6f, 0f, 0.8f)
                mb.push().translate(x, by, z + 0.35f)
                mb.cylinder(0.05f, 0.05f, 0f, 0.35f, 6)
                mb.translate(0f, 0.35f, 0f)
                mb.lathe(floatArrayOf(0.05f, 0f, 0.22f, 0.08f, 0.25f, 0.18f), 10)
                mb.color(0xFF7A20).mat(Lay.SMOOTH, 0.5f, 1f, 0f, Mode.UNLIT)
                mb.translate(0f, 0.12f, 0f); mb.sphere(0.17f, 8, 4)
                mb.pop()
                lights += Light3(x, by + 0.6f, z + 0.7f, 0xFF8A30, 2.6f, 7f, 1)
            }
            2 -> { // panel light
                val ly = if (where == 0) y + 0.5f else if (where == 1) y - 0.35f else y
                if (!piece(mb, "panelLight", x, ly, backZ(x, ly) + 0.03f)) {
                    mb.color(0x2E3A40).mat(Lay.METAL, 0.4f, 0f, 0.8f)
                    mb.box(x - 0.4f, ly - 0.12f, z - 0.02f, x + 0.4f, ly + 0.12f, z + 0.06f)
                    mb.color(0xD8FCFF).mat(Lay.SMOOTH, 0.3f, 1f, 0f, Mode.UNLIT)
                    mb.box(x - 0.34f, ly - 0.06f, z + 0.06f, x + 0.34f, ly + 0.06f, z + 0.08f)
                }
                lights += Light3(x, ly, z + 0.9f, 0xBFF6FF, 2.2f, 7.5f)
            }
            3 -> { // a lantern flower on its stalk: from the floor, from the ceiling, or out of the cliff
                val ly = if (where == 1) y - 0.5f else if (where == 0) y + 0.45f else y
                val fz = z + 0.3f
                if (kit != null) {
                    mb.color(0x3E6A3A).mat(Lay.SMOOTH, 0.7f)
                    when (where) {
                        1 -> mb.tube(floatArrayOf(x, y + 0.02f, fz, x + 0.03f, (y + ly) / 2 + 0.1f, fz, x, ly + 0.19f, fz), 0.013f, 5)
                        0 -> mb.tube(floatArrayOf(x - 0.02f, y, fz - 0.05f, x + 0.04f, y + 0.2f, fz, x, ly - 0.12f, fz), 0.016f, 5)
                        else -> mb.tube(floatArrayOf(x, ly + 0.19f, fz, x, ly + 0.36f, fz - 0.12f, x, ly + 0.42f, backZ(x, ly + 0.42f) - 0.03f), 0.014f, 5)
                    }
                    piece(mb, "lanternFlower", x, ly, fz, ry = h2(x.toInt(), y.toInt(), 178) * TAU)
                    lights += Light3(x, ly, z + 0.8f, 0xFF9AE0, 2f, 6f, 2)
                    return
                }
                mb.color(0x3E6A3A).mat(Lay.SMOOTH, 0.7f)
                if (where == 1) { mb.push().translate(x, ly, fz); mb.cylinder(0.012f, 0.012f, 0f, y - ly, 4, false, false); mb.pop() }
                mb.color(0xFFB0E8).mat(Lay.SMOOTH, 0.5f, 0.9f, 0f, Mode.CORE)
                mb.push().translate(x, ly, fz); mb.sphere(0.13f, 10, 6); mb.pop()
                lights += Light3(x, ly, z + 0.8f, 0xFF9AE0, 2f, 6f, 2)
            }
            4 -> { // a violet rune stone
                val ly = if (where == 0) y + 0.4f else if (where == 1) y - 0.4f else y
                val zr = backZnear(x, ly, 0.25f) + 0.08f
                if (!(piece(mb, "runeStone", x, ly, zr) && piece(mb, "runeCross", x, ly, zr, tint = st.accent))) {
                    mb.color(0x2A2236).mat(Lay.BASALT, 0.8f)
                    mb.push().translate(x, ly, z + 0.05f); mb.bevelBox(0f, 0f, 0f, 0.22f, 0.3f, 0.08f, 0.03f); mb.pop()
                    mb.color(st.accent).mat(Lay.SMOOTH, 0.3f, 1f, 0f, Mode.UNLIT)
                    mb.box(x - 0.03f, ly - 0.2f, z + 0.13f, x + 0.03f, ly + 0.2f, z + 0.14f)
                    mb.box(x - 0.13f, ly - 0.03f, z + 0.13f, x + 0.13f, ly + 0.03f, z + 0.14f)
                }
                lights += Light3(x, ly, z + 0.8f, 0x9A70FF, 1.8f, 5.5f, 2)
            }
            else -> { // caves: a big crystal growing out of the cliff
                val up = where != 1
                val ly = if (where == 2) y - 0.3f else y
                val made = if (where == 2) piece(mb, "wallCrystals", x, ly, backZ(x, ly) - 0.02f, sx = 1.5f, tint = st.accent)
                    else piece(mb, "bigCrystals", x, ly, z + 0.25f, rx = if (up) 0f else PI.toFloat(), tint = st.accent)
                if (!made) {
                    mb.color(st.accent).mat(Lay.ICE, 0.12f, 0.6f, 0f, Mode.CORE)
                    for (k in 0 until 3) {
                        mb.push().translate(x + (k - 1) * 0.12f, ly, z + 0.25f).rotZ((k - 1) * 0.4f)
                        if (!up) mb.rotX(PI.toFloat())
                        val len = 0.55f - abs(k - 1) * 0.15f
                        mb.lathe(floatArrayOf(0.07f, 0f, 0.09f, len * 0.75f, 0f, len), 6, smooth = false)
                        mb.pop()
                    }
                }
                lights += Light3(x, ly + (if (up) 0.4f else -0.4f), z + 0.8f, 0x7FF2D8, 1.9f, 6f, 2)
            }
        }
    }

    /** An iron arm out of the back cliff that a lantern hangs from (its hook at x, y, z). */
    private fun lanternArm(mb: MeshBuilder, x: Float, y: Float, z: Float) {
        val wz = backZ(x, y)
        mb.color(0x2E2A28).mat(Lay.METAL, 0.5f, 0f, 0.85f)
        mb.tube(floatArrayOf(x, y + 0.2f, wz - 0.02f, x, y + 0.2f, z - 0.1f, x, y + 0.12f, z, x, y - 0.02f, z), 0.018f, 6)
        mb.push().translate(x, y + 0.2f, wz + 0.01f); mb.bevelBox(0f, 0f, 0f, 0.06f, 0.08f, 0.03f, 0.01f); mb.pop()
        mb.tube(floatArrayOf(x, y + 0.04f, wz - 0.02f, x, y + 0.14f, (wz + z) * 0.5f), 0.012f, 5)
    }

    private fun mulC(c: Int, k: Float): Int {
        val r = (((c shr 16) and 255) * k).toInt().coerceIn(0, 255); val g = (((c shr 8) and 255) * k).toInt().coerceIn(0, 255); val b = ((c and 255) * k).toInt().coerceIn(0, 255)
        return (r shl 16) or (g shl 8) or b
    }
    private fun mixC(a: Int, b: Int, t: Float): Int {
        val k = t.coerceIn(0f, 1f)
        fun ch(s: Int) = (((a shr s) and 255) * (1f - k) + ((b shr s) and 255) * k).toInt().coerceIn(0, 255)
        return (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
    }

    // ================================================================ the view: valley, mountains, ridge
    /** A grid of points (x, y, z each, u fastest) with normals from its own slopes and a colour per point. */
    private fun sheet(mb: MeshBuilder, nu: Int, nv: Int, p: FloatArray, cl: IntArray, flip: Boolean, uvXZ: Boolean, uvs: Float) {
        val base = mb.verts
        val s = if (flip) -1f else 1f
        for (j in 0 until nv) for (i in 0 until nu) {
            val k = (j * nu + i) * 3
            val ia = (j * nu + max(0, i - 1)) * 3; val ib = (j * nu + min(nu - 1, i + 1)) * 3
            val ja = (max(0, j - 1) * nu + i) * 3; val jb = (min(nv - 1, j + 1) * nu + i) * 3
            val ux = p[ib] - p[ia]; val uy = p[ib + 1] - p[ia + 1]; val uz = p[ib + 2] - p[ia + 2]
            val vx = p[jb] - p[ja]; val vy = p[jb + 1] - p[ja + 1]; val vz = p[jb + 2] - p[ja + 2]
            var nx = (uy * vz - uz * vy) * s; var ny = (uz * vx - ux * vz) * s; var nz = (ux * vy - uy * vx) * s
            if (nx * nx + ny * ny + nz * nz < 1e-10f) { nx = 0f; ny = 1f; nz = 0f }
            mb.color(cl[j * nu + i])
            val x = p[k]; val y = p[k + 1]; val z = p[k + 2]
            mb.vert(x, y, z, nx, ny, nz, x * uvs, if (uvXZ) -z * uvs else y * uvs)
        }
        quads(mb, base, nu, nv, flip)
    }

    /**
     * A smooth mountain, volcano or stalagmite: a polar grid whose flanks are cut by gullies running
     * down from the top (no facets, no pyramids). [crater] (a fraction of [r]) hollows out the top.
     */
    private fun mound(mb: MeshBuilder, x: Float, y: Float, z: Float, r: Float, h: Float, crater: Float, col: Int, sd: Int, seg: Int = 64) {
        val outer = 10
        val rings = outer + if (crater > 0f) 2 else 0
        val nu = seg + 1
        val p = FloatArray(nu * rings * 3); val cl = IntArray(nu * rings)
        val rim = crater * r
        // gullies as fine as the grid can carry round the cone
        val gf = seg / 10f
        for (j in 0 until rings) {
            val d0: Float; val y0: Float; val flank: Float
            if (j < outer) {
                val t = j / (outer - 1f)
                d0 = lerp(r, rim, t)
                // concave flanks that flare out at the foot
                y0 = h * Math.pow(t.toDouble(), 1.7).toFloat()
                flank = sin(PI.toFloat() * t.coerceIn(0.08f, 0.92f))
            } else {
                // the crater: a short inner wall down to a flat floor
                val k = j - outer + 1
                d0 = rim * (if (k == 1) 0.67f else 0.53f); y0 = h * (if (k == 1) 0.9f else 0.88f); flank = 0.3f
            }
            for (i in 0 until nu) {
                val a = (i % seg) * 2f * PI.toFloat() / seg
                val ca = cos(a); val sa = sin(a)
                // a round silhouette (only gentle lobes) cut by many fine gullies
                val lobe = vnoise(ca * 1.3f + sd * 0.37f, sa * 1.3f, 300 + sd)
                val gully = vnoise(ca * gf + sd * 0.71f, sa * gf + j * 0.1f, 310 + sd) * 0.65f + vnoise(ca * gf * 1.9f, sa * gf * 1.9f + j * 0.2f, 320 + sd) * 0.35f
                val rr = d0 * (1f + (lobe - 0.5f) * 0.18f + (gully - 0.5f) * 0.24f * flank)
                val yy = y0 + (gully - 0.5f) * h * 0.035f * flank
                val k = (j * nu + i) * 3
                p[k] = x + rr * sa; p[k + 1] = y + yy; p[k + 2] = z + rr * ca
                cl[j * nu + i] = mulC(col, 0.72f + 0.34f * gully + 0.1f * (y0 / h.coerceAtLeast(0.1f)))
            }
        }
        sheet(mb, nu, rings, p, cl, false, false, 0.2f)
    }

    private var seed = level.index * 7919 + 17
    private fun rnd(): Float { seed = seed * 1103515245 + 12345; return ((seed ushr 8) and 0xFFFF) / 65536f }

    /** Height of the valley floor (or the far mountains) at a point beyond the cliff. */
    private fun landH(x: Float, z: Float): Float {
        val q = z - H
        val amp = when (world) { 2 -> 0.25f; 1 -> 1.5f; else -> 1.1f }
        val hills = ((vnoise(x * 0.045f, q * 0.045f, 81) - 0.5f) * 6f + (vnoise(x * 0.13f, q * 0.13f, 83) - 0.5f) * 1.8f +
            (vnoise(x * 0.33f, q * 0.33f, 84) - 0.5f) * 0.6f) * amp
        val river = -5f * ss(40f, 62f, q) * (1f - ss(88f, 110f, q))
        val tall = when (world) { 0 -> 110f; 2 -> 18f; 1 -> 45f; else -> 52f }
        val rn = vnoise(x * 0.018f, q * 0.012f, 87)
        // ridges on ridges: crags and gullies instead of smooth pyramids
        val ridged = 1f - abs(vnoise(x * 0.05f, q * 0.03f, 89) * 2f - 1f)
        val ridged2 = 1f - abs(vnoise(x * 0.11f, q * 0.07f, 85) * 2f - 1f)
        val ridged3 = 1f - abs(vnoise(x * 0.23f, q * 0.15f, 86) * 2f - 1f)
        val crag = ridged * 0.25f + ridged * ridged2 * 0.14f + ridged2 * ridged3 * 0.05f
        val rise = ss(125f, 320f, q) * tall * (0.55f + 0.45f * rn) + ss(150f, 300f, q) * crag * tall
        return valleyY + hills * ss(4f, 25f, q).coerceAtLeast(0.3f) + river + rise
    }

    private fun vista() {
        val st = style
        val mb = far
        val xa = -M - 110f; val xb = cols + M + 110f
        // columns: one per cell along the level and its mountains, growing steps beyond
        val xs = ArrayList<Float>()
        run {
            val left = ArrayList<Float>(); var p = -M.toFloat(); var s = 0.25f
            while (p > xa) { p -= s; left += max(p, xa); s = if (s < 1f) 1.5f else min(s * 1.2f, 6f) }
            left.reverse(); xs += left
        }
        for (i in -M..cols + M) xs += i.toFloat()
        run { var p = (cols + M).toFloat(); var s = 0.25f; while (p < xb) { p += s; xs += min(p, xb); s = if (s < 1f) 1.5f else min(s * 1.2f, 6f) } }
        val nx = xs.size
        val gridBot = -(rows + D).toFloat()
        val edgeL = spurH[0].toFloat(); val edgeR = spurH[2 * M - 1].toFloat()
        fun inner(x: Float) = x >= -M - 0.01f && x <= cols + M + 0.01f
        fun outside(x: Float) = if (x < -M) -M - x else x - cols - M
        fun massifTop(x: Float): Float {
            val d = outside(x)
            val e = if (x < 0) edgeL else edgeR
            return (e + 1.2f + d * 0.55f + vnoise(x * 0.08f, 7.1f, 91) * 7f * ss(0f, 6f, d)).coerceAtMost(U + 26f)
        }
        // ---- the outer cliff below the level, and the massifs closing the view at both ends
        run {
            val np = 9
            val p = FloatArray(nx * np * 3); val cl = IntArray(nx * np)
            for (i in 0 until nx) {
                val x = xs[i]
                val inn = inner(x)
                val top = if (inn) gridBot else massifTop(x)
                val zTop = if (inn) H + rf(Math.round(x), rows + D) else H + 0.4f + vnoise(x * 0.3f, 2f, 93) * 0.8f
                val n1 = vnoise(x * 0.15f, 1f, 95) * 2f; val n2 = vnoise(x * 0.3f, 4f, 97) * 1.2f
                val ys = floatArrayOf(valleyY - 3f, valleyY + 1.5f, lerp(valleyY, top, 0.3f), lerp(valleyY, top, 0.6f), lerp(valleyY, top, 0.85f), top,
                    if (inn) top else top + 0.6f, if (inn) top else top + 0.3f, if (inn) top else top - 3f)
                val zs = floatArrayOf(H + 20f + n1 * 2f, H + 11f + n1, H + 5f + n1 + n2, H + 2.6f + n2, H + 1.2f + n2 * 0.5f, zTop,
                    if (inn) zTop else H - 1.5f, if (inn) zTop else -H - 1f, if (inn) zTop else -H - 9f)
                // keep the face no further in than the rock above it
                for (j in 0 until np) {
                    val k = (j * nx + i) * 3
                    p[k] = x; p[k + 1] = ys[j]; p[k + 2] = zs[j]
                    val hgt = (ys[j] - valleyY) / max(1f, top - valleyY)
                    cl[j * nx + i] = mulC(mixC(st.cliffCol, st.peakCol, 0.25f - hgt * 0.25f), 0.8f + 0.25f * vnoise(x * 0.2f, ys[j] * 0.2f, 71))
                }
            }
            mb.mat(st.cliffLayer, st.rockRough, 0f, st.rockMetal)
            sheet(mb, nx, np, p, cl, false, false, 0.12f)
        }
        // ---- the ridge of the back cliff, over the level and beyond
        run {
            val np = 6
            val p = FloatArray(nx * np * 3); val cl = IntArray(nx * np)
            for (i in 0 until nx) {
                val x = xs[i]
                val inn = inner(x)
                val yLow = if (inn) U.toFloat() else valleyY
                val zLow = if (inn) -H - rb(Math.round(x), -U) else -H - 1.5f
                val top = max(U + 6f + vnoise(x * 0.06f, 3.3f, 99) * 13f + vnoise(x * 0.2f, 5.5f, 101) * 3f, if (inn) 0f else massifTop(x) + 4f)
                val n = vnoise(x * 0.25f, 9f, 103)
                val ys = floatArrayOf(yLow, lerp(yLow, top, 0.3f), lerp(yLow, top, 0.55f), lerp(yLow, top, 0.8f), top, top - 2.5f)
                val zs = floatArrayOf(zLow, zLow - 0.5f - n * 0.6f, zLow - 1.3f - n, zLow - 2.6f - n, zLow - 4.4f - n, zLow - 12f)
                for (j in 0 until np) {
                    val k = (j * nx + i) * 3
                    p[k] = x; p[k + 1] = ys[j]; p[k + 2] = zs[j]
                    cl[j * nx + i] = mulC(mixC(st.backCol, st.cliffCol, 0.35f + 0.13f * j), 0.85f + 0.25f * vnoise(x * 0.3f, ys[j] * 0.25f, 105))
                }
            }
            mb.mat(st.backLayer, 0.95f, 0f, if (st.backLayer == Lay.TILES) 0.2f else 0f)
            sheet(mb, nx, np, p, cl, false, false, 0.15f)
        }
        // ---- the valley and the far mountains
        val lakeY = valleyY - 1.6f
        if (world != 4) {
            // rows out to the horizon, closer together than before: the mountains get real shapes
            val zs = FloatArray(32) { 11f * Math.pow(30.0, it / 31.0).toFloat() }
            val nz = zs.size
            val p = FloatArray(nx * nz * 3); val cl = IntArray(nx * nz)
            for (j in 0 until nz) for (i in 0 until nx) {
                val x = xs[i]; val z = H + zs[j]
                val y = landH(x, z)
                val k = (j * nz * 0 + j * nx + i) * 3
                p[k] = x; p[k + 1] = y; p[k + 2] = z
                val hi = ss(6f, 45f, y - valleyY)
                var c = mixC(st.landCol, st.peakCol, hi)
                if (world == 3 && y - valleyY > 48f) c = mixC(c, 0xE8E0F0, ss(48f, 62f, y - valleyY))
                cl[j * nx + i] = mulC(c, 0.8f + 0.3f * vnoise(x * 0.1f, z * 0.1f, 107))
            }
            mb.mat(st.landLayer, 0.95f)
            sheet(mb, nx, nz, p, cl, true, true, 0.1f)
            // the lake (or the lava, or a canal of light) in the low ground
            mb.color(st.lakeCol)
            // lava and the void glow by themselves; water is dark and mirrors the sky and the sun
            when (world) {
                1 -> mb.mat(Lay.SMOOTH, 0.2f, st.lakeGlow * 0.5f, 0f, Mode.LAVA)
                4 -> mb.mat(Lay.SMOOTH, 0.1f, st.lakeGlow * 0.5f, 0f, Mode.WATER)
                else -> mb.mat(Lay.SMOOTH, 0.06f, st.lakeGlow * 0.07f, 0f, Mode.WATER)
            }
            val la = mb.vert(xa, lakeY, H + 14f, 0f, 1f, 0f, 0f, 0f); val lb = mb.vert(xb, lakeY, H + 14f, 0f, 1f, 0f, 1f, 0f)
            val lc = mb.vert(xb, lakeY, H + 170f, 0f, 1f, 0f, 1f, 1f); val ld = mb.vert(xa, lakeY, H + 170f, 0f, 1f, 0f, 0f, 1f)
            mb.quad(la, ld, lc, lb)
        }
        // ---- things out in the valley
        val n = when (world) { 3 -> 110; 2 -> 70; 1 -> 46; 0 -> 70; else -> 34 }
        var made = 0; var tries = 0
        while (made < n && tries < n * 6) {
            tries++
            val x = lerp(xa + 15f, xb - 15f, rnd())
            val q = 13f + rnd() * rnd() * 230f
            val z = H + q
            val y = if (world == 4) valleyY + 6f + rnd() * 46f else landH(x, z)
            if (world != 4 && y < lakeY + 0.35f) continue
            made++
            when (world) {
                0 -> { // crystal spires and stalagmites
                    if (rnd() < 0.6f) {
                        val r = 0.6f + rnd() * 1.8f; val h = 3f + rnd() * 13f
                        val col = mixC(st.accent, 0xFFFFFF, rnd() * 0.3f)
                        val tz = (rnd() - 0.5f) * 0.5f; val tx = (rnd() - 0.5f) * 0.4f
                        if (!piece(mb, "spire", x, y - 0.5f, z, ry = (tz + tx) * 9f, sx = r, sy = h, sz = r, tint = col, rx = tx, rz = tz)) {
                            mb.color(col).mat(Lay.ICE, 0.15f, 0.45f, 0f, Mode.CORE)
                            mb.push().translate(x, y - 0.5f, z).rotZ(tz).rotX(tx)
                            mb.lathe(floatArrayOf(r, 0f, r * 1.05f, h * 0.78f, 0f, h), 6, smooth = false); mb.pop()
                        }
                        if (h > 10f) farGlows += Glow3(x, y + h * 0.6f, z, h * 0.45f, st.accent)
                    } else {
                        val r = 1f + rnd() * 2.5f; val h = 4f + rnd() * 10f
                        mb.mat(st.landLayer, 0.95f)
                        mound(mb, x, y - 0.4f, z, r, h, 0f, mulC(st.landCol, 1.1f), made, 20)
                    }
                }
                1 -> { // smoking cones with lava in the crater, basalt stacks
                    if (rnd() < 0.35f) {
                        val r = 8f + rnd() * 12f; val h = 7f + rnd() * 12f
                        mb.mat(st.landLayer, 0.95f)
                        mound(mb, x, y - 1f, z, r, h, 0.15f, st.peakCol, made)
                        mb.color(0xFF7A2A).mat(Lay.SMOOTH, 0.5f, 1f, 0f, Mode.UNLIT)
                        mb.push().translate(x, y - 1f, z); mb.disc(r * 0.09f, h * 0.885f, 16, true); mb.pop()
                        farGlows += Glow3(x, y + h + 0.5f, z, r * 0.7f, 0xFF6A20)
                    } else {
                        val r = 0.8f + rnd() * 1.6f; val h = 2f + rnd() * 7f
                        mb.color(mulC(st.landCol, 0.9f)).mat(Lay.BASALT, 0.9f)
                        mb.push().translate(x, y - 0.3f, z); mb.lathe(floatArrayOf(r, 0f, r * 0.9f, h, 0f, h + 0.01f), 6, smooth = false); mb.pop()
                    }
                }
                2 -> { // towers with lit windows and a beacon on top
                    val w = 1.5f + rnd() * 3f; val d = 1.5f + rnd() * 3f; val h = 6f + rnd() * rnd() * 40f
                    mb.color(mulC(0x2E3E48, 0.8f + rnd() * 0.4f)).mat(Lay.METAL, 0.4f, 0f, 0.7f)
                    mb.box(x - w, y - 1f, z - d, x + w, y + h, z + d, 0.2f)
                    mb.color(if (rnd() < 0.8f) st.accent else 0xFFD27A).mat(Lay.SMOOTH, 0.4f, 0.9f, 0f, Mode.UNLIT)
                    var yy = y + 1.5f
                    while (yy < y + h - 1f) { if (rnd() < 0.7f) mb.box(x - w * 0.85f, yy, z - d - 0.06f, x + w * 0.85f, yy + 0.32f, z - d - 0.01f); yy += 1.5f }
                    if (h > 18f) farGlows += Glow3(x, y + h + 0.6f, z, 1.6f, 0xFF4040)
                }
                3 -> { // trees in blossom and green ones
                    val s = 0.7f + rnd() * 1.4f
                    val pink = rnd() < 0.4f
                    val tone = rnd()
                    if (!piece(mb, if (pink) "treeFar.0" else "treeFar.1", x, y - 0.2f, z, ry = tone * 40f, sx = 2f * s, tint = mulC(0xFFFFFF, 0.84f + 0.24f * tone))) {
                        mb.color(0x5A3E2E).mat(Lay.WOOD, 0.9f)
                        mb.push().translate(x, y - 0.2f, z); mb.cylinder(0.35f * s, 0.22f * s, 0f, 2.6f * s, 6, false, false)
                        mb.color(if (pink) mixC(0xF08AC8, 0xFFFFFF, tone * 0.25f) else mixC(0x4E8E46, 0x7AB858, tone)).mat(if (pink) Lay.SKIN else Lay.MOSS, 0.85f)
                        mb.translate(0f, 2.9f * s, 0f); mb.scale(1f, 0.82f, 1f); mb.sphere(1.9f * s, 9, 6); mb.pop()
                    }
                }
                else -> { // islands floating over the void, crystals on top
                    val r = 3f + rnd() * 7f; val h = r * (0.8f + rnd() * 0.8f)
                    if (!piece(mb, "island", x, y, z, ry = r * 2.1f, sx = r, sy = h, sz = r, tint = mixC(st.landCol, st.accent, 0.12f))) {
                        mb.color(mixC(st.landCol, st.accent, 0.12f)).mat(Lay.BASALT, 0.9f)
                        mb.push().translate(x, y, z); mb.lathe(floatArrayOf(0f, -h, r * 0.35f, -h * 0.6f, r * 0.8f, -h * 0.2f, r, 0f, r * 0.7f, 0.15f, 0f, 0.2f), 9); mb.pop()
                    }
                    // a glowing crystal root hangs from its tip
                    mb.color(st.accent).mat(Lay.ICE, 0.15f, 0.55f, 0f, Mode.CORE)
                    mb.push().translate(x, y - h * 0.8f, z); mb.lathe(floatArrayOf(0f, -h * 0.55f, r * 0.13f, -h * 0.2f, r * 0.17f, 0f, 0f, 0.05f), 6, smooth = false); mb.pop()
                    farGlows += Glow3(x, y - h * 1.05f, z, r * 0.45f, st.accent)
                    mb.color(st.accent).mat(Lay.ICE, 0.15f, 0.5f, 0f, Mode.CORE)
                    val top = if (kit != null) 0.02f * h else 0.1f
                    for (k in 0 until 3) { mb.push().translate(x + (rnd() - 0.5f) * r, y + top, z + (rnd() - 0.5f) * r).rotZ((rnd() - 0.5f) * 0.6f); mb.lathe(floatArrayOf(0.4f, 0f, 0.45f, 2f, 0f, 3.2f), 6, smooth = false); mb.pop() }
                    farGlows += Glow3(x, y + 1.5f, z, r * 0.6f, st.accent)
                }
            }
        }
    }

    // ================================================================ liquids
    /** Liquid geometry: per pool run a wavy surface across the band and the glassy outer face of the volume. */
    fun liquids(): MeshBuilder {
        val mb = MeshBuilder()
        for (cy in 0 until rows) {
            var cx = 0
            while (cx < cols) {
                val t = level.tiles[cy * cols + cx]
                if (!T.isPool(t)) { cx++; continue }
                var e = cx
                while (e + 1 < cols && level.tiles[cy * cols + e + 1] == t) e++
                val top = !T.isPool(level.tile(cx, cy - 1))
                val kind = when (t) { T.PLASMA -> 0; T.GOO -> 1; else -> 2 }
                val col = when (t) { T.PLASMA -> 0x8AF0FF; T.GOO -> 0xD6FF6E; else -> 0xC77DFF }
                mb.color(col).mat(kind, 0.1f, when (t) { T.PLASMA -> 0.12f; T.GOO -> 0.05f; else -> 0.1f })
                val x0 = cx.toFloat(); val x1 = e + 1f
                val ys = -cy.toFloat() - (if (top) Phys.POOL_TOP else 0f)
                var bottom = cy; while (T.isPool(level.tile(cx, bottom + 1))) bottom++
                val yBot = -(bottom + 1f)
                if (top) {
                    val nxs = ((x1 - x0) * 3).toInt().coerceAtLeast(2); val nzs = 20
                    val base = mb.verts
                    for (j in 0..nzs) for (i in 0..nxs) {
                        val x = x0 + (x1 - x0) * i / nxs; val z = -H - 0.3f + (2 * H + 0.3f) * j / nzs
                        mb.vert(x, ys, z, 0f, 1f, 0f, x, -z)
                    }
                    for (j in 0 until nzs) for (i in 0 until nxs) {
                        val a = base + j * (nxs + 1) + i
                        mb.quad(a + (nxs + 1), a + (nxs + 1) + 1, a + 1, a)
                    }
                    val fb = mb.verts
                    for (i in 0..nxs) {
                        val x = x0 + (x1 - x0) * i / nxs
                        mb.vert(x, ys, H, 0f, 0f, 1f, x, 0f)
                        mb.vert(x, yBot, H, 0f, 0f, 1f, x, ys - yBot)
                    }
                    for (i in 0 until nxs) { val a = fb + i * 2; mb.quad(a + 1, a + 3, a + 2, a) }
                }
                cx = e + 1
            }
        }
        return mb
    }

    // last: every field above is initialised by now
    init { build() }
}
