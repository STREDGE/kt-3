package kt3

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class RippleFieldTest {
    @Test
    fun rowPreparationPreservesEverySampleAfterBufferWrap() {
        val field = RippleField()
        val events = ArrayList<FloatArray>()
        var oldVisits = 0
        var newVisits = 0
        var oldDecays = 0
        var newDecays = 0

        // The old renderer scanned all events and computed decay separately at each x.
        fun reference(x: Float, row: Int, time: Float): Float {
            var h = 0f
            for (r in events) {
                oldVisits++
                if (r[1].toInt() != row) continue
                val age = time - r[2]
                if (age < 0f || age > 2.5f) continue
                val d = abs(x - r[0])
                val front = age * 1.6f
                if (d > front + 0.3f) continue
                oldDecays++
                h += r[3] * 0.06f * exp(-age * 1.8f) * exp(-d * 1.4f) * sin((d - front) * 18f)
            }
            return h
        }

        fun frame(time: Float) {
            for (row in 10..13) {
                field.prepare(row, time)
                newVisits += events.size
                newDecays += field.activeCount
                // One ten-tile pool per row, sampled by the shader and the near lip.
                for (i in 0..500) {
                    val x = 5f + if (i < 260) (i + 0.5f) / 26 else 10f * (i - 260) / 240
                    newVisits += field.activeCount
                    assertEquals(reference(x, row, time).toRawBits(), field.sample(x).toRawBits())
                }
            }
        }

        frame(0f)
        repeat(40) { i ->
            val x = 7f + (i * 13 % 17) / 4f
            val row = 10 + i % 4
            val birth = i * 0.125f
            val strength = 0.3f + i * 0.01f
            if (events.size > 24) events.removeAt(0)
            events.add(floatArrayOf(x, row.toFloat(), birth, strength))
            field.add(x, row, birth, strength)
            if (i == 9) frame(birth)
        }
        frame(4f) // future events and a wrapped ring
        frame(5f) // includes a front exactly 2.5 seconds old
        frame(8f) // every ripple has expired
        println("RIPPLES: event visits $oldVisits -> $newVisits, age decay evaluations $oldDecays -> $newDecays")
        assertTrue(newVisits * 3 < oldVisits)
        assertTrue(newDecays * 10 < oldDecays)
    }
}
