package kt3

import kotlin.math.cos
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class Cam3OrbitTest {
    private fun assertOrbit(cam: Cam3, yaw: Float, pitch: Float, distance: Float) {
        assertEquals(yaw, cam.yaw, 1e-5f)
        assertEquals(pitch, cam.pitch, 1e-5f)
        assertEquals(distance, cam.dist, 0.001f)
        // Check the actual eye relative to the moving target, not just stored options.
        assertEquals(distance * cos(pitch) * sin(yaw), cam.ex - cam.tx, 0.001f)
        assertEquals(distance * sin(pitch), cam.ey - cam.ty, 0.001f)
        assertEquals(distance * cos(pitch) * cos(yaw), cam.ez - cam.tz, 0.001f)
        assertEquals(-sin(yaw), cam.fwdX, 1e-5f)
        assertEquals(-cos(yaw), cam.fwdZ, 1e-5f)
    }

    @Test
    fun startsBroadsideAndKeepsTheManualOrbitThroughTurnsAndJumps() {
        val pitch = Math.toRadians(18.0).toFloat()
        for (facing in intArrayOf(-1, 1)) {
            val cam = Cam3().apply { level = Levels.all.first() }
            cam.update(0f, 4.5f, -15.77f, -Band.WALK, 0f, facing, 0f, false)
            assertOrbit(cam, 0f, pitch, 10f)
            cam.drag(0.08f, 0.025f)
            cam.pinch(0.8f)
            repeat(300) { cam.update(Phys.DT, 4.5f, -15.77f, 0f, 0f, facing, 0f, false) }
            val yaw = -0.08f * 3.5f
            val tilt = pitch + 0.025f * 2.2f
            for (direction in intArrayOf(1, -1)) {
                repeat(100) { step ->
                    val x = 4.5f + (if (direction == 1) step else 99 - step) * Phys.DT * 5f
                    val y = -15.77f + 2f * sin(step * Math.PI.toFloat() / 100)
                    val z = direction * Band.WALK * step / 100f
                    cam.update(Phys.DT, x, y, z, direction * 5f, direction, 0f, false)
                    assertOrbit(cam, yaw, tilt, 12.5f)
                }
                assertTrue(if (direction == 1) cam.tx > 11f else cam.tx < 6f)
            }
            cam.reset()
            cam.update(0f, 2.5f, -15.77f, 0f, 0f, -facing, 0f, false)
            assertOrbit(cam, yaw, tilt, 12.5f)
        }
    }
}
