package kt3

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/** Material modes (high nibble of the material flags byte), interpreted by the lit shader. */
object Mode {
    const val NORMAL = 0
    /** Glows from inside: bright where the surface faces you, coloured at the rim (plasma, jelly, crystals). */
    const val CORE = 1
    /** Sways in the air (leaves, cloth, flags): vertex animation by height. */
    const val SWAY = 2
    /** Pure light: LEDs, screens, lava cracks. */
    const val UNLIT = 3
    /** Conveyor belts: texture scrolls along x. */
    const val SCROLL = 4
    /** Ice and glass: strong reflections, light coming through. */
    const val ICE = 5
    /** The cut face of the rock: sinks into shadow close to the camera, framing the view. */
    const val CLIFF = 6
    /** Open water far below: ripples, a mirror of the horizon, the sun's path. */
    const val WATER = 7
    /** A lava lake: glowing melt under a slowly drifting dark crust. */
    const val LAVA = 8
}

/** Texture layers of the material arrays (see [MatTex]). */
object Lay {
    const val ROCK = 0
    const val STRATA = 1
    const val METAL = 2
    const val WOOD = 3
    const val ICE = 4
    const val SMOOTH = 5
    const val TILES = 6
    const val BASALT = 7
    const val MOSS = 8
    const val SKIN = 9
    const val GRATE = 10
    const val BRICK = 11
    /** Bedded rock broken into blocks: the cut face of the cliff. */
    const val CLIFF = 12
    /** Fine grit the shader lays over everything close to the camera (not a material of its own). */
    const val DETAIL = 13
    /** A liquid's skin (pools only): swell, crests and ripples in the normal, winding veins in the shade, cells in the cavity. */
    const val WAVES = 14
    const val COUNT = 15
}

/** A mesh on the GPU: interleaved vertices + 32-bit indices in a vertex array object. */
class Mesh3(val vao: Int, val vbo: Int, val ibo: Int, var count: Int,
            val minX: Float, val minY: Float, val minZ: Float, val maxX: Float, val maxY: Float, val maxZ: Float) {
    fun draw(gl: Gl) { if (count > 0) { gl.bindVertexArray(vao); gl.drawElements(GL.TRIANGLES, count, GL.UNSIGNED_INT, 0) } }
    fun free(gl: Gl) { gl.deleteVertexArray(vao); gl.deleteBuffer(vbo); gl.deleteBuffer(ibo) }
}

/**
 * Builds meshes on the CPU. Vertex: position, normal, uv, colour (rgb tint, a = ambient
 * occlusion), material (texture layer, roughness, emission, flags = metal | mode << 4).
 * Every vertex goes through the current transform.
 */
class MeshBuilder {
    companion object {
        const val STRIDE = 10
        const val BYTES = STRIDE * 4
        private val glBuf = GlBuf(1 shl 18)

        /** Sets up the vertex attributes of the bound VAO for the standard layout. */
        fun attribs(gl: Gl) {
            gl.enableVertexAttribArray(0); gl.vertexAttribPointer(0, 3, GL.FLOAT, false, BYTES, 0)
            gl.enableVertexAttribArray(1); gl.vertexAttribPointer(1, 3, GL.FLOAT, false, BYTES, 12)
            gl.enableVertexAttribArray(2); gl.vertexAttribPointer(2, 2, GL.FLOAT, false, BYTES, 24)
            gl.enableVertexAttribArray(3); gl.vertexAttribPointer(3, 4, GL.UNSIGNED_BYTE, true, BYTES, 32)
            gl.enableVertexAttribArray(4); gl.vertexAttribPointer(4, 4, GL.UNSIGNED_BYTE, true, BYTES, 36)
        }
        fun rgba(r: Float, g: Float, b: Float, a: Float = 1f): Int =
            (r * 255f + 0.5f).toInt().coerceIn(0, 255) or ((g * 255f + 0.5f).toInt().coerceIn(0, 255) shl 8) or
                ((b * 255f + 0.5f).toInt().coerceIn(0, 255) shl 16) or ((a * 255f + 0.5f).toInt().coerceIn(0, 255) shl 24)
    }

    var v = IntArray(1 shl 14); private set
    var vn = 0; private set
    var ix = IntArray(1 shl 14); private set
    var inn = 0; private set
    val verts get() = vn / STRIDE
    val tris get() = inn / 3

    // ---- current attributes
    private var cr = 1f; private var cg = 1f; private var cb = 1f
    var ao = 1f
    private var matBits = 0
    private var layer = Lay.SMOOTH; private var rough = 0.6f; private var emis = 0f; private var metal = 0f; private var mode = 0

    /** Sets the tint colour (0xRRGGBB). */
    fun color(rgb: Int): MeshBuilder { cr = ((rgb shr 16) and 255) / 255f; cg = ((rgb shr 8) and 255) / 255f; cb = (rgb and 255) / 255f; return this }
    fun color(r: Float, g: Float, b: Float): MeshBuilder { cr = r; cg = g; cb = b; return this }
    fun mat(layer: Int, rough: Float = 0.6f, emis: Float = 0f, metal: Float = 0f, mode: Int = Mode.NORMAL): MeshBuilder {
        this.layer = layer; this.rough = rough; this.emis = emis; this.metal = metal; this.mode = mode
        matBits = (layer and 255) or ((rough * 255f + 0.5f).toInt().coerceIn(0, 255) shl 8) or
            ((emis * 255f + 0.5f).toInt().coerceIn(0, 255) shl 16) or
            ((((metal * 15f + 0.5f).toInt().coerceIn(0, 15)) or (mode shl 4)) shl 24)
        return this
    }
    init { mat(Lay.SMOOTH) }

    // ---- transform stack
    private val m = M4.identity()
    private val nm = FloatArray(9).also { it[0] = 1f; it[4] = 1f; it[8] = 1f }
    private val stack = ArrayList<FloatArray>()
    private val tmp = FloatArray(16)
    private val tmp2 = FloatArray(16)
    private fun refreshNormal() { M4.normal(nm, m) }
    fun push(): MeshBuilder { stack.add(m.copyOf()); return this }
    fun pop(): MeshBuilder { stack.removeAt(stack.size - 1).copyInto(m); refreshNormal(); return this }
    fun reset(): MeshBuilder { M4.identity(m); refreshNormal(); stack.clear(); return this }
    /** Post-multiplies the current transform by [t]. */
    fun apply(t: FloatArray): MeshBuilder { M4.mul(tmp2, m, t); tmp2.copyInto(m); refreshNormal(); return this }
    fun translate(x: Float, y: Float, z: Float) = apply(M4.trs(tmp, x, y, z))
    fun rotY(a: Float) = apply(M4.trs(tmp, 0f, 0f, 0f, ry = a))
    fun rotX(a: Float) = apply(M4.trs(tmp, 0f, 0f, 0f, rx = a))
    fun rotZ(a: Float) = apply(M4.trs(tmp, 0f, 0f, 0f, rz = a))
    fun scale(x: Float, y: Float = x, z: Float = x) = apply(M4.trs(tmp, 0f, 0f, 0f, sx = x, sy = y, sz = z))

    fun clear() { vn = 0; inn = 0; reset(); ao = 1f; color(0xFFFFFF); mat(Lay.SMOOTH) }

    private fun growV(n: Int) { if (vn + n > v.size) v = v.copyOf(max(v.size * 2, vn + n)) }
    private fun growI(n: Int) { if (inn + n > ix.size) ix = ix.copyOf(max(ix.size * 2, inn + n)) }

    // bounds of everything added (after transform)
    var bMinX = Float.MAX_VALUE; var bMinY = Float.MAX_VALUE; var bMinZ = Float.MAX_VALUE
    var bMaxX = -Float.MAX_VALUE; var bMaxY = -Float.MAX_VALUE; var bMaxZ = -Float.MAX_VALUE
    fun resetBounds() { bMinX = Float.MAX_VALUE; bMinY = Float.MAX_VALUE; bMinZ = Float.MAX_VALUE; bMaxX = -Float.MAX_VALUE; bMaxY = -Float.MAX_VALUE; bMaxZ = -Float.MAX_VALUE }

    /** Adds a vertex (local coordinates); returns its index. */
    fun vert(x: Float, y: Float, z: Float, nx: Float, ny: Float, nz: Float, u: Float, vv: Float, aoV: Float = ao): Int {
        growV(STRIDE)
        val wx = m[0] * x + m[4] * y + m[8] * z + m[12]
        val wy = m[1] * x + m[5] * y + m[9] * z + m[13]
        val wz = m[2] * x + m[6] * y + m[10] * z + m[14]
        var tx = nm[0] * nx + nm[3] * ny + nm[6] * nz
        var ty = nm[1] * nx + nm[4] * ny + nm[7] * nz
        var tz = nm[2] * nx + nm[5] * ny + nm[8] * nz
        val l = sqrt(tx * tx + ty * ty + tz * tz)
        if (l > 1e-6f) { tx /= l; ty /= l; tz /= l }
        val i = vn
        v[i] = wx.toRawBits(); v[i + 1] = wy.toRawBits(); v[i + 2] = wz.toRawBits()
        v[i + 3] = tx.toRawBits(); v[i + 4] = ty.toRawBits(); v[i + 5] = tz.toRawBits()
        v[i + 6] = u.toRawBits(); v[i + 7] = vv.toRawBits()
        v[i + 8] = rgba(cr, cg, cb, aoV)
        v[i + 9] = matBits
        vn += STRIDE
        if (wx < bMinX) bMinX = wx; if (wy < bMinY) bMinY = wy; if (wz < bMinZ) bMinZ = wz
        if (wx > bMaxX) bMaxX = wx; if (wy > bMaxY) bMaxY = wy; if (wz > bMaxZ) bMaxZ = wz
        return i / STRIDE
    }

    fun tri(a: Int, b: Int, c: Int) { growI(3); ix[inn] = a; ix[inn + 1] = b; ix[inn + 2] = c; inn += 3 }
    /** Quad a-b-c-d counter-clockwise (seen from the front). */
    fun quad(a: Int, b: Int, c: Int, d: Int) { growI(6); ix[inn] = a; ix[inn + 1] = b; ix[inn + 2] = c; ix[inn + 3] = a; ix[inn + 4] = c; ix[inn + 5] = d; inn += 6 }

    /** Appends another builder's geometry (already transformed). */
    fun append(o: MeshBuilder) {
        val base = verts
        growV(o.vn); System.arraycopy(o.v, 0, v, vn, o.vn); vn += o.vn
        growI(o.inn); for (k in 0 until o.inn) ix[inn + k] = o.ix[k] + base; inn += o.inn
        bMinX = min(bMinX, o.bMinX); bMinY = min(bMinY, o.bMinY); bMinZ = min(bMinZ, o.bMinZ)
        bMaxX = max(bMaxX, o.bMaxX); bMaxY = max(bMaxY, o.bMaxY); bMaxZ = max(bMaxZ, o.bMaxZ)
    }

    /**
     * Appends a model made in Blender through the current transform. [tint] (0xRRGGBB) multiplies
     * its colours; [emis] >= 0 replaces the glow of every vertex (0..1).
     */
    fun kit(k: KitMesh, tint: Int = 0xFFFFFF, emis: Float = -1f, layer: Int = -1) {
        val base = verts
        val n = k.verts
        growV(n * STRIDE)
        val tr = (tint shr 16) and 255; val tg = (tint shr 8) and 255; val tb = tint and 255
        val white = (tint and 0xFFFFFF) == 0xFFFFFF
        val eb = if (emis >= 0f) (emis * 255f + 0.5f).toInt().coerceIn(0, 255) else -1
        val src = k.v
        for (i in 0 until n) {
            val o = i * STRIDE
            val x = Float.fromBits(src[o]); val y = Float.fromBits(src[o + 1]); val z = Float.fromBits(src[o + 2])
            val nx = Float.fromBits(src[o + 3]); val ny = Float.fromBits(src[o + 4]); val nz = Float.fromBits(src[o + 5])
            val wx = m[0] * x + m[4] * y + m[8] * z + m[12]
            val wy = m[1] * x + m[5] * y + m[9] * z + m[13]
            val wz = m[2] * x + m[6] * y + m[10] * z + m[14]
            var tx = nm[0] * nx + nm[3] * ny + nm[6] * nz
            var ty = nm[1] * nx + nm[4] * ny + nm[7] * nz
            var tz = nm[2] * nx + nm[5] * ny + nm[8] * nz
            val l = sqrt(tx * tx + ty * ty + tz * tz)
            if (l > 1e-6f) { tx /= l; ty /= l; tz /= l }
            val d = vn
            v[d] = wx.toRawBits(); v[d + 1] = wy.toRawBits(); v[d + 2] = wz.toRawBits()
            v[d + 3] = tx.toRawBits(); v[d + 4] = ty.toRawBits(); v[d + 5] = tz.toRawBits()
            v[d + 6] = src[o + 6]; v[d + 7] = src[o + 7]
            val c = src[o + 8]
            v[d + 8] = if (white) c else
                (((c and 255) * tr / 255) or ((((c shr 8) and 255) * tg / 255) shl 8) or ((((c shr 16) and 255) * tb / 255) shl 16) or (c and -0x1000000))
            var mb = src[o + 9]
            if (eb >= 0) mb = (mb and 0xFF00FFFF.toInt()) or (eb shl 16)
            // (a rock piece takes the texture of the world it stands in)
            if (layer >= 0) mb = (mb and 0xFF.inv()) or (layer and 0xFF)
            v[d + 9] = mb
            vn += STRIDE
            if (wx < bMinX) bMinX = wx; if (wy < bMinY) bMinY = wy; if (wz < bMinZ) bMinZ = wz
            if (wx > bMaxX) bMaxX = wx; if (wy > bMaxY) bMaxY = wy; if (wz > bMaxZ) bMaxZ = wz
        }
        growI(k.ix.size)
        for (j in k.ix.indices) ix[inn + j] = k.ix[j] + base
        inn += k.ix.size
    }

    fun upload(gl: Gl, usage: Int = GL.STATIC_DRAW): Mesh3 {
        val vao = gl.genVertexArray(); gl.bindVertexArray(vao)
        val vbo = gl.genBuffer(); gl.bindBuffer(GL.ARRAY_BUFFER, vbo)
        gl.bufferData(GL.ARRAY_BUFFER, glBuf.ints(v, vn), vn * 4, usage)
        attribs(gl)
        val ibo = gl.genBuffer(); gl.bindBuffer(GL.ELEMENT_ARRAY_BUFFER, ibo)
        gl.bufferData(GL.ELEMENT_ARRAY_BUFFER, glBuf.ints(ix, inn), inn * 4, usage)
        gl.bindVertexArray(0)
        return if (vn == 0) Mesh3(vao, vbo, ibo, 0, 0f, 0f, 0f, 0f, 0f, 0f)
        else Mesh3(vao, vbo, ibo, inn, bMinX, bMinY, bMinZ, bMaxX, bMaxY, bMaxZ)
    }

    /** Re-uploads into an existing (dynamic) mesh. */
    fun update(gl: Gl, mesh: Mesh3) {
        gl.bindVertexArray(mesh.vao)
        gl.bindBuffer(GL.ARRAY_BUFFER, mesh.vbo)
        gl.bufferData(GL.ARRAY_BUFFER, glBuf.ints(v, vn), vn * 4, GL.STREAM_DRAW)
        gl.bindBuffer(GL.ELEMENT_ARRAY_BUFFER, mesh.ibo)
        gl.bufferData(GL.ELEMENT_ARRAY_BUFFER, glBuf.ints(ix, inn), inn * 4, GL.STREAM_DRAW)
        gl.bindVertexArray(0)
        mesh.count = inn
    }

    // ================================================================ primitives

    /** Axis-aligned box. UVs follow the shader's tangent convention; [uvs] tiles per unit. */
    fun box(x0: Float, y0: Float, z0: Float, x1: Float, y1: Float, z1: Float, uvs: Float = 1f) {
        // +z
        var a = vert(x0, y0, z1, 0f, 0f, 1f, x0 * uvs, y0 * uvs); var b = vert(x1, y0, z1, 0f, 0f, 1f, x1 * uvs, y0 * uvs)
        var c = vert(x1, y1, z1, 0f, 0f, 1f, x1 * uvs, y1 * uvs); var d = vert(x0, y1, z1, 0f, 0f, 1f, x0 * uvs, y1 * uvs); quad(a, b, c, d)
        // -z
        a = vert(x1, y0, z0, 0f, 0f, -1f, -x1 * uvs, y0 * uvs); b = vert(x0, y0, z0, 0f, 0f, -1f, -x0 * uvs, y0 * uvs)
        c = vert(x0, y1, z0, 0f, 0f, -1f, -x0 * uvs, y1 * uvs); d = vert(x1, y1, z0, 0f, 0f, -1f, -x1 * uvs, y1 * uvs); quad(a, b, c, d)
        // +x
        a = vert(x1, y0, z1, 1f, 0f, 0f, -z1 * uvs, y0 * uvs); b = vert(x1, y0, z0, 1f, 0f, 0f, -z0 * uvs, y0 * uvs)
        c = vert(x1, y1, z0, 1f, 0f, 0f, -z0 * uvs, y1 * uvs); d = vert(x1, y1, z1, 1f, 0f, 0f, -z1 * uvs, y1 * uvs); quad(a, b, c, d)
        // -x
        a = vert(x0, y0, z0, -1f, 0f, 0f, z0 * uvs, y0 * uvs); b = vert(x0, y0, z1, -1f, 0f, 0f, z1 * uvs, y0 * uvs)
        c = vert(x0, y1, z1, -1f, 0f, 0f, z1 * uvs, y1 * uvs); d = vert(x0, y1, z0, -1f, 0f, 0f, z0 * uvs, y1 * uvs); quad(a, b, c, d)
        // +y
        a = vert(x0, y1, z1, 0f, 1f, 0f, x0 * uvs, -z1 * uvs); b = vert(x1, y1, z1, 0f, 1f, 0f, x1 * uvs, -z1 * uvs)
        c = vert(x1, y1, z0, 0f, 1f, 0f, x1 * uvs, -z0 * uvs); d = vert(x0, y1, z0, 0f, 1f, 0f, x0 * uvs, -z0 * uvs); quad(a, b, c, d)
        // -y
        a = vert(x0, y0, z0, 0f, -1f, 0f, x0 * uvs, z0 * uvs); b = vert(x1, y0, z0, 0f, -1f, 0f, x1 * uvs, z0 * uvs)
        c = vert(x1, y0, z1, 0f, -1f, 0f, x1 * uvs, z1 * uvs); d = vert(x0, y0, z1, 0f, -1f, 0f, x0 * uvs, z1 * uvs); quad(a, b, c, d)
    }

    /**
     * Box with rounded-looking edges: flat faces split near the edges, where the normals bend
     * towards the neighbouring face, so edges catch the light like a real bevel. [b] is the
     * width of that band.
     */
    fun bevelBox(cx: Float, cy: Float, cz: Float, hx: Float, hy: Float, hz: Float, b: Float = 0.05f, uvs: Float = 1f) {
        val h = floatArrayOf(hx, hy, hz)
        // faces: normal axis, sign; u axis, v axis chosen to match the box() UV convention
        for (face in 0 until 6) {
            val ax = when (face) { 0, 1 -> 2; 2, 3 -> 0; else -> 1 }
            val sg = if (face % 2 == 0) 1f else -1f
            val ua = when (ax) { 2 -> 0; 0 -> 2; else -> 0 }
            val va = when (ax) { 2 -> 1; 0 -> 1; else -> 2 }
            val bu = min(b, h[ua] * 0.45f); val bv = min(b, h[va] * 0.45f)
            val us = floatArrayOf(-h[ua], -h[ua] + bu, h[ua] - bu, h[ua])
            val vs = floatArrayOf(-h[va], -h[va] + bv, h[va] - bv, h[va])
            val base = verts
            for (j in 0..3) for (i in 0..3) {
                val p = FloatArray(3); val n = FloatArray(3)
                p[ax] = sg * h[ax]; p[ua] = us[i]; p[va] = vs[j]
                n[ax] = sg
                if (i == 0) n[ua] = -1f else if (i == 3) n[ua] = 1f
                if (j == 0) n[va] = -1f else if (j == 3) n[va] = 1f
                // uv: follow the convention of box()
                val px = cx + p[0]; val py = cy + p[1]; val pz = cz + p[2]
                val uu: Float; val vv: Float
                when (face) {
                    0 -> { uu = px; vv = py }; 1 -> { uu = -px; vv = py }
                    2 -> { uu = -pz; vv = py }; 3 -> { uu = pz; vv = py }
                    4 -> { uu = px; vv = -pz }; else -> { uu = px; vv = pz }
                }
                vert(px, py, pz, n[0], n[1], n[2], uu * uvs, vv * uvs)
            }
            // winding: the quad (i,j)->(i+1,j)->(i+1,j+1)->(i,j+1) faces +normal when u x v = +n
            val flip = when (face) { 0 -> false; 1 -> true; 2 -> true; 3 -> false; 4 -> true; else -> false }
            for (j in 0..2) for (i in 0..2) {
                val a = base + j * 4 + i; val bb = a + 1; val c = a + 5; val d = a + 4
                if (!flip) quad(a, bb, c, d) else quad(a, d, c, bb)
            }
        }
    }

    /**
     * Surface of revolution around the Y axis: [prof] holds (radius, y) pairs from bottom to top.
     * Normals come from the profile's slope; [uScale]/[vScale] set the texture tiling.
     */
    fun lathe(prof: FloatArray, seg: Int, uScale: Float = 1f, vScale: Float = 1f, a0: Float = 0f, a1: Float = (2 * PI).toFloat(), smooth: Boolean = true) {
        val np = prof.size / 2
        val closed = abs(a1 - a0 - 2 * PI.toFloat()) < 1e-3f
        val cols = seg + 1
        val base = verts
        var acc = 0f
        val vcoord = FloatArray(np)
        for (k in 1 until np) { val dr = prof[k * 2] - prof[k * 2 - 2]; val dy = prof[k * 2 + 1] - prof[k * 2 - 1]; acc += sqrt(dr * dr + dy * dy); vcoord[k] = acc }
        for (k in 0 until np) {
            val r = prof[k * 2]; val y = prof[k * 2 + 1]
            // slope from neighbours
            val k0 = max(0, k - 1); val k1 = min(np - 1, k + 1)
            val dr = prof[k1 * 2] - prof[k0 * 2]; val dy = prof[k1 * 2 + 1] - prof[k0 * 2 + 1]
            var nr = dy; var ny = -dr
            val l = sqrt(nr * nr + ny * ny).coerceAtLeast(1e-6f); nr /= l; ny /= l
            for (s in 0..seg) {
                val a = a0 + (a1 - a0) * s / seg
                val ca = cos(a); val sa = sin(a)
                vert(r * sa, y, r * ca, nr * sa, ny, nr * ca, s.toFloat() / seg * uScale, vcoord[k] * vScale)
            }
        }
        for (k in 0 until np - 1) for (s in 0 until seg) {
            val a = base + k * cols + s; val b = a + 1; val c = a + cols + 1; val d = a + cols
            quad(a, b, c, d)
        }
        if (!closed) return
    }

    /** Sphere (or ellipsoid via the transform). */
    fun sphere(r: Float, seg: Int = 16, rings: Int = 10, uScale: Float = 2f) {
        val prof = FloatArray((rings + 1) * 2)
        for (i in 0..rings) { val a = -PI.toFloat() / 2 + PI.toFloat() * i / rings; prof[i * 2] = cos(a) * r; prof[i * 2 + 1] = sin(a) * r }
        prof[0] = 0f; prof[rings * 2] = 0f
        lathe(prof, seg, uScale, 1f)
    }

    /** Cylinder along Y from [y0] to [y1], radii [r0] (bottom) and [r1] (top), with optional caps. */
    fun cylinder(r0: Float, r1: Float, y0: Float, y1: Float, seg: Int = 12, capBottom: Boolean = true, capTop: Boolean = true, uScale: Float = 1f) {
        lathe(floatArrayOf(r0, y0, r1, y1), seg, uScale, 1f)
        if (capTop && r1 > 0f) disc(r1, y1, seg, true)
        if (capBottom && r0 > 0f) disc(r0, y0, seg, false)
    }

    /** Flat disc in the XZ plane at height [y], facing up or down. */
    fun disc(r: Float, y: Float, seg: Int, up: Boolean) {
        val ny = if (up) 1f else -1f
        val c = vert(0f, y, 0f, 0f, ny, 0f, 0f, 0f)
        val base = verts
        for (s in 0..seg) { val a = 2 * PI.toFloat() * s / seg; vert(sin(a) * r, y, cos(a) * r, 0f, ny, 0f, sin(a) * r, cos(a) * r) }
        for (s in 0 until seg) if (up) tri(c, base + s, base + s + 1) else tri(c, base + s + 1, base + s)
    }

    /** Ring (torus) around the Y axis in the XZ plane: major radius [R], tube radius [r]. */
    fun torus(R: Float, r: Float, segU: Int = 16, segV: Int = 8) {
        val base = verts
        for (i in 0..segU) {
            val a = 2 * PI.toFloat() * i / segU; val ca = cos(a); val sa = sin(a)
            for (j in 0..segV) {
                val b = 2 * PI.toFloat() * j / segV; val cb = cos(b); val sb = sin(b)
                val nx = cb * sa; val ny = sb; val nz = cb * ca
                vert((R + r * cb) * sa, r * sb, (R + r * cb) * ca, nx, ny, nz, i.toFloat() / segU * 4f, j.toFloat() / segV)
            }
        }
        val cols = segV + 1
        for (i in 0 until segU) for (j in 0 until segV) {
            val a = base + i * cols + j; val b = a + cols; val c = b + 1; val d = a + 1
            quad(a, b, c, d)
        }
    }

    /**
     * Extrudes a star-shaped polygon (points around the origin, counter-clockwise in XY) between
     * z0 and z1, with caps. Sharp side edges (each side gets its own normal).
     */
    fun extrude(xs: FloatArray, ys: FloatArray, n: Int, z0: Float, z1: Float, capFront: Boolean = true, capBack: Boolean = true) {
        if (capFront) {
            val c = vert(0f, 0f, z1, 0f, 0f, 1f, 0f, 0f)
            val base = verts
            for (k in 0 until n) vert(xs[k], ys[k], z1, 0f, 0f, 1f, xs[k], ys[k])
            for (k in 0 until n) tri(c, base + k, base + (k + 1) % n)
        }
        if (capBack) {
            val c = vert(0f, 0f, z0, 0f, 0f, -1f, 0f, 0f)
            val base = verts
            for (k in 0 until n) vert(xs[k], ys[k], z0, 0f, 0f, -1f, -xs[k], ys[k])
            for (k in 0 until n) tri(c, base + (k + 1) % n, base + k)
        }
        for (k in 0 until n) {
            val k2 = (k + 1) % n
            val dx = xs[k2] - xs[k]; val dy = ys[k2] - ys[k]
            val l = sqrt(dx * dx + dy * dy).coerceAtLeast(1e-6f)
            val nx = dy / l; val ny = -dx / l
            val a = vert(xs[k], ys[k], z0, nx, ny, 0f, 0f, z0); val b = vert(xs[k2], ys[k2], z0, nx, ny, 0f, l, z0)
            val c = vert(xs[k2], ys[k2], z1, nx, ny, 0f, l, z1); val d = vert(xs[k], ys[k], z1, nx, ny, 0f, 0f, z1)
            quad(a, b, c, d)
        }
    }

    /** A cone along +Y (base at y0, tip at y1). */
    fun cone(r: Float, y0: Float, y1: Float, seg: Int = 8, cap: Boolean = false) {
        val base = verts
        val h = y1 - y0
        val sl = sqrt(r * r + h * h)
        for (s in 0..seg) {
            val a = 2 * PI.toFloat() * s / seg; val ca = cos(a); val sa = sin(a)
            val nx = sa * h / sl; val ny = r / sl; val nz = ca * h / sl
            vert(sa * r, y0, ca * r, nx, ny, nz, s.toFloat() / seg, 0f)
            val am = 2 * PI.toFloat() * (s + 0.5f) / seg
            vert(0f, y1, 0f, sin(am) * h / sl, ny, cos(am) * h / sl, (s + 0.5f) / seg, 1f)
        }
        for (s in 0 until seg) tri(base + s * 2, base + s * 2 + 2, base + s * 2 + 1)
        if (cap) disc(r, y0, seg, false)
    }

    /** A tube along a polyline (points x,y,z interleaved) of radius [r]. */
    fun tube(pts: FloatArray, r: Float, seg: Int = 6) {
        val np = pts.size / 3
        val base = verts
        for (k in 0 until np) {
            val k0 = max(0, k - 1); val k1 = min(np - 1, k + 1)
            var tx = pts[k1 * 3] - pts[k0 * 3]; var ty = pts[k1 * 3 + 1] - pts[k0 * 3 + 1]; var tz = pts[k1 * 3 + 2] - pts[k0 * 3 + 2]
            val tl = sqrt(tx * tx + ty * ty + tz * tz).coerceAtLeast(1e-6f); tx /= tl; ty /= tl; tz /= tl
            // a frame: pick a helper axis not parallel to the tangent
            var hx = 0f; var hy = 0f; var hz = 1f
            if (abs(tz) > 0.9f) { hx = 0f; hy = 1f; hz = 0f }
            var ax = ty * hz - tz * hy; var ay = tz * hx - tx * hz; var az = tx * hy - ty * hx
            val al = sqrt(ax * ax + ay * ay + az * az).coerceAtLeast(1e-6f); ax /= al; ay /= al; az /= al
            val bx = ty * az - tz * ay; val by = tz * ax - tx * az; val bz = tx * ay - ty * ax
            for (s in 0..seg) {
                val a = 2 * PI.toFloat() * s / seg; val ca = cos(a); val sa = sin(a)
                val nx = ax * ca + bx * sa; val ny = ay * ca + by * sa; val nz = az * ca + bz * sa
                vert(pts[k * 3] + nx * r, pts[k * 3 + 1] + ny * r, pts[k * 3 + 2] + nz * r, nx, ny, nz, s.toFloat() / seg, k.toFloat())
            }
        }
        val cols = seg + 1
        for (k in 0 until np - 1) for (s in 0 until seg) {
            val a = base + k * cols + s; val b = a + cols; val c = b + 1; val d = a + 1
            quad(a, d, c, b)
        }
    }
}
