package kt3

import kotlin.test.Test
import kotlin.test.assertTrue

/** Hauling a partner up a wall on the chain really brings them over the lip. */
class HaulTest {
    private fun tryHaul(depth: Int, tether: Float): Boolean {
        val r = MutableList(18) { if (it == 0 || it == 17) "################################" else "#..............................#" }
        // a ledge on the right at row 16-depth; the bottom floor at row 16
        val top = 16 - depth
        for (y in top..16) r[y] = "#" + ".".repeat(12) + "#".repeat(18) + "#"
        r[16] = "################################"
        r[top - 1] = "#" + ".".repeat(12) + "..Q.........A.B" + "...#"
        r[15] = "#..P" + ".".repeat(9) + "#".repeat(18) + "#"
        val map = r.joinToString("\n")
        val l = level(0) { name = "h"; this.map = map; this.tether = tether; rope = true }
        val sim = Sim(l)
        // Ion walks to the wall; Spore walks away along the ledge, hauling; Ion keeps pushing at the wall and jumping
        for (t in 0 until 600) {
            sim.step(In.RIGHT or (if (t % 40 < 15) In.JUMP else 0), if (t > 60) In.RIGHT else 0)
            if (sim.py[ION] + Phys.PH <= top + 0.05f && sim.pground[ION] != 0) return true
        }
        println("HAUL depth=$depth tether=$tether failed: ion=${sim.px[0]},${sim.py[0]} spore=${sim.px[1]},${sim.py[1]}")
        return false
    }

    @Test
    fun hauledOverTheLip() {
        val res = StringBuilder()
        for (t in listOf(4f, 4.5f, 5f, 5.5f)) for (d in 3..6) res.append("t=$t d=$d ${if (tryHaul(d, t)) "OK" else "--"}; ")
        println("HAUL $res")
        assertTrue(tryHaul(4, 4f) && tryHaul(4, 5f), "a 4-deep haul works")
    }
}
