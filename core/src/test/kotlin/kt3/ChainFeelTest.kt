package kt3

import kotlin.math.abs
import kotlin.math.floor
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The chain of chapter 2: a braced player really holds, hauling still works, nobody is pulled into rock. */
class ChainFeelTest {
    // Ion braced on a ledge, Spore walks off its edge and hangs over a pit of spikes
    private val drop = """
            ################################
            #..............................#
            #..............................#
            #..............................#
            #..............................#
            #..............................#
            #..............................#
            #..............................#
            #..........A.B.................#
            #.....PQ...#####...............#
            ########.......................#
            #..............................#
            #..............................#
            #..............................#
            #..............................#
            #..............................#
            #..............................#
            ^^^^^^^^^^^^^^^^^^^^^^^^^^^^^^^^
        """

    private fun hanging(): Sim {
        val sim = Sim(level(0) { name = "t"; map = drop; tether = 3f; rope = true })
        repeat(60) { sim.step(0, In.RIGHT) }
        repeat(120) { sim.step(0, 0) }
        assertTrue(sim.pground[ION] != 0 && sim.pground[SPORE] == 0, "Ion stands braced, Spore hangs")
        return sim
    }

    @Test
    fun bracedPlayerHoldsAHangingPartner() {
        val sim = hanging()
        val x0 = sim.px[ION]
        // twenty seconds of doing nothing: before, the hanging weight slid Ion 0.77 tiles to the edge in ten
        repeat(1200) { sim.step(0, 0) }
        assertEquals(Sim.PLAY, sim.phase, "nobody fell")
        assertTrue(abs(sim.px[ION] - x0) < 0.02f, "Ion held still: ${x0} -> ${sim.px[ION]}")
        assertTrue(sim.pground[SPORE] == 0 && sim.py[SPORE] < 15f, "Spore still hangs over the spikes: y=${sim.py[SPORE]}")
    }

    @Test
    fun haulingStillWorks() {
        val sim = hanging()
        val y0 = sim.py[SPORE]
        repeat(160) { sim.step(In.LEFT, 0) }
        assertEquals(Sim.PLAY, sim.phase)
        assertTrue(sim.py[SPORE] < y0 - 1.5f, "walking away hauls the partner up: $y0 -> ${sim.py[SPORE]}")
    }

    @Test
    fun walkingTowardsLowersThePartner() {
        val sim = hanging()
        val y0 = sim.py[SPORE]
        repeat(8) { sim.step(In.RIGHT, 0) }
        assertTrue(sim.pground[ION] != 0 && sim.phase == Sim.PLAY, "Ion still on the ledge")
        assertTrue(sim.py[SPORE] > y0 + 0.2f, "walking towards the edge lets the partner down: $y0 -> ${sim.py[SPORE]}")
    }

    @Test
    fun nobodyIsPulledIntoRock() {
        // every chain level, both players pressing about at random (the same every run): the chain's
        // pull goes through the same sweeps as walking, so no one may ever end up inside solid rock
        var seed = 12345
        fun rnd(n: Int): Int { seed = seed * 1103515245 + 12345; return ((seed ushr 8) and 0xFFFF) % n }
        val chained = Levels.all.filter { it.rope && it.tether > 0f }
        assertTrue(chained.size >= 10, "chain levels: ${chained.size}")
        var checked = 0
        for (l in chained) for (depth in listOf(false, true)) {
            val sim = Sim(l)
            sim.depth = depth
            val held = IntArray(2); val left = IntArray(2)
            for (t in 0 until 900) {
                for (p in 0..1) if (left[p]-- <= 0) {
                    left[p] = 8 + rnd(40)
                    held[p] = when (rnd(6)) { 0 -> In.LEFT; 1 -> In.RIGHT; 2 -> In.LEFT or In.JUMP; 3 -> In.RIGHT or In.JUMP; 4 -> In.JUMP; else -> 0 }
                }
                sim.step(held[0], held[1])
                for (p in 0..1) {
                    if (sim.phase == Sim.DEAD && sim.deadWho == p) continue
                    val x0 = sim.px[p] + 0.03f; val x1 = sim.px[p] + Phys.PW - 0.03f
                    val y0 = sim.py[p] + 0.03f; val y1 = sim.py[p] + Phys.PH - 0.03f
                    for (cy in floor(y0).toInt()..floor(y1).toInt()) for (cx in floor(x0).toInt()..floor(x1).toInt()) {
                        if (cx < 0 || cy < 0 || cx >= l.cols || cy >= l.rows) continue
                        val tile = l.tile(cx, cy)
                        val rock = tile == T.SOLID || tile == T.ICE || tile == T.CONV_L || tile == T.CONV_R
                        assertTrue(!rock, "${l.name} (3D $depth) tick $t: player $p at ${sim.px[p]},${sim.py[p]} inside rock at $cx,$cy")
                    }
                }
                checked++
            }
        }
        println("CHAIN no-tunnel ticks checked: $checked")
    }
}
