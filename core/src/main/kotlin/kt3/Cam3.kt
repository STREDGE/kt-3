package kt3

import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Third-person camera of the 3D mode. It hangs behind the hero's shoulder and swings round
 * when the hero turns for good (not on every twitch), so "right" always stays on the right of
 * the screen. A drag on the free part of the screen looks around; the camera drifts back on
 * its own a moment after you let go. Pinch to zoom.
 *
 * World space: X = map x, Y = -map y (up), Z towards the open front of the level.
 */
class Cam3 {
    companion object {
        /** Camera styles from the settings. */
        const val BEHIND = 0
        const val SIDE = 1
        const val FOV = 0.96f
        const val NEAR = 0.12f
        const val FAR = 90f
    }

    var style = BEHIND
    /** Smoothed point the camera looks at. */
    var tx = 0f; var ty = 0f; var tz = 0f
    var yaw = -0.85f; var pitch = 0.3f; var dist = 7.5f
    /** Which side of the hero the camera hangs on: -1 left (hero runs right), +1 right. */
    private var side = -1f
    private var faceAcc = -1f
    /** Manual look-around added on top, fading back after a while. */
    private var userYaw = 0f; private var userPitch = 0f; private var userHold = 0f
    var zoom = 1f
    private var init = false
    private var lookAhead = 0f

    var ex = 0f; var ey = 0f; var ez = 0f
    /** Shake (world units), added to both the eye and the target. */
    var jx = 0f; var jy = 0f
    val view = FloatArray(16); val proj = FloatArray(16); val vp = FloatArray(16)
    private val tmp = FloatArray(4)
    var aspect = 16f / 9f

    fun reset() { init = false; userYaw = 0f; userPitch = 0f; userHold = 0f }

    /**
     * Follows [fx], [fy] (world space, a point on the hero's body). [vx] is the hero's speed
     * along x (map units/s), [spread] the distance between the two heroes when both share one
     * screen (0 when the camera follows just one).
     */
    fun update(dt: Float, fx: Float, fy: Float, vx: Float, facing: Int, spread: Float, shared: Boolean) {
        val d = dt.coerceIn(0f, 0.1f)
        if (!init) {
            tx = fx; ty = fy; tz = 0f
            faceAcc = if (facing < 0) 1f else -1f
            side = faceAcc
            yaw = baseYaw(shared); pitch = basePitch(shared); dist = baseDist(shared, spread)
            lookAhead = 0f
            init = true
        }
        // turning round for good flips the camera to the other shoulder
        if (!shared && style == BEHIND) {
            faceAcc = (faceAcc - (vx / Phys.RUN) * d * 1.6f).coerceIn(-1f, 1f)
            if (faceAcc < -0.55f) side = -1f else if (faceAcc > 0.55f) side = 1f
        } else side = -1f
        val la = if (shared) 0f else (vx / Phys.RUN).coerceIn(-1f, 1f) * 1.1f
        lookAhead += (la - lookAhead) * (1f - exp(-d * 2.2f))
        val kx = 1f - exp(-d * 9f); val ky = 1f - exp(-d * 5f)
        tx += (fx + lookAhead - tx) * kx
        ty += (fy - ty) * ky
        tz += (0f - tz) * kx
        // manual look-around decays back once released
        if (userHold > 0f) userHold -= d
        else { val k = 1f - exp(-d * 2.4f); userYaw -= userYaw * k; userPitch -= userPitch * k }
        val ty0 = baseYaw(shared) * (if (side > 0f) -1f else 1f)
        yaw += (ty0 - yaw) * (1f - exp(-d * 2.6f))
        pitch += (basePitch(shared) - pitch) * (1f - exp(-d * 3f))
        dist += (baseDist(shared, spread) - dist) * (1f - exp(-d * 2.5f))
        compute()
    }

    private fun baseYaw(shared: Boolean) = when {
        shared -> -0.42f
        style == SIDE -> -0.3f
        else -> -0.85f
    }
    private fun basePitch(shared: Boolean) = if (shared) 0.26f else if (style == SIDE) 0.2f else 0.33f
    private fun baseDist(shared: Boolean, spread: Float) =
        (if (shared) (9.5f + spread * 0.55f).coerceAtMost(24f) else if (style == SIDE) 8f else 5.8f) / zoom

    /** Looks around: [dx], [dy] are the drag as fractions of the screen size. */
    fun drag(dx: Float, dy: Float) {
        userYaw = (userYaw - dx * 2.4f).coerceIn(-1.2f, 1.2f)
        userPitch = (userPitch + dy * 1.6f).coerceIn(-0.25f, 0.6f)
        userHold = 2.5f
    }

    fun pinch(scale: Float) { zoom = (zoom * scale).coerceIn(0.6f, 1.7f) }

    /** Builds the matrices from the current state. */
    fun compute() {
        val p = (pitch + userPitch).coerceIn(0.02f, 0.95f)
        var y = yaw + userYaw
        val cp = cos(p)
        // never swing behind the open front of the rock (the camera would be inside it)
        val minC = ((Z3.ZF + 0.9f) / (dist * cp)).coerceIn(0f, 0.999f)
        val lim = acos(minC)
        y = y.coerceIn(-lim, lim)
        ex = tx + jx + dist * sin(y) * cp
        ey = ty + jy + dist * sin(p)
        ez = tz + dist * cos(y) * cp
        M4.lookAt(view, ex, ey, ez, tx + jx, ty + jy, tz, 0f, 1f, 0f)
        M4.perspective(proj, FOV, aspect, NEAR, FAR)
        M4.mul(vp, proj, view)
    }

    /** Projects a world point to the screen (0..1, y down). Returns false behind the camera. */
    fun project(x: Float, y: Float, z: Float, out: FloatArray): Boolean {
        M4.xform(vp, x, y, z, tmp)
        if (tmp[3] <= 0.01f) return false
        out[0] = (tmp[0] / tmp[3]) * 0.5f + 0.5f
        out[1] = 0.5f - (tmp[1] / tmp[3]) * 0.5f
        return true
    }

    /** Distance-based size of a world unit on screen at a point, as a fraction of the screen height. */
    fun unitAt(x: Float, y: Float, z: Float): Float {
        M4.xform(vp, x, y, z, tmp)
        val w = tmp[3].coerceAtLeast(0.05f)
        return proj[5] / w * 0.5f
    }

    /**
     * Where the ray through screen point (sx, sy) (0..1, y down) meets the play plane z = 0,
     * in map coordinates (y down). Returns false if it does not.
     */
    fun pick(sx: Float, sy: Float, out: FloatArray): Boolean {
        val nx = sx * 2f - 1f; val ny = 1f - sy * 2f
        val f = 1f / kotlin.math.tan(FOV / 2f)
        // direction in camera space
        val cx = nx * aspect / f; val cy = ny / f; val cz = -1f
        // camera axes are the rows of the view matrix
        val dx = view[0] * cx + view[1] * cy + view[2] * cz
        val dy = view[4] * cx + view[5] * cy + view[6] * cz
        val dz = view[8] * cx + view[9] * cy + view[10] * cz
        if (abs(dz) < 1e-5f) return false
        val t = -ez / dz
        if (t <= 0f) return false
        out[0] = ex + dx * t; out[1] = -(ey + dy * t)
        return true
    }

    /** Camera right and up vectors (world space) for billboards. */
    fun right(out: FloatArray) { out[0] = view[0]; out[1] = view[4]; out[2] = view[8] }
    fun up(out: FloatArray) { out[0] = view[1]; out[1] = view[5]; out[2] = view[9] }

    /** Is a world-space box (roughly) inside the view? Cheap test against the frustum planes. */
    private val planes = FloatArray(24)
    fun extractPlanes() {
        val m = vp
        // rows of the matrix (column-major storage)
        fun r(i: Int, c: Int) = m[c * 4 + i]
        var k = 0
        for (s in 0 until 6) {
            val row = s / 2; val sg = if (s % 2 == 0) 1f else -1f
            var a = r(3, 0) + sg * r(row, 0); var b = r(3, 1) + sg * r(row, 1); var c = r(3, 2) + sg * r(row, 2); var d = r(3, 3) + sg * r(row, 3)
            val l = sqrt(a * a + b * b + c * c).coerceAtLeast(1e-6f)
            a /= l; b /= l; c /= l; d /= l
            planes[k] = a; planes[k + 1] = b; planes[k + 2] = c; planes[k + 3] = d; k += 4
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

    fun distTo(x: Float, y: Float, z: Float): Float { val dx = x - ex; val dy = y - ey; val dz = z - ez; return sqrt(dx * dx + dy * dy + dz * dz) }
}
