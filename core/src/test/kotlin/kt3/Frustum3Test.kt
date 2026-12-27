package kt3

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.math.abs

class Frustum3Test {
    @Test
    fun rejectsOnlyOutsideTheLightVolume() {
        val light = Frustum3()
        light.set(M4.ortho(FloatArray(16), -16f, 16f, -12f, 12f, 5f, 58f))
        assertTrue(light.visible(-20f, -14f, -60f, 20f, 14f, 0f))
        assertTrue(light.visible(16f, 12f, -8f, 17f, 13f, -4f))
        assertFalse(light.visible(16.1f, 0f, -10f, 20f, 1f, -9f))
        assertFalse(light.visible(-10f, -20f, -9f, 0f, -13f, -8f))
        assertFalse(light.visible(-1f, -1f, -70f, 1f, 1f, -59f))
        assertFalse(light.visible(-1f, -1f, -4f, 1f, 1f, 0f))
    }

    @Test
    fun rotatedLightKeepsEveryBoxWithAnInteriorCorner() {
        val light = Frustum3()
        val view = M4.lookAt(FloatArray(16), 19f, 22f, 14f, 2f, -4f, 0f, 0f, 1f, 0f)
        val proj = M4.ortho(FloatArray(16), -16f, 16f, -12f, 12f, 5f, 58f)
        val vp = M4.mul(FloatArray(16), proj, view)
        light.set(vp)
        val p = FloatArray(4)
        var kept = 0
        var culled = 0
        for (i in -24..24 step 3) for (j in -24..24 step 3) for (k in -6..6 step 3) {
            val x = i.toFloat(); val y = j.toFloat(); val z = k.toFloat()
            val visible = light.visible(x, y, z, x + 3f, y + 3f, z + 3f)
            if (visible) kept++ else culled++
            for (mask in 0..7) {
                M4.xform(vp, x + (mask and 1) * 3, y + (mask shr 1 and 1) * 3, z + (mask shr 2) * 3, p)
                if (abs(p[0]) < 1f && abs(p[1]) < 1f && abs(p[2]) < 1f) assertTrue(visible)
            }
        }
        assertTrue(kept > 0 && culled > 0)
    }
}
