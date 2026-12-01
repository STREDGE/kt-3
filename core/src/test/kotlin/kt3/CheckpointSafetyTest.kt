package kt3

import kotlin.test.Test
import kotlin.test.assertTrue

/** Every checkpoint flag stands where nothing can reach you, whatever the time. */
class CheckpointSafetyTest {
    @Test
    fun flagsAreSafe() {
        val problems = ArrayList<String>()
        for (l in Levels.all) {
            l.checkpoints.forEachIndexed { i, c ->
                val sim = Sim(l)
                val x = c.x + 0.5f - Phys.PW / 2; val y = c.y + 1f - Phys.PH
                for (p in 0..1) { sim.px[p] = x; sim.py[p] = y }
                var bad: String? = null
                var t0 = 0
                while (t0 < 900 && bad == null) { sim.tick = t0; bad = sim.unsafeReason(ION, 150) ?: sim.unsafeReason(SPORE, 150); t0 += 75 }
                if (bad != null) problems += "${l.index + 1} ${l.name}: flag ${i + 1} at (${c.x.toInt()},${c.y.toInt()}) unsafe: $bad"
            }
        }
        problems.forEach { println("UNSAFE $it") }
        assertTrue(problems.isEmpty(), problems.joinToString("\n"))
    }

    @Test
    fun worldWaitsAfterRespawn() {
        // reach the first flag of a chained level, then die: the world freezes until someone moves
        val l = Levels.all[30]
        val sim = Sim(l)
        var saved = false
        for (t in 0 until 1200) { sim.step(In.RIGHT, In.RIGHT); if (sim.checkpoint != null) { saved = true; break } }
        assertTrue(saved, "a checkpoint was saved on the way")
        // force a death and wait for the return
        val m = Sim::class.java.getDeclaredMethod("kill", Int::class.javaPrimitiveType, Int::class.javaPrimitiveType); m.isAccessible = true
        m.invoke(sim, 0, Cause.SPIKE)
        repeat(80) { sim.step(0, 0) }
        assertTrue(sim.hold && sim.phase == Sim.PLAY, "back at the checkpoint and holding")
        val t0 = sim.tick
        repeat(300) { sim.step(0, 0) }
        assertTrue(sim.tick == t0 && sim.phase == Sim.PLAY, "nothing moves while nobody does")
        sim.step(In.RIGHT, 0)
        assertTrue(!sim.hold && sim.tick == t0 + 1, "the first move starts the clock again")
        // both stand by the flag and can walk away from it
        val flag = l.checkpoints[sim.lastFlag]
        for (p in 0..1) assertTrue(kotlin.math.abs(sim.px[p] + Phys.PW / 2 - (flag.x + 0.5f)) < 1.2f, "player $p by the flag")
        repeat(30) { sim.step(In.RIGHT, In.RIGHT) }
        assertTrue(sim.phase == Sim.PLAY && sim.pground[0] != 0 && sim.pground[1] != 0, "both on their feet after the return")
    }

    @Test
    fun calmAroundTheFlagStopsBlades() {
        val r = MutableList(18) { if (it == 0 || it == 16 || it == 17) "################################" else "#..............................#" }
        r[15] = "#....c.....P..Q.........A.B....#"; r[12] = "#....h.........................#"
        val l = level(0) { name = "f"; map = r.joinToString("\n"); legend['h'] = firebar(len = 4f, spin = 2f) }
        val sim = Sim(l)
        // put Ion on the flag, then stand there while the fire sweeps through
        sim.px[0] = 5.5f - Phys.PW / 2; sim.py[0] = 16f - Phys.PH
        sim.step(0, 0)
        assertTrue(sim.inSafeZone(ION), "on the flag")
        var died = false
        repeat(600) { sim.step(0, 0); if (sim.phase == Sim.DEAD && sim.deadWho == ION) died = true }
        assertTrue(!died, "the fire passes through the calm around the flag")
        // a step outside the calm, the same fire kills
        val s2 = Sim(l); s2.px[0] = 8.2f; s2.py[0] = 16f - Phys.PH
        var died2 = false
        repeat(600) { s2.step(0, 0); if (s2.phase == Sim.DEAD && s2.deadWho == ION) died2 = true }
        assertTrue(died2, "outside the calm it is as deadly as ever")
    }
}
