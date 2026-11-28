package kt3

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Rhythm hints. Every moving hazard in the game is deterministic — its
 * position is a function of time — so the future can be played forward:
 * for the hazard just ahead of a player we look up to four seconds ahead
 * for a gap long enough to run through, and for a bolt flying at them we
 * know exactly when it arrives. The renderer turns this into a countdown:
 * WAIT 1.4 → GO!, or JUMP! as a bolt closes in.
 */
class RhythmHints(val level: Level) {
    class Hint {
        /** 0 none, 1 wait, 2 go, 3 jump. */
        var kind = 0
        /** Seconds until the gap opens (wait), the gap lasts (go) or the bolt arrives (jump). */
        var secs = 0f
        /** 0..1 for the ring. */
        var frac = 0f
        /** The stretch of floor the hazard sweeps (world x). */
        var x0 = 0f; var x1 = 0f; var y = 0f
        var dangerNow = false
    }

    private val lens = HashMap<ObjDef, FloatArray>()

    /** Beam length of a sweeping laser by angle (the rock never moves, so it is traced once). */
    private fun beamTable(sim: Sim, o: ObjDef): FloatArray = lens.getOrPut(o) { FloatArray(360) { sim.beamLen(o, it * 6.2831855f / 360f) } }

    private fun circleRect(cx: Float, cy: Float, r: Float, x0: Float, y0: Float, x1: Float, y1: Float): Boolean {
        val nx = cx.coerceIn(x0, x1); val ny = cy.coerceIn(y0, y1)
        return (cx - nx) * (cx - nx) + (cy - ny) * (cy - ny) < r * r
    }

    private fun segRect(ax: Float, ay: Float, bx: Float, by: Float, x0: Float, y0: Float, x1: Float, y1: Float): Boolean {
        val n = (max(abs(bx - ax), abs(by - ay)) / 0.15f).toInt() + 1
        for (k in 0..n) { val t = k / n.toFloat(); val x = ax + (bx - ax) * t; val y = ay + (by - ay) * t; if (x in x0..x1 && y in y0..y1) return true }
        return false
    }

    /** A hazard that can be timed, as a test "does it touch this box at time t". */
    private class Haz(val cx: Float, val cy: Float, val reach: Float, val hit: (Float, Float, Float, Float, Float) -> Boolean)

    private fun hazards(sim: Sim): List<Haz> {
        val out = ArrayList<Haz>()
        level.saws.forEachIndexed { i, o -> out += Haz(o.x + o.dx / 2, o.y + o.dy / 2, max(abs(o.dx), abs(o.dy)) / 2 + 0.6f) { t, x0, y0, x1, y1 -> circleRect(sim.sawX(i, t), sim.sawY(i, t), 0.46f, x0, y0, x1, y1) } }
        level.pendulums.forEachIndexed { i, o -> out += Haz(o.x, o.y + o.range, o.range + 0.6f) { t, x0, y0, x1, y1 -> circleRect(sim.pendX(i, t), sim.pendY(i, t), 0.4f, x0, y0, x1, y1) } }
        for (o in level.firebars) out += Haz(o.x, o.y, o.range + 0.4f) { t, x0, y0, x1, y1 ->
            val a0 = sim.spinAngle(o, t); var hit = false
            for (arm in 0 until o.need) { val a = a0 + arm * 6.2831855f / o.need; var r = 0.5f; while (r <= o.range + 0.01f && !hit) { if (circleRect(o.x + cos(a) * r, o.y + sin(a) * r, 0.25f, x0, y0, x1, y1)) hit = true; r += 0.5f } }
            hit
        }
        for (o in level.sawArms) out += Haz(o.x, o.y, o.range + 0.6f) { t, x0, y0, x1, y1 ->
            val a0 = sim.spinAngle(o, t); var hit = false
            for (arm in 0 until o.need) { val a = a0 + arm * 6.2831855f / o.need; if (circleRect(o.x + cos(a) * o.range, o.y + sin(a) * o.range, 0.5f, x0, y0, x1, y1)) hit = true }
            hit
        }
        for (o in level.spinLasers) {
            val tab = beamTable(sim, o)
            out += Haz(o.x, o.y, 12f) { t, x0, y0, x1, y1 ->
                val a0 = sim.spinAngle(o, t); var hit = false
                for (b in 0 until o.need) {
                    val a = a0 + b * 6.2831855f / o.need
                    val idx = (((a / 6.2831855f) % 1f + 1f) % 1f * 360f).toInt().coerceIn(0, 359)
                    val len = tab[idx]
                    if (segRect(o.x, o.y, o.x + cos(a) * len, o.y + sin(a) * len, x0, y0, x1, y1)) { hit = true; break }
                }
                hit
            }
        }
        if (sim.dronesActive) level.drones.forEachIndexed { i, o -> out += Haz(o.x + o.dx / 2, o.y + o.dy / 2, max(abs(o.dx), abs(o.dy)) / 2 + 0.6f) { t, x0, y0, x1, y1 -> circleRect(sim.droneX(i, t), sim.droneY(i, t), Sim.DRONE_R + 0.1f, x0, y0, x1, y1) } }
        // guns that rain bolts across the path (the ones firing along it are jumped, see below)
        for (s in sim.stX.indices) {
            if (abs(sim.stAy[s]) < 0.5f) continue
            val mx = sim.stX[s] + sim.stAx[s] * sim.stRange[s] / 2; val my = sim.stY[s] + sim.stAy[s] * sim.stRange[s] / 2
            out += Haz(mx, my, sim.stRange[s] / 2 + 0.4f) { t, x0, y0, x1, y1 ->
                val n = sim.bolts(s, t, buf); var hit = false
                for (k in 0 until n) if (circleRect(sim.stX[s] + sim.stAx[s] * buf[k], sim.stY[s] + sim.stAy[s] * buf[k], 0.22f, x0, y0, x1, y1)) { hit = true; break }
                hit
            }
        }
        // blinking lasers on Hard and Nightmare
        level.lasers.forEachIndexed { i, o ->
            if (o.blinkOn <= 0f) return@forEachIndexed
            val ddx = when (o.dir) { 0 -> 1f; 2 -> -1f; else -> 0f }; val ddy = when (o.dir) { 1 -> 1f; 3 -> -1f; else -> 0f }
            val len = max(sim.laserLen[i], laserMax.getOrPut(o) { 0f }).also { laserMax[o] = it }
            if (len <= 0f) return@forEachIndexed
            val ax = o.x + 0.5f + ddx * 0.5f; val ay = o.y + 0.5f + ddy * 0.5f
            out += Haz(ax + ddx * len / 2, ay + ddy * len / 2, len / 2 + 0.5f) { t, x0, y0, x1, y1 -> sim.blinkOn(o, t) && segRect(ax, ay, ax + ddx * len, ay + ddy * len, x0, y0, x1, y1) }
        }
        return out
    }
    private val laserMax = HashMap<ObjDef, Float>()
    private val buf = FloatArray(64)

    private val spans = HashMap<Long, FloatArray>()
    private var cache: List<Haz>? = null
    private var cacheSim: Sim? = null

    /** Fills [h] for player [p] at time [now] (ticks, may be fractional). */
    fun compute(sim: Sim, p: Int, now: Float, h: Hint) {
        h.kind = 0
        if (cacheSim !== sim) { cache = hazards(sim); cacheSim = sim; spans.clear() }
        val all = cache ?: return
        val face = sim.pface[p].toFloat()
        val bx0 = sim.px[p]; val by0 = sim.py[p] + 0.06f; val bx1 = bx0 + Phys.PW; val by1 = sim.py[p] + Phys.PH
        val pcx = bx0 + Phys.PW / 2
        jump(sim, p, now, h)
        if (h.kind == 3) return
        // the nearest hazard ahead whose sweep crosses this player's height
        var best: Haz? = null; var bestD = 9f; var zx0 = 0f; var zx1 = 0f
        for ((zi, z) in all.withIndex()) {
            if (abs(z.cx - pcx) > z.reach + 7f || abs(z.cy - (by0 + by1) / 2) > z.reach + 2f) continue
            // where along the floor does it reach at this height? (periodic, so worked out once per height)
            val key = zi.toLong() * 100000L + (by0 * 4f).toInt()
            val span = spans.getOrPut(key) {
                var lo = 1e9f; var hi = -1e9f
                var x = z.cx - z.reach
                while (x <= z.cx + z.reach) {
                    var t = now
                    while (t < now + 300f) { if (z.hit(t, x, by0, x + 0.25f, by1)) { lo = min(lo, x); hi = max(hi, x + 0.25f); break }; t += 5f }
                    x += 0.25f
                }
                floatArrayOf(lo, hi)
            }
            val lo = span[0]; val hi = span[1]
            if (hi < lo) continue
            val ahead = if (face >= 0f) lo - bx1 else bx0 - hi
            val inside = bx1 > lo && bx0 < hi
            if (!inside && (ahead < -0.2f || ahead > 6f)) continue
            val d = if (inside) 0f else ahead
            if (d < bestD) { bestD = d; best = z; zx0 = lo; zx1 = hi }
        }
        val z = best ?: return
        h.x0 = zx0; h.x1 = zx1; h.y = by1
        // run it forward: start now (or later), run through at full speed — does the hazard ever touch us?
        val dir = if (face >= 0f) 1f else -1f
        val startX = bx0
        val endX = if (dir > 0f) zx1 + 0.25f else zx0 - Phys.PW - 0.25f
        val need = (abs(endX - startX) / Phys.RUN * 60f + 6f).coerceIn(6f, 180f)
        fun canGo(t0: Float): Boolean {
            var u = 0f
            while (u <= need) {
                val x = startX + dir * Phys.RUN * (u / 60f)
                if (z.hit(t0 + u, x, by0, x + Phys.PW, by1)) return false
                u += 2f
            }
            return true
        }
        h.dangerNow = z.hit(now, zx0, by0, zx1, by1)
        var t = now
        while (t < now + 240f) {
            if (canGo(t)) {
                if (t <= now + 1f) {
                    // go now: how long this chance lasts
                    var g = now; while (g < now + 120f && canGo(g)) g += 4f
                    h.kind = 2; h.secs = (g - now) / 60f; h.frac = ((g - now) / 120f).coerceIn(0.1f, 1f)
                } else { h.kind = 1; h.secs = (t - now) / 60f; h.frac = (1f - (t - now) / 240f).coerceIn(0f, 1f) }
                return
            }
            t += 3f
        }
        // no way to run through (a saw sweeping the whole floor): jump when it reaches you
        var u = now
        while (u < now + 180f) { if (z.hit(u, bx0 - 0.1f, by0, bx1 + 0.1f, by1)) break; u += 2f }
        h.kind = 3; h.secs = (u - now) / 60f; h.frac = ((u - now) / 80f).coerceIn(0f, 1f)
        h.x0 = pcx; h.x1 = pcx; h.y = by1
    }

    /** A bolt flying along the floor at the player: jump at the right moment. */
    private fun jump(sim: Sim, p: Int, now: Float, h: Hint) {
        val pcx = sim.px[p] + Phys.PW / 2; val pcy = sim.py[p] + Phys.PH / 2
        var best = 1e9f
        for (s in sim.stX.indices) {
            val ax = sim.stAx[s]; val ay = sim.stAy[s]
            if (abs(ay) > 0.5f) continue
            val dx = pcx - sim.stX[s]; val dy = pcy - sim.stY[s]
            val along = dx * ax + dy * ay; val perp = abs(-dx * ay + dy * ax)
            if (along < 0f || along > sim.stRange[s] || perp > Phys.PH / 2 + 0.2f || along > 14f) continue
            val n = sim.bolts(s, now, buf)
            for (k in 0 until n) if (buf[k] < along) best = min(best, (along - buf[k]) / sim.stSpd[s])
            // the next bolt, not yet fired
            val per = sim.stPer[s]; val ph = (now + sim.stPh[s]) % per
            best = min(best, (per - ph) + along / sim.stSpd[s])
        }
        if (best < 80f) {
            h.kind = 3; h.secs = best / 60f; h.frac = (best / 80f).coerceIn(0f, 1f)
            h.x0 = pcx; h.x1 = pcx; h.y = sim.py[p] + Phys.PH
        }
    }
}
