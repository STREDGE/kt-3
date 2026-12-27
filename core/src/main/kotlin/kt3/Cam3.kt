package kt3

import kotlin.math.abs
import kotlin.math.acos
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
 * [FREE] starts broadside, looking slightly down from the open side of the valley.
 * Drag to orbit and pinch to zoom. Walking or turning never resets the chosen orbit. Turned
 * towards the back cliff it rises over the hero instead of going into the rock.
 *
 * [BEHIND] hangs behind the hero, a little to the side of the back cliff so the valley opens up
 * ahead, and swings round (over the open side, never through the rock) when the hero runs the
 * other way for good; a drag looks around and drifts back a moment after you let go.
 *
 * It keeps the angle and the distance you chose: rock between it and the hero dissolves (in the
 * shader) instead of pulling it in. Only where its eye would end up inside the rock does it
 * give way, by the least it can (under the ceiling, or closer), smoothly and without flicking
 * back and forth. The point it looks at never goes into the rock over a low hole. Pinch to zoom.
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
        // Enclose the near-plane corners as well as the lens, even on a wide phone.
        private const val PAD = 0.18f
        private const val FRONT = H + 2f + PAD
        private const val PI_F = Math.PI.toFloat()
        private const val FREE_PITCH = PI_F * 18f / 180f
        private const val FREE_DISTANCE = 10f
        // Where the arm starts following the upper arc along the back cliff.
        private const val RISE = 0.4f
        private val RUN = sqrt(1f - RISE * RISE)
    }

    var style = FREE
    /** How fast a drag turns the free camera (1 = normal). */
    var sens = 1f
    /** The free camera's angles, set by your drags. */
    private var freeYaw = 0f; private var freePitch = FREE_PITCH
    /** The level whose rock the eye and the point it looks at keep out of. */
    var level: Level? = null
    /** Smoothed point the camera looks at. */
    var tx = 0f; var ty = 0f; var tz = 0f
    var yaw = freeYaw; var pitch = freePitch; var dist = FREE_DISTANCE
    /** Which way the camera looks along the level: +1 towards +x, -1 towards -x. */
    var heading = 1f
        private set
    private var against = 0f
    /** Manual look-around added on top, fading back after a while. */
    private var userYaw = 0f; private var userPitch = 0f; private var userHold = 0f
    var zoom = 1f
    private var init = false
    private var lookAhead = 0f
    /**
     * How far the eye gives way to rock: the arm lowered (radians) and pulled in (metres), as
     * smoothed and as wanted. Both 0 when the eye is where you put it.
     */
    private var drop = 0f; private var pull = 0f
    private var wantDrop = 0f; private var wantPull = 0f

    // Last requested position, before the final contact constraint. ex/ey/ez hold the
    // resolved position. Keeping them separate lets the eye slide and ease off a wall.
    private var lastLevel: Level? = null
    private var lastRange = 0f
    private var requestX = 0f; private var requestY = 0f; private var requestZ = 0f
    var ex = 0f; var ey = 0f; var ez = 0f
    /** Shake (world units), added to both the eye and the target. */
    var jx = 0f; var jy = 0f
    val view = FloatArray(16); val proj = FloatArray(16); val vp = FloatArray(16)
    private val tmp = FloatArray(4)
    var aspect = 16f / 9f
    /** Forward along the ground (unit vector in world x/z): pushing the stick up walks this way. */
    var fwdX = 0f; var fwdZ = -1f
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

    fun reset() { lastLevel = null; init = false; userYaw = 0f; userPitch = 0f; userHold = 0f; against = 0f; avoid = 0f; avoidK = 0; drop = 0f; pull = 0f; wantDrop = 0f; wantPull = 0f }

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
            // A respawn resets tracking and obstacle corrections, not the player's orbit.
            yaw = if (free) freeYaw else baseYaw()
            pitch = if (free) freePitch else basePitch()
            dist = baseDist(spread)
            lookAhead = 0f
            drop = 0f; pull = 0f; wantDrop = 0f; wantPull = 0f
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
        // (over the hero's head, but never up in the rock of a low passage)
        val fyC = max(min(fy, ceilingOver(fx, fy) - 0.3f), fy - 0.72f)
        tx += (fx + lookAhead - tx) * kx
        ty += (fyC - ty) * ky
        tz += (fz - tz) * kz
        if (free) {
            // the free camera points exactly where you turned it
            userYaw = 0f; userPitch = 0f; userHold = 0f
            avoid = 0f
            yaw = freeYaw; pitch = freePitch
        } else {
            // manual look-around decays back once released
            if (userHold > 0f) userHold -= d
            else { val k = 1f - exp(-d * 2.2f); userYaw -= userYaw * k; userPitch -= userPitch * k }
            // the swing between the two headings goes over the open side (through yaw 0), never through the cliff
            yaw += (baseYaw() - yaw) * (1f - exp(-d * 3.2f))
            pitch += (basePitch() - pitch) * (1f - exp(-d * 3f))
        }
        dist += (baseDist(spread) - dist) * (1f - exp(-d * 2.5f))
        // rock behind the hero (a wall at the start of a level, a pillar): swing round it over the open side
        var k = 0
        if (style == BEHIND && (!shared || pair > 0.5f) && userHold <= 0f) {
            val p = pitch.coerceIn(-0.05f, 1.2f)
            for (i in 0..4) avoidLen[i] = clearAt(yaw + heading * i * 0.4f, p)
            k = -1
            // the smallest swing that frees the arm; back towards none only once that is clearly free
            for (i in 0..4) if (avoidLen[i] >= dist * (if (i < avoidK) 0.95f else 0.8f)) { k = i; break }
            if (k < 0) { k = 0; for (i in 1..4) if (avoidLen[i] > avoidLen[k] + 0.3f) k = i }
        }
        avoidK = k
        val aw = heading * k * 0.4f
        avoid += (aw - avoid) * (1f - exp(-d * (if (abs(aw) > abs(avoid)) 3.5f else 1.2f)))
        // the eye gives way to rock only as much as it must: quickly while it is in the rock,
        // gently otherwise, and back to where you put it slowly
        solveEye()
        // On spawn there is no previous shot to blend from. Start with the arm
        // already adjusted so the lens does not retract twice and pass the hero.
        if (level !== lastLevel) { drop = wantDrop; pull = wantPull }
        val inRock = !eyeAt(yaw + avoid + userYaw, armPitch(), armLen(), 0.05f)
        // Once inside, close the last gap in about 50 ms per time constant.
        val give = if (inRock) 20f else 5f
        // (never faster than a calm swing: 1.5 radians, 6 metres a second)
        drop += ((wantDrop - drop) * (1f - exp(-d * (if (wantDrop > drop) give else 1.6f)))).coerceIn(-1.5f * d, 1.5f * d)
        pull += ((wantPull - pull) * (1f - exp(-d * (if (wantPull > pull) give else 1.6f)))).coerceIn(-6f * d, 6f * d)
        compute(d)
    }

    /** The pitch you asked for (the drag, the style). */
    private fun userP() = (pitch + userPitch).coerceIn(-0.12f, 1.3f)

    /** What it costs to give way by [dr] radians lower and [pl] metres closer: roughly how far the eye moves. */
    private fun cost(dr: Float, pl: Float) = dr * dist * 0.8f + pl

    /**
     * Where the eye goes: where you put it, if that is clear of rock (with some room, more when
     * coming back, so it does not flick); otherwise the cheapest clear way out (lower under the
     * ceiling, closer, or both), keeping the one it has while that stays clear and about as good.
     */
    private fun solveEye() {
        val y0 = yaw + avoid + userYaw
        val p0 = userP()
        val holding = wantDrop > 0f || wantPull > 0f
        if (eyeAt(y0, p0, dist, if (holding) 0.8f else 0.6f)) { wantDrop = 0f; wantPull = 0f; return }
        var bd = -1f; var bp = 0f; var bc = Float.MAX_VALUE
        fun tryIt(dr: Float, pl: Float): Boolean {
            val c = cost(dr, pl)
            if (c >= bc) return false
            if (!eyeAt(y0, (p0 - dr).coerceAtLeast(-0.12f), dist - pl, 0.6f)) return false
            bd = dr; bp = pl; bc = c
            return true
        }
        // lower, at the full length (under a ceiling: along the passage)
        var dr = 0.05f
        while (p0 - dr >= -0.12f - 1e-4f) { if (tryIt(dr, 0f)) break; dr += 0.05f }
        // closer, at your pitch
        val maxPull = (dist - 0.9f).coerceAtLeast(0f)
        var pl = 0.2f
        while (pl < bc && pl <= maxPull + 1e-4f) { if (tryIt(0f, pl)) break; pl += 0.2f }
        // both
        if (bd < 0f) {
            val dr2 = min(0.35f, (p0 + 0.12f).coerceAtLeast(0f))
            pl = 0.2f
            while (pl <= maxPull + 1e-4f) { if (tryIt(dr2, pl)) break; pl += 0.2f }
        }
        // nowhere clear: as close as it goes
        if (bd < 0f) { wantDrop = 0f; wantPull = maxPull; return }
        // keep the way out it has while that stays clear and is about as good
        if (holding && cost(wantDrop, wantPull) <= bc + 0.6f &&
            eyeAt(y0, (p0 - wantDrop).coerceAtLeast(-0.12f), dist - wantPull, 0.3f)) return
        wantDrop = bd; wantPull = bp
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
        if (free) return FREE_DISTANCE / zoom
        val distance = if (shared) side + (6.4f + spread * 0.6f - side) * pairE else if (style == SIDE) 8.5f else 5.4f
        return distance / zoom.coerceAtMost(1.7f)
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

    fun pinch(scale: Float) {
        // Keep the previous closest view (6 / 1.7 metres) with the wider initial framing.
        val maxZoom = if (free) FREE_DISTANCE * 1.7f / 6f else 1.7f
        zoom = (zoom * scale).coerceIn(0.6f, maxZoom)
    }

    // ---------------------------------------------------------------- what the camera may not enter
    private fun rockCell(cx: Int, cy: Int): Boolean {
        val lv = level ?: return false
        if (cy >= lv.rows) return true
        if (cy < 0) return false
        if (cx < 0 || cx >= lv.cols) return true
        return when (lv.tiles[cy * lv.cols + cx]) { T.SOLID, T.ICE, T.CONV_L, T.CONV_R -> true; else -> false }
    }

    /** Is a world point inside rock (with a margin for the near plane)? The outer face bulges up to 2 m out. */
    private fun blocked(x: Float, y: Float, z: Float): Boolean {
        if (z < -H + 0.25f) return true
        if (z > H + 2f) return false
        return rockCell(floor(x).toInt(), floor(-y).toInt())
    }

    /** Is the eye at yaw [y0], pitch [p], arm [len] clear of rock by [m] (up, down, either side)? */
    private fun eyeAt(y0: Float, p: Float, len: Float, m: Float): Boolean {
        armDir(y0, p, len, dirT)
        val x = tx + dirT[0] * len; val y = ty + dirT[1] * len; val z = tz + dirT[2] * len
        return !blocked(x, y, z) && !blocked(x + m, y, z) && !blocked(x - m, y, z) && !blocked(x, y + m, z) && !blocked(x, y - m, z)
    }

    /** World y of the rock over the point (x, y) (the ceiling above a hero's head), or far up. */
    private fun ceilingOver(x: Float, y: Float): Float {
        level ?: return 1e9f
        var best = 1e9f
        val left = floor(x - 0.3f).toInt()
        val right = floor(x + 0.3f).toInt()
        for (cx in left..right) {
            // from about the hero's middle upwards
            var cy = floor(-(y - 0.75f)).toInt() - 1
            val top = floor(-(y + 0.6f)).toInt()
            while (cy >= top) { if (rockCell(cx, cy)) { best = min(best, -(cy + 1f)); break }; cy-- }
        }
        return best
    }

    /** The pitch of the arm now (yours, lowered under rock). */
    private fun armPitch() = (userP() - drop).coerceAtLeast(-0.12f)

    /** The length of the arm now (yours, pulled in from rock). */
    private fun armLen() = (dist - pull).coerceAtLeast(0.8f)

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
        val cy = cos(y0)
        var horizontal = cp
        var vertical = sin(p)
        if (cy < 0f && len > 1e-3f) {
            // Maximum horizontal component before the unit arm reaches the back cliff.
            val limit = ((tz + H - 0.6f) / (-cy * len)).coerceAtLeast(0f)
            // Always lift over the hero. Switching arcs at pitch zero flipped the eye
            // below the floor as the ceiling solver lowered the arm.
            if (limit <= RUN) {
                if (horizontal > limit) {
                    horizontal = limit
                    vertical = sqrt(1f - limit * limit)
                }
            } else {
                // Near the horizon the arc has infinite slope. Approach it along its
                // tangent at (RUN, RISE) so a small pull cannot cause a large jump.
                val tangent = (1f - RUN * limit) / RISE
                if (vertical < tangent) {
                    vertical = tangent
                    horizontal = sqrt(1f - vertical * vertical)
                }
            }
        }
        out[0] = sin(y0) * horizontal; out[1] = vertical; out[2] = cy * horizontal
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

    /** Exact footprint, including a possible diagonal contact missed by the arm probes. */
    private fun clearEye(x: Float, y: Float, z: Float): Boolean {
        if (z < -H + PAD) return false
        if (z >= FRONT) return true
        for (cy in floor(-y - PAD).toInt()..floor(-y + PAD).toInt())
            for (cx in floor(x - PAD).toInt()..floor(x + PAD).toInt())
                if (rockCell(cx, cy)) return false
        return true
    }

    /** Move along one axis from a clear point. A small step can reach at most one wall. */
    private fun slide(x: Float, y: Float, z: Float, dx: Float, dy: Float): Float {
        if (clearEye(x + dx, y + dy, z)) return 1f
        var lo = 0f; var hi = 1f
        repeat(9) {
            val t = (lo + hi) * 0.5f
            if (clearEye(x + dx * t, y + dy * t, z)) lo = t else hi = t
        }
        return lo
    }

    /** Slide around the target in depth instead of crossing it when the character
     * overtakes the lens. Close to the ground leave more room. */
    private fun keepTargetClear(behind: Boolean) {
        val gap = (1.5f - abs(ey - ty - jy)).coerceIn(0.12f, 0.9f) - abs(ex - tx - jx)
        if (abs(ez - tz) < gap) ez = if (behind) max(-H + PAD, tz - gap) else tz + gap
    }

    /** Resolve the actual lens after smoothing and shake. The shader may fade scenery
     * between eye and target, but the lens itself always needs an air pocket. */
    private fun placeEye(x: Float, y: Float, z: Float, dt: Float, len: Float) {
        val dx = x - requestX; val dy = y - requestY; val dz = z - requestZ
        val continuous = level != null && level === lastLevel && dx * dx + dy * dy + dz * dz < 0.64f
        lastLevel = level
        if (continuous && dt == 0f && dx == 0f && dy == 0f && dz == 0f) return
        val ox = ex - requestX; val oy = ey - requestY; val oz = ez - requestZ
        requestX = x; requestY = y; requestZ = z
        if (level == null) { ex = x; ey = y; ez = z; return }
        if (continuous) {
            // Recover at most 2 m/s of accumulated displacement. Unobstructed motion
            // and player input pass through immediately, without a second camera lag.
            val px = ex; val py = ey; val pz = ez
            val remaining = sqrt(ox * ox + oy * oy + oz * oz)
            val k = if (remaining > 2f * dt) 1f - 2f * dt / remaining else 0f
            val nx = x + ox * k; val ny = y + oy * k; val nz = max(z + oz * k, -H + PAD)
            if (clearEye(nx, ny, nz)) {
                ex = nx; ey = ny; ez = nz
            } else {
                val plane = max(ez, nz)
                ex += (nx - ex) * slide(ex, ey, plane, nx - ex, 0f)
                ey += (ny - ey) * slide(ex, ey, plane, 0f, ny - ey)
                ez = if (clearEye(ex, ey, nz)) nz else FRONT
            }
            keepTargetClear(pz < tz)
            if (dt > 0f) limitContactMotion(px, py, pz, dt)
            return
        }
        // First frame, a large turn, or a discontinuity. Search back along the
        // requested view ray. Never interpolate from a different level or spawn.
        ex = x; ey = y; ez = max(z, -H + PAD)
        if (clearEye(ex, ey, ez)) return
        var r = len - 0.1f
        while (r >= 0.6f) {
            ex = tx + jx + dirT[0] * r; ey = ty + jy + dirT[1] * r; ez = tz + dirT[2] * r
            if (clearEye(ex, ey, ez)) return
            r -= 0.1f
        }
        // A short ray can still hit a side wall at spawn. Project it onto that wall
        // and keep the original viewing side, avoiding a long swing across the valley.
        ex = tx + jx; ey = ty + jy; ez = tz
        if (clearEye(ex, ey, ez)) {
            val sx = dirT[0] * 0.9f; val sy = dirT[1] * 0.9f
            ex += sx * slide(ex, ey, ez, sx, 0f)
            ey += sy * slide(ex, ey, ez, 0f, sy)
            ez = max(-H + PAD, tz + dirT[2] * 0.9f)
            keepTargetClear(dirT[2] < 0f)
        } else {
            // A shared target or teleport can place even the pivot inside rock.
            ez = FRONT
        }
    }

    /** The arm and the wall correction can both retract on the same tick. Limit
     * their combined zoom speed, allowing for the target's own motion at a teleport.
     * Each candidate must still fit outside the wall, including diagonal corners. */
    private fun limitContactMotion(px: Float, py: Float, pz: Float, dt: Float) {
        val x = tx + jx; val y = ty + jy
        val limit = 6.6f * dt
        if (abs(distTo(x, y, tz) - lastRange) <= limit) return
        val dx = ex - px; val dy = ey - py; val dz = ez - pz
        val ax = px - x; val ay = py - y; val az = pz - tz
        if (abs(sqrt(ax * ax + ay * ay + az * az) - lastRange) > limit) return
        var lo = 0f; var hi = 1f
        repeat(9) {
            val t = (lo + hi) * 0.5f
            val rx = ax + dx * t; val ry = ay + dy * t; val rz = az + dz * t
            val range = sqrt(rx * rx + ry * ry + rz * rz)
            if (abs(range - lastRange) <= limit && clearEye(px + dx * t, py + dy * t, pz + dz * t)) lo = t
            else hi = t
        }
        ex = px + dx * lo; ey = py + dy * lo; ez = pz + dz * lo
    }

    /** A draw pass can change the aspect ratio but must not advance camera recovery. */
    fun compute() = compute(0f)

    private fun compute(dt: Float) {
        val p = armPitch()
        val len = if (init) armLen() else dist
        armDir(yaw + avoid + userYaw, p, len, dirT)
        placeEye(tx + jx + len * dirT[0], ty + jy + len * dirT[1], tz + len * dirT[2], dt, len)
        lastRange = distTo(tx + jx, ty + jy, tz)
        M4.lookAt(view, ex, ey, ez, tx + jx, ty + jy, tz, 0f, 1f, 0f)
        M4.perspective(proj, FOV, aspect, NEAR, FAR)
        M4.mul(vp, proj, view)
        // Preserve the exact yaw in free space. At a wall walk along the actual
        // horizontal view direction, including the same shake on both endpoints.
        if (free && ex == requestX && ez == requestZ) { fwdX = -sin(yaw); fwdZ = -cos(yaw) }
        else {
            val fx = tx + jx - ex; val fz = tz - ez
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

    private val frustum = Frustum3()
    fun extractPlanes(matrix: FloatArray = vp) = frustum.set(matrix)
    fun visible(x0: Float, y0: Float, z0: Float, x1: Float, y1: Float, z1: Float) =
        frustum.visible(x0, y0, z0, x1, y1, z1)

    fun distTo(x: Float, y: Float, z: Float): Float { val dx = x - ex; val dy = y - ey; val dz = z - ez; return sqrt(dx * dx + dy * dy + dz * dz) }
}
