package kt3

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/** Glow shapes understood by [Shaders3.GLOW_FS]. */
object Gl3Fx {
    const val BLOB = 0
    const val BEAM = 1
    const val RING = 2
    const val SPARK = 3
    const val HARD_BEAM = 4
    const val SMOKE = 5
    const val HALO = 6
    const val DOT = 7
    /** Even light with soft edges: curtains, fences, strips across the band. */
    const val SHEET = 8
    /**
     * A wall of laser light across the band (on a [GlowBatch.sheet]): a dense row of beams over an
     * even glow, energy running along them. Reads as what it is: no gap anywhere to slip through.
     */
    const val CURTAIN = 9
}

/**
 * Light that is not geometry: glows, beams, sparks, smoke. Quads are built on the CPU each
 * frame (camera-facing, or flat on the floor) and drawn in one call per blend mode.
 */
class GlowBatch(private val gl: Gl, private val maxQuads: Int = 6000) {
    companion object { const val STRIDE = 7 }
    private val data = IntArray(maxQuads * 4 * STRIDE)
    private var quads = 0
    private val vao: Int
    private val vbo: Int
    private val ibo: Int
    private val buf = GlBuf(maxQuads * 4 * STRIDE * 4)
    private val rx = FloatArray(3); private val ux = FloatArray(3)
    var camX = 0f; var camY = 0f; var camZ = 0f

    init {
        vao = gl.genVertexArray(); gl.bindVertexArray(vao)
        vbo = gl.genBuffer(); gl.bindBuffer(GL.ARRAY_BUFFER, vbo)
        gl.bufferData(GL.ARRAY_BUFFER, null, data.size * 4, GL.STREAM_DRAW)
        val b = STRIDE * 4
        gl.enableVertexAttribArray(0); gl.vertexAttribPointer(0, 3, GL.FLOAT, false, b, 0)
        gl.enableVertexAttribArray(1); gl.vertexAttribPointer(1, 2, GL.FLOAT, false, b, 12)
        gl.enableVertexAttribArray(2); gl.vertexAttribPointer(2, 4, GL.UNSIGNED_BYTE, true, b, 20)
        gl.enableVertexAttribArray(3); gl.vertexAttribPointer(3, 4, GL.UNSIGNED_BYTE, true, b, 24)
        ibo = gl.genBuffer(); gl.bindBuffer(GL.ELEMENT_ARRAY_BUFFER, ibo)
        val idx = IntArray(maxQuads * 6)
        for (q in 0 until maxQuads) { val v = q * 4; val i = q * 6; idx[i] = v; idx[i + 1] = v + 1; idx[i + 2] = v + 2; idx[i + 3] = v; idx[i + 4] = v + 2; idx[i + 5] = v + 3 }
        gl.bufferData(GL.ELEMENT_ARRAY_BUFFER, GlBuf(idx.size * 4).ints(idx, idx.size), idx.size * 4, GL.STATIC_DRAW)
        gl.bindVertexArray(0)
    }

    fun free() { gl.deleteVertexArray(vao); gl.deleteBuffer(vbo); gl.deleteBuffer(ibo) }

    fun begin(cam: Cam3) { quads = 0; cam.right(rx); cam.up(ux); camX = cam.ex; camY = cam.ey; camZ = cam.ez }
    val count get() = quads

    private var cBits = 0; private var eBits = 0
    private fun style(col: Int, a: Float, shape: Int, bloom: Float, phase: Float) {
        val al = (a.coerceIn(0f, 1f) * 255f + 0.5f).toInt()
        cBits = ((col shr 16) and 255) or (((col shr 8) and 255) shl 8) or ((col and 255) shl 16) or (al shl 24)
        eBits = shape or ((bloom.coerceIn(0f, 1f) * 255f + 0.5f).toInt() shl 8) or (((phase * 255f).toInt() and 255) shl 16)
    }
    private fun v(x: Float, y: Float, z: Float, u: Float, w: Float) {
        val i = (quads * 4 + vi) * STRIDE
        data[i] = x.toRawBits(); data[i + 1] = y.toRawBits(); data[i + 2] = z.toRawBits()
        data[i + 3] = u.toRawBits(); data[i + 4] = w.toRawBits(); data[i + 5] = cBits; data[i + 6] = eBits
        vi++
    }
    private var vi = 0

    /** A camera-facing square of radius [r] at a world point. */
    fun blob(x: Float, y: Float, z: Float, r: Float, col: Int, a: Float, shape: Int = Gl3Fx.BLOB, bloom: Float = 1f, phase: Float = 0f) {
        if (quads >= maxQuads || a <= 0.003f) return
        style(col, a, shape, bloom, phase); vi = 0
        val ax = rx[0] * r; val ay = rx[1] * r; val az = rx[2] * r
        val bx = ux[0] * r; val by = ux[1] * r; val bz = ux[2] * r
        v(x - ax - bx, y - ay - by, z - az - bz, 0f, 0f)
        v(x + ax - bx, y + ay - by, z + az - bz, 1f, 0f)
        v(x + ax + bx, y + ay + by, z + az + bz, 1f, 1f)
        v(x - ax + bx, y - ay + by, z - az + bz, 0f, 1f)
        quads++
    }

    /** A camera-facing ellipse stretched along world axes x/y by [sx]/[sy]. */
    fun blobXY(x: Float, y: Float, z: Float, sx: Float, sy: Float, col: Int, a: Float, shape: Int = Gl3Fx.BLOB, bloom: Float = 1f) {
        if (quads >= maxQuads || a <= 0.003f) return
        style(col, a, shape, bloom, 0f); vi = 0
        v(x - sx, y - sy, z, 0f, 0f); v(x + sx, y - sy, z, 1f, 0f); v(x + sx, y + sy, z, 1f, 1f); v(x - sx, y + sy, z, 0f, 1f)
        quads++
    }

    /** A quad lying flat (XZ plane), e.g. light pooling on the floor or a ring around a flag. */
    fun flat(x: Float, y: Float, z: Float, rx0: Float, rz0: Float, col: Int, a: Float, shape: Int = Gl3Fx.BLOB, bloom: Float = 0.6f) {
        if (quads >= maxQuads || a <= 0.003f) return
        style(col, a, shape, bloom, 0f); vi = 0
        v(x - rx0, y, z + rz0, 0f, 0f); v(x + rx0, y, z + rz0, 1f, 0f); v(x + rx0, y, z - rz0, 1f, 1f); v(x - rx0, y, z - rz0, 0f, 1f)
        quads++
    }

    /** A quad in a vertical plane facing +z (decals on the back wall, door-shaped glows). */
    fun wall(x: Float, y: Float, z: Float, sx: Float, sy: Float, col: Int, a: Float, shape: Int = Gl3Fx.BLOB, bloom: Float = 0.8f, phase: Float = 0f) {
        if (quads >= maxQuads || a <= 0.003f) return
        style(col, a, shape, bloom, phase); vi = 0
        v(x - sx, y - sy, z, 0f, 0f); v(x + sx, y - sy, z, 1f, 0f); v(x + sx, y + sy, z, 1f, 1f); v(x - sx, y + sy, z, 0f, 1f)
        quads++
    }

    /**
     * A quad from map-plane point (ax, ay) to (bx, by), stretched across depth from [z0] to [z1]:
     * fences, curtains and bars that span the band. u runs along the line, v across depth.
     */
    fun sheet(ax: Float, ay: Float, bx: Float, by: Float, z0: Float, z1: Float, col: Int, a: Float, shape: Int = Gl3Fx.BLOB, bloom: Float = 0.8f, phase: Float = 0f) {
        if (quads >= maxQuads || a <= 0.003f) return
        style(col, a, shape, bloom, phase); vi = 0
        v(ax, ay, z0, 0f, 0f); v(bx, by, z0, 1f, 0f); v(bx, by, z1, 1f, 1f); v(ax, ay, z1, 0f, 1f)
        quads++
    }

    /** A beam from (x0,y0,z0) to (x1,y1,z1) of width [w], turned to face the camera. */
    fun beam(x0: Float, y0: Float, z0: Float, x1: Float, y1: Float, z1: Float, w: Float, col: Int, a: Float, shape: Int = Gl3Fx.BEAM, bloom: Float = 1f) {
        if (quads >= maxQuads || a <= 0.003f) return
        val dx = x1 - x0; val dy = y1 - y0; val dz = z1 - z0
        val mx = (x0 + x1) * 0.5f - camX; val my = (y0 + y1) * 0.5f - camY; val mz = (z0 + z1) * 0.5f - camZ
        // side vector: perpendicular to the beam and to the view direction
        var sx = dy * mz - dz * my; var sy = dz * mx - dx * mz; var sz = dx * my - dy * mx
        val l = sqrt(sx * sx + sy * sy + sz * sz)
        if (l < 1e-6f) return
        val k = w * 0.5f / l; sx *= k; sy *= k; sz *= k
        // extend a little past the ends so the rounded tips are not clipped
        val len = sqrt(dx * dx + dy * dy + dz * dz).coerceAtLeast(1e-4f)
        val e = w * 0.5f / len
        val ax = x0 - dx * e; val ay = y0 - dy * e; val az = z0 - dz * e
        val bx = x1 + dx * e; val by = y1 + dy * e; val bz = z1 + dz * e
        style(col, a, shape, bloom, 0f); vi = 0
        v(ax - sx, ay - sy, az - sz, 0f, 0f); v(bx - sx, by - sy, bz - sz, 1f, 0f)
        v(bx + sx, by + sy, bz + sz, 1f, 1f); v(ax + sx, ay + sy, az + sz, 0f, 1f)
        quads++
    }

    /** Sends everything added since [begin] to the GPU (once per frame, before [draw]). */
    fun upload() {
        if (quads <= 0) return
        val cnt = quads * 4 * STRIDE
        gl.bindBuffer(GL.ARRAY_BUFFER, vbo)
        // orphan the old storage so the driver need not wait for last frame's draws
        gl.bufferData(GL.ARRAY_BUFFER, null, data.size * 4, GL.STREAM_DRAW)
        gl.bufferSubData(GL.ARRAY_BUFFER, 0, buf.ints(data, cnt), cnt * 4)
    }

    /** Draws quads [from] until [to] with the current blend state. */
    fun draw(from: Int, to: Int) {
        val n = to - from
        if (n <= 0) return
        gl.bindVertexArray(vao)
        gl.drawElements(GL.TRIANGLES, n * 6, GL.UNSIGNED_INT, from * 6 * 4)
        gl.bindVertexArray(0)
    }
}

/**
 * Sparks, dust, smoke and droplets in 3D. Positions are in map units (y down) with a depth z,
 * so event code can be shared with the 2D renderer's recipes.
 */
class Particles3 {
    val n = 1400
    val x = FloatArray(n); val y = FloatArray(n); val z = FloatArray(n)
    val vx = FloatArray(n); val vy = FloatArray(n); val vz = FloatArray(n)
    val life = FloatArray(n); val max = FloatArray(n); val size = FloatArray(n); val color = IntArray(n); val grav = FloatArray(n)
    /** 0 glowing spark, 1 dust/smoke, 2 droplet. */
    val kind = IntArray(n)
    val alpha = FloatArray(n)
    private var next = 0
    private var seed = 4242

    fun rnd(): Float { seed = seed * 1103515245 + 12345; return ((seed ushr 8) and 0xFFFF) / 65536f }

    fun add(px: Float, py: Float, pz: Float, pvx: Float, pvy: Float, pvz: Float, l: Float, s: Float, c: Int, g: Float = 0f, k: Int = 0, a: Float = 1f) {
        val i = next; next = (next + 1) % n
        x[i] = px; y[i] = py; z[i] = pz; vx[i] = pvx; vy[i] = pvy; vz[i] = pvz
        life[i] = l; max[i] = l; size[i] = s; color[i] = c and 0xFFFFFF; grav[i] = g; kind[i] = k
        alpha[i] = a * (((c ushr 24) and 255).let { if (it == 0) 255 else it } / 255f)
    }

    fun burst(px: Float, py: Float, count: Int, speed: Float, l: Float, s: Float, c: Int, g: Float = 0f, k: Int = 0, pz: Float = 0f) {
        repeat(count) {
            // random direction on a sphere, a bit flattened in depth
            val u = rnd() * 2f - 1f; val a = rnd() * 2f * PI.toFloat()
            val r = sqrt(1f - u * u)
            val v = speed * (0.3f + rnd() * 0.7f)
            add(px, py, pz + (rnd() - 0.5f) * 0.2f, cos(a) * r * v, u * v, sin(a) * r * v * 0.7f, l * (0.6f + rnd() * 0.4f), s * (0.6f + rnd() * 0.6f), c, g, k)
        }
    }

    fun dust(px: Float, py: Float, count: Int, spread: Float, dir: Float = 0f, pz: Float = 0f) {
        repeat(count) {
            val side = if (dir != 0f) dir else (if (rnd() < 0.5f) -1f else 1f)
            add(px + (rnd() - 0.5f) * 0.2f, py - 0.03f, pz + (rnd() - 0.5f) * 0.5f, side * spread * (0.3f + rnd() * 0.7f), -0.25f - rnd() * 0.35f, (rnd() - 0.5f) * spread * 0.6f,
                0.5f + rnd() * 0.45f, 0.06f + rnd() * 0.05f, 0x968C82, -0.2f, 1, 0.3f)
        }
    }

    fun update(dt: Float) {
        for (i in 0 until n) {
            if (life[i] <= 0f) continue
            life[i] -= dt
            vy[i] += grav[i] * dt
            x[i] += vx[i] * dt; y[i] += vy[i] * dt; z[i] += vz[i] * dt
            val drag = if (kind[i] == 1) 0.94f else 0.985f
            vx[i] *= drag; vy[i] *= drag; vz[i] *= drag
        }
    }

    fun clear() { life.fill(0f) }

    /** Adds the live particles of [which] kinds to a glow batch. */
    fun emit(b: GlowBatch, sparks: Boolean) {
        for (i in 0 until n) {
            if (life[i] <= 0f) continue
            val isSpark = kind[i] == 0
            if (isSpark != sparks) continue
            val k = life[i] / max[i]
            when (kind[i]) {
                0 -> b.blob(x[i], -y[i], z[i], size[i] * (0.6f + 0.8f * k) * 1.8f, color[i], k * alpha[i], Gl3Fx.SPARK, 1f)
                1 -> b.blob(x[i], -y[i], z[i], size[i] * (1f + 1.6f * (1f - k)) * 1.6f, color[i], k * alpha[i], Gl3Fx.SMOKE, 1f, (i % 17) / 17f)
                else -> b.blob(x[i], -y[i], z[i], size[i] * 1.6f, color[i], (k * 1.5f).coerceAtMost(1f) * alpha[i], Gl3Fx.DOT, 1f)
            }
        }
    }
}
