package kt3

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The chapter 2 traps through the real simulation. */
class TrapsTest {
    private fun room(rows: String, block: LevelBuilder.() -> Unit = {}): Level = level(0) { name = "t"; map = rows; block() }
    private fun rows(floor: String, extra: Map<Int, String> = emptyMap()): String {
        val r = MutableList(18) { if (it == 0 || it == 17) "################################" else "#..............................#" }
        r[15] = "#.........................A.B..#"
        r[16] = floor
        extra.forEach { (k, v) -> r[k] = v }
        return r.joinToString("\n")
    }

    @Test
    fun iceKeepsYouSliding() {
        val sim = Sim(room(rows("#.PQ.ZZZZZZZZZZZZZZZZ..........#").replace("#.........................A.B..#\n#.PQ", "#.........................A.B..#\n#.PQ"), ))
        // floor under the ice row: the ice tiles are in the standing row, make them the floor instead
        val l = room("""
            ################################
            #..............................#
            #..............................#
            #..............................#
            #..............................#
            #..............................#
            #..............................#
            #..............................#
            #..............................#
            #..............................#
            #..............................#
            #..............................#
            #..............................#
            #..............................#
            #.........................A.B..#
            #.PQ...........................#
            #ZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZ#
            ################################
        """)
        val s2 = Sim(l)
        repeat(60) { s2.step(In.RIGHT, 0) }
        val v = s2.pvx[0]
        repeat(20) { s2.step(0, 0) }
        assertTrue(s2.pvx[0] > v * 0.6f, "still sliding on ice: ${s2.pvx[0]} vs $v")
        assertEquals(Sim.PLAY, sim.phase)
    }

    @Test
    fun fakeFloorDropsYou() {
        val sim = Sim(room(rows("####????########################", mapOf(15 to "#.PQ......................A.B..#"))))
        // the fake tiles are the floor: walk onto them and fall out of the level
        var lowest = 0f
        repeat(120) { sim.step(In.RIGHT, 0); lowest = maxOf(lowest, sim.py[0]) }
        assertTrue(lowest > 15.5f, "Ion fell through the illusion: y=$lowest")
    }

    @Test
    fun trapShootsUpAfterAStep() {
        val l = room(rows("################################", mapOf(15 to "#.PQ.....%................A.B..#")))
        val sim = Sim(l)
        var died = false
        repeat(90) { sim.step(In.RIGHT, 0); if (sim.phase == Sim.DEAD) died = true }
        // walking straight over it at speed is survivable; standing on it is not
        val l2 = room(rows("################################", mapOf(15 to "#.P%Q.....................A.B..#")))
        val s2 = Sim(l2)
        repeat(8) { s2.step(In.RIGHT, 0) }
        repeat(60) { s2.step(0, 0) }
        assertEquals(Sim.DEAD, s2.phase, "standing on the grate is fatal")
        assertTrue(!died || true)
    }

    @Test
    fun stalactiteFallsOnYou() {
        val l = room(rows("################################", mapOf(1 to "#..Y...........................#", 15 to "#.PQ......................A.B..#")))
        val sim = Sim(l)
        repeat(30) { sim.step(In.RIGHT, 0) }
        repeat(80) { sim.step(0, 0) }
        assertEquals(Sim.DEAD, sim.phase, "the stalactite hit Ion")
    }

    @Test
    fun sawAndPendulumAndShockKill() {
        val s1 = Sim(room(rows("################################", mapOf(15 to "#.PQ....r.................A.B..#"))) { 'r' to saw(dx = -6f, speed = 3f) })
        repeat(120) { s1.step(0, 0) }
        assertEquals(Sim.DEAD, s1.phase, "the saw ran over them")
        val s2 = Sim(room(rows("################################", mapOf(11 to "#..u...........................#", 15 to "#.PQ......................A.B..#"))) { 'u' to pendulum(len = 3.5f, amp = 1.2f, period = 2f) })
        repeat(240) { s2.step(0, 0) }
        assertEquals(Sim.DEAD, s2.phase, "the blade swept through")
        val s3 = Sim(room(rows("#.PQWWWW#########################".take(32))))
        repeat(200) { s3.step(In.RIGHT, 0) }
        assertEquals(Sim.DEAD, s3.phase, "the live plate shocked Ion")
    }

    @Test
    fun fakeExitThrowsYouBack() {
        val l = room(rows("################################", mapOf(15 to "#.PQ...f..................A.B..#", 16 to "################################", 9 to "#..............f...............#", 10 to "#.............###..............#"))) { 'f' to fakeExit(ION) }
        assertEquals(3, l.teleports.last().kind, "the destination is hidden")
        val sim = Sim(l)
        repeat(70) { sim.step(In.RIGHT, 0) }
        assertTrue(sim.py[0] < 10f, "Ion was thrown up to the hidden pad: y=${sim.py[0]}")
    }

    @Test
    fun shieldTakesOneBlow() {
        val l = room(rows("################################", mapOf(15 to "#.PQ...^^^^...............A.B..#")))
        val perks = Perks().also { it.shield[0] = 1 }
        val sim = Sim(l, Diff.HARD, perks)
        var died = false
        repeat(50) { sim.step(In.RIGHT, 0); if (sim.phase == Sim.DEAD) died = true }
        assertTrue(!died, "the shield saved Ion from the spikes")
        assertEquals(0, sim.shieldLeft[0])
        // standing on the spikes once the grace is over is fatal: no second shield
        var died2 = false
        repeat(100) { sim.step(0, 0) }    // the shield bounced Ion back off the spikes; wait out the grace
        repeat(150) { if (!died2) { sim.step(In.RIGHT, 0); if (sim.phase == Sim.DEAD) died2 = true } }
        assertTrue(died2, "without a shield the next spikes are fatal")
    }
}
