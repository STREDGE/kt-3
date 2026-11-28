package kt3

import kotlin.math.sqrt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The chain drags instead of breaking, holds a partner hanging over a drop, and checkpoints bring you back. */
class ChainTest {
    private fun room(rows: String, block: LevelBuilder.() -> Unit = {}): Level = level(0) { name = "t"; map = rows; block() }
    private fun dist(s: Sim): Float { val dx = s.px[0] - s.px[1]; val dy = s.py[0] - s.py[1]; return sqrt(dx * dx + dy * dy) }

    private val flat = """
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
        #..............................#
        #.......................A.B....#
        #.....PQ.......................#
        ################################
    """

    @Test
    fun walkingAwayDragsThePartner() {
        val sim = Sim(room(flat) { tether = 3f; rope = true })
        val q0 = sim.px[1]
        // Ion walks left, Spore stands still
        repeat(150) { sim.step(In.LEFT, 0) }
        assertEquals(Sim.PLAY, sim.phase, "the chain must never kill")
        assertTrue(dist(sim) <= 3.2f, "the chain holds its length: ${dist(sim)}")
        assertTrue(sim.px[1] < q0 - 0.5f, "Spore was dragged along: ${sim.px[1]} vs $q0")
    }

    @Test
    fun chainHoldsPartnerOverADrop() {
        val sim = Sim(room("""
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
        """) { tether = 3f; rope = true })
        // Spore walks off the edge, Ion stands braced: Spore ends up hanging, not falling to the spikes
        repeat(60) { sim.step(0, In.RIGHT) }
        repeat(120) { sim.step(0, 0) }
        assertEquals(Sim.PLAY, sim.phase, "Spore should hang on the chain")
        assertTrue(sim.py[1] < 13f, "Spore hangs below the ledge: y=${sim.py[1]}")
        // Ion walks back from the edge and hauls Spore up
        repeat(160) { sim.step(In.LEFT, 0) }
        assertTrue(sim.py[1] < 10f, "Spore was hauled up: y=${sim.py[1]}")
    }

    @Test
    fun checkpointRestoresInsteadOfRestarting() {
        val sim = Sim(room("""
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
            #..............................#
            #.........................A.B..#
            #.PQ........c........^.........#
            ################################
        """))
        // both walk to the flag
        repeat(140) { sim.step(In.RIGHT, In.RIGHT) }
        assertTrue(sim.checkpoint != null, "a checkpoint was saved")
        val savedX = sim.px[0]
        // run on into the spikes
        repeat(200) { sim.step(In.RIGHT, 0); if (sim.phase == Sim.DEAD) return@repeat }
        repeat(100) { sim.step(0, 0) }
        assertEquals(Sim.PLAY, sim.phase)
        assertTrue(sim.px[0] > 8f, "back at the checkpoint, not at the start: x=${sim.px[0]} (saved near $savedX)")
    }
}
