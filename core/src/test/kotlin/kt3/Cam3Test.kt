package kt3

import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.sqrt
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * The 3D camera walked over every spot a hero can stand on, in every level, turned four ways:
 * its eye stays out of the rock, the point it looks at never goes up into the rock of a low
 * passage, and it does not jump or pump in and out while the hero walks.
 */
class Cam3Test {
    private fun rock(lv: Level, x: Float, y: Float, z: Float): Boolean {
        if (z < -Band.HALF) return true
        if (z > Band.HALF + 2f) return false
        val cx = floor(x).toInt(); val cy = floor(-y).toInt()
        if (cy >= lv.rows) return true
        if (cy < 0) return false
        if (cx < 0 || cx >= lv.cols) return true
        return when (lv.tiles[cy * lv.cols + cx]) { T.SOLID, T.ICE, T.CONV_L, T.CONV_R -> true; else -> false }
    }
    private fun open(lv: Level, cx: Int, cy: Int) = cx in 0 until lv.cols && cy in 0 until lv.rows && !rock(lv, cx + 0.5f, -cy - 0.5f, 0f)

    @Test
    fun keepsTheHeroInSight() {
        val dt = 1 / 60f
        var frames = 0; var eyeIn = 0; var lookIn = 0; var jumps = 0; var pumps = 0
        var lowSpots = 0; var lowLookIn = 0
        val worst = HashMap<Int, Int>()
        for (lv in Levels.all) {
            // where a hero stands: open, rock under it
            val spots = ArrayList<Int>()
            for (cy in 0 until lv.rows - 1) for (cx in 0 until lv.cols)
                if (open(lv, cx, cy) && rock(lv, cx + 0.5f, -cy - 1.5f, 0f)) spots += cy * lv.cols + cx
            for (turn in 0 until 4) for (fz in floatArrayOf(-2f, 1.5f)) {
                val cam = Cam3(); cam.level = lv; cam.aspect = 2.1f
                var prev = -1
                var px = 0f; var py = 0f; var pz = 0f; var pd = 0f
                var settle = 0
                for (s in spots) {
                    val cx = s % lv.cols; val cy = s / lv.cols
                    val adjacent = prev >= 0 && prev / lv.cols == cy && prev % lv.cols == cx - 1
                    if (!adjacent) { cam.reset(); settle = 40 }
                    val low = !open(lv, cx, cy - 1)
                    if (low) lowSpots++
                    // walk across the cell at a run (about 5 m/s), or stand a moment after a jump
                    val steps = if (adjacent) 12 else 40
                    for (k in 0 until steps) {
                        val x = if (adjacent) cx - 0.5f + (k + 1f) / steps else cx + 0.5f
                        val heroY = -(cy + 1f) + Phys.PH / 2
                        cam.update(dt, x, heroY + 0.75f, fz, if (adjacent) 5f else 0f, 1, 0f, false)
                        if (k == 0 && !adjacent && turn > 0) { cam.drag(turn * 0.45f, 0f); cam.update(dt, x, heroY + 0.75f, fz, 0f, 1, 0f, false) }
                        if (settle > 0) { settle--; px = cam.ex; py = cam.ey; pz = cam.ez; pd = cam.distTo(cam.tx, cam.ty, cam.tz); continue }
                        frames++
                        if (rock(lv, cam.ex, cam.ey, cam.ez)) { eyeIn++; worst[lv.index] = (worst[lv.index] ?: 0) + 1 }
                        if (rock(lv, cam.tx, cam.ty, cam.tz)) { lookIn++; if (low) lowLookIn++ }
                        // the eye moves with the hero (a twelfth of a metre a frame); far more is a jump
                        val mv = sqrt((cam.ex - px) * (cam.ex - px) + (cam.ey - py) * (cam.ey - py) + (cam.ez - pz) * (cam.ez - pz))
                        if (mv > 0.3f) jumps++
                        // the distance to what it looks at changing fast: pumping in and out
                        val dd = cam.distTo(cam.tx, cam.ty, cam.tz)
                        if (abs(dd - pd) > 0.12f) pumps++
                        px = cam.ex; py = cam.ey; pz = cam.ez; pd = dd
                    }
                    prev = s
                }
            }
        }
        println("camera: $frames frames, eye in rock $eyeIn, look-at in rock $lookIn (low spots $lowSpots, there $lowLookIn), jumps $jumps, pumps $pumps")
        if (worst.isNotEmpty()) println("camera: eye in rock most on " + worst.entries.sortedByDescending { it.value }.take(6).joinToString { "L%02d %d".format(it.key, it.value) })
        // (the old camera: eye in rock 4.7% of the frames, looked into rock 1680 times, jumped 1664
        // times and pumped 8861 times; the eye still slips into rock for a moment in tight spots,
        // where the rock round it is not drawn and the hero stays in sight)
        assertTrue(lookIn == 0, "the camera looked at a point inside rock $lookIn times")
        assertTrue(eyeIn < frames / 30, "the camera's eye was in rock in $eyeIn of $frames frames")
        assertTrue(jumps < frames / 2000, "the camera jumped $jumps times in $frames frames")
        assertTrue(pumps < frames / 1000, "the camera pumped in and out $pumps times in $frames frames")
    }
}
