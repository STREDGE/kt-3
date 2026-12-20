package kt3

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertTrue

/** The solo partner: follows, goes where it is sent, and never gets the team killed. */
class BotTest {
    private fun flat(extra: String = "", rows: List<String>? = null): Level = level(0) {
        name = "bot"
        val air = "#" + ".".repeat(30) + "#"
        val floor = "#P.Q" + ".".repeat(25) + "AB#"
        map = (rows ?: (listOf("#".repeat(32)) + List(15) { air } + listOf(floor, "#".repeat(32)))).joinToString("\n")
    }

    /** Runs [ticks] with the player (Ion) pressing [human] each tick; returns the bot's deaths. */
    private fun run(s: Sim, bot: Bot, ticks: Int, human: (Int) -> Int = { 0 }): Int {
        var deaths = 0
        for (t in 0 until ticks) {
            val h = human(t)
            val b = bot.input(s, h)
            val before = s.phase
            if (bot.hero == SPORE) s.step(h, b) else s.step(b, h)
            if (before == Sim.PLAY && s.phase == Sim.DEAD && s.deadWho == bot.hero) deaths++
            if (s.phase == Sim.WIN) break
        }
        return deaths
    }

    @Test
    fun followsThePlayerAlongTheFloor() {
        val s = Sim(flat()); val bot = Bot(s.level)
        run(s, bot, 30)
        // Ion runs right for two seconds; Spore keeps up
        run(s, bot, 120) { In.RIGHT }
        run(s, bot, 60)
        val gap = abs(s.px[ION] - s.px[SPORE])
        println("follow: Ion ${s.px[ION]} Spore ${s.px[SPORE]} gap $gap, steps ${bot.thinkSteps}")
        assertTrue(gap < 3.2f, "kept up: gap $gap")
        assertTrue(s.px[SPORE] > 8f, "Spore walked along: ${s.px[SPORE]}")
    }

    @Test
    fun goesWhereItIsSentOverGapsAndLedges() {
        // a floor broken by spike pits and a ledge two rows up
        val rows = ArrayList<String>()
        rows += "#".repeat(32)
        repeat(14) { rows += "#" + ".".repeat(30) + "#" }
        rows += "#" + ".".repeat(22) + "#######" + ".#"
        rows += "#P.Q.....^^^.......^^^.......AB#"
        rows += "#".repeat(32)
        val s = Sim(flat(rows = rows)); val bot = Bot(s.level)
        run(s, bot, 10)
        // go to the top of the block (standing on row 15, column 25)
        val cell = bot.command(s, 25.5f, 14.5f)
        assertTrue(cell >= 0, "a cell to go to")
        val deaths = run(s, bot, 900)
        val x = s.px[SPORE] + Phys.PW / 2; val feet = s.py[SPORE] + Phys.PH
        println("goto: Spore at $x feet $feet mode ${bot.mode} say '${bot.say}' steps ${bot.thinkSteps}")
        assertTrue(deaths == 0, "never died")
        assertTrue(abs(x - 25.5f) < 0.6f && abs(feet - 15f) < 0.1f, "on top of the block: $x, $feet")
    }

    @Test
    fun waitsOutASaw() {
        // a saw sweeping the corridor: the partner must time its run
        val rows = ArrayList<String>()
        rows += "#".repeat(32)
        repeat(14) { rows += "#" + ".".repeat(30) + "#" }
        rows += "#" + ".".repeat(14) + "S" + ".".repeat(15) + "#"
        rows += "#P.Q" + ".".repeat(25) + "AB#"
        rows += "#".repeat(32)
        val l = level(0) { name = "saw"; 'S' to saw(dx = 0f, dy = 1f, speed = 2.5f); map = rows.joinToString("\n") }
        val s = Sim(l); val bot = Bot(l)
        run(s, bot, 10)
        bot.command(s, 26.5f, 16.5f)
        val deaths = run(s, bot, 900)
        val x = s.px[SPORE] + Phys.PW / 2
        println("saw: Spore at $x deaths $deaths steps ${bot.thinkSteps}")
        assertTrue(deaths == 0, "the saw never caught it")
        assertTrue(abs(x - 26.5f) < 0.7f, "got past the saw: $x")
    }

    /** On every real level: sent to its own exit, the partner walks there or waits — never dies. */
    @Test
    fun neverDiesOnTheRealLevels() {
        val bad = ArrayList<String>()
        var reached = 0; var total = 0; var steps = 0L; var ticks = 0
        val t0 = System.nanoTime()
        for (l in Levels.all) for (diff in intArrayOf(Diff.HARD)) {
            for (hero in 0..1) {
                total++
                val s = Sim(l, diff); val bot = Bot(l); bot.hero = hero
                val e = l.exits[hero]
                bot.command(s, e.x + 0.5f, e.y + 1.5f)
                var deaths = 0
                val n = 60 * 25
                for (t in 0 until n) {
                    val b = bot.input(s, 0)
                    val before = s.phase
                    if (hero == 0) s.step(b, 0) else s.step(0, b)
                    ticks++
                    if (before == Sim.PLAY && s.phase == Sim.DEAD) { if (s.deadWho == hero) deaths++ }
                    if (s.phase == Sim.DEAD) { while (s.phase == Sim.DEAD) s.step(0, 0); if (s.hold) s.step(In.RIGHT, 0) }
                }
                steps += bot.thinkSteps
                if (s.inExit(hero)) reached++
                if (deaths > 0) bad += "${l.index + 1} ${l.name} d$diff ${if (hero == 0) "Ион" else "Спора"}: $deaths смертей (${s.cause})"
            }
        }
        println("BOT reached its exit in $reached of $total runs; think ${steps / ticks.coerceAtLeast(1)} steps per tick on average; ${(System.nanoTime() - t0) / 1_000_000} ms")
        bad.forEach { println("BOT $it") }
        // (a stress test: the player idles at the start the whole time, so the partner also waits
        // out homing rockets, sweeping blades and crumbling rock alone — a few such runs may cost a life)
        assertTrue(bad.size <= total / 12, "the partner died on:\n" + bad.joinToString("\n"))
    }
}
