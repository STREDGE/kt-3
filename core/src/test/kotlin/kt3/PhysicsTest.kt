package kt3

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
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

    // ------------------------------------------------------------------ the feel, measured

    /**
     * One jump of Ion's in the open: from standing, or after [runUp] ticks of running; the button
     * held [hold] ticks, [dir] held throughout. Returns height, distance and ticks in the air.
     */
    private fun jumpOf(perks: Perks = Perks(), runUp: Int = 0, hold: Int = 1000, dir: Int = In.RIGHT): FloatArray {
        val sim = Sim(flat(), Diff.HARD, perks)
        repeat(30) { sim.step(0, 0) }
        repeat(runUp) { sim.step(dir, 0) }
        val y0 = sim.py[0]; val x0 = sim.px[0]
        var minY = y0; var t = 0
        do {
            sim.step(dir or (if (t < hold) In.JUMP else 0), 0); t++
            minY = minOf(minY, sim.py[0])
        } while ((sim.pground[0] == 0 || t < 3) && t < 300)
        return floatArrayOf(y0 - minY, sim.px[0] - x0, t.toFloat())
    }

    /**
     * The levels are tuned to the jump: it may only have grown. The numbers on the right were
     * measured on the physics before the feel was reworked.
     */
    @Test
    fun apexAndReachNeverShrink() {
        val stand = jumpOf()
        assertTrue(stand[0] >= 2.3216f, "standing jump height ${stand[0]} (was 2.3217)")
        assertTrue(stand[1] >= 3.9644f, "standing jump distance ${stand[1]} (was 3.9644)")
        val run = jumpOf(runUp = 40)
        assertTrue(run[0] >= 2.3216f, "running jump height ${run[0]} (was 2.3217)")
        assertTrue(run[1] >= 4.3400f, "running jump distance ${run[1]} (was 4.3400)")
        val perk = Perks().also { it.jump[0] = true }
        val springy = jumpOf(perk)
        val springyRun = jumpOf(perk, runUp = 40)
        assertTrue(springy[0] >= 2.8213f, "springy-legs jump height ${springy[0]} (was 2.8213)")
        assertTrue(springyRun[1] >= 4.8566f, "springy-legs running jump distance ${springyRun[1]} (was 4.8567)")
        // a tap is the same little hop as ever (so low ceilings and hazards above behave as before)
        for ((hold, h) in listOf(1 to 0.7161112f, 4 to 1.1588898f, 8 to 1.6383343f)) {
            val hop = jumpOf(hold = hold, dir = 0)
            assertEquals(h, hop[0], 1e-4f, "hop with the button held $hold ticks")
        }
        // and no jump reaches a row it could not reach before, even with the help onto ledges
        assertTrue(stand[0] + Phys.LEDGE < 3f, "a plain jump stays below three rows: ${stand[0]} + ${Phys.LEDGE}")
        assertTrue(springy[0] + Phys.LEDGE_PERK < 3f, "springy legs stay below three rows: ${springy[0]} + ${Phys.LEDGE_PERK}")
        // even standing on the partner's head (a boost): below four rows
        assertTrue(springy[0] + Phys.PH + Phys.LEDGE_PERK < 4f && stand[0] + Phys.PH + Phys.LEDGE < 4f, "a boost stays below four rows")
        println("FEEL stand h=${stand[0]} d=${stand[1]} t=${stand[2]}; run d=${run[1]}; springy h=${springy[0]} d=${springyRun[1]}")
    }

    /** Full speed as quickly as ever (run-ups still work), stops as short as ever, turns crisper. */
    @Test
    fun runningStaysSnappy() {
        val sim = Sim(flat())
        repeat(30) { sim.step(0, 0) }
        var t = 0
        while (sim.pvx[0] < Phys.RUN - 1e-4f && t < 100) { sim.step(In.RIGHT, 0); t++ }
        assertTrue(t <= 6, "full speed in $t ticks (0.1 s)")
        repeat(20) { sim.step(In.RIGHT, 0) }
        // turning round: quicker than the 11 ticks it took, and less of a skid
        val x0 = sim.px[0]; var maxX = x0; t = 0
        while (sim.pvx[0] > -Phys.RUN + 1e-4f && t < 100) { sim.step(In.LEFT, 0); t++; maxX = maxOf(maxX, sim.px[0]) }
        assertTrue(t <= 9, "turned round in $t ticks")
        assertTrue(maxX - x0 < 0.2f, "skid on turning ${maxX - x0} (was 0.225)")
        // letting go: the same short slide as before
        val x1 = sim.px[0]; t = 0
        while (sim.pvx[0] < -1e-4f && t < 100) { sim.step(0, 0); t++ }
        assertTrue(t <= 6 && abs(sim.px[0] - x1) <= 0.2251f, "stopped in $t ticks over ${abs(sim.px[0] - x1)}")
        // in the air too
        val air = Sim(flat())
        repeat(30) { air.step(0, 0) }
        repeat(40) { air.step(In.RIGHT, 0) }
        air.step(In.RIGHT or In.JUMP, 0)
        t = 0
        while (air.pvx[0] > 0f && t < 100) { air.step(In.LEFT or In.JUMP, 0); t++ }
        assertTrue(t <= 7, "turned round in the air in $t ticks (was 10)")
        // 3D: across the band just the same
        val d = Sim(flat()); d.depth = true
        repeat(30) { d.step(0, 0) }
        t = 0
        while (d.pvz[0] < Phys.RUN - 1e-4f && t < 100) { d.step(In.stick(0, 0f, 1f), 0); t++ }
        assertTrue(t <= 6, "full speed across the band in $t ticks")
        t = 0
        while (d.pvz[0] > -Phys.RUN + 1e-4f && t < 100) { d.step(In.stick(0, 0f, -1f), 0); t++ }
        assertTrue(t <= 9, "turned round across the band in $t ticks")
    }

    // ------------------------------------------------------------------ forgiveness

    private fun rows(vararg patch: Pair<Int, String>): Level {
        val r = MutableList(18) { if (it == 0 || it == 17) "#".repeat(32) else "#" + ".".repeat(30) + "#" }
        for ((y, s) in patch) r[y] = s
        return level(0) { name = "t"; map = r.joinToString("\n") }
    }

    /** Ion stands at [x] and jumps straight up; returns the highest point of the head. */
    private fun jumpUnder(l: Level, x: Float, runK: Int = 0): Float {
        val sim = Sim(l)
        sim.px[0] = x
        repeat(20) { sim.step(0, 0) }
        var minY = sim.py[0]
        repeat(70) { sim.step(In.JUMP or runK, 0); minY = minOf(minY, sim.py[0]) }
        return minY
    }

    @Test
    fun cornerCorrectionSlipsIntoTheShaft() {
        // a ceiling with a one-tile shaft in it (its underside at y = 15), a floor two rows below
        val l = rows(14 to "#".repeat(10) + "." + "#".repeat(21), 16 to "#P" + ".".repeat(18) + "Q" + ".".repeat(8) + "AB#")
        // lined up with the shaft: straight up into it
        assertTrue(jumpUnder(l, 10.14f) < 14.5f, "lined up")
        // the head clipping the corner by 0.2, either side: it slips round and still goes up the shaft
        assertTrue(jumpUnder(l, 9.8f) < 14.5f, "clipping the left corner: ${jumpUnder(l, 9.8f)}")
        assertTrue(jumpUnder(l, 10.48f) < 14.5f, "clipping the right corner: ${jumpUnder(l, 10.48f)}")
        // half under the rock: that is no corner, the head bumps as before
        assertTrue(jumpUnder(l, 9.55f) > 14.99f, "half under the ceiling: ${jumpUnder(l, 9.55f)}")
        assertTrue(jumpUnder(l, 10.73f) > 14.99f, "half under the ceiling on the right: ${jumpUnder(l, 10.73f)}")
        // no slipping into ceiling spikes the bump would have spared
        // (here the shaft's mouth is a ceiling spike: lined up, a jump dies in it — clipping the corner, it bumps)
        val spiky = rows(14 to "#".repeat(10) + "v" + "#".repeat(21), 16 to "#P" + ".".repeat(18) + "Q" + ".".repeat(8) + "AB#")
        val sim = Sim(spiky)
        sim.px[0] = 9.8f
        repeat(20) { sim.step(0, 0) }
        var top = sim.py[0]
        repeat(70) { sim.step(In.JUMP, 0); top = minOf(top, sim.py[0]) }
        assertEquals(Sim.PLAY, sim.phase, "bumped the corner instead of rising into the spike")
        assertTrue(top > 14.99f, "bumped: head at $top")
        val lined = Sim(spiky)
        lined.px[0] = 10.14f
        repeat(20) { lined.step(0, 0) }
        repeat(70) { lined.step(In.JUMP, 0) }
        assertEquals(Sim.DEAD, lined.phase, "(the spike does kill a jump straight into it)")
    }

    /** The button-hold (in ticks) of a straight-up jump whose height lies in [lo, hi]. */
    private fun holdFor(lo: Float, hi: Float): Int {
        for (n in 1..30) { val h = jumpOf(hold = n, dir = 0)[0]; if (h in lo..hi) return n }
        error("no hold gives a jump of $lo..$hi")
    }

    /** Ion against the face of a two-high wall (its top at y = 15) jumps holding the button [n] ticks. */
    private fun jumpAtWall(l: Level, n: Int): Sim {
        val sim = Sim(l)
        sim.px[0] = 14f - Phys.PW - 0.05f
        repeat(20) { sim.step(In.RIGHT, 0) }
        var t = 0
        repeat(80) { sim.step(In.RIGHT or (if (t < n) In.JUMP else 0), 0); t++ }
        return sim
    }

    @Test
    fun ledgeHelpLandsAJumpThatFallsJustShort() {
        val wall = "#" + ".".repeat(13) + "#".repeat(18)
        val floor = "#P" + ".".repeat(5) + "Q" + ".".repeat(6) + "#".repeat(18)
        val l = rows(15 to wall, 16 to floor, 14 to "#" + ".".repeat(25) + "AB...#")
        // a jump 0.05..0.25 short of the top still lands on it
        val near = holdFor(1.75f, 1.95f)
        val s = jumpAtWall(l, near)
        assertTrue(s.pground[0] != 0 && abs(s.py[0] + Phys.PH - 15f) < 0.01f && s.px[0] > 14f - Phys.PW, "a jump just short lands on top: x=${s.px[0]} feet=${s.py[0] + Phys.PH}")
        // one clearly short (0.32..0.45) does not
        val far = holdFor(1.55f, 1.68f)
        val f = jumpAtWall(l, far)
        assertTrue(abs(f.py[0] + Phys.PH - 17f) < 0.01f, "a jump clearly short falls back: feet=${f.py[0] + Phys.PH}")
        // spikes on the top: no help onto them, the jump falls back as it always did
        val spiked = rows(15 to wall, 14 to "#" + ".".repeat(13) + "^" + ".".repeat(11) + "AB...#", 16 to floor)
        val k = jumpAtWall(spiked, near)
        assertEquals(Sim.PLAY, k.phase, "not put onto the spikes")
        assertTrue(abs(k.py[0] + Phys.PH - 17f) < 0.01f, "fell back by the wall: feet=${k.py[0] + Phys.PH}")
    }

    @Test
    fun threeRowsStayOutOfReachAlone() {
        // the help onto ledges must not let anyone climb a wall of three alone — not even with springier legs
        val l = rows(14 to "#" + ".".repeat(9) + "#".repeat(22), 15 to "#" + ".".repeat(9) + "#".repeat(22),
            16 to "#P" + ".".repeat(6) + "Q." + "#".repeat(22), 13 to "#" + ".".repeat(25) + "AB...#")
        for (springy in listOf(false, true)) {
            val pk = Perks(); pk.jump[0] = springy
            val sim = Sim(l, Diff.HARD, pk)
            repeat(120) { sim.step(In.RIGHT or In.JUMP, 0) }
            repeat(60) { sim.step(In.RIGHT, 0); if (it % 20 == 0) sim.step(In.RIGHT or In.JUMP, 0) }
            assertTrue(sim.py[0] > 14.5f, "climbed three rows alone (springy legs $springy): y=${sim.py[0]}")
        }
    }

    @Test
    fun boardCatchesAJumpThatFallsJustShort() {
        // a board two rows up (its top at y = 15): jump straight up through it from below
        val l = rows(15 to "#" + ".".repeat(7) + "=====" + ".".repeat(18) + "#", 16 to "#P" + ".".repeat(18) + "Q" + ".".repeat(8) + "AB#")
        fun up(n: Int): Sim {
            val sim = Sim(l)
            sim.px[0] = 10.14f
            repeat(20) { sim.step(0, 0) }
            var t = 0
            repeat(80) { sim.step(if (t < n) In.JUMP else 0, 0); t++ }
            return sim
        }
        val near = up(holdFor(1.9f, 1.97f))
        assertTrue(near.pground[0] != 0 && abs(near.py[0] + Phys.PH - 15f) < 0.01f, "feet a hair below the top: caught on the board, feet=${near.py[0] + Phys.PH}")
        val far = up(holdFor(1.7f, 1.85f))
        assertTrue(abs(far.py[0] + Phys.PH - 17f) < 0.01f, "clearly short: back on the floor, feet=${far.py[0] + Phys.PH}")
        // dropping through on purpose still drops through
        val sim = up(holdFor(1.9f, 1.97f))
        sim.step(In.DOWN, 0)
        repeat(60) { sim.step(0, 0) }
        assertTrue(abs(sim.py[0] + Phys.PH - 17f) < 0.01f, "dropped through the board: feet=${sim.py[0] + Phys.PH}")
    }

    @Test
    fun springThrowIsNeverCutShort() {
        // Ion drops onto a spring; letting go of the button during the throw must not halve it
        val l = rows(16 to "#" + ".".repeat(9) + "J" + ".".repeat(9) + "Q" + ".".repeat(8) + "AB#", 8 to "#" + ".".repeat(9) + "P" + ".".repeat(20) + "#")
        // the top of the first throw (the spring throws again on every landing after it)
        fun throwHeight(holdUntilThrown: Boolean): Float {
            val sim = Sim(l)
            var minY = Float.MAX_VALUE; var thrown = -1
            for (t in 0 until 200) {
                val held = holdUntilThrown && (thrown < 0 || t < thrown + 3)
                sim.step(if (held) In.JUMP else 0, 0)
                if (thrown < 0 && sim.pvy[0] < -15f) { thrown = t; assertFalse(sim.pjump[0], "a spring's throw is not a jump of one's own") }
                if (thrown >= 0) { minY = minOf(minY, sim.py[0]); if (sim.pvy[0] > 0f) break }
            }
            assertTrue(thrown >= 0, "the spring threw Ion")
            return minY
        }
        val free = throwHeight(false)
        val letGo = throwHeight(true)
        assertEquals(free, letGo, 1e-4f, "letting go of the button during a spring's throw")
    }

    @Test
    fun jumpStateTravelsInSnapshots() {
        // the cut of a jump on letting go depends on whose jump it is: a restored world must agree
        val a = Sim(flat())
        repeat(30) { a.step(0, 0) }
        repeat(5) { a.step(In.JUMP, 0) }
        val b = Sim(flat())
        b.load(a.save())
        assertTrue(b.pjump[0], "mid-jump after the restore")
        repeat(40) { a.step(0, 0); b.step(0, 0) }
        assertEquals(a.py[0], b.py[0], 0f, "same jump after the restore")
    }
}
