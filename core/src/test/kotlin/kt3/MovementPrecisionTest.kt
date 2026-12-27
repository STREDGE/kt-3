package kt3

import kotlin.math.abs
import kotlin.math.sqrt
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class MovementPrecisionTest {
    private fun room(lift: Boolean = false, chain: Boolean = false, pads: Boolean = false): Level = level(0) {
        name = "Precision"
        val rows = MutableList(18) { y ->
            if (y == 0 || y == 17) "#".repeat(32) else "#" + ".".repeat(30) + "#"
        }
        rows[16] = "#..P....................Q....AB#"
        if (lift) {
            rows[11] = "#..####........................#"
            rows[15] = "#..M...........................#"
            'M' to platform(4, dy = -3f, speed = 3f)
        }
        if (chain) {
            rope = true
            tether = 7f
            rows[12] = "########.......................#"
        }
        if (pads) {
            rows[11] = rows[11].replaceRange(5, 6, "t")
            rows[13] = rows[13].replaceRange(10, 11, "t")
            't' to teleport()
        }
        map = rows.joinToString("\n")
    }

    // With initial fall speed 6, the feet reach the floor at the end of tick n.
    private fun falling(n: Int, diff: Int, depth: Boolean): Sim {
        val s = Sim(room(), diff)
        s.depth = depth
        s.pvy[ION] = 6f
        s.py[ION] = 17f - Phys.PH - (6f * n * Phys.DT + Phys.GRAV * Phys.DT * Phys.DT * n * (n + 1) / 2f - 0.045f)
        return s
    }

    @Test
    fun earlyTapAndHeldJumpKeepTheirHeightsAfterLanding() {
        for (depth in listOf(false, true)) for (held in listOf(false, true)) for (lead in 1..3) {
            val a = falling(lead, Diff.HARD, depth)
            repeat(lead) { a.step(if (it == 0 || held) In.JUMP else 0, 0) }
            assertTrue(a.pground[ION] != 0)
            val b = Sim(a.level, a.diff).apply { this.depth = depth; load(a.save()) }
            var top = a.py[ION]
            var jumps = 0
            repeat(55) {
                val input = if (held) In.JUMP else 0
                a.step(input, 0)
                b.step(input, 0)
                assertContentEquals(a.save(), b.save())
                top = minOf(top, a.py[ION])
                jumps += a.events.count { it[0].toInt() == Ev.JUMP }
            }
            assertEquals(1, jumps)
            assertEquals(if (held) 2.33828f else 0.71611f, 17f - Phys.PH - top, 0.001f, "lead=$lead held=$held")
        }
    }

    @Test
    fun jumpWindowIncludesItsLastTickAndExpiresImmediatelyAfter() {
        for (diff in listOf(Diff.NORMAL, Diff.HARD, Diff.NIGHTMARE)) for (late in 0..1) {
            val lead = Diff.buffer(diff) + late
            val s = falling(lead, diff, false)
            repeat(lead) { s.step(In.JUMP, 0) }
            assertTrue(s.pground[ION] != 0)
            s.step(In.JUMP, 0)
            assertEquals(late == 0, s.pjump[ION], "buffer diff=$diff late=$late")
            val edge = Sim(room(), diff)
            edge.py[ION] = 10f
            edge.pcoyote[ION] = Diff.coyote(diff)
            repeat(Diff.coyote(diff) - 1 + late) { edge.step(0, 0) }
            edge.step(In.JUMP, 0)
            assertEquals(late == 0, edge.pjump[ION], "edge diff=$diff late=$late")
        }
    }

    @Test
    fun risingLiftReversesBeforeCrushingStackedPartners() {
        for (lower in 0..1) {
            val upper = 1 - lower
            val s = Sim(room(lift = true))
            s.px[lower] = 4f; s.px[upper] = 4f
            s.py[lower] = s.platY(0) - Phys.PH
            s.py[upper] = s.py[lower] - Phys.PH
            s.pground[lower] = 1000; s.pground[upper] = 3000 + lower
            var reversed = false
            repeat(40) {
                s.step(0, 0)
                assertTrue(s.py[upper] >= 12f - Phys.EPS)
                assertTrue(s.py[lower] - s.py[upper] >= Phys.PH - Phys.EPS, "overlap at tick ${s.tick}")
                if (s.platDir[0] < 0) reversed = true
            }
            assertTrue(reversed)
        }
    }

    @Test
    fun teleportClearsTheOldBendOnTheSameTick() {
        val s = Sim(room(chain = true, pads = true))
        s.px[0] = 5.5f - Phys.PW / 2; s.py[0] = 12f - Phys.PH
        s.px[1] = 9.5f - Phys.PW / 2; s.py[1] = 14f - Phys.PH
        s.step(0, 0)
        assertTrue(s.events.any { it[0].toInt() == Ev.TELEPORT })
        val restored = Sim(s.level).apply { load(s.save()) }
        assertTrue(restored.chainCorner[0].isNaN())
        assertEquals(restored.tetherTension(), s.tetherTension(), 1e-5f)
        assertTrue(s.chainCorner[0].isNaN())
    }

    @Test
    fun chainMeterAccountsForTheBendAndDepth() {
        val s = Sim(room(chain = true)).apply { depth = true }
        s.px[0] = 5f - Phys.PW / 2; s.py[0] = 11f - Phys.PH / 2
        s.px[1] = 9f - Phys.PW / 2; s.py[1] = 14f - Phys.PH / 2
        s.pz[1] = 2f
        s.step(0, 0)
        val (cx, cy) = s.chainCorner
        assertTrue(cx.isFinite())
        fun segment(p: Int): Float {
            val x = s.px[p] + Phys.PW / 2 - cx
            val y = s.py[p] + Phys.PH / 2 - cy
            return sqrt(x * x + y * y)
        }
        val sum = segment(0) + segment(1)
        val expected = sqrt(sum * sum + 4f) / s.chainLen
        assertEquals(expected, s.tetherTension(), 1e-5f)
        val restored = Sim(s.level).apply { depth = true; load(s.save()) }
        assertEquals(expected, restored.tetherTension(), 1e-5f)
        s.reset()
        assertTrue(s.chainCorner[0].isNaN())
    }
}
