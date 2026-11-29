package kt3

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Rhythm hints read the future of deterministic hazards correctly. */
class HintsTest {
    private fun room(r15: String, extra: Map<Int, String>, specs: Map<Char, Spec>): Level {
        val r = MutableList(18) { if (it == 0 || it == 16 || it == 17) "################################" else "#..............................#" }
        r[15] = r15; extra.forEach { (k, v) -> r[k] = v }
        return level(0) { name = "h"; map = r.joinToString("\n"); for ((c, s) in specs) legend[c] = s }
    }

    @Test
    fun waitThenGoUnderAPendulum() {
        // a blade swinging over the floor ahead of Ion: WAIT and GO alternate, and running on GO is safe
        val l = room("#P..Q..........................#", mapOf(11 to "#.......u......................#", 14 to "#.........................A.B..#"),
            mapOf('u' to pendulum(len = 3.9f, amp = 0.9f, period = 2.6f)))
        val sim = Sim(l)
        val hs = RhythmHints(l); val h = RhythmHints.Hint()
        val seen = HashSet<Int>()
        var tested = 0
        repeat(500) {
            sim.step(0, 0)
            hs.compute(sim, ION, sim.tick.toFloat(), h)
            seen += h.kind
            if (h.kind == 2 && tested < 5 && it % 7 == 0) {
                // follow the hint: run right from here, through the blade's sweep
                val run = Sim(l); run.load(sim.save())
                repeat(120) { run.step(In.RIGHT, 0) }
                assertTrue(run.phase != Sim.DEAD || run.deadWho != ION, "running on GO is safe")
                tested++
            }
        }
        assertTrue(1 in seen && 2 in seen, "both WAIT and GO were shown: $seen")
        assertTrue(tested > 0)
    }

    @Test
    fun jumpOverASawOnARail() {
        val l = room("#P..Q.r........................#", mapOf(14 to "#.........................A.B..#"), mapOf('r' to saw(dx = 4f, speed = 2f)))
        val sim = Sim(l)
        val hs = RhythmHints(l); val h = RhythmHints.Hint()
        var jump = false
        repeat(200) { sim.step(0, 0); hs.compute(sim, ION, sim.tick.toFloat(), h); if (h.kind == 3) jump = true }
        assertTrue(jump, "a saw sweeping the whole floor has to be jumped")
    }

    @Test
    fun jumpWhenABoltComes() {
        val l = room("#.P..Q......g..................#", mapOf(14 to "#.........................A.B..#"), mapOf('g' to turret(4, period = 1.2f, speed = 7f)))
        val sim = Sim(l)
        val hs = RhythmHints(l); val h = RhythmHints.Hint()
        var jump = false
        repeat(120) { sim.step(0, 0); hs.compute(sim, ION, sim.tick.toFloat(), h); if (h.kind == 3) jump = true }
        assertTrue(jump, "a bolt flying along the floor calls for a jump")
        assertEquals(31, l.cols - 1)
    }
}

class HintsSpeedTest {
    @Test
    fun cheapPerFrame() {
        val l = Levels.all[35]   // the clock tower: pendulums, guns and saws right at the start
        val sim = Sim(l)
        val hs = RhythmHints(l); val h = RhythmHints.Hint()
        repeat(30) { sim.step(In.RIGHT, In.RIGHT); hs.compute(sim, ION, sim.tick.toFloat(), h) }
        val t0 = System.nanoTime()
        var kinds = 0
        repeat(300) { sim.step(In.RIGHT, In.RIGHT); hs.compute(sim, ION, sim.tick.toFloat(), h); hs.compute(sim, SPORE, sim.tick.toFloat(), h); if (h.kind != 0) kinds++ }
        val ms = (System.nanoTime() - t0) / 1e6 / 300
        println("HINTS per frame (both players + sim step): ${"%.3f".format(ms)} ms, shown $kinds/300")
        assertTrue(ms < 3.0, "hints too slow: $ms ms")
    }
}

/** A sweeping laser over a walkway must leave a real gap to run through. */
class SweepGapTest {
    @Test
    fun everySweepLeavesTimeToCross() {
        for (l in Levels.all) for (o in l.spinLasers) {
            val sim = Sim(l, Diff.NORMAL)
            // the beam is dangerous to someone crossing below while it points into the lower half (with margins for jumps)
            val danger = Math.toRadians(160.0).toFloat()
            val perBeam = (2f * Math.PI.toFloat() / o.need) - danger
            val gap = perBeam / (kotlin.math.abs(o.dx) * sim.calm)
            assertTrue(gap >= 4f, "${l.index + 1} ${l.name}: a sweeping laser leaves only ${"%.1f".format(gap)} s to cross")
            val hard = perBeam / kotlin.math.abs(o.dx)
            assertTrue(hard >= 3.2f, "${l.index + 1} ${l.name}: on Hard only ${"%.1f".format(hard)} s")
        }
    }
}
