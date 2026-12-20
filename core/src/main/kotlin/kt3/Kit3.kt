package kt3

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.sqrt

/**
 * A model made in Blender (tools/blender): vertices in the [MeshBuilder] layout, in the model's
 * own space (a character part around its [pivot]), and triangles.
 */
class KitMesh(val name: String, val pivot: FloatArray, val v: IntArray, val ix: IntArray,
              val minX: Float, val minY: Float, val minZ: Float, val maxX: Float, val maxY: Float, val maxZ: Float) {
    val verts get() = v.size / MeshBuilder.STRIDE
    val tris get() = ix.size / 3
}

/**
 * The model packs exported from Blender (resources /models/<pack>.k3m, format in tools/blender/k3m.py).
 * A pack that is missing, broken or switched off (KT3_NOKIT, for comparisons) reads as null and
 * the game builds its own simpler meshes instead.
 */
object Kit3 {
    const val MAGIC = 0x324D334B
    private val packs = HashMap<String, Map<String, KitMesh>?>()

    val enabled: Boolean = System.getenv("KT3_NOKIT") == null

    fun pack(name: String): Map<String, KitMesh>? {
        if (!enabled) return null
        synchronized(packs) {
            return packs.getOrPut(name) {
                val bytes = Images.resource("/models/$name.k3m") ?: return@getOrPut null
                try { parse(bytes) } catch (e: Exception) { println("model pack $name: $e"); null }
            }
        }
    }

    fun get(pack: String, mesh: String): KitMesh? = pack(pack)?.get(mesh)

    fun parse(bytes: ByteArray): Map<String, KitMesh> {
        val b = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        require(b.int == MAGIC) { "not a model pack" }
        val n = b.int
        val out = LinkedHashMap<String, KitMesh>(n * 2)
        val s = MeshBuilder.STRIDE
        repeat(n) {
            val nb = ByteArray(b.short.toInt() and 0xFFFF); b.get(nb)
            val name = String(nb, Charsets.UTF_8)
            val pivot = FloatArray(3) { b.float }
            val mn = FloatArray(3) { b.float }; val mx = FloatArray(3) { b.float }
            val nv = b.int; val ni = b.int
            val ex = FloatArray(3) { (mx[it] - mn[it]).coerceAtLeast(1e-6f) / 65535f }
            val v = IntArray(nv * s)
            for (i in 0 until nv) {
                val o = i * s
                val x = mn[0] + (b.short.toInt() and 0xFFFF) * ex[0]
                val y = mn[1] + (b.short.toInt() and 0xFFFF) * ex[1]
                val z = mn[2] + (b.short.toInt() and 0xFFFF) * ex[2]
                var nx = b.get().toFloat(); var ny = b.get().toFloat(); var nz = b.get().toFloat(); b.get()
                val l = sqrt(nx * nx + ny * ny + nz * nz)
                if (l > 1e-6f) { nx /= l; ny /= l; nz /= l } else { nx = 0f; ny = 1f; nz = 0f }
                v[o] = x.toRawBits(); v[o + 1] = y.toRawBits(); v[o + 2] = z.toRawBits()
                v[o + 3] = nx.toRawBits(); v[o + 4] = ny.toRawBits(); v[o + 5] = nz.toRawBits()
                v[o + 6] = b.float.toRawBits(); v[o + 7] = b.float.toRawBits()
                v[o + 8] = b.int; v[o + 9] = b.int
            }
            val ix = IntArray(ni)
            if (nv <= 65535) for (k in 0 until ni) ix[k] = b.short.toInt() and 0xFFFF
            else for (k in 0 until ni) ix[k] = b.int
            out[name] = KitMesh(name, pivot, v, ix, mn[0], mn[1], mn[2], mx[0], mx[1], mx[2])
        }
        return out
    }
}

/**
 * The rock relief made in Blender (tools/blender/relief.py): tileable height fields (0..1) that
 * [World3] carves the back cliff and the outer cliff face with. Each map is box-filtered down to
 * [R] x [R] samples per period on loading: a vertex every quarter metre carries what is larger
 * than that, the textures carry the rest. Not switched off by KT3_NOKIT: the relief shapes the
 * chunks the light is baked for.
 */
object Relief3 {
    const val MAGIC = 0x4C52334B
    /** Layered rock (1 = worn deep), weathered bosses (1 = stands out), basalt columns (1 = stands out). */
    const val STRATA = 0; const val LUMPS = 1; const val COLUMNS = 2
    const val R = 32

    /** KT3_NORELIEF switches it off (for comparisons; the baked light then no longer fits). */
    private val maps: Array<FloatArray>? by lazy { if (System.getenv("KT3_NORELIEF") != null) null else load(Images.resource("/models/relief.bin")) }
    val ok: Boolean get() = maps != null

    fun load(bytes: ByteArray?): Array<FloatArray>? {
        bytes ?: return null
        return try {
            val b = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
            require(b.int == MAGIC) { "not a relief file" }
            val n = b.short.toInt() and 0xFFFF; val count = b.short.toInt() and 0xFFFF
            require(n >= R && n % R == 0) { "size $n" }
            val f = n / R
            Array(count) {
                val full = FloatArray(n * n) { (b.short.toInt() and 0xFFFF) / 65535f }
                FloatArray(R * R) { k ->
                    val j = k / R; val i = k % R
                    var s = 0f
                    for (y in 0 until f) for (x in 0 until f) s += full[(j * f + y) * n + i * f + x]
                    s / (f * f)
                }
            }
        } catch (e: Exception) { println("relief: $e"); null }
    }

    /** Map [m] at (u, v) in periods (v down), bilinear and wrapping; 0 without the maps. */
    fun h(m: Int, u: Float, v: Float): Float {
        val all = maps ?: return 0f
        val mp = all[m.coerceIn(0, all.size - 1)]
        val x = u * R - 0.5f; val y = v * R - 0.5f
        val xf = kotlin.math.floor(x); val yf = kotlin.math.floor(y)
        val fx = x - xf; val fy = y - yf
        val x0 = Math.floorMod(xf.toInt(), R); val y0 = Math.floorMod(yf.toInt(), R)
        val x1 = (x0 + 1) % R; val y1 = (y0 + 1) % R
        val a = mp[y0 * R + x0]; val b = mp[y0 * R + x1]; val c = mp[y1 * R + x0]; val d = mp[y1 * R + x1]
        return a + (b - a) * fx + (c - a) * fy + (a - b - c + d) * fx * fy
    }
}
