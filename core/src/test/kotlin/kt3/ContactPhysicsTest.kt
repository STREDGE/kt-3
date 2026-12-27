package kt3

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ContactPhysicsTest {
    private fun room(ceiling: Boolean = false, bank: Boolean = false) = level(0) {
        name = "Contacts"
        val rows = MutableList(18) { y ->
            if (y == 0 || y == 17) "#".repeat(32) else "#" + ".".repeat(30) + "#"
        }
        rows[16] = "#P.Q" + ".".repeat(25) + "AB#"
        rows[16] = rows[16].replaceRange(18, 19, "K")
        if (ceiling) rows[14] = rows[14].replaceRange(5, 9, "####")
        if (bank) rows[16] = rows[16].replaceRange(5, 9, "II##")
        map = rows.joinToString("\n")
    }

    @Test
    fun lastCentimetreOfFallMakesOneCompleteContact() {
        val s = Sim(room())
        val speed = 6f
        val gap = (speed + Phys.GRAV * Phys.DT) * Phys.DT + 0.01f
        s.py[ION] = 17f - Phys.PH - gap
        s.pvy[ION] = speed
        s.pair[ION] = 11
        s.by[0] = 17f - s.level.boxes[0].h - gap
        s.bvy[0] = speed
        s.step(0, 0)
        assertTrue(s.pground[ION] != 0 && s.bground[0] != 0)
        assertEquals(17f, s.py[ION] + Phys.PH, Phys.EPS)
        assertEquals(17f, s.by[0] + s.level.boxes[0].h, Phys.EPS)
        assertEquals(0f, s.pvy[ION])
        assertEquals(0f, s.bvy[0])
        assertEquals(0, s.pair[ION])
        assertEquals(2, s.events.count { it[0].toInt() == Ev.LAND })
        s.step(0, 0)
        assertTrue(s.events.none { it[0].toInt() == Ev.LAND })
    }

    @Test
    fun probeDoesNotAccelerateFreeFall() {
        val s = Sim(room())
        s.py[ION] = 10f
        s.by[0] = 10f
        repeat(18) { step ->
            s.step(0, 0)
            val n = step + 1
            val expected = 10f + Phys.GRAV * Phys.DT * Phys.DT * n * (n + 1) / 2f
            assertEquals(expected, s.py[ION], Phys.EPS)
            assertEquals(expected, s.by[0], Phys.EPS)
            assertEquals(0, s.pground[ION])
            assertEquals(0, s.bground[0])
        }
    }

    @Test
    fun jumpingUnderALowRoofStopsTheStackInEitherOrder() {
        for (lower in 0..1) for (inDepth in listOf(false, true)) {
            val upper = 1 - lower
            val s = Sim(room(ceiling = true)).apply { depth = inDepth }
            s.px.fill(6.1f)
            s.py[lower] = 17f - Phys.PH
            s.py[upper] = s.py[lower] - Phys.PH
            s.pground[lower] = Sim.TILE_REF + 17 * s.level.cols + 6
            s.pground[upper] = 3000 + lower
            s.step(if (lower == ION) In.JUMP else 0, if (lower == SPORE) In.JUMP else 0)
            assertEquals(15f, s.py[upper], Phys.EPS)
            assertEquals(Phys.PH, s.py[lower] - s.py[upper], Phys.EPS)
            assertEquals(0f, s.pvy[lower])
            val copy = Sim(s.level).apply { depth = inDepth; load(s.save()) }
            repeat(20) {
                s.step(0, 0)
                copy.step(0, 0)
                assertContentEquals(s.save(), copy.save())
                assertTrue(s.py[upper] >= 15f - Phys.EPS)
                assertTrue(s.py[lower] - s.py[upper] >= Phys.PH - Phys.EPS)
            }
        }
    }

    @Test
    fun stepOutOfPoolAlsoRaisesTheRider() {
        val s = Sim(room(bank = true))
        s.px.fill(7f - Phys.PW)
        s.py[ION] = 16f + Phys.POOL_TOP - Phys.PH
        s.py[SPORE] = s.py[ION] - Phys.PH
        s.pground[ION] = Sim.TILE_REF + 16 * s.level.cols + 6
        s.pground[SPORE] = 3000 + ION
        s.step(In.RIGHT, 0)
        assertEquals(16f, s.py[ION] + Phys.PH, Phys.EPS)
        assertEquals(s.py[ION], s.py[SPORE] + Phys.PH, Phys.EPS)
        assertEquals(3000 + ION, s.pground[SPORE])
    }
}
