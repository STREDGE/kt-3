package kt3

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class BotCommandTest {
    private val room = level(0) {
        'l' to lever(0)
        val rows = MutableList(18) { "#" + ".".repeat(30) + "#" }
        rows[0] = "#".repeat(32)
        rows[15] = "#" + ".".repeat(29) + "k#"
        rows[16] = "#P.Q....kbb...l#.............AB#"
        rows[17] = "#".repeat(32)
        map = rows.joinToString("\n")
    }
    private val s = Sim(room)
    private val bot = Bot(room)

    @Test
    fun nearestUnclaimedObjectWinsEvenWhenHitAreasOverlap() {
        val row = 16 * room.cols
        assertEquals(row + 10, bot.command(s, 10.4f, 16.5f))
        assertEquals(row + 9, bot.command(s, 9.4f, 16.5f))
        s.gems = 2L
        assertEquals(row + 9, bot.command(s, 10.4f, 16.5f))
        assertEquals(row + 8, bot.command(s, 8.5f, 16.5f))
    }

    @Test
    fun exitStillOverridesTheKeyOverItsDoorway() {
        assertEquals(16 * room.cols + 30, bot.command(s, 30.5f, 15.5f))
        val target = FloatArray(3)
        assertTrue(bot.target(target))
        assertEquals(0f, target[2])
    }

    @Test
    fun impossibleLeverDoesNotCancelGemCollection() {
        s.depth = true
        bot.command(s, 10.5f, 16.5f)
        assertEquals(-1, bot.command(s, 14.5f, 16.5f))
        val target = FloatArray(3)
        assertTrue(bot.target(target))
        assertContentEquals(floatArrayOf(10.5f, 17f, Band.gemZ(10f, 16f)), target)
        s.gems = 2L
        bot.input(s, 0)
        assertEquals(Bot.FOLLOW, bot.mode)
    }
}
