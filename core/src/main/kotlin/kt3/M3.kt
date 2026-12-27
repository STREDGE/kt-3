package kt3

import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

/** 4x4 matrices as column-major FloatArray(16) (the layout OpenGL expects). */
object M4 {
    fun identity(m: FloatArray = FloatArray(16)): FloatArray { m.fill(0f); m[0] = 1f; m[5] = 1f; m[10] = 1f; m[15] = 1f; return m }

    /** out = a * b (out may not alias a or b). */
    fun mul(out: FloatArray, a: FloatArray, b: FloatArray): FloatArray {
        for (c in 0..3) for (r in 0..3) {
            out[c * 4 + r] = a[r] * b[c * 4] + a[4 + r] * b[c * 4 + 1] + a[8 + r] * b[c * 4 + 2] + a[12 + r] * b[c * 4 + 3]
        }
        return out
    }

    fun perspective(m: FloatArray, fovy: Float, aspect: Float, near: Float, far: Float): FloatArray {
        val f = 1f / tan(fovy / 2f)
        m.fill(0f)
        m[0] = f / aspect; m[5] = f
        m[10] = (far + near) / (near - far); m[11] = -1f
        m[14] = 2f * far * near / (near - far)
        return m
    }

    fun ortho(m: FloatArray, l: Float, r: Float, b: Float, t: Float, n: Float, f: Float): FloatArray {
        m.fill(0f)
        m[0] = 2f / (r - l); m[5] = 2f / (t - b); m[10] = -2f / (f - n)
        m[12] = -(r + l) / (r - l); m[13] = -(t + b) / (t - b); m[14] = -(f + n) / (f - n); m[15] = 1f
        return m
    }

    fun lookAt(m: FloatArray, ex: Float, ey: Float, ez: Float, cx: Float, cy: Float, cz: Float, ux: Float, uy: Float, uz: Float): FloatArray {
        var fx = cx - ex; var fy = cy - ey; var fz = cz - ez
        var l = 1f / sqrt(fx * fx + fy * fy + fz * fz); fx *= l; fy *= l; fz *= l
        var sx = fy * uz - fz * uy; var sy = fz * ux - fx * uz; var sz = fx * uy - fy * ux
        l = 1f / sqrt(sx * sx + sy * sy + sz * sz); sx *= l; sy *= l; sz *= l
        val ux2 = sy * fz - sz * fy; val uy2 = sz * fx - sx * fz; val uz2 = sx * fy - sy * fx
        m[0] = sx; m[4] = sy; m[8] = sz
        m[1] = ux2; m[5] = uy2; m[9] = uz2
        m[2] = -fx; m[6] = -fy; m[10] = -fz
        m[3] = 0f; m[7] = 0f; m[11] = 0f
        m[12] = -(sx * ex + sy * ey + sz * ez)
        m[13] = -(ux2 * ex + uy2 * ey + uz2 * ez)
        m[14] = fx * ex + fy * ey + fz * ez
        m[15] = 1f
        return m
    }

    /**
     * Model matrix: translate (tx, ty, tz), then rotate about Y ([ry]), X ([rx]) and Z ([rz]) — applied
     * to the object in the order Z, X, Y — then scale (sx, sy, sz).
     */
    fun trs(m: FloatArray, tx: Float, ty: Float, tz: Float, ry: Float = 0f, rx: Float = 0f, rz: Float = 0f, sx: Float = 1f, sy: Float = 1f, sz: Float = 1f): FloatArray {
        val cy = cos(ry); val sy0 = sin(ry); val cx = cos(rx); val sx0 = sin(rx); val cz = cos(rz); val sz0 = sin(rz)
        // R = Ry * Rx * Rz
        val r00 = cy * cz + sy0 * sx0 * sz0; val r01 = -cy * sz0 + sy0 * sx0 * cz; val r02 = sy0 * cx
        val r10 = cx * sz0; val r11 = cx * cz; val r12 = -sx0
        val r20 = -sy0 * cz + cy * sx0 * sz0; val r21 = sy0 * sz0 + cy * sx0 * cz; val r22 = cy * cx
        m[0] = r00 * sx; m[1] = r10 * sx; m[2] = r20 * sx; m[3] = 0f
        m[4] = r01 * sy; m[5] = r11 * sy; m[6] = r21 * sy; m[7] = 0f
        m[8] = r02 * sz; m[9] = r12 * sz; m[10] = r22 * sz; m[11] = 0f
        m[12] = tx; m[13] = ty; m[14] = tz; m[15] = 1f
        return m
    }

    /** Upper 3x3 inverse-transpose of [m] into [out] (column-major 3x3): transforms normals. */
    fun normal(out: FloatArray, m: FloatArray): FloatArray {
        val a = m[0]; val b = m[4]; val c = m[8]
        val d = m[1]; val e = m[5]; val f = m[9]
        val g = m[2]; val h = m[6]; val i = m[10]
        val A = e * i - f * h; val B = -(d * i - f * g); val C = d * h - e * g
        val det = a * A + b * B + c * C
        val inv = if (det != 0f) 1f / det else 0f
        // inverse-transpose = cofactor matrix / det, stored column by column
        out[0] = A * inv; out[1] = -(b * i - c * h) * inv; out[2] = (b * f - c * e) * inv
        out[3] = B * inv; out[4] = (a * i - c * g) * inv; out[5] = -(a * f - c * d) * inv
        out[6] = C * inv; out[7] = -(a * h - b * g) * inv; out[8] = (a * e - b * d) * inv
        return out
    }

    /** Transforms (x, y, z, 1) by [m] into out[0..3]. */
    fun xform(m: FloatArray, x: Float, y: Float, z: Float, out: FloatArray) {
        out[0] = m[0] * x + m[4] * y + m[8] * z + m[12]
        out[1] = m[1] * x + m[5] * y + m[9] * z + m[13]
        out[2] = m[2] * x + m[6] * y + m[10] * z + m[14]
        out[3] = m[3] * x + m[7] * y + m[11] * z + m[15]
    }
}

/** Small vector helpers on scalars. */
object V3 {
    fun len(x: Float, y: Float, z: Float) = sqrt(x * x + y * y + z * z)
}

/** Six inward-facing world-space planes, reused for camera and light projections. */
internal class Frustum3 {
    private val planes = FloatArray(24)
    fun set(m: FloatArray) {
        var k = 0
        for (s in 0 until 6) {
            val row = s / 2; val sg = if (s % 2 == 0) 1f else -1f
            var a = m[3] + sg * m[row]; var b = m[7] + sg * m[4 + row]; var c = m[11] + sg * m[8 + row]; var dd = m[15] + sg * m[12 + row]
            val l = sqrt(a * a + b * b + c * c).coerceAtLeast(1e-6f)
            a /= l; b /= l; c /= l; dd /= l
            planes[k] = a; planes[k + 1] = b; planes[k + 2] = c; planes[k + 3] = dd; k += 4
        }
    }
    fun visible(x0: Float, y0: Float, z0: Float, x1: Float, y1: Float, z1: Float): Boolean {
        for (s in 0 until 6) {
            val a = planes[s * 4]; val b = planes[s * 4 + 1]; val c = planes[s * 4 + 2]; val d = planes[s * 4 + 3]
            val px = if (a >= 0f) x1 else x0; val py = if (b >= 0f) y1 else y0; val pz = if (c >= 0f) z1 else z0
            if (a * px + b * py + c * pz + d < 0f) return false
        }
        return true
    }
}
