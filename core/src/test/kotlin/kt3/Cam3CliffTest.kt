package kt3

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertTrue

/** Replay the original six-metre, over-the-shoulder setup for the rock regressions. */
internal fun Cam3.aimTowardCliff() {
    zoom = 10f / 6f
    drag((yaw + Math.PI.toFloat() / 2f + 0.32f) / 3.5f, (0.32f - pitch) / 2.2f)
}

class Cam3CliffTest {
    @Test
    fun crossingHorizontalPitchAtTheCliffKeepsTheEyeAboveTheHero() {
        val cam = Cam3().apply { aimTowardCliff() }
        fun frame() = cam.update(Phys.DT, 12f, -10f, -2f, 0f, 1, 0f, false)
        frame()
        val forwardX = cam.fwdX
        val forwardZ = cam.fwdZ
        val before = cam.ey
        cam.drag(0f, -0.15f)
        frame()
        assertTrue(cam.pitch < 0f)
        assertTrue(cam.ey > cam.ty && abs(cam.ey - before) < 0.3f)
        assertTrue(cam.fwdX == forwardX && cam.fwdZ == forwardZ)
    }

    @Test
    fun approachingTheCliffAtTheHorizonKeepsTheArmLengthWithoutASnap() {
        val cam = Cam3().apply { aimTowardCliff() }
        fun frame(z: Float) = cam.update(Phys.DT, 12f, -10f, z, 0f, 1, 0f, false)
        frame(3.3f)
        cam.drag(0.36f, -cam.pitch / 2.2f)
        frame(3.3f)
        repeat(100) {
            val x = cam.ex; val y = cam.ey; val z = cam.ez
            frame(3.3f - (it + 1) * 0.05f)
            assertTrue(cam.distTo(x, y, z) < 0.3f, "jump at step $it")
            assertTrue(abs(cam.distTo(cam.tx, cam.ty, cam.tz) - cam.dist) < 1e-4f)
            assertTrue(cam.ez >= -Band.HALF + 0.6f - 1e-4f)
        }
    }

    @Test
    fun approachingTheRightWallAtRunningSpeedKeepsTheEyeOutside() {
        val cam = Cam3().apply { aimTowardCliff() }
        val level = Levels.all[3]
        cam.level = level
        val y = -17f + Phys.PH / 2 + 0.75f
        fun frame(x: Float) = cam.update(Phys.DT, x, y, -2f, 5f, 1, 0f, false)
        frame(11.5f)
        cam.drag(0.9f, 0f)
        repeat(40) { frame(11.5f) }
        repeat(19 * 12) {
            val x = cam.ex; val ey = cam.ey; val z = cam.ez
            frame(11.5f + (it + 1) / 12f)
            assertTrue(cam.ex < level.cols - 1, "eye entered the wall at step $it")
            assertTrue(cam.distTo(x, ey, z) < 0.3f, "jump at step $it")
        }
    }
}
