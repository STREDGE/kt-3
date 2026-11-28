package kt3

import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin
import kotlin.random.Random

/** Procedurally generated sound effects and music (no asset files needed). */
object Sfx {
    const val JUMP = 0
    const val LAND = 1
    const val DIE = 2
    const val GEM = 3
    const val LEVER = 4
    const val PLATE = 5
    const val SPRING = 6
    const val TELEPORT = 7
    const val KEY = 8
    const val UNLOCK = 9
    const val CRUMBLE = 10
    const val WIN = 11
    const val BUTTON = 12
    const val DOOR = 13
    const val CLICK = 14
    const val PING = 15
    const val BEEP = 16
    const val BOOM = 17
    const val COUNT = 18

    const val RATE = 22050

    fun forEvent(ev: Int): Int = when (ev) {
        Ev.JUMP -> JUMP; Ev.LAND -> LAND; Ev.DIE -> DIE; Ev.GEM -> GEM; Ev.LEVER -> LEVER
        Ev.PLATE -> PLATE; Ev.SPRING -> SPRING; Ev.TELEPORT -> TELEPORT; Ev.KEY -> KEY
        Ev.UNLOCK -> UNLOCK; Ev.CRUMBLE -> CRUMBLE; Ev.WIN -> WIN; Ev.BUTTON -> BUTTON; Ev.DOOR -> DOOR
        Ev.BEEP -> BEEP; Ev.BOOM -> BOOM
        else -> -1
    }

    private fun buf(sec: Float) = FloatArray((sec * RATE).toInt())

    private fun tone(out: FloatArray, f0: Float, f1: Float, vol: Float, attack: Float = 0.005f, decay: Float = 8f, shape: Int = 0, from: Int = 0) {
        var ph = 0.0
        val n = out.size - from
        for (i in 0 until n) {
            val t = i.toFloat() / RATE
            val k = i.toFloat() / n
            val f = f0 + (f1 - f0) * k
            ph += 2 * PI * f / RATE
            val s = when (shape) {
                1 -> if (sin(ph) > 0) 0.6 else -0.6            // square
                2 -> (2 * ((ph / (2 * PI)) % 1.0) - 1) * 0.7   // saw
                else -> sin(ph)
            }
            val env = (if (t < attack) t / attack else 1f) * exp(-decay * t)
            out[from + i] += (s * env * vol).toFloat()
        }
    }

    private fun noise(out: FloatArray, vol: Float, decay: Float, lowpass: Float = 0.3f, seed: Int = 1) {
        val r = Random(seed)
        var y = 0f
        for (i in out.indices) {
            val t = i.toFloat() / RATE
            y += (r.nextFloat() * 2 - 1 - y) * lowpass
            out[i] += y * vol * exp(-decay * t)
        }
    }

    fun generate(id: Int): FloatArray = when (id) {
        JUMP -> buf(0.18f).also { tone(it, 320f, 720f, 0.35f, decay = 14f, shape = 1) }
        LAND -> buf(0.12f).also { noise(it, 0.35f, 30f, 0.15f) }
        DIE -> buf(0.9f).also { tone(it, 420f, 60f, 0.5f, decay = 3f, shape = 2); noise(it, 0.4f, 5f, 0.2f, 7) }
        GEM -> buf(0.45f).also { tone(it, 1046f, 1046f, 0.3f, decay = 7f); tone(it, 1568f, 1568f, 0.25f, decay = 6f, from = (0.07f * RATE).toInt()) }
        LEVER -> buf(0.14f).also { noise(it, 0.4f, 25f, 0.6f, 3); tone(it, 180f, 120f, 0.3f, decay = 25f, shape = 1) }
        PLATE -> buf(0.15f).also { tone(it, 140f, 90f, 0.4f, decay = 20f, shape = 1) }
        SPRING -> buf(0.35f).also { tone(it, 200f, 900f, 0.35f, decay = 6f); tone(it, 205f, 905f, 0.2f, decay = 6f, shape = 2) }
        TELEPORT -> buf(0.6f).also { tone(it, 300f, 1400f, 0.25f, decay = 4f); tone(it, 600f, 2400f, 0.15f, decay = 4f) }
        KEY -> buf(0.4f).also { tone(it, 880f, 880f, 0.3f, decay = 8f); tone(it, 1318f, 1318f, 0.25f, decay = 8f, from = (0.1f * RATE).toInt()) }
        UNLOCK -> buf(0.5f).also { noise(it, 0.3f, 10f, 0.5f, 5); tone(it, 523f, 1046f, 0.3f, decay = 5f) }
        CRUMBLE -> buf(0.5f).also { noise(it, 0.5f, 6f, 0.08f, 9) }
        WIN -> buf(1.4f).also {
            val notes = floatArrayOf(523f, 659f, 784f, 1046f)
            notes.forEachIndexed { i, f -> tone(it, f, f, 0.25f, decay = 2.5f, from = (i * 0.14f * RATE).toInt()) }
        }
        BUTTON -> buf(0.12f).also { tone(it, 660f, 660f, 0.3f, decay = 25f, shape = 1) }
        DOOR -> buf(0.45f).also { tone(it, 90f, 70f, 0.35f, decay = 5f, shape = 2); noise(it, 0.15f, 6f, 0.1f, 11) }
        CLICK -> buf(0.06f).also { tone(it, 900f, 700f, 0.25f, decay = 50f) }
        PING -> buf(0.5f).also { tone(it, 1200f, 1200f, 0.25f, decay = 7f); tone(it, 1800f, 1800f, 0.12f, decay = 9f) }
        BEEP -> buf(0.09f).also { tone(it, 1760f, 1760f, 0.3f, decay = 20f, shape = 1) }
        BOOM -> buf(1.2f).also { noise(it, 0.9f, 3.5f, 0.06f, 13); tone(it, 110f, 35f, 0.6f, decay = 3f); noise(it, 0.4f, 9f, 0.5f, 17) }
        else -> buf(0.05f)
    }

    /** A calm looping ambient track (~32 s). */
    fun music(): FloatArray {
        val sec = 32f
        val out = buf(sec)
        val chords = arrayOf(
            floatArrayOf(220f, 261.6f, 329.6f), floatArrayOf(174.6f, 220f, 261.6f),
            floatArrayOf(196f, 246.9f, 293.7f), floatArrayOf(164.8f, 207.7f, 246.9f),
        )
        val seg = out.size / chords.size
        for ((ci, ch) in chords.withIndex()) {
            for (f in ch) for (det in floatArrayOf(0.997f, 1.003f)) {
                var ph = 0.0
                for (i in 0 until seg) {
                    val k = i.toFloat() / seg
                    val env = sin(PI * k).toFloat().let { it * it }
                    ph += 2 * PI * f * det / RATE
                    val idx = ci * seg + i
                    out[idx] += (sin(ph) * 0.05 * env).toFloat()
                }
            }
            // gentle arpeggio
            val notes = ch + ch.map { it * 2 }
            for (n in 0 until 16) {
                val f = notes[(n * 5 + ci) % notes.size] * 2
                val start = ci * seg + n * seg / 16
                var ph = 0.0
                val len = seg / 6
                for (i in 0 until len) {
                    if (start + i >= out.size) break
                    val t = i.toFloat() / RATE
                    ph += 2 * PI * f / RATE
                    out[start + i] += (sin(ph) * 0.035 * exp(-4.0 * t)).toFloat()
                }
            }
        }
        // soft fade at loop edges
        val fade = RATE / 4
        for (i in 0 until fade) { val k = i.toFloat() / fade; out[i] *= k; out[out.size - 1 - i] *= k }
        return out
    }

    fun wav(samples: FloatArray): ByteArray {
        val bo = ByteArrayOutputStream(samples.size * 2 + 44)
        val o = DataOutputStream(bo)
        fun le32(v: Int) { o.writeByte(v and 255); o.writeByte((v shr 8) and 255); o.writeByte((v shr 16) and 255); o.writeByte((v shr 24) and 255) }
        fun le16(v: Int) { o.writeByte(v and 255); o.writeByte((v shr 8) and 255) }
        o.writeBytes("RIFF"); le32(36 + samples.size * 2); o.writeBytes("WAVE")
        o.writeBytes("fmt "); le32(16); le16(1); le16(1); le32(RATE); le32(RATE * 2); le16(2); le16(16)
        o.writeBytes("data"); le32(samples.size * 2)
        for (s in samples) le16((s.coerceIn(-1f, 1f) * 32000).toInt())
        o.flush()
        return bo.toByteArray()
    }
}
