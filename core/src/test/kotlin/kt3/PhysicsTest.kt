package kt3

import kotlin.test.Test
import kotlin.test.assertTrue

class PhysicsTest {
    private fun flat(): Level = level(0) {
        name = "test"
        map = """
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
            #..............................#
            #P.Q.........................AB#
            ################################
        """
    }

    @Test
    fun jumpHeightAndDistance() {
        val sim = Sim(flat())
        repeat(30) { sim.step(0, 0) }
        val y0 = sim.py[0]
        val x0 = sim.px[0]
        var minY = y0
        var t = 0
        sim.step(In.JUMP or In.RIGHT, 0); t++
        while (sim.pground[0] == 0 || t < 3) { sim.step(In.JUMP or In.RIGHT, 0); minY = minOf(minY, sim.py[0]); t++; if (t > 200) break }
        val h = y0 - minY
        val d = sim.px[0] - x0
        println("jump height=$h distance=$d ticks=$t")
        assertTrue(h > 2.15f && h < 2.6f, "height $h")
    }
}
