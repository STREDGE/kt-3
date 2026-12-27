package kt3

import kotlin.math.abs
import kotlin.math.min

/** Allow one missed refresh with a little scheduling jitter, never a long stall. */
private fun maxSourceAge(hz: Float) = min(0.036f, 2.2f / hz)

/** Vsync may alternate a late frame with an on-time one. Judge the pair together,
 * ignoring shader warm-up and limiting how much a single hitch can count. */
internal class FramePacing3 {
    enum class Change { HOLD, REDUCE, RESTORE, PROMOTE }

    private companion object {
        const val SCALE_WINDOWS = 8      // at least 2.8 s of stable pacing
        const val PROFILE_WINDOWS = 16   // at least 5.6 s at this profile's full scale
    }

    private var warm = 0f
    private var elapsed = 0f
    private var frames = 0
    private var slow = 0
    private var fast = 0
    private var automatic = false
    private var retryGeneration = 0
    private var selection = 0
    private var trial = 0
    private var promoteAfter = PROFILE_WINDOWS

    private fun resetWindows() {
        elapsed = 0f; frames = 0; slow = 0; fast = 0
        trial = 0; promoteAfter = PROFILE_WINDOWS
    }

    fun reset() {
        resetWindows()
        warm = 0f; automatic = false; retryGeneration = 0
    }

    fun enabled(mode: Int, hz: Float) = hz >= 50f && (mode == 1 || mode == 0 && automatic)

    fun update(dt: Float, hz: Float, mode: Int, quality: Int = 0,
               preset: Quality3 = Quality3.HIGH, scale: Float = preset.maxScale): Change {
        if (dt <= 0f || dt > 0.25f || !dt.isFinite()) return Change.HOLD
        if (selection != quality) { selection = quality; resetWindows() }
        if (warm < 1.5f) { warm += dt; return Change.HOLD }
        val rate = hz.coerceIn(30f, 165f)
        elapsed += min(dt, 3f / rate)
        frames++
        if (elapsed < 0.35f) return Change.HOLD
        val load = elapsed * rate / frames
        elapsed = 0f; frames = 0
        slow = if (load > 1.18f) slow + 1 else 0
        fast = if (load < 1.06f) fast + 1 else 0
        if (retryGeneration > 0) retryGeneration--
        // A vsync-limited phone may look fast right up to a profile it cannot sustain.
        // Back off after each failed promotion, up to 22.4 s before another attempt.
        if (trial > 0) {
            trial--
            if (slow >= 2) {
                trial = 0
                promoteAfter = min(PROFILE_WINDOWS * 4, promoteAfter * 2)
            } else if (trial == 0) promoteAfter = PROFILE_WINDOWS
        }
        if (slow >= 2) {
            slow = 0
            // Avoid the extra target if even the next refresh will be too late to use it.
            if (mode == 0 && hz >= 50f && load <= rate * maxSourceAge(hz)) {
                if (!automatic && retryGeneration == 0) { automatic = true; return Change.HOLD }
            } else if (automatic) {
                automatic = false
                retryGeneration = PROFILE_WINDOWS
            }
            return Change.REDUCE
        }
        if (fast >= SCALE_WINDOWS) {
            if (quality == 0 && preset !== Quality3.HIGH && scale >= preset.maxScale - 0.01f) {
                if (fast < promoteAfter) return Change.HOLD
                fast = 0
                trial = PROFILE_WINDOWS
                return Change.PROMOTE
            }
            fast = 0
            return Change.RESTORE
        }
        return Change.HOLD
    }
}

/** A full static frame is eligible for exactly one subsequent refresh. */
internal class FrameSource3 {
    val vp = FloatArray(16)
    var shaderTime = 0f
        private set
    private var source: Sim? = null
    private var quality: Quality3? = null
    private var tick = 0
    private var time = 0f
    private var dark = false
    private var local = 0
    private var limitX = 0f; private var limitY = 0f
    private var ex = 0f; private var ey = 0f; private var ez = 0f
    private var px = 0f; private var py = 0f; private var pz = 0f

    fun clear() { source = null }

    fun prepare(cam: Cam3, tw: Int, th: Int, mx: Int, my: Int) {
        val sx = tw / (tw + 2f * mx); val sy = th / (th + 2f * my)
        cam.vp.copyInto(vp)
        for (k in 0..3) { vp[k * 4] *= sx; vp[k * 4 + 1] *= sy }
        // Keep 1/4 of each margin (at least two pixels) for filtering.
        limitX = 1f - 0.25f * (1f - sx)
        limitY = 1f - 0.25f * (1f - sy)
    }

    fun save(sim: Sim, cam: Cam3, q: Quality3, local: Int, dark: Boolean, time: Float) {
        source = sim; tick = sim.tick; quality = q
        this.local = local; this.dark = dark; this.time = time
        shaderTime = time % 1000f
        ex = cam.ex; ey = cam.ey; ez = cam.ez
        if (local >= 0) { px = sim.px[local]; py = sim.py[local]; pz = sim.pz[local] }
    }

    fun take(sim: Sim, cam: Cam3, q: Quality3, local: Int, dark: Boolean, time: Float, hz: Float): Boolean {
        val previous = source
        clear()
        if (previous !== sim || quality !== q || local != this.local || dark != this.dark) return false
        // Use the animation clock: a draw can have dt=0 while the view advances.
        val age = time - this.time
        if (!(age > 0f && age <= maxSourceAge(hz)) || time % 1000f < shaderTime || sim.tick - tick !in 0..2) return false
        // A teleport changes the cutout around the hero even while the eye is catching up.
        if (local >= 0 && (abs(sim.px[local] - px) > 2f || abs(sim.py[local] - py) > 2f || abs(sim.pz[local] - pz) > 2f)) return false
        val dx = cam.ex - ex; val dy = cam.ey - ey; val dz = cam.ez - ez
        if (abs(dx) + abs(dy) + abs(dz) > 0.6f) return false

        // Project the four new corner rays into the old, wider image. Test both
        // infinity and foreground in front of the hero: unlike a forward-vector
        // dot product this catches roll, zoom and sideways motion near a wall.
        val depth = 0.65f * cam.distTo(cam.tx + cam.jx, cam.ty + cam.jy, cam.tz)
        val ox = vp[0] * dx + vp[4] * dy + vp[8] * dz
        val oy = vp[1] * dx + vp[5] * dy + vp[9] * dz
        val ow = vp[3] * dx + vp[7] * dy + vp[11] * dz
        // A rapid zoom-in can fit all four corners but magnify too few source texels.
        if (ow > 0.06f * depth) return false
        val tx = 1f / cam.proj[0]; val ty = 1f / cam.proj[5]
        val v = cam.view
        for (i in 0..3) {
            val x = if (i and 1 == 0) -tx else tx
            val y = if (i < 2) -ty else ty
            val rx = v[0] * x + v[1] * y - v[2]
            val ry = v[4] * x + v[5] * y - v[6]
            val rz = v[8] * x + v[9] * y - v[10]
            val cx = vp[0] * rx + vp[4] * ry + vp[8] * rz
            val cy = vp[1] * rx + vp[5] * ry + vp[9] * rz
            val cw = vp[3] * rx + vp[7] * ry + vp[11] * rz
            if (!(abs(cx) <= limitX * cw && abs(cy) <= limitY * cw)) return false
            val w = cw * depth + ow
            if (!(abs(cx * depth + ox) <= limitX * w && abs(cy * depth + oy) <= limitY * w)) return false
        }
        return true
    }
}
