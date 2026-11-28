package kt3

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Shooting and rotating hazards through the real simulation. */
class GunsTest {
    /** A 32x18 room: players stand on row 15 (floor at 16); [mid] replaces rows by index. */
    private fun room(mid: Map<Int, String>, specs: Map<Char, Spec>): Level {
        val r = MutableList(18) { if (it == 0 || it == 16 || it == 17) "################################" else "#..............................#" }
        r[15] = "#.P..Q....................A.B..#"
        mid.forEach { (k, v) -> r[k] = v }
        return level(0) { name = "g"; map = r.joinToString("\n"); for ((c, s) in specs) legend[c] = s }
    }

    private fun runUntilDeath(sim: Sim, ticks: Int): Boolean {
        repeat(ticks) { sim.step(0, 0); if (sim.phase == Sim.DEAD) return true }
        return false
    }

    @Test
    fun wallGunBoltsKillAlongTheirLine() {
        // a gun in the right wall shoots left along the floor
        val l = room(mapOf(15 to "#.P..Q....................A.B.g#"), mapOf('g' to turret(4, period = 1f, speed = 8f)))
        assertEquals(T.SOLID, l.tile(30, 15), "the gun is set into the rock")
        val sim = Sim(l)
        assertTrue(sim.stRange[0] > 20f, "the bolt flies across the room: ${sim.stRange[0]}")
        assertTrue(runUntilDeath(sim, 300), "a bolt reached the players")
        assertEquals(Cause.SHOT, sim.cause)
    }

    @Test
    fun boltsStopAtRockAndShieldAbsorbsOne() {
        val l = room(mapOf(15 to "#.P..Q.......#............A.B.g#"), mapOf('g' to turret(4, period = 1f, speed = 8f)))
        val sim = Sim(l)
        assertTrue(sim.stRange[0] < 17f, "the bolt stops at the rock post: ${sim.stRange[0]}")
        assertTrue(!runUntilDeath(sim, 400), "nobody behind the post is hit")
        // a bolt into a shielded player bounces off once
        val l2 = room(mapOf(15 to "#.P..Q....................A.B.g#"), mapOf('g' to turret(4, period = 1f, speed = 8f)))
        val perks = Perks().apply { shield[ION] = 1; shield[SPORE] = 1 }
        val s2 = Sim(l2, perks = perks)
        var shielded = false
        repeat(200) { s2.step(In.SHIELD, In.SHIELD); if (s2.events.any { it[0].toInt() == Ev.SHIELD }) shielded = true }
        assertTrue(shielded, "a shield took the bolt")
    }

    @Test
    fun sentryAimsAndFires() {
        val l = room(mapOf(2 to "#..............n...............#"), mapOf('n' to sentry(2, period = 1f)))
        val sim = Sim(l)
        var shots = 0
        for (t in 0 until 400) { sim.step(0, 0); shots += sim.events.count { it[0].toInt() == Ev.SHOOT }; if (sim.phase == Sim.DEAD) break }
        assertTrue(shots > 0, "the sentry fired: see=${sim.sentSee[0]} a=${sim.sentA[0]} t=${sim.sentT[0]} phase=${sim.phase}")
        assertEquals(Sim.DEAD, sim.phase, "and hit")
        // behind a roof it sees nobody
        val l2 = room(mapOf(2 to "#..............n...............#", 4 to "################################".let { "#" + "#".repeat(30) + "#" }), mapOf('n' to sentry(2, period = 1f)))
        val s2 = Sim(l2)
        repeat(300) { s2.step(0, 0) }
        assertTrue(!s2.sentSee[0] && s2.phase == Sim.PLAY, "no line of sight, no shot")
    }

    @Test
    fun rocketHomesInAndBlowsUp() {
        val l = room(mapOf(3 to "#.......r......................#"), mapOf('r' to rocket(2, period = 2f)))
        val sim = Sim(l)
        var launched = false; var boom = false
        for (t in 0 until 600) {
            sim.step(0, 0)
            if (sim.events.any { it[0].toInt() == Ev.LAUNCH }) launched = true
            if (sim.events.any { it[0].toInt() == Ev.BOOM }) boom = true
            if (sim.phase == Sim.DEAD) break
        }
        assertTrue(launched && boom, "launched $launched, exploded $boom")
        assertEquals(Cause.BLAST, sim.cause)
    }

    @Test
    fun rotatingHazardsKill() {
        for ((spec, cause) in listOf(firebar(len = 4f, spin = 2f) to Cause.FIRE, spinLaser(spin = 1f) to Cause.LASER, sawArm(len = 3.6f, spin = 1.5f) to Cause.BLADE)) {
            val l = room(mapOf(12 to "#....h.........................#"), mapOf('h' to spec))
            val sim = Sim(l)
            assertTrue(runUntilDeath(sim, 600), "a rotating hazard got someone ($cause)")
            assertEquals(cause, sim.cause)
        }
    }

    @Test
    fun gunStateRoundTripsAndReplaysFromACheckpoint() {
        val l = room(mapOf(2 to "#....n.........r...............#", 15 to "#.P..Q....................A.B.g#"), mapOf('n' to sentry(2, period = 1.5f), 'r' to rocket(2), 'g' to turret(4, period = 0.9f)))
        val a = Sim(l)
        repeat(90) { a.step(0, 0) }
        val bytes = a.save()
        val b = Sim(l); b.load(bytes)
        assertTrue(bytes.contentEquals(b.save()))
        // both continue identically
        repeat(120) { a.step(In.RIGHT, In.LEFT); b.step(In.RIGHT, In.LEFT) }
        assertTrue(a.save().contentEquals(b.save()), "deterministic after load")
    }

    @Test
    fun bigLevelsScrollAndHaveGuns() {
        val big = Levels.all.filter { it.big }
        assertEquals(10, big.size, "every third level of chapter 2 is big")
        for (l in big) {
            assertTrue((l.index - 30) % 3 == 2, "${l.index + 1}: big levels are 3, 6, 9 …")
            assertTrue(l.cols * l.rows >= 5 * Level.W * Level.H - 200, "${l.index + 1}: about five screens")
            assertTrue(l.turrets.isNotEmpty() || l.sentries.isNotEmpty() || l.rockets.isNotEmpty(), "${l.index + 1}: something shoots")
            assertTrue(l.firebars.size + l.spinLasers.size + l.sawArms.size > 0, "${l.index + 1}: something turns")
            assertTrue(l.checkpoints.size >= 5, "${l.index + 1}: checkpoints along the way")
            val kinds = listOf(l.turrets.any { it.type == O.TURRET }, l.turrets.any { it.type == O.SPREAD }, l.sentries.isNotEmpty(), l.rockets.isNotEmpty()).count { it }
            assertTrue(kinds >= 2, "${l.index + 1}: at least two kinds of guns")
        }
    }
}
