package kt3

import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Third-person camera of the 3D mode.
 *
 * [FREE] (the default) is turned only by you, like in big shooters: a drag on the free part of
 * the screen swings it all the way round the hero and it stays where you leave it. Turned
 * towards the back cliff it rises over the hero instead of going into the rock.
 *
 * [BEHIND] hangs behind the hero, a little to the side of the back cliff so the valley opens up
 * ahead, and swings round (over the open side, never through the rock) when the hero runs the
 * other way for good; a drag looks around and drifts back a moment after you let go.
 *
 * Under low ceilings it drops to look along the passage; a spring arm pulls it in front of rock
 * that would hide the hero. Pinch to zoom.
 *
 * World space: X = map x, Y = -map y (up), Z across the band (+Z towards the open side).
 */
class Cam3 {
    companion object {
        /** Camera styles from the settings: turned by you; from the side; behind the hero, turning round by itself. */
        const val FREE = 0
        const val SIDE = 1
        const val BEHIND = 2
        const val FOV = 0.9f
        const val NEAR = 0.1f
        const val FAR = 420f
        private const val H = Band.HALF
        private const val PI_F = Math.PI.toFloat()
    }

    var style = FREE
    /** How fast a drag turns the free camera (1 = normal). */
    var sens = 1f
    /** The free camera's angles, set by your drags. */
    private var freeYaw = 0f; private var freePitch = 0.32f
    /** The level the spring arm and the headroom are measured against. */
    var level: Level? = null
    /** Smoothed point the camera looks at. */
    var tx = 0f; var ty = 0f; var tz = 0f
    var yaw = -1.9f; var pitch = 0.3f; var dist = 5.4f
    /** Which way the camera looks along the level: +1 towards +x, -1 towards -x. */
    var heading = 1f
        private set
    private var against = 0f
    /** Manual look-around added on top, fading back after a while. */
    private var userYaw = 0f; private var userPitch = 0f; private var userHold = 0f
    var zoom = 1f
    private var init = false
    private var lookAhead = 0f
    /** Length of the spring arm right now (shorter than [dist] when rock is in the way). */
    private var arm = 5.4f
    private var pitchCap = 1f

    var ex = 0f; var ey = 0f; var ez = 0f
    /** Shake (world units), added to both the eye and the target. */
    var jx = 0f; var jy = 0f
    val view = FloatArray(16); val proj = FloatArray(16); val vp = FloatArray(16)
    private val tmp = FloatArray(4)
    var aspect = 16f / 9f
    /** Forward along the ground (unit vector in world x/z): pushing the stick up walks this way. */
    var fwdX = 1f; var fwdZ = 0f
        private set
    private var shared = false
    /**
     * Two heroes on one screen: 1 while they keep together (the camera follows behind the pair
     * with the valley in view, like for one hero), 0 once they part (from the side, both in frame).
     */
    private var pair = 1f
    private var pairWant = 1f
    /** Swing towards the open side (radians, signed) that keeps rock from between the camera and the hero. */
    private var avoid = 0f
    private var avoidK = 0
    private val avoidLen = FloatArray(5)

    fun reset() { init = false; userYaw = 0f; userPitch = 0f; userHold = 0f; against = 0f; avoid = 0f; avoidK = 0 }

    /**
     * Follows the point ([fx], [fy], [fz]) in world space (on the hero's body). [vx] is the
     * hero's speed along x (map units/s). [spread] is the distance between the two heroes when
     * both share one screen (then [shared] is true).
     */
    fun update(dt: Float, fx: Float, fy: Float, fz: Float, vx: Float, facing: Int, spread: Float, shared: Boolean) {
        val d = dt.coerceIn(0f, 0.1f)
        this.shared = shared
        // a shared screen follows the pair from behind while they keep together, from the side once they part
        if (style == SIDE || !shared) pairWant = 0f
        else if (spread < 4.5f) pairWant = 1f else if (spread > 7.5f) pairWant = 0f
        if (!init) {
            tx = fx; ty = fy; tz = fz
            heading = if (facing < 0) -1f else 1f
            against = 0f
            pair = pairWant
            // the free camera starts behind the hero, looking the way it faces
            freeYaw = heading * -(PI_F / 2f + 0.32f); freePitch = 0.32f
            yaw = baseYaw(); pitch = basePitch(); dist = baseDist(spread); arm = dist
            lookAhead = 0f; pitchCap = 1f
            init = true
        }
        pair += (pairWant - pair) * (1f - exp(-d * 1.3f))
        // running the other way for a moment turns the camera round
        if (style == BEHIND && (!shared || pair > 0.5f)) {
            if (abs(vx) > 1.2f && vx * heading < 0f) against += d else against = max(0f, against - d * 2f)
            if (against > 0.45f) { heading = -heading; against = 0f }
        }
        val la = if (style == SIDE || free) 0f else heading * (abs(vx) / Phys.RUN).coerceIn(0f, 1f) * 1.2f * (if (shared) pair else 1f)
        lookAhead += (la - lookAhead) * (1f - exp(-d * 2.5f))
        val kx = 1f - exp(-d * 10f); val ky = 1f - exp(-d * 6f); val kz = 1f - exp(-d * 8f)
        tx += (fx + lookAhead - tx) * kx
        ty += (fy - ty) * ky
        tz += (fz - tz) * kz
        if (free) {
            // the free camera points exactly where you turned it
            userYaw = 0f; userPitch = 0f; userHold = 0f
            yaw = freeYaw; pitch = freePitch
        } else {
            // manual look-around decays back once released
            if (userHold > 0f) userHold -= d
            else { val k = 1f - exp(-d * 2.2f); userYaw -= userYaw * k; userPitch -= userPitch * k }
            // the swing between the two headings goes over the open side (through yaw 0), never through the cliff
            yaw += (baseYaw() - yaw) * (1f - exp(-d * 3.2f))
            pitch += (basePitch() - pitch) * (1f - exp(-d * 3f))
        }
        // stay below low ceilings: look along the passage instead of from above
        val cap = headroomPitch()
        pitchCap += (cap - pitchCap) * (1f - exp(-d * (if (cap < pitchCap) 9f else 2.5f)))
        dist += (baseDist(spread) - dist) * (1f - exp(-d * 2.5f))
        // rock behind the hero (a wall at the start of a level, a pillar): swing round it over the open side
        var k = 0
        if (style == BEHIND && (!shared || pair > 0.5f) && userHold <= 0f) {
            val p = min(pitch, pitchCap).coerceIn(-0.05f, 1.2f)
            for (i in 0..4) avoidLen[i] = clearAt(yaw + heading * i * 0.4f, p)
            k = -1
            // the smallest swing that frees the arm; back towards none only once that is clearly free
            for (i in 0..4) if (avoidLen[i] >= dist * (if (i < avoidK) 0.95f else 0.8f)) { k = i; break }
            if (k < 0) { k = 0; for (i in 1..4) if (avoidLen[i] > avoidLen[k] + 0.3f) k = i }
        }
        avoidK = k
        val aw = heading * k * 0.4f
        avoid += (aw - avoid) * (1f - exp(-d * (if (abs(aw) > abs(avoid)) 3.5f else 1.2f)))
        // the spring arm: in fast in front of rock, out slowly
        val want = clearance()
        arm += (want - arm) * (1f - exp(-d * (if (want < arm) 22f else 3f)))
        compute()
    }

    /** The free camera is on (a shared screen always follows the pair by itself). */
    private val free get() = style == FREE && !shared

    /** 0..1 with an ease, so the swing between "behind" and "side" starts and ends softly. */
    private val pairE get() = pair * pair * (3f - 2f * pair)
    private fun baseYaw(): Float = when {
        // (the blend from behind to the side also swings over the open side)
        shared -> -0.32f + (heading * -(PI_F / 2f + 0.32f) + 0.32f) * pairE
        style == SIDE -> -0.3f
        else -> heading * -(PI_F / 2f + 0.32f)
    }
    private fun basePitch() = if (shared) 0.36f - 0.06f * pairE else if (style == SIDE) 0.24f else 0.3f
    private fun baseDist(spread: Float): Float {
        val side = (9.5f + spread * 0.55f).coerceAtMost(26f)
        return (if (shared) side + (6.4f + spread * 0.6f - side) * pairE else if (style == SIDE) 8.5f else if (style == FREE) 6f else 5.4f) / zoom
    }

    /** Looks around: [dx], [dy] are the drag as fractions of the screen size. */
    fun drag(dx: Float, dy: Float) {
        if (free) {
            // a drag across the whole screen turns the camera about 200 degrees
            freeYaw -= dx * 3.5f * sens
            if (freeYaw > PI_F) freeYaw -= 2f * PI_F else if (freeYaw < -PI_F) freeYaw += 2f * PI_F
            freePitch = (freePitch + dy * 2.2f * sens).coerceIn(-0.1f, 1.25f)
            return
        }
        userYaw = (userYaw - dx * 3.2f).coerceIn(-1.6f, 1.6f)
        userPitch = (userPitch + dy * 1.8f).coerceIn(-0.3f, 0.75f)
        userHold = 1.5f
    }

    fun pinch(scale: Float) { zoom = (zoom * scale).coerceIn(0.6f, 1.7f) }

    // ---------------------------------------------------------------- what the camera may not enter
    private fun rockCell(cx: Int, cy: Int): Boolean {
        val lv = level ?: return false
        if (cy >= lv.rows) return true
        if (cy < 0) return false
        if (cx < 0 || cx >= lv.cols) return true
        return when (lv.tiles[cy * lv.cols + cx]) { T.SOLID, T.ICE, T.CONV_L, T.CONV_R -> true; else -> false }
    }

    /** Is a world point inside rock (with a margin for the near plane)? */
    private fun blocked(x: Float, y: Float, z: Float): Boolean {
        if (z < -H + 0.25f) return true
        if (z > H + 1.5f) return false
        return rockCell(floor(x).toInt(), floor(-y).toInt())
    }

    /** The highest pitch that keeps the camera under the ceiling above the hero. */
    private fun headroomPitch(): Float {
        val lv = level ?: return 1f
        if (style == SIDE || (shared && pair < 0.5f)) return 1f
        val cx = floor(tx).toInt(); val cxb = floor(tx + sin(yaw) * dist * 0.55f).toInt()
        val cy0 = floor(-ty).toInt()
        var room = 9f
        for (e in 0..1) {
            val c = if (e == 0) cx else cxb
            var cy = cy0 - 1
            while (cy >= cy0 - 7) {
                if (cy < 0) break
                if (rockCell(c, cy)) { room = min(room, -(cy + 1f) - ty); break }
                cy--
            }
        }
        if (lv.rows <= 0) return 1f
        val h = (room - 0.4f).coerceAtLeast(0.05f)
        return asin((h / dist).coerceIn(-0.25f, 0.99f)).coerceIn(-0.05f, 1.2f)
    }

    /** How long the arm may be before rock gets between the camera and the hero. */
    private fun clearance(): Float = clearAt(yaw + avoid + userYaw, armPitch())

    /** The pitch of the arm now (under the ceiling's cap). */
    private fun armPitch() = (min(pitch, pitchCap) + userPitch).coerceIn(-0.12f, 1.3f)

    /** The free length of an arm at yaw [y0] and pitch [p] (up to [dist]). */
    private fun clearAt(y0: Float, p: Float): Float {
        armDir(y0, p, dist, dirT)
        val dx = dirT[0]; val dy = dirT[1]; val dz = dirT[2]
        var s = 0.3f
        while (s < dist) {
            if (blocked(tx + dx * s, ty + dy * s, tz + dz * s)) return max(0.7f, s - 0.3f)
            s += 0.2f
        }
        return dist
    }

    private val dirT = FloatArray(3)

    /**
     * The unit direction from the target to the eye for yaw [y0] and pitch [p] at arm length
     * [len]. The eye never goes behind the back cliff: the chase cameras turn off it, the free one
     * rises over the hero instead (so it can be turned all the way round without a jump).
     */
    private fun armDir(y0: Float, p: Float, len: Float, out: FloatArray) {
        val cp = cos(p)
        if (!free) {
            val y = fixYaw(y0, p, len)
            out[0] = sin(y) * cp; out[1] = sin(p); out[2] = cos(y) * cp
            return
        }
        var hx = sin(y0) * cp; var hz = cos(y0) * cp; var vy = sin(p)
        val zMin = -H + 0.6f
        if (hz < 0f && len > 1e-3f && tz + hz * len < zMin) {
            val k = ((zMin - tz) / (hz * len)).coerceIn(0f, 1f)
            hx *= k; hz *= k
            val up = sqrt((1f - hx * hx - hz * hz).coerceAtLeast(0f))
            vy = if (vy >= 0f) up else -up
        }
        out[0] = hx; out[1] = vy; out[2] = hz
    }

    /** Turns the camera off the back cliff: its eye never goes behind z = -H. */
    private fun fixYaw(y0: Float, p: Float, len: Float): Float {
        if (style == SIDE || free) return y0
        val cp = cos(p) * len
        if (cp < 1e-3f) return y0
        val minCos = (-H + 0.6f - tz) / cp
        if (cos(y0) >= minCos) return y0
        val a = acos(minCos.coerceIn(-1f, 1f))
        return if (y0 < 0f) -a else a
    }

    /** Builds the matrices from the current state. */
    fun compute() {
        val p = armPitch()
        val len = if (init) arm else dist
        armDir(yaw + avoid + userYaw, p, len, dirT)
        ex = tx + jx + len * dirT[0]
        ey = ty + jy + len * dirT[1]
        ez = tz + len * dirT[2]
        M4.lookAt(view, ex, ey, ez, tx + jx, ty + jy, tz, 0f, 1f, 0f)
        M4.perspective(proj, FOV, aspect, NEAR, FAR)
        M4.mul(vp, proj, view)
        if (free) { fwdX = -sin(yaw); fwdZ = -cos(yaw) }
        else {
            val fx = tx - ex; val fz = tz - ez
            val l = sqrt(fx * fx + fz * fz)
            if (l > 1e-3f) { fwdX = fx / l; fwdZ = fz / l }
        }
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
     * What the player taps on: the ray through screen point (sx, sy) (0..1, y down) runs until
     * it meets rock inside the band (or the plane through the hero, [hz]). Writes map x, map y
     * (down) and z into [out]; returns false if it hits nothing near.
     */
    fun pick(sx: Float, sy: Float, out: FloatArray, hz: Float = tz): Boolean {
        val nx = sx * 2f - 1f; val ny = 1f - sy * 2f
        val f = 1f / kotlin.math.tan(FOV / 2f)
        // direction in camera space
        val cx = nx * aspect / f; val cy = ny / f; val cz = -1f
        // camera axes are the rows of the view matrix
        var dx = view[0] * cx + view[1] * cy + view[2] * cz
        var dy = view[4] * cx + view[5] * cy + view[6] * cz
        var dz = view[8] * cx + view[9] * cy + view[10] * cz
        val l = sqrt(dx * dx + dy * dy + dz * dz).coerceAtLeast(1e-6f)
        dx /= l; dy /= l; dz /= l
        var s = 0.3f
        var px = ex; var py = ey; var pz = ez
        while (s < 60f) {
            val x = ex + dx * s; val y = ey + dy * s; val z = ez + dz * s
            if (z in -H..H && rockCell(floor(x).toInt(), floor(-y).toInt())) {
                out[0] = px; out[1] = -py; out[2] = pz.coerceIn(-Band.WALK, Band.WALK)
                return true
            }
            if (z < -H) break
            px = x; py = y; pz = z
            s += 0.12f
        }
        // nothing solid: the plane across the band through the hero's depth
        if (abs(dz) > 1e-4f) {
            val t = (hz - ez) / dz
            if (t > 0f && t < 60f) { out[0] = ex + dx * t; out[1] = -(ey + dy * t); out[2] = hz; return true }
        }
        return false
    }

    /** Camera right and up vectors (world space) for billboards. */
    fun right(out: FloatArray) { out[0] = view[0]; out[1] = view[4]; out[2] = view[8] }
    fun up(out: FloatArray) { out[0] = view[1]; out[1] = view[5]; out[2] = view[9] }

    /** Is a world-space box (roughly) inside the view? Cheap test against the frustum planes. */
    private val planes = FloatArray(24)
    fun extractPlanes() {
        val m = vp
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

    fun distTo(x: Float, y: Float, z: Float): Float { val dx = x - ex; val dy = y - ey; val dz = z - ez; return sqrt(dx * dx + dy * dy + dz * dz) }
}
