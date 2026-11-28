package kt3

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * Coarse, deliberately lenient reachability check on the tile grid: every door
 * and lock is treated as open and a partner boost (3 tiles) is always allowed.
 * If something is unreachable even under these rules, the level is broken.
 */
class ReachabilityTest {
    private class Grid(val l: Level, val el: Int) {
        val W = Level.W; val H = Level.H
        val blocked = BooleanArray(W * H)
        val support = BooleanArray(W * H)   // a player standing in this cell is held up
        val deadly = BooleanArray(W * H)
        val spring = BooleanArray(W * H)
        val platGroup = IntArray(W * H) { -1 }

        init {
            for (cy in 0 until H) for (cx in 0 until W) {
                val i = cy * W + cx
                blocked[i] = when (l.tiles[i]) {
                    T.SOLID, T.CONV_L, T.CONV_R, T.CRUMBLE, T.SPRING, T.PLASMA, T.GOO, T.VOID, T.ICE -> true
                    T.FIELD_ION -> el != ION
                    T.FIELD_SPORE -> el != SPORE
                    else -> false
                }
                deadly[i] = l.tiles[i] == T.SPIKE || l.tiles[i] == T.HSPIKE
            }
            for (o in l.lasers + l.receivers) blocked[o.y.toInt() * W + o.x.toInt()] = true
            for (cy in 0 until H) for (cx in 0 until W) {
                val i = cy * W + cx
                if (blocked[i]) continue
                val b = l.tile(cx, cy + 1)
                val bi = (cy + 1) * W + cx
                support[i] = when (b) {
                    T.SOLID, T.CONV_L, T.CONV_R, T.CRUMBLE, T.LOCK, T.ONEWAY, T.SPRING, T.ICE -> true
                    T.PLASMA -> el == ION
                    T.GOO -> el == SPORE
                    T.FIELD_ION -> el != ION
                    T.FIELD_SPORE -> el != SPORE
                    else -> cy + 1 < H && bi < W * H && blocked[bi]
                }
                spring[i] = b == T.SPRING
                if (b == T.PLASMA && el != ION || b == T.GOO && el != SPORE || b == T.VOID) deadly[i] = true
            }
            for (f in l.fans) support[f.y.toInt() * W + f.x.toInt()] = true
            l.platforms.forEachIndexed { gi, p ->
                val len = max(abs(p.dx), abs(p.dy)).roundToInt()
                for (s in 0..len) {
                    val t = if (len == 0) 0f else s / len.toFloat()
                    val row = (p.y + p.dy * t).roundToInt() - 1
                    for (k in 0 until p.w.toInt()) {
                        val col = (p.x + p.dx * t).roundToInt() + k
                        if (row in 0 until H && col in 0 until W && !blocked[row * W + col]) {
                            support[row * W + col] = true; platGroup[row * W + col] = gi
                        }
                    }
                }
            }
        }

        fun pass(cx: Int, cy: Int) = cx in 0 until W && cy in 0 until H && !blocked[cy * W + cx]
        fun stand(cx: Int, cy: Int) = pass(cx, cy) && support[cy * W + cx] && !deadly[cy * W + cx]

        fun reach(sx: Int, sy: Int): BooleanArray {
            val seen = BooleanArray(W * H)
            val q = ArrayDeque<Int>()
            fun push(x: Int, y: Int) {
                // fall until supported
                var cy = y
                while (pass(x, cy) && !stand(x, cy)) { if (deadly[cy * W + x]) return; cy++ }
                if (!stand(x, cy)) return
                val i = cy * W + x
                if (!seen[i]) { seen[i] = true; q.add(i) }
            }
            push(sx, sy)
            while (q.isNotEmpty()) {
                val i = q.removeFirst(); val cx = i % W; val cy = i / W
                for (d in intArrayOf(-1, 1)) if (pass(cx + d, cy)) push(cx + d, cy)
                if (l.tile(cx, cy + 1) == T.ONEWAY && pass(cx, cy + 2)) push(cx, cy + 2) // drop through a board
                // chained levels: a partner on a ledge can haul you up as far as the chain reaches
                var rise = if (l.rope) max(3, l.tether.toInt()) else 3
                if (spring[i]) rise = 6
                for (f in l.fans) if (f.x.toInt() == cx && cy <= f.y.toInt()) rise = max(rise, (f.y + 0.6f - l.fanReach[l.fans.indexOf(f)]).let { cy - it.toInt() + 1 })
                // jumps: go up to a peak row, across, then land
                for (peak in cy - 1 downTo cy - rise) {
                    if (!pass(cx, peak)) break
                    val reachX = if (l.rope) 6 else 4   // on a chain you can swing further than you jump
                    for (dx in -reachX..reachX) {
                        val tx = cx + dx
                        var ok = true
                        val step = if (dx > 0) 1 else -1
                        var c = cx
                        while (c != tx) { c += step; if (!pass(c, peak)) { ok = false; break } }
                        if (ok) push(tx, peak)
                    }
                }
                val g = platGroup[i]
                if (g >= 0) for (j in platGroup.indices) if (platGroup[j] == g && !seen[j]) { seen[j] = true; q.add(j) }
                for (t in l.teleports) if (t.x.toInt() == cx && t.y.toInt() == cy) {
                    val o = l.teleports.first { it !== t && it.pair == t.pair }
                    push(o.x.toInt(), o.y.toInt())
                }
            }
            return seen
        }
    }

    @Test
    fun everyLevelIsReachable() {
        val problems = ArrayList<String>()
        for (l in Levels.all) {
            val sets = Array(2) { el -> Grid(l, el).let { g -> g.reach(l.spawn[el][0].toInt(), l.spawn[el][1].toInt() - 1) } }
            fun can(el: Int, x: Float, y: Float) = sets[el][y.toInt() * Level.W + x.toInt()]
            for (el in 0..1) {
                val e = l.exits[el]
                if (!can(el, e.x, e.y + 1)) problems += "${l.index + 1} ${l.name}: ${if (el == ION) "Ион" else "Спора"} не доходит до выхода"
            }
            fun any(o: ObjDef) = can(ION, o.x, o.y) || can(SPORE, o.x, o.y)
            for (o in l.levers) if (!any(o)) problems += "${l.index + 1} ${l.name}: рычаг (${o.x.toInt()},${o.y.toInt()}) недоступен"
            for (o in l.buttons) if (!any(o)) problems += "${l.index + 1} ${l.name}: кнопка (${o.x.toInt()},${o.y.toInt()}) недоступна"
            for (o in l.plates) if (!any(o)) problems += "${l.index + 1} ${l.name}: плита (${o.x.toInt()},${o.y.toInt()}) недоступна"
            for (o in l.keys) if (!any(o)) problems += "${l.index + 1} ${l.name}: ключ (${o.x.toInt()},${o.y.toInt()}) недоступен"
        }
        problems.forEach { println("PROBLEM $it") }
        assertTrue(problems.isEmpty(), problems.joinToString("\n"))
    }
}
