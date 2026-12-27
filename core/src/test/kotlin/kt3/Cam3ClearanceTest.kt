package kt3

import kotlin.math.abs
import kotlin.math.floor
import kotlin.test.Test
import kotlin.test.assertTrue

/** Drive the same interpolated player positions, shake and shared framing as in play. */
class Cam3ClearanceTest {
    private val styles = intArrayOf(Cam3.FREE, Cam3.SIDE, Cam3.BEHIND)
    private val origin = FloatArray(4)

    private fun inRock(level: Level, x: Float, y: Float, z: Float): Boolean {
        if (z < -Band.HALF) return true
        if (z > Band.HALF + 2f || y > 0f) return false
        return when (level.tile(floor(x).toInt(), floor(-y).toInt())) {
            T.SOLID, T.ICE, T.CONV_L, T.CONV_R -> true
            else -> false
        }
    }

    private fun frame(view: View3D, sim: Sim, local: Int, dt: Float, time: Float) {
        view.update(sim, dt, time, local)
        val cam = view.cam
        fun context() = "level=${sim.level.index} tick=${sim.tick} style=${cam.style} local=$local " +
            "eye=(${cam.ex}, ${cam.ey}, ${cam.ez})"
        if (inRock(sim.level, cam.ex, cam.ey, cam.ez)) error("Inside rock after update: ${context()}")
        // Render3D recomputes the view after setting the aspect ratio.
        val x = cam.ex; val y = cam.ey; val z = cam.ez
        cam.aspect = 640f / 300f
        cam.compute()
        assertTrue(x == cam.ex && y == cam.ey && z == cam.ez, "Draw moved the eye: ${context()}")
        for (i in -1..1) for (j in -1..1) {
            if (inRock(sim.level, cam.ex + i * 0.17f, cam.ey + j * 0.17f, cam.ez - 0.17f))
                error("Near plane touches rock at draw: ${context()}")
        }
        M4.xform(cam.view, cam.ex, cam.ey, cam.ez, origin)
        if (cam.vp.any { !it.isFinite() } || (0..2).any { !(abs(origin[it]) < 1e-4f) }) {
            error("View does not match the eye: ${context()}")
        }
    }

    @Test
    fun spawnByTheLeftWallKeepsTheHeroFacingForward() {
        val sim = Sim(Levels.all.first()).apply { depth = true }
        val view = View3D()
        view.cam.aimTowardCliff()
        repeat(180) { k ->
            frame(view, sim, ION, Phys.DT, k * Phys.DT)
            assertTrue(view.cam.fwdX > 0.9f, "Left wall reversed the initial view at frame $k")
        }
    }

    @Test
    fun tightSpawnKeepsTheLensOnTheRequestedSide() {
        val sim = Sim(Levels.all[21]).apply { depth = true }
        val view = View3D()
        view.cam.aimTowardCliff()
        repeat(60) { k ->
            frame(view, sim, ION, if (k == 0) 0f else Phys.DT, k * Phys.DT)
            val cam = view.cam
            assertTrue(cam.ez < cam.tz && cam.ex < cam.tx, "Camera changed sides at frame $k")
            assertTrue(cam.distTo(cam.tx, cam.ty, cam.tz) in 0.55f..1.5f)
        }
    }

    @Test
    fun stickFollowsTheVisibleDirectionWhenBackedAgainstAWall() {
        val cam = Cam3().apply { level = Levels.all.first(); aimTowardCliff() }
        repeat(180) { k ->
            cam.jx = if (k % 2 == 0) 0.04f else -0.04f
            cam.update(Phys.DT, 1.5f + k / 12f, -15.77f, 0f, 5f, 1, 0f, false)
            val x = -cam.view[2]; val z = -cam.view[10]
            val horizontal = kotlin.math.sqrt(x * x + z * z)
            assertTrue(horizontal > 0f)
            assertTrue((cam.fwdX * x + cam.fwdZ * z) / horizontal > 0.9999f, "Wrong heading at frame $k")
        }
    }

    @Test
    fun everySpawnIsClearFromTheFirstFrame() {
        for (lv in Levels.all) {
            val sim = Sim(lv).apply { depth = true }
            for (style in styles) for (local in intArrayOf(ION, SPORE, -1)) {
                val view = View3D()
                view.cam.style = style
                frame(view, sim, local, 0f, 0f)
                frame(view, sim, local, Phys.DT, Phys.DT)
            }
        }
    }

    @Test
    fun runJumpTurnZoomAndShakeInNarrowAndOpenLevels() {
        for (index in intArrayOf(0, 2, 15, 30, 44, 53, 58)) for (style in styles) {
            val sim = Sim(Levels.all[index]).apply { depth = true }
            val view = View3D()
            view.cam.style = style
            frame(view, sim, ION, Phys.DT, 0f)
            repeat(180) { tick ->
                sim.capturePrev()
                val jump = if (tick in 13..23) In.JUMP else 0
                sim.step(In.stick(jump, if (tick < 90) 0.6f else -0.6f, if (tick < 72) -0.8f else 0.8f), 0)
                if (tick % 45 == 0) view.shake = 1f
                if (tick in 15..35) view.cam.pinch(1.05f)
                if (tick in 80..110) view.cam.pinch(0.95f)
                for (sub in 1..2) {
                    view.alpha = sub * 0.5f
                    view.cam.drag(0.012f, if (tick % 60 < 30) -0.006f else 0.006f)
                    frame(view, sim, if (tick < 120) ION else -1, Phys.DT / 2, (tick + view.alpha) * Phys.DT)
                }
            }
        }
    }

    @Test
    fun teleportAcrossSolidFloorsNeverPutsTheEyeInsideThem() {
        val lv = Levels.all[15] // Телепорты
        val pad = lv.teleports.maxBy { it.y }
        for (style in styles) for (local in intArrayOf(ION, -1)) {
            val sim = Sim(lv).apply { depth = true }
            sim.px[ION] = pad.x + 0.5f - Phys.PW / 2
            sim.py[ION] = pad.y + 1f - Phys.PH
            sim.capturePrev()
            val view = View3D()
            view.cam.style = style
            frame(view, sim, local, Phys.DT, 0f)
            sim.step(0, 0)
            assertTrue(sim.events.any { it[0].toInt() == Ev.TELEPORT && it[3].toInt() == ION })
            view.shake = 1f
            repeat(90) { k ->
                view.alpha = if (k == 0) 0.5f else 1f
                frame(view, sim, local, Phys.DT, (k + 1) * Phys.DT)
            }
        }
    }
}
