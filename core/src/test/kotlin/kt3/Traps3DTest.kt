package kt3

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * In 3D the machines that hunt work across the band: drones slide after you, aimed guns ride a
 * rail, rockets steer in depth and a row of mines has one gap. In 2D nothing about them changes.
 */
class Traps3DTest {
    /** A 32x18 room: heroes stand on row 15 (floor at 16); [mid] replaces rows by index. */
    private fun room(mid: Map<Int, String>, specs: Map<Char, Spec>): Level {
        val r = MutableList(18) { if (it == 0 || it == 16 || it == 17) "################################" else "#..............................#" }
        r[15] = "#.P..Q....................A.B..#"
        mid.forEach { (k, v) -> r[k] = v }
        return level(0) { name = "t3"; map = r.joinToString("\n"); for ((c, s) in specs) legend[c] = s }
    }

    private fun sim3(l: Level, diff: Int = Diff.HARD) = Sim(l, diff).also { it.depth = true }

    @Test
    fun droneHuntsAcrossTheBandButARunnerSlipsPast() {
        val l = room(mapOf(15 to "#.P..Q....w...............A.B..#"), mapOf('w' to drone()))
        // Spore waits at the far side of the band: the drone slides over to it
        fun setup(): Sim { val s = sim3(l); repeat(5) { s.step(0, 0) }; s.pz[1] = 3f; repeat(120) { s.step(0, 0) }; return s }
        val a = setup()
        assertEquals(3f, a.dnZ[0], 0.05f, "the drone lined up with Spore")
        // walking straight at it: caught, just as in 2D
        var t = 0
        while (a.phase == Sim.PLAY && t++ < 120) a.step(0, In.RIGHT)
        assertEquals(Sim.DEAD, a.phase); assertEquals(Cause.DRONE, a.cause); assertEquals(SPORE, a.deadWho)
        // dashing across the band while passing under it: it cannot keep up
        val b = setup()
        t = 0
        while (b.px[1] < 15f && b.phase == Sim.PLAY && t++ < 200) b.step(0, In.stick(0, 0.7071f, -0.7071f))
        assertEquals(Sim.PLAY, b.phase, "slipped past: Spore z=${b.pz[1]}, drone z=${b.dnZ[0]}")
        assertTrue(b.px[1] >= 15f)
        // on Normal drones sleep, in 3D as in 2D
        val n = sim3(l, Diff.NORMAL); repeat(5) { n.step(0, 0) }; n.pz[1] = 3f; repeat(60) { n.step(0, 0) }
        assertEquals(0f, n.dnZ[0])
    }

    @Test
    fun mineRowLetsYouThroughOnlyAtItsGap() {
        val l = room(mapOf(15 to "#.P..Q......o.............A.B..#"), mapOf('o' to mine()))
        val probe = sim3(l)
        val gap = probe.mineGapZ(0)
        val zs = FloatArray(16); val n = probe.mineZs(0, zs)
        assertTrue(n >= 6, "a row of mines across the band: $n")
        // what you see is what sets it off: away from the gap a mine is always within reach
        var z = -Band.WALK
        while (z <= Band.WALK) {
            if (abs(z - gap) > Sim.MINE_GAP - Sim.MINE_TRIG + 0.01f) {
                var near = 99f
                for (k in 0 until n) near = minOf(near, abs(z - zs[k]))
                assertTrue(near <= Sim.MINE_TRIG + 0.01f, "z=$z: nearest mine $near away (gap $gap)")
            }
            z += 0.05f
        }
        val off = if (gap > 0f) gap - 1.6f else gap + 1.6f
        val edge = if (gap > 0f) -Band.WALK else Band.WALK
        for ((wz, sets) in listOf(gap to false, gap + 0.3f to false, off to true, edge to true)) {
            val s = sim3(l); repeat(5) { s.step(0, 0) }
            s.pz[1] = wz
            var t = 0
            while (s.px[1] < 14f && t++ < 200) s.step(0, In.RIGHT)
            assertEquals(sets, s.mineT[0] != 0, "gap at $gap, walked over at z=$wz")
        }
        // in 2D a mine fills the whole way
        val s2 = Sim(l); repeat(5) { s2.step(0, 0) }
        var t = 0
        while (s2.px[1] < 14f && t++ < 200) s2.step(0, In.RIGHT)
        assertTrue(s2.mineT[0] != 0)
    }

    @Test
    fun rocketsFlyAndBurstInDepth() {
        val l = room(mapOf(3 to "#.......r......................#"), mapOf('r' to rocket(2, period = 2f)))
        // a rocket put in the air by hand, flying at Spore from the right: it must meet Spore across the band too
        for ((dz, hit) in listOf(0f to true, 3f to false)) {
            val s = sim3(l); repeat(5) { s.step(0, 0) }
            s.pz[1] = 1.5f
            val hx = s.px[1] + Phys.PW / 2; val hy = s.py[1] + Phys.PH / 2
            s.rkLife[0] = 200; s.rkX[0] = hx + 1.6f; s.rkY[0] = hy; s.rkA[0] = Math.PI.toFloat(); s.rkZ[0] = 1.5f - dz
            var boom = false
            repeat(24) { s.step(0, 0); if (s.events.any { it[0].toInt() == Ev.BOOM }) boom = true }
            assertEquals(hit, boom, "a rocket $dz across the band from Spore")
            assertEquals(if (hit) Sim.DEAD else Sim.PLAY, s.phase)
        }
        // a blast is a ball: it reaches so far across the band and no further
        for ((dz, dies) in listOf(0.6f to true, 1.6f to false)) {
            val s = sim3(l); repeat(5) { s.step(0, 0) }
            s.pz[1] = 0f
            s.rkLife[0] = 1; s.rkX[0] = s.px[1] + Phys.PW / 2; s.rkY[0] = s.py[1] - 0.2f; s.rkA[0] = -Math.PI.toFloat() / 2; s.rkZ[0] = dz
            s.step(0, 0)
            assertTrue(s.events.any { it[0].toInt() == Ev.BOOM && abs(it[4] - dz) < 0.1f }, "the burst happens where the rocket was")
            assertEquals(dies, s.phase == Sim.DEAD, "a burst $dz across the band")
        }
        // a launch leaves from the hatch nearest the target
        val s = sim3(l); repeat(5) { s.step(0, 0) }
        s.pz[0] = 2.9f; s.pz[1] = 2.9f
        var t = 0
        while (s.rkLife[0] == 0 && t++ < 200) s.step(0, 0)
        assertEquals(3.2f, s.rkZ[0], 0.05f)
    }

    @Test
    fun aimedGunRidesItsRailAndItsBulletsKeepTheirLane() {
        val l = room(mapOf(2 to "#....n.........................#"), mapOf('n' to sentry(2, period = 1f)))
        // Spore stands at the far side under the gun: it slides over, lines up and fires down that lane
        val s = sim3(l); repeat(5) { s.step(0, 0) }
        s.pz[1] = -2.5f
        var shotZ = Float.NaN
        var t = 0
        while (s.phase == Sim.PLAY && t++ < 400) { s.step(0, 0); s.events.firstOrNull { it[0].toInt() == Ev.SHOOT }?.let { if (shotZ.isNaN()) shotZ = it[4] } }
        assertTrue(abs(shotZ + 2.5f) < 0.4f, "fired once lined up: shot at z=$shotZ")
        assertEquals(Sim.DEAD, s.phase); assertEquals(Cause.SHOT, s.cause)
        // a bullet in another lane flies past
        for ((dz, kills) in listOf(0f to true, 1f to false)) {
            val b = sim3(l); repeat(5) { b.step(0, 0) }
            b.pz[1] = 0.5f
            b.sbLife[0] = 100; b.sbX[0] = b.px[1] + Phys.PW / 2 - 1f; b.sbY[0] = b.py[1] + Phys.PH / 2; b.sbVX[0] = 9f / 60f; b.sbVY[0] = 0f; b.sbZ[0] = 0.5f + dz
            repeat(14) { b.step(0, 0) }
            assertEquals(kills, b.phase == Sim.DEAD, "a bullet $dz across the band")
        }
    }

    private val mixed = mapOf(2 to "#....n.........r...............#", 15 to "#.P..Q....w.o.............A.B..#")
    private val mixedSpecs = mapOf('n' to sentry(2, period = 1.5f), 'r' to rocket(2), 'w' to drone(dx = 3f, speed = 2f), 'o' to mine())

    @Test
    fun depthStateRoundTripsAndReplays() {
        val l = room(mixed, mixedSpecs)
        val a = sim3(l)
        repeat(20) { a.step(0, In.stick(0, 0f, 1f)) }
        repeat(50) { a.step(0, 0) }
        assertTrue(a.dnZ[0] > 0.5f && a.sentZ[0] > 0.5f, "the hunters came across the band: drone ${a.dnZ[0]}, gun ${a.sentZ[0]}")
        val bytes = a.save()
        val b = sim3(l); b.load(bytes)
        assertTrue(bytes.contentEquals(b.save()))
        repeat(150) {
            val i0 = In.stick(0, 0.3f, -0.6f); val i1 = In.stick(0, -0.2f, 0.5f)
            a.step(i0, i1); b.step(i0, i1)
        }
        assertTrue(a.save().contentEquals(b.save()), "deterministic after load")
    }

    @Test
    fun twoDKeepsTheHuntersOnOneLine() {
        val l = room(mixed, mixedSpecs)
        val s = Sim(l)
        repeat(300) { s.step(In.stick(0, 0.3f, -0.6f), In.stick(0, -0.2f, 0.9f)) }
        assertTrue(s.dnZ.all { it == 0f } && s.sentZ.all { it == 0f } && s.rkZ.all { it == 0f } && s.sbZ.all { it == 0f })
        assertEquals(0f, s.pz[0]); assertEquals(0f, s.pz[1])
    }
}
