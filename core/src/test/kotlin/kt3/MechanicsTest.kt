package kt3

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Small hand-made rooms that exercise each mechanic through the real simulation. */
class MechanicsTest {
    private fun room(rows: String, block: LevelBuilder.() -> Unit = {}): Level = level(0) {
        name = "t"
        map = rows
        block()
    }

    private fun run(sim: Sim, ticks: Int, a: Int, b: Int) = repeat(ticks) { sim.step(a, b) }

    @Test
    fun boostOntoThreeHighLedge() {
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
            #.........######################
            #.........######################
            #.P.....Q.######################
            ###########################AB###
        """)
        // the exit cells are inside rock here; this room only checks movement
        val sim = Sim(l)
        run(sim, 70, 0, In.LEFT)
        // Ion alone cannot climb the 3-high wall
        run(sim, 120, In.RIGHT or In.JUMP, 0)
        run(sim, 60, 0, 0)
        assertTrue(sim.py[ION] > 15.5f, "Ion should not climb alone: y=${sim.py[ION]}")
        // Spore stands at the wall, Ion jumps onto her head and then onto the ledge
        val s2 = Sim(l)
        run(s2, 60, 0, In.RIGHT) // Spore walks to the wall
        var t = 0
        var prevJump = false
        while (t < 400 && s2.py[ION] > 13.5f) {
            val onHead = s2.pground[ION] == 3000 + SPORE
            val gap = s2.px[SPORE] - s2.px[ION]
            var inp = if (onHead || gap > 1.6f) In.RIGHT else 0
            val wantJump = (onHead || (gap in 0.6f..1.6f && s2.pground[ION] != 0))
            if (wantJump && !prevJump) inp = inp or In.JUMP or In.RIGHT
            if (s2.pground[ION] == 0 && s2.pvy[ION] < 0) inp = inp or In.JUMP or In.RIGHT // keep holding while rising
            prevJump = inp and In.JUMP != 0
            s2.step(inp, 0); t++
        }
        assertTrue(s2.py[ION] < 13.5f, "Ion should reach the ledge with a boost: y=${s2.py[ION]}")
    }

    @Test
    fun springHeight() {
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
            #..............................#
            #..............................#
            #.P..J.....................Q.A.B
            ################################
        """.replace("A.B\n", "A.B\n").replace("#.P..J.....................Q.A.B", "#.P..J....................Q.A.B#"))
        val sim = Sim(l)
        var minY = 99f
        repeat(30) { sim.step(In.RIGHT, 0) }
        repeat(80) { sim.step(0, 0); minY = minOf(minY, sim.py[ION] + Phys.PH) }
        println("spring apex feet=$minY")
        assertTrue(minY < 12f && minY > 11f, "spring apex $minY")
    }

    @Test
    fun plateOpensDoorAndBoxHoldsIt() {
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
            #............D.................#
            #..............................#
            #..............................#
            #.P.K.1....Q...........A....B..#
            ################################
        """) { '1' to plate(0); 'D' to door(0, h = 3) }
        val sim = Sim(l)
        run(sim, 10, 0, 0)
        assertEquals(0f, sim.doorOpen[0])
        var t = 0
        while (!sim.plateDown[0] && t < 300) { sim.step(In.RIGHT, 0); t++ } // Ion pushes the box onto the plate
        run(sim, 10, 0, 0)
        assertTrue(sim.plateDown[0], "box should press plate, box x=${sim.bx[0]}")
        run(sim, 30, 0, 0)
        assertEquals(1f, sim.doorOpen[0])
    }

    @Test
    fun heavyBoxNeedsTwo() {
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
            #..............................#
            #..............................#
            #.PQ..H................A....B..#
            ################################
        """)
        val sim = Sim(l)
        val x0 = sim.bx[0]
        run(sim, 90, In.RIGHT, 0)
        assertTrue(sim.bx[0] - x0 < 0.01f, "one player must not move heavy box")
        run(sim, 90, In.RIGHT, In.RIGHT)
        assertTrue(sim.bx[0] - x0 > 2f, "two players move heavy box: dx=${sim.bx[0] - x0}")
    }

    @Test
    fun poolsAreElemental() {
        val l2 = room("""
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
            #.P..........Q..............AB.#
            ####III########GGG##############
        """)
        val sim = Sim(l2)
        run(sim, 120, In.RIGHT, 0) // Ion walks through plasma
        assertEquals(Sim.PLAY, sim.phase)
        assertTrue(sim.px[ION] > 8f)
        val sim2 = Sim(l2)
        run(sim2, 60, 0, In.RIGHT) // Spore walks into goo: fine
        assertEquals(Sim.PLAY, sim2.phase)
        val sim3 = Sim(l2)
        var died = -1
        repeat(200) { sim3.step(0, In.LEFT); if (sim3.phase == Sim.DEAD) died = sim3.deadWho }
        assertEquals(SPORE, died, "Spore must die in plasma")
    }

    @Test
    fun fanLiftsToPlatform() {
        val l = room("""
            ################################
            #..............................#
            #..............................#
            #..............................#
            #..............................#
            ######.........................#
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
            #......F.P.Q.................AB#
            ################################
        """) { 'F' to fan(range = 12f) }
        val sim = Sim(l)
        var t = 0
        while (sim.px[ION] > 7.2f && t < 200) { sim.step(In.LEFT, 0); t++ }
        var minFeet = 99f
        repeat(200) { sim.step(0, 0); minFeet = minOf(minFeet, sim.py[ION] + Phys.PH) }
        println("fan hover: feet=${sim.py[ION] + Phys.PH} min=$minFeet")
        repeat(120) { sim.step(In.LEFT, 0) }
        println("fan: ion at ${sim.px[ION]},${sim.py[ION]}")
        assertTrue(sim.py[ION] + Phys.PH <= 5.01f && sim.px[ION] < 5.5f, "Ion should be on the platform: ${sim.px[ION]},${sim.py[ION] + Phys.PH}")
    }

    @Test
    fun laserKillsAndBoxBlocks() {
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
            #..............................#
            #..............................#
            #.P..Q...K.....................5
            ######################AB########
        """.replace("#.P..Q...K.....................5", "#.P..Q...K....................5#")) { '5' to laser(2) }
        val sim = Sim(l)
        run(sim, 30, 0, 0)
        assertEquals(Sim.PLAY, sim.phase, "box shields the players")
        assertTrue(sim.laserLen[0] < 21f)
        val sim2 = Sim(l)
        run(sim2, 200, 0, In.RIGHT or In.JUMP) // Spore jumps over the box into the beam
        assertEquals(Sim.DEAD, sim2.phase)
        assertEquals(Cause.LASER, sim2.cause)
    }

    @Test
    fun teleportAndKeyLock() {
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
            #.............L................#
            #.............L................#
            #.............L................#
            #.P.1.k.Q.....L.........1....AB#
            ################################
        """) { '1' to teleport() }
        val sim = Sim(l)
        run(sim, 30, In.RIGHT, 0)
        assertTrue(sim.px[ION] > 20f, "teleported: x=${sim.px[ION]}")
        val sim2 = Sim(l)
        run(sim2, 200, 0, In.LEFT) // Spore takes the key, teleports, walks into the lock
        assertTrue(sim2.locksOpen != 0L, "lock should open, key=${sim2.keyState[0]} x=${sim2.px[SPORE]}")
        assertEquals(-2, sim2.keyState[0])
    }

    @Test
    fun platformCarriesRider() {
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
            #..............................#
            #..M...........................#
            #.P.Q..1.....................AB#
            ################################
        """) { 'M' to platform(3, dy = -8f, ch = 0, speed = 3f); '1' to plate(0) }
        val sim = Sim(l)
        // Ion hops onto the lift, Spore walks to the plate
        repeat(40) { sim.step(In.JUMP or (if (sim.py[ION] + Phys.PH < 14.9f || sim.pground[ION] >= 1000 && sim.pground[ION] < 2000) In.RIGHT else 0), 0) }
        repeat(3) { sim.step(In.LEFT, 0) }
        run(sim, 40, 0, 0)
        val before = sim.py[ION]
        run(sim, 26, 0, In.RIGHT)
        run(sim, 200, 0, 0)
        println("lift: ion y $before -> ${sim.py[ION]}, ground=${sim.pground[ION]}")
        assertTrue(sim.py[ION] < before - 6f, "Ion should ride the lift up")
    }

    private val droneRoom = """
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
            #.P.Q.....r..............A..B..#
            ################################
        """

    @Test
    fun droneKillsOnHardOnly() {
        val l = room(droneRoom) { 'r' to drone(dx = -8f, speed = 3f) }
        val hard = Sim(l, Diff.HARD)
        var died = -1
        repeat(300) { hard.step(0, 0); if (hard.phase == Sim.DEAD && died < 0) died = hard.cause }
        assertEquals(Cause.DRONE, died, "the guard should reach the players")
        val normal = Sim(l, Diff.NORMAL)
        repeat(300) { normal.step(0, 0) }
        assertEquals(Sim.PLAY, normal.phase, "no guards on Normal")
        // jumping over the guard is possible
        val dodge = Sim(l, Diff.HARD)
        var ok = true
        repeat(400) { t ->
            val gx = dodge.droneX(0)
            val near = gx - (dodge.px[ION] + Phys.PW / 2) in -0.2f..2.2f && dodge.droneY(0) > 15f
            dodge.step(if (near) In.JUMP else 0, 0)
            if (dodge.phase == Sim.DEAD && dodge.deadWho == ION) ok = false
        }
        println("drone dodge ok=$ok")
    }

    @Test
    fun timeLimitAndBlinkingLaser() {
        val l = room(droneRoom.replace("r", ".")) { par = 5 }
        val s = Sim(l, Diff.NIGHTMARE)
        repeat(60 * 30) { s.step(0, 0) }
        assertEquals(Sim.PLAY, s.phase, "no time limit")
        val lz = room(droneRoom.replace("#.P.Q.....r..............A..B..#", "#.P.Q.......................AB5#")) { '5' to laser(2, on = 1f, off = 1f) }
        val b = Sim(lz, Diff.HARD)
        val seen = HashSet<Boolean>()
        repeat(150) { b.step(0, 0); seen += b.laserLen[0] > 0f }
        assertEquals(setOf(true, false), seen, "laser must blink")
        val n = Sim(lz, Diff.NORMAL)
        repeat(150) { n.step(0, 0); assertEquals(0f, n.laserLen[0]) }
    }

    @Test
    fun level9LeverPits() {
        val sim = Sim(Levels.all[8], Diff.NORMAL)
        // put both players on the top floor next to the pits
        sim.px[SPORE] = 21.6f; sim.py[SPORE] = 5f - Phys.PH
        sim.px[ION] = 15.1f; sim.py[ION] = 5f - Phys.PH
        repeat(5) { sim.step(0, 0) }
        // Spore walks right over Ion's field and drops into her own pit, through the lever
        repeat(70) { sim.step(In.RIGHT, In.RIGHT) }
        println("pits: ion=${sim.px[ION]},${sim.py[ION]} spore=${sim.px[SPORE]},${sim.py[SPORE]} levers=${sim.leverOn.toList()}")
        assertTrue(sim.leverOn.all { it }, "both levers on")
        // climb back out: jump right
        repeat(40) { sim.step(In.JUMP or In.RIGHT, In.JUMP or In.RIGHT) }
        repeat(30) { sim.step(0, 0) }
        println("out: ion=${sim.px[ION]},${sim.py[ION]} spore=${sim.px[SPORE]},${sim.py[SPORE]} door=${sim.doorOpen.toList()}")
        assertTrue(sim.py[SPORE] < 5f && sim.py[ION] < 5f, "both climb out")
        assertEquals(1f, sim.doorOpen[0])
    }

    @Test
    fun dropThroughBoardAndPartner() {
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
            #..PQ..........................#
            #.======.......................#
            #..............................#
            #......................AB......#
            ################################
        """)
        val sim = Sim(l, Diff.HARD)
        repeat(20) { sim.step(0, 0) }
        assertTrue(sim.py[ION] < 14f, "standing on the board")
        repeat(40) { sim.step(In.DOWN, 0) }
        assertTrue(sim.py[ION] > 15.9f, "Ion dropped through: y=${sim.py[ION]}")
        assertTrue(sim.py[SPORE] < 14f, "Spore stays on the board")
    }

    @Test
    fun floorJetIsDeadlyButJumpable() {
        val rows = droneRoom.replace("#.P.Q.....r..............A..B..#", "#.P.Q.....j..............A..B..#")
        val l = room(rows) { 'j' to laser(3, on = 1.2f, off = 1.8f) }
        // walking into the beam while it is on kills
        val s1 = Sim(l, Diff.HARD)
        repeat(5) { s1.step(0, 0) }
        assertTrue(s1.laserLen[0] > 0f, "jet starts on")
        s1.px[ION] = 10.14f; s1.py[ION] = 14f // in mid-air right above the emitter
        var died = -1
        repeat(10) { s1.step(0, 0); if (s1.phase == Sim.DEAD && died < 0) died = s1.cause }
        assertEquals(Cause.LASER, died, "the jet beam kills")
        // waiting for the off phase and jumping over works
        val s2 = Sim(l, Diff.HARD)
        var t = 0
        while (t < 900 && s2.px[ION] < 13f && s2.phase == Sim.PLAY) {
            val near = s2.px[ION] > 8.6f
            val beam = s2.laserLen[0] > 0f
            val inp = when {
                !near -> In.RIGHT
                s2.px[ION] < 9.2f && (beam || s2.blinkWarn(l.lasers[0]) > 0f) -> 0      // wait at the jet
                else -> In.RIGHT or In.JUMP
            }
            s2.step(inp, 0); t++
        }
        assertEquals(Sim.PLAY, s2.phase, "timed jump over the jet")
        assertTrue(s2.px[ION] > 12f, "Ion got past: ${s2.px[ION]}")
    }

    @Test
    fun minesExplode() {
        val rows = droneRoom.replace("#.P.Q.....r..............A..B..#", "#.P.Q.....o..............A..B..#")
        val l = room(rows) { 'o' to mine() }
        // walking onto the mine and stopping is fatal
        val s1 = Sim(l, Diff.HARD)
        var cause = -1
        var t = 0
        while (t < 300 && cause < 0) { s1.step(if (s1.mineT[0] == 0) In.RIGHT else 0, 0); if (s1.phase == Sim.DEAD) cause = s1.cause; t++ }
        assertEquals(Cause.MINE, cause, "standing next to an armed mine kills")
        // running on through the trigger escapes the blast on Hard
        val s2 = Sim(l, Diff.HARD)
        repeat(160) { s2.step(In.RIGHT, 0) }
        assertEquals(-1, s2.mineT[0], "mine went off")
        assertEquals(Sim.PLAY, s2.phase, "outran the blast")
        // jumping over does not trigger it at all
        val s3 = Sim(l, Diff.NIGHTMARE)
        var jumped = false
        repeat(160) { s3.step(if (!jumped && s3.px[ION] > 8.1f) { jumped = true; In.RIGHT or In.JUMP } else if (jumped && s3.pground[ION] == 0) In.RIGHT or In.JUMP else In.RIGHT, 0) }
        assertEquals(0, s3.mineT[0], "jumped clean over the mine")
        assertEquals(Sim.PLAY, s3.phase)
    }
}
