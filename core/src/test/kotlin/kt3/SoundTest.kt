package kt3

import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue

/** Every sound synthesises, is finite, not clipped and not silent; WAVs are written for listening. */
class SoundTest {
    @Test
    fun sounds() {
        val out = File(System.getProperty("kt3.out") ?: "build/shots", "sfx").apply { mkdirs() }
        for (i in 0 until Sfx.COUNT) {
            val t0 = System.nanoTime()
            val s = Sfx.generate(i)
            val ms = (System.nanoTime() - t0) / 1e6
            var peak = 0f; var rms = 0.0
            for (v in s) { assertTrue(v.isFinite(), "sound $i has NaN"); peak = maxOf(peak, kotlin.math.abs(v)); rms += v * v }
            rms = kotlin.math.sqrt(rms / s.size)
            println("sfx $i: ${s.size} samples, peak %.2f rms %.3f, %.0f ms".format(peak, rms, ms))
            assertTrue(peak in 0.1f..1f, "sound $i peak $peak")
            File(out, "s$i.wav").writeBytes(Sfx.wav(s))
        }
        val t0 = System.nanoTime()
        val m = Sfx.music()
        println("music: %.0f ms".format((System.nanoTime() - t0) / 1e6))
        assertTrue(m.all { it.isFinite() })
        File(out, "music.wav").writeBytes(Sfx.wav(m))
    }
}
