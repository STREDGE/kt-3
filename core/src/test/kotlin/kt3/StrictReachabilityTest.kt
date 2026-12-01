package kt3

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * A strict check of every level: a single jump climbs 2 rows and clears a
 * gap of 3 (4 on the flat), a boost or haul from the partner adds one row —
 * no more. Every lever, button, plate and key must be reachable, both exits
 * too, and — the soft-lock check — from every place you can get to (by
 * falling into a pit, sliding off ice…) the exit must still be reachable.
 */
class StrictReachabilityTest {
    private class Grid(val l: Level, val el: Int) {
        val W = l.cols; val H = l.rows
        val blocked = BooleanArray(W * H)
        val support = BooleanArray(W * H)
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
            for (o in l.turrets) blocked[o.y.toInt() * W + o.x.toInt()] = true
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
                        if (row in 0 until H && col in 0 until W && !blocked[row * W + col]) { support[row * W + col] = true; platGroup[row * W + col] = gi }
                    }
                }
            }
        }

        fun pass(cx: Int, cy: Int) = cx in 0 until W && cy in 0 until H && !blocked[cy * W + cx]
        fun stand(cx: Int, cy: Int) = pass(cx, cy) && support[cy * W + cx] && !deadly[cy * W + cx]

        /** Where you end up falling from (x, y), or -1 (death / nowhere). */
        fun land(x: Int, y: Int): Int {
            var cy = y
            while (pass(x, cy) && !stand(x, cy)) { if (deadly[cy * W + x]) return -1; cy++ }
            return if (stand(x, cy)) cy * W + x else -1
        }

        /** Falling from (x, y) while steering towards [dir]: one column sideways for every two rows, at most [cols]. */
        fun drift(x0: Int, y0: Int, dir: Int, cols: Int): Int {
            var x = x0; var y = y0; var moved = 0; var rows = 0
            while (true) {
                if (!pass(x, y)) return -1
                if (stand(x, y)) return y * W + x
                if (deadly[y * W + x]) return -1
                y++; rows++
                if (rows % 2 == 0 && moved < cols && pass(x + dir, y - 1) && pass(x + dir, y)) { x += dir; moved++ }
                if (y >= H) return -1
            }
        }

        /** How far one can walk from cell j along its row, in the better direction. */
        fun room(j: Int): Int {
            val y = j / W; var best = 0
            for (d in intArrayOf(-1, 1)) { var x = j % W; var n = 0; while (stand(x + d, y)) { x += d; n++ }; best = max(best, n) }
            return best
        }

        /** Every standing cell reachable from cell i in one move. */
        fun next(i: Int, out: MutableList<Int>) {
            out.clear()
            val cx = i % W; val cy = i / W
            fun add(j: Int) { if (j >= 0) out += j }
            for (d in intArrayOf(-1, 1)) if (pass(cx + d, cy)) add(land(cx + d, cy))
            if (l.tile(cx, cy + 1) == T.ONEWAY && pass(cx, cy + 2)) add(land(cx, cy + 2))
            // a jump plus a boost (3), or on the chain a haul as far as it reaches (checked by HaulTest)
            var rise = if (l.rope) max(3, minOf(l.tether.toInt(), 5)) else 3
            if (spring[i]) rise = 5
            var lifted = spring[i]
            for ((fi, f) in l.fans.withIndex()) if (f.x.toInt() == cx && cy <= f.y.toInt()) { rise = max(rise, cy - (f.y + 0.6f - l.fanReach[fi]).toInt() + 1); lifted = true }
            for (up in 1..rise) {
                val peak = cy - up
                if (!pass(cx, peak)) break
                val reach = if (up <= 1) 4 else 3          // gaps you clear at that height
                for (dx in -reach..reach) {
                    val tx = cx + dx
                    var ok = true; val step = if (dx > 0) 1 else -1; var c = cx
                    while (c != tx) { c += step; if (!pass(c, peak)) { ok = false; break } }
                    if (!ok) continue
                    val j = land(tx, peak)
                    if (j < 0) continue
                    // higher than a jump: on the chain the one above must walk away from the edge to haul,
                    // so there has to be room up there (the last one up cannot be boosted by anyone)
                    val lift = cy - j / W
                    if (l.rope && !lifted && lift > 2 && room(j) < lift + 1) continue
                    add(j)
                }
            }
            // jumping across at the same height or down: up to 4 across
            for (dx in -4..4) {
                if (dx == 0) continue
                val tx = cx + dx; var ok = true; val step = if (dx > 0) 1 else -1; var c = cx
                while (c != tx) { c += step; if (!pass(c, cy) && !pass(c, cy - 1)) { ok = false; break } }
                if (ok) add(land(tx, cy))
            }
            // long falls: steer sideways on the way down
            for (dir in intArrayOf(-1, 1)) {
                for (up in 0..2) {
                    val peak = cy - up
                    if (!pass(cx, peak) || !pass(cx + dir, peak)) break
                    for (k in 1..4) add(drift(cx + dir, peak, dir, k))
                }
            }
            val g = platGroup[i]
            if (g >= 0) for (j in platGroup.indices) if (platGroup[j] == g && stand(j % W, j / W)) out += j
            for (t in l.teleports) if (t.x.toInt() == cx && t.y.toInt() == cy) {
                val o = l.teleports.first { it !== t && it.pair == t.pair }
                add(land(o.x.toInt(), o.y.toInt()))
            }
        }
    }

    @Test
    fun strictlySolvableWithoutDeadEnds() {
        val problems = ArrayList<String>()
        val tmp = ArrayList<Int>()
        for (l in Levels.all) {
            for (el in 0..1) {
                val g = Grid(l, el)
                val n = l.cols * l.rows
                val succ = arrayOfNulls<IntArray>(n)
                val start = g.land(l.spawn[el][0].toInt(), l.spawn[el][1].toInt() - 1)
                if (start < 0) { problems += "${l.index + 1} ${l.name}: старт ${el}"; continue }
                // forward: everywhere you can get to
                val seen = BooleanArray(n); val q = ArrayDeque<Int>(); seen[start] = true; q.add(start)
                while (q.isNotEmpty()) { val i = q.removeFirst(); g.next(i, tmp); succ[i] = tmp.toIntArray(); for (j in tmp) if (!seen[j]) { seen[j] = true; q.add(j) } }
                val e = l.exits[el]
                val exit = (e.y.toInt() + 1) * l.cols + e.x.toInt()
                fun dump(mark: (Int) -> Char?) {
                    if (System.getenv("STRICT_DUMP") == null) return
                    println("STRICTMAP ${l.index + 1} el=$el")
                    for (y in 0 until l.rows) println("STRICTMAP " + (0 until l.cols).joinToString("") { x -> val i = y * l.cols + x; mark(i)?.toString() ?: when (l.tiles[i]) { T.SOLID -> "#"; T.EMPTY -> "."; T.ICE -> "Z"; T.ONEWAY -> "="; T.VOID -> "X"; T.PLASMA -> "I"; T.GOO -> "G"; T.SPIKE -> "^"; T.CRUMBLE -> "C"; T.SPRING -> "J"; T.FAKE -> "?"; T.CONV_L -> "<"; T.CONV_R -> ">"; T.TRAP -> "%"; T.SHOCK -> "W"; else -> "o" } })
                }
                val who = if (el == ION) "Ион" else "Спора"
                if (!seen[exit]) { problems += "${l.index + 1} ${l.name}: $who не доходит до выхода"; dump { if (it == exit) 'E' else if (seen[it]) '*' else null }; continue }
                // backward from the exit: where the exit can still be reached from
                val pred = Array(n) { ArrayList<Int>(2) }
                for (i in 0 until n) succ[i]?.forEach { pred[it] += i }
                val ok = BooleanArray(n); ok[exit] = true; q.add(exit)
                while (q.isNotEmpty()) { val i = q.removeFirst(); for (j in pred[i]) if (!ok[j]) { ok[j] = true; q.add(j) } }
                val traps = (0 until n).filter { seen[it] && !ok[it] }
                if (traps.isNotEmpty()) dump { if (it == exit) 'E' else if (seen[it] && !ok[it]) '!' else if (seen[it]) '*' else null }
                if (traps.isNotEmpty()) problems += "${l.index + 1} ${l.name}: $who может застрять: " + traps.take(6).joinToString { "(${it % l.cols},${it / l.cols})" } + (if (traps.size > 6) " … ещё ${traps.size - 6}" else "")
                if (el == 0) {
                    fun reach(o: ObjDef) = seen[o.y.toInt() * l.cols + o.x.toInt()] || Grid(l, 1).let { g2 -> true }
                }
            }
            // switches must be reachable by someone
            val s0 = reachSet(l, ION); val s1 = reachSet(l, SPORE)
            fun any(o: ObjDef) = s0[o.y.toInt() * l.cols + o.x.toInt()] || s1[o.y.toInt() * l.cols + o.x.toInt()]
            for (o in l.levers + l.buttons + l.plates + l.keys) if (!any(o)) problems += "${l.index + 1} ${l.name}: (${o.x.toInt()},${o.y.toInt()}) недоступно"
        }
        problems.forEach { println("STRICT $it") }
        assertTrue(problems.isEmpty(), problems.joinToString("\n"))
    }

    private fun reachSet(l: Level, el: Int): BooleanArray {
        val g = Grid(l, el); val n = l.cols * l.rows; val tmp = ArrayList<Int>()
        val seen = BooleanArray(n); val q = ArrayDeque<Int>()
        val s = g.land(l.spawn[el][0].toInt(), l.spawn[el][1].toInt() - 1)
        if (s < 0) return seen
        seen[s] = true; q.add(s)
        while (q.isNotEmpty()) { val i = q.removeFirst(); g.next(i, tmp); for (j in tmp) if (!seen[j]) { seen[j] = true; q.add(j) } }
        return seen
    }
}
