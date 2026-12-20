package kt3

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The look-only physics of the 3D view: the heroes' jelly and sparks that bounce on the floor. */
class VisualPhysicsTest {
    private fun room(vararg patch: Pair<Int, String>): Level {
        val r = MutableList(18) { if (it == 0 || it == 17) "#".repeat(32) else "#" + ".".repeat(30) + "#" }
        r[16] = "#P" + ".".repeat(18) + "Q" + ".".repeat(8) + "AB#"
        for ((y, s) in patch) r[y] = s
        return level(0) { name = "v"; map = r.joinToString("\n") }
    }

    private class Run(val sim: Sim, val view: View3D) {
        var time = 0f
        fun tick(i0: Int = 0, i1: Int = 0) {
            sim.capturePrev()
            sim.step(i0, i1)
            for (e in sim.events) view.onEvent(e[0].toInt(), e[1], e[2], e[3].toInt(), e.getOrElse(4) { Float.NaN })
            time += 1 / 60f
            view.alpha = 1f
            view.update(sim, 1 / 60f, time, 0)
        }
    }

    private fun run(l: Level): Run { val s = Sim(l); s.depth = true; return Run(s, View3D()) }

    @Test
    fun landingSquashesThenWobblesLikeJelly() {
        for (hero in 0..1) {
            val r = run(room())
            repeat(30) { r.tick() }
            // a fall of four tiles
            r.sim.py[hero] -= 4f
            var landedAt = -1; var maxSq = 0f; var minAfter = 0f; var lo = 0f; var hi = 0f
            for (t in 0 until 200) {
                r.tick()
                val a = r.view.anim[hero]
                lo = minOf(lo, a.squash); hi = maxOf(hi, a.squash)
                if (landedAt < 0 && r.sim.pground[hero] != 0) landedAt = t
                if (landedAt >= 0) {
                    if (a.squash > maxSq) maxSq = a.squash
                    if (maxSq > 0.1f && a.squash < minAfter) minAfter = a.squash
                }
            }
            val a = r.view.anim[hero]
            assertTrue(landedAt >= 0, "landed")
            assertTrue(maxSq > 0.15f, "hero $hero: the landing squashes ($maxSq)")
            assertTrue(minAfter < -0.01f, "hero $hero: and it springs back past round, like jelly ($minAfter)")
            assertTrue(lo >= -0.2f && hi <= 0.36f, "hero $hero: never broken-looking: $lo..$hi")
            assertTrue(abs(a.squash) < 0.01f, "hero $hero: settled again (${a.squash})")
        }
    }

    @Test
    fun aSharpTurnSwaysTheBodyAndItSettles() {
        val r = run(room())
        repeat(30) { r.tick() }
        repeat(40) { r.tick(In.RIGHT) }
        var maxTip = 0f
        repeat(30) {
            r.tick(In.LEFT)
            val a = r.view.anim[ION]
            maxTip = maxOf(maxTip, abs(a.pitch) + abs(a.roll))
            assertTrue(abs(a.swayX) <= 0.35f && abs(a.swayZ) <= 0.35f, "sway stays sane")
        }
        assertTrue(maxTip > 0.05f, "turning round tips the body ($maxTip)")
        repeat(150) { r.tick() }
        val a = r.view.anim[ION]
        assertTrue(abs(a.pitch) < 0.01f && abs(a.roll) < 0.01f, "upright again: ${a.pitch}, ${a.roll}")
    }

    @Test
    fun aTeleportOrRespawnStartsTheJellyAtRest() {
        val r = run(room())
        repeat(30) { r.tick() }
        repeat(40) { r.tick(In.RIGHT) }
        r.sim.px[ION] = 3f; r.sim.pvx[ION] = 0f
        r.tick()
        val a = r.view.anim[ION]
        assertEquals(0f, a.swayX, "no lurch from being put somewhere new")
        assertEquals(0f, a.jelly, "no squash from being put somewhere new")
    }

    @Test
    fun sparksBounceAndSettleOnTheFloor() {
        val l = room()
        val pt = Particles3()
        pt.level = l
        // a spark dropped from four tiles up, and one thrown sideways at the wall
        pt.add(10.5f, 13f, 0f, 0f, 0f, 0f, 8f, 0.05f, 0xFFFFFF, 9f)
        pt.add(28.5f, 15f, 0f, 14f, -2f, 0f, 8f, 0.05f, 0xFFFFFF, 9f)
        var maxY = 0f; var bounced = false; var touched = false
        repeat(300) {
            pt.update(1 / 60f)
            maxY = maxOf(maxY, pt.y[0])
            if (pt.y[0] > 16.9f) touched = true
            if (touched && pt.vy[0] < -0.5f) bounced = true
            assertTrue(pt.x[1] < 31f, "the spark thrown at the wall stays out of it: ${pt.x[1]}")
        }
        assertTrue(maxY <= 17f, "never through the floor (lowest $maxY)")
        assertTrue(bounced, "it bounced")
        assertTrue(abs(pt.y[0] - 17f) < 0.01f && abs(pt.vy[0]) < 0.05f, "lies still on the floor: y=${pt.y[0]} vy=${pt.vy[0]}")
        assertTrue(abs(pt.y[1] - 17f) < 0.01f, "the other one too: y=${pt.y[1]}")
        // without a level they fall freely, exactly as before
        val free = Particles3()
        free.add(10.5f, 13f, 0f, 0f, 0f, 0f, 5f, 0.05f, 0xFFFFFF, 9f)
        repeat(120) { free.update(1 / 60f) }
        assertTrue(free.y[0] > 17.5f, "no level, no floor: ${free.y[0]}")
        // smoke still rises through everything
        val smoke = Particles3()
        smoke.level = l
        smoke.add(10.5f, 1.5f, 0f, 0f, -1f, 0f, 3f, 0.1f, 0xAAAAAA, -0.4f, 1)
        repeat(100) { smoke.update(1 / 60f) }
        assertTrue(smoke.y[0] < 1.4f, "smoke untouched: ${smoke.y[0]}")
    }

    @Test
    fun dropletsGoOutInAPool() {
        val l = room(16 to "#P" + ".".repeat(6) + "IIII" + ".".repeat(8) + "Q" + ".".repeat(8) + "AB#")
        val pt = Particles3()
        pt.level = l
        pt.add(9.5f, 14f, 0f, 0f, 0f, 0f, 5f, 0.05f, 0xFF8040, 14f, 2)
        repeat(120) { pt.update(1 / 60f) }
        assertTrue(pt.life[0] <= 0f, "the droplet went out in the pool (y=${pt.y[0]})")
    }
}
