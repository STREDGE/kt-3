package kt3

import kotlin.test.Test

class ReloadConsistencyTest {
    private fun command(t: Int, p: Int, depth: Boolean): Int {
        val step = (t + p * 13) % 70
        var b = when {
            step < 29 -> In.RIGHT
            step < 55 -> In.LEFT
            else -> 0
        }
        if (step == 6 || step in 24..34) b = b or In.JUMP
        if (step in 48..49) b = b or In.DOWN
        if (depth && step in 17..50) b = In.stick(b, if (step < 29) 0.6f else -0.6f, if (step < 32) 0.7f else -0.7f)
        return b
    }

    @Test
    fun replayAfterReloadMatchesContinuousSimulation() {
        var count = 0
        var reloads = 0
        var checks = 0
        for (level in Levels.all) for (depth in listOf(false, true)) for (diff in listOf(Diff.NORMAL, Diff.HARD, Diff.NIGHTMARE)) {
            val a = Sim(level, diff).apply { this.depth = depth }
            val b = Sim(level, diff).apply { this.depth = depth }
            count++
            repeat(100) { t ->
                if (t % 9 == 0) { b.load(a.save()); reloads++ }
                val i0 = command(t, 0, depth)
                val i1 = command(t, 1, depth)
                a.step(i0, i1)
                b.step(i0, i1)
                check(a.save().contentEquals(b.save())) { "save mismatch: ${level.name} depth=$depth diff=$diff t=$t" }
                check(a.tetherTension() == b.tetherTension()) { "tension mismatch: ${level.name} depth=$depth diff=$diff t=$t" }
                check(a.chainCorner.contentEquals(b.chainCorner)) { "bend mismatch: ${level.name} depth=$depth diff=$diff t=$t" }
                checks++
            }
        }
        println("replays: ${Levels.all.size} levels, $count scenarios, $reloads reloads, $checks paired comparisons of save, chain and tension")
    }
}
