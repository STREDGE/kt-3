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
    }
}
