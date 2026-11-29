package kt3

import kotlin.test.Test
import kotlin.test.assertTrue

/** "Противовес" really can be solved: one jumps the pit, the other drops onto the button and jumps out, both pass the gate. */
class CounterweightTest {
    @Test
    fun solvable() {
        val l = Levels.all.first { it.name == "Противовес" }
        for (diff in listOf(Diff.NORMAL, Diff.HARD)) {
            val sim = Sim(l, diff)
            var jumped = false; var hold = 0; var pressedAt = -1
            for (t in 0 until 1500) {
                var i0 = 0; var i1 = 0
                if (pressedAt < 0) {
                    // Spore runs and leaps the pit at its edge, then waits by it; Ion walks on, drops in and steps onto the button
                    if (!jumped) {
                        i1 = In.RIGHT
                        if (sim.px[SPORE] > 11.15f && sim.pground[SPORE] != 0) { jumped = true; hold = 20 }
                    } else if (sim.pground[SPORE] == 0 || sim.px[SPORE] < 15.2f) i1 = In.RIGHT
                    if (hold-- > 0) i1 = i1 or In.JUMP
                    i0 = when { sim.py[ION] < 10.5f -> In.RIGHT; sim.px[ION] > 13.2f -> In.LEFT; sim.px[ION] < 12.9f -> In.RIGHT; else -> 0 }
                    if (sim.buttonT[0] > 0) pressedAt = t
                } else {
                    // the button holds the gate: Spore walks off and hauls Ion out, then both go
                    i1 = In.RIGHT; i0 = In.RIGHT or (if (t - pressedAt < 18) In.JUMP else 0)
                }
                sim.step(i0, i1)
                if (sim.phase != Sim.PLAY) break
                if (sim.px[0] > 20f && sim.px[1] > 20f) break
            }
            assertTrue(pressedAt >= 0, "the button was pressed (diff $diff)")
            assertTrue(sim.phase != Sim.DEAD, "nobody died (diff $diff)")
            assertTrue(sim.px[0] > 20f && sim.px[1] > 20f, "both got through the gate (diff $diff): ${sim.px[0]}, ${sim.px[1]}")
        }
    }
}
