package kt3

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The 3D band: heroes walk across it; in 2D nothing about the simulation changes. */
class DepthTest {
    private fun room(gem: Boolean = false, rope: Boolean = false, tether: Float = 0f): Level = level(0) {
        name = "depth"
        if (rope) { this.rope = true; this.tether = tether }
        val air = "#" + ".".repeat(30) + "#"
        val floor = if (gem) "#P.Q.......a" + ".".repeat(17) + "AB#" else "#P.Q" + ".".repeat(25) + "AB#"
        map = (listOf("#".repeat(32)) + List(15) { air } + listOf(floor, "#".repeat(32))).joinToString("\n")
    }

    private fun stick(x: Float, z: Float, extra: Int = 0) = In.stick(extra, x, z)

    @Test
    fun inputPacking() {
        val b = In.stick(In.JUMP, 0.6f, -0.8f)
        assertTrue(b and In.ANALOG != 0 && b and In.JUMP != 0 && b and In.RIGHT != 0 && b and In.LEFT == 0)
        assertEquals(76, In.ax(b)); assertEquals(-102, In.az(b))
        assertEquals(0, In.stick(0, 0f, 0f), "a resting stick sends nothing")
        assertTrue(In.idle(In.stick(0, 0.001f, 0f)))
        // longer than 1 is clamped to the circle
        val c = In.stick(0, 3f, 4f)
        assertEquals(76, In.ax(c)); assertEquals(102, In.az(c))
    }

    @Test
    fun twoDIgnoresTheStick() {
        // the same run with stick bits and with plain buttons gives the same 2D world, bit for bit
        val a = Sim(room()); val b = Sim(room())
        for (t in 0 until 240) {
            val x = if (t % 90 < 60) 1f else -1f
            val z = if (t % 40 < 20) 0.7f else -0.7f
            val dir = if (x > 0) In.RIGHT else In.LEFT
            val jump = if (t % 50 == 10) In.JUMP else 0
            a.step(stick(x, z, jump) or dir, 0)
            b.step(dir or jump, 0)
        }
        assertEquals(b.px[0], a.px[0]); assertEquals(b.py[0], a.py[0]); assertEquals(0f, a.pz[0])
    }

    @Test
    fun walksAcrossTheBandAndStopsAtItsEdge() {
        val s = Sim(room()).also { it.depth = true }
        repeat(20) { s.step(0, 0) }
        val x0 = s.px[0]
        repeat(120) { s.step(stick(0f, 1f), 0) }
        assertEquals(Band.WALK, s.pz[0], 1e-4f)
        assertTrue(abs(s.px[0] - x0) < 1e-3f, "straight across: no drift along the level")
        repeat(240) { s.step(stick(0f, -1f), 0) }
        assertEquals(-Band.WALK, s.pz[0], 1e-4f)
        // diagonal: slower along the level than a straight run
        val sx = Sim(room()).also { it.depth = true }; val sd = Sim(room()).also { it.depth = true }
        repeat(20) { sx.step(0, 0); sd.step(0, 0) }
        repeat(40) { sx.step(stick(1f, 0f), 0); sd.step(stick(0.7071f, 0.7071f), 0) }
        assertTrue(sd.px[0] - sd.prevPx[0] < sx.px[0] - sx.prevPx[0])
        assertTrue(sx.px[0] - sx.prevPx[0] > 6.1f / 60f, "a full push runs at full speed")
    }

    @Test
    fun standingOnThePartnerNeedsToBeLinedUp() {
        for ((gap, lands) in listOf(0.3f to true, 1.6f to false)) {
            val s = Sim(room()).also { it.depth = true }
            repeat(20) { s.step(0, 0) }
            // Spore waits; Ion is dropped right above, [gap] across the band
            s.px[0] = s.px[1]; s.py[0] = s.py[1] - 2.2f; s.pvy[0] = 0f; s.pground[0] = 0
            s.pz[0] = gap; s.pz[1] = 0f
            repeat(60) { s.step(0, 0) }
            val onHead = s.pground[0] == 3000 + 1
            assertEquals(lands, onHead, "gap $gap: on head=$onHead y0=${s.py[0]} y1=${s.py[1]}")
            if (lands) {
                // ... and is carried when the partner walks across
                val z0 = s.pz[0]
                repeat(30) { s.step(0, stick(0f, -1f)) }
                assertTrue(s.pz[0] < z0 - 1f, "rider carried across: ${s.pz[0]}")
                assertEquals(3000 + 1, s.pground[0])
            }
        }
    }

    @Test
    fun gemsWaitAtTheirSpot() {
        val lvl = room(gem = true)
        val g = lvl.gems.first { it.element == ION }
        val gz = Band.gemZ(g.x, g.y)
        for (side in listOf(gz, if (gz > 0) gz - 2.2f else gz + 2.2f)) {
            val s = Sim(lvl).also { it.depth = true }
            repeat(10) { s.step(0, 0) }
            s.pz[0] = side
            var t = 0
            while (s.px[0] < g.x + 2 && t++ < 400) s.step(In.RIGHT, 0)
            val got = s.gemCount() == 1
            assertEquals(abs(side - gz) < Band.REACH, got, "gem at z=$gz, walked at z=$side")
        }
    }

    @Test
    fun chainSpansTheGapAcrossTheBand() {
        val s = Sim(room(rope = true, tether = 4f)).also { it.depth = true }
        repeat(20) { s.step(0, 0) }
        // side by side along the level, then Ion walks straight across the band
        repeat(200) { s.step(stick(0f, 1f), stick(0f, -1f)) }
        val dx = s.px[0] - s.px[1]; val dy = s.py[0] - s.py[1]; val dz = s.pz[0] - s.pz[1]
        val d = kotlin.math.sqrt(dx * dx + dy * dy + dz * dz)
        assertTrue(d < 4f + 0.25f, "the chain holds across the band: $d")
        assertTrue(abs(dz) > 3f, "they did spread across: $dz")
    }

    @Test
    fun exitNeedsTheDoorway() {
        val s = Sim(room()).also { it.depth = true }
        repeat(10) { s.step(0, 0) }
        for (p in 0..1) {
            val e = s.level.exits[p]
            s.px[p] = e.x + 0.5f - Phys.PW / 2; s.py[p] = e.y + 2f - Phys.PH - 0.01f
        }
        s.pz[0] = 2f; s.pz[1] = 0f
        repeat(40) { s.step(0, 0) }
        assertEquals(Sim.PLAY, s.phase, "Ion is beside the door, not in it")
        s.pz[0] = 0.2f
        repeat(40) { s.step(0, 0) }
        assertEquals(Sim.WIN, s.phase)
    }

    @Test
    fun saveCarriesDepth() {
        val s = Sim(room()).also { it.depth = true }
        repeat(30) { s.step(stick(0.5f, 0.8f), stick(-0.2f, -1f)) }
        val snap = s.save()
        val t = Sim(room()).also { it.depth = true }
        t.load(snap)
        assertEquals(s.pz[0], t.pz[0]); assertEquals(s.pz[1], t.pz[1]); assertEquals(s.pvz[1], t.pvz[1]); assertEquals(s.pin[0], t.pin[0])
        repeat(30) { s.step(stick(1f, 0f), 0); t.step(stick(1f, 0f), 0) }
        assertEquals(s.px[0], t.px[0]); assertEquals(s.pz[0], t.pz[0])
    }
}
