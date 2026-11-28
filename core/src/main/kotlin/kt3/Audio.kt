package kt3

import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.random.Random

/**
 * Realistic procedural sound: physically-inspired synthesis instead of
 * chiptune tones. Glass, metal and stone are modal resonators (sums of
 * damped inharmonic partials), impacts and gravel are filtered noise
 * grains, water is a cloud of Minnaert bubbles, and everything is placed
 * in a small cave with a Schroeder reverb. No asset files needed.
 */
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
    const val STEP = 18
    const val SPLASH = 19
    const val SLOSH = 20
    const val STEP_WOOD = 21
    const val STEP_METAL = 22
    const val LASER_HUM = 23   // loop
    const val LASER_ON = 24
    const val FAN = 25         // loop
    const val DRONE = 26       // loop
    const val DRIP = 27
    const val SAVE = 28
    const val RESPAWN = 29
    const val CHAIN = 30
    const val SHIELD = 31
    const val COIN = 32
    const val SHOT = 33        // a bolt gun: pneumatic thump and a hard crack
    const val SPREAD_SHOT = 34 // a scatter gun: a heavier, rattling blast
    const val SNIPE = 35       // an aimed gun: a sharp supersonic crack with a long tail
    const val LAUNCH = 36      // a rocket igniting and hissing away
    const val RICOCHET = 37    // a bullet striking rock
    const val COUNT = 38

    fun isLoop(id: Int) = id == LASER_HUM || id == FAN || id == DRONE

    /** Bumped whenever the synthesis changes so cached WAVs are regenerated. */
    const val VERSION = 7
    const val RATE = 44100

    fun forEvent(ev: Int): Int = when (ev) {
        Ev.JUMP -> JUMP; Ev.LAND -> LAND; Ev.DIE -> DIE; Ev.GEM -> GEM; Ev.LEVER -> LEVER
        Ev.PLATE -> PLATE; Ev.SPRING -> SPRING; Ev.TELEPORT -> TELEPORT; Ev.KEY -> KEY
        Ev.UNLOCK -> UNLOCK; Ev.CRUMBLE -> CRUMBLE; Ev.WIN -> WIN; Ev.BUTTON -> BUTTON; Ev.DOOR -> DOOR
        Ev.BEEP -> BEEP; Ev.BOOM -> BOOM
        Ev.SAVE -> SAVE; Ev.RESPAWN -> RESPAWN; Ev.CHAIN -> CHAIN; Ev.SHIELD, Ev.SHIELD_UP -> SHIELD
        Ev.TRAP -> LEVER; Ev.CRACK -> CRUMBLE; Ev.SHATTER -> CRUMBLE
        Ev.LAUNCH -> LAUNCH; Ev.HIT -> RICOCHET
        else -> -1
    }

    private fun buf(sec: Float) = FloatArray((sec * RATE).toInt())
    private fun idx(t: Float) = (t * RATE).toInt()

    /** RBJ biquad filter. */
    private class Biquad {
        var b0 = 1f; var b1 = 0f; var b2 = 0f; var a1 = 0f; var a2 = 0f
        private var z1 = 0f; private var z2 = 0f
        fun set(type: Int, f: Float, q: Float): Biquad {
            val w = 2.0 * PI * f.coerceIn(10f, RATE * 0.45f) / RATE
            val cw = cos(w); val al = sin(w) / (2.0 * q)
            val a0 = 1.0 + al
            when (type) {
                0 -> { b0 = ((1 - cw) / 2 / a0).toFloat(); b1 = ((1 - cw) / a0).toFloat(); b2 = b0 }            // low-pass
                1 -> { b0 = ((1 + cw) / 2 / a0).toFloat(); b1 = (-(1 + cw) / a0).toFloat(); b2 = b0 }           // high-pass
                else -> { b0 = (al / a0).toFloat(); b1 = 0f; b2 = (-al / a0).toFloat() }                        // band-pass
            }
            a1 = (-2 * cw / a0).toFloat(); a2 = ((1 - al) / a0).toFloat()
            return this
        }
        fun p(x: Float): Float { val y = b0 * x + z1; z1 = b1 * x - a1 * y + z2; z2 = b2 * x - a2 * y; return y }
    }
    private const val LP = 0; private const val HP = 1; private const val BP = 2

    /** A damped partial: the building block of struck glass, metal, wood and stone. */
    private fun mode(out: FloatArray, at: Float, f: Float, t60: Float, amp: Float, wobble: Float = 0f, wobHz: Float = 7f, phase: Double = 0.0) {
        val d = 6.91f / t60
        val start = idx(at); var ph = phase
        val n = min(out.size - start, idx(t60 * 1.2f))
        for (i in 0 until n) {
            val t = i.toFloat() / RATE
            val ff = f * (1f + wobble * sin(2f * PI.toFloat() * wobHz * t) * exp(-3f * t))
            ph += 2 * PI * ff / RATE
            val att = min(1f, i / (RATE * 0.0008f))
            out[start + i] += (sin(ph) * amp * att * exp(-d * t)).toFloat()
        }
    }

    /** Filtered noise burst with an attack and exponential decay. */
    private fun burst(out: FloatArray, at: Float, dur: Float, type: Int, f: Float, q: Float, decay: Float, amp: Float, seed: Int, attack: Float = 0.001f) {
        val r = Random(seed); val bq = Biquad().set(type, f, q)
        val start = idx(at); val n = min(out.size - start, idx(dur))
        for (i in 0 until n) {
            val t = i.toFloat() / RATE
            val env = (if (t < attack) t / attack else 1f) * exp(-decay * t) * (1f - sm(dur * 0.8f, dur, t))
            out[start + i] += bq.p(r.nextFloat() * 2f - 1f) * env * amp
        }
    }

    /** Band-pass noise whose centre glides between two frequencies (whooshes, slides). */
    private fun sweep(out: FloatArray, at: Float, dur: Float, f0: Float, f1: Float, q: Float, amp: Float, seed: Int, shape: (Float) -> Float) {
        val r = Random(seed); val bq = Biquad()
        val start = idx(at); val n = min(out.size - start, idx(dur))
        for (i in 0 until n) {
            val k = i.toFloat() / n
            if (i % 32 == 0) bq.set(BP, f0 * (f1 / f0).pow(k), q)
            out[start + i] += bq.p(r.nextFloat() * 2f - 1f) * amp * shape(k)
        }
    }

    /** A single gas bubble in liquid (Minnaert resonance; its pitch rises as it reaches the surface). */
    private fun bubble(out: FloatArray, at: Float, f: Float, amp: Float, rise: Float = 0.12f) {
        val d = 0.14f * f
        val start = idx(at); val n = min(out.size - start, idx(7f / d))
        var ph = 0.0
        for (i in 0 until n) {
            val t = i.toFloat() / RATE
            ph += 2 * PI * f * (1f + rise * t * d) / RATE
            out[start + i] += (sin(ph) * amp * exp(-d * t) * min(1f, i / (RATE * 0.0004f))).toFloat()
        }
    }

    /** Rocks, gravel, debris: many tiny filtered impacts. */
    private fun grains(out: FloatArray, at: Float, span: Float, count: Int, fLo: Float, fHi: Float, amp: Float, seed: Int, skew: Float = 1.6f) {
        val r = Random(seed)
        for (i in 0 until count) {
            val t = at + span * r.nextFloat().pow(skew)
            val f = fLo * (fHi / fLo).pow(r.nextFloat())
            burst(out, t, 0.004f + 0.03f * r.nextFloat(), BP, f, 1.2f + r.nextFloat() * 2f, 60f + 200f * r.nextFloat(), amp * (0.3f + 0.7f * r.nextFloat()) * (1f - 0.6f * (t - at) / span), seed * 31 + i)
        }
    }

    private fun sm(e0: Float, e1: Float, x: Float): Float { if (e1 <= e0) return if (x >= e1) 1f else 0f; val t = ((x - e0) / (e1 - e0)).coerceIn(0f, 1f); return t * t * (3 - 2 * t) }

    /** Small cave: parallel damped combs into series all-passes (Schroeder/Freeverb). */
    private fun reverb(x0: FloatArray, wet: Float, size: Float, damp: Float = 0.35f): FloatArray {
        // early reflections off the nearby cave walls, then the diffuse tail
        val x = x0.copyOf()
        val taps = floatArrayOf(0.0071f, 0.0119f, 0.0167f, 0.0233f, 0.0311f, 0.0397f)
        val gains = floatArrayOf(0.42f, -0.33f, 0.28f, -0.22f, 0.17f, 0.12f)
        for (k in taps.indices) {
            val d = (taps[k] * size * RATE).toInt().coerceAtLeast(1); val gk = gains[k] * wet * 1.2f
            for (i in x.size - 1 downTo d) x[i] += x0[i - d] * gk
        }
        val combs = intArrayOf(1116, 1188, 1277, 1356, 1422, 1491).map { (it * size * RATE / 44100f).toInt().coerceAtLeast(8) }
        val fb = 0.74f + 0.1f * size
        val out = FloatArray(x.size)
        for (len in combs) {
            val line = FloatArray(len); var pos = 0; var lp = 0f
            for (i in x.indices) {
                val y = line[pos]
                lp = y * (1f - damp) + lp * damp
                line[pos] = x[i] + lp * fb
                pos = (pos + 1) % len
                out[i] += y / combs.size
            }
        }
        for (len in intArrayOf(556, 441, 341)) {
            val line = FloatArray((len * RATE / 44100f).toInt()); var pos = 0
            for (i in out.indices) {
                val b = line[pos]; val y = -out[i] + b
                line[pos] = out[i] + b * 0.5f
                pos = (pos + 1) % line.size
                out[i] = y
            }
        }
        for (i in x.indices) out[i] = x[i] + out[i] * wet
        return out
    }

    /** Makes a buffer loop seamlessly by cross-fading its tail into its head. */
    private fun loopify(x: FloatArray, fade: Int): FloatArray {
        val n = x.size - fade
        val out = FloatArray(n)
        for (i in 0 until n) out[i] = x[i]
        for (i in 0 until fade) { val k = i.toFloat() / fade; out[i] = x[i] * k + x[n + i] * (1f - k) }
        return out
    }

    private fun finish(x: FloatArray, peak: Float, wet: Float = 0.2f, size: Float = 0.6f, lp: Float = 0f): FloatArray {
        if (lp > 0f) { val a = Biquad().set(LP, lp, 0.7f); val b = Biquad().set(LP, lp, 0.7f); for (i in x.indices) x[i] = b.p(a.p(x[i])) }
        val y = if (wet > 0f) reverb(x, wet, size) else x
        var m = 1e-6f; for (v in y) m = max(m, abs(v))
        val k = peak / m
        // short fade-out so the tail never clicks
        val fade = min(y.size, idx(0.03f))
        for (i in y.indices) { y[i] *= k; if (i >= y.size - fade) y[i] *= (y.size - i).toFloat() / fade }
        return y
    }

    fun generate(id: Int): FloatArray = when (id) {
        JUMP -> buf(0.45f).also {
            burst(it, 0f, 0.06f, BP, 1700f, 0.8f, 55f, 0.5f, 1)                      // shoe scuffs off the floor
            sweep(it, 0.01f, 0.24f, 350f, 1300f, 1.4f, 0.35f, 2) { k -> sin(k * PI.toFloat()) } // body moving through air
            grains(it, 0f, 0.05f, 6, 2500f, 6000f, 0.12f, 3)
        }.let { finish(it, 0.5f, 0.12f, 0.5f, lp = 2600f) }
        LAND -> buf(0.5f).also {
            burst(it, 0f, 0.12f, LP, 230f, 0.8f, 26f, 1f, 4)                          // body weight on stone
            mode(it, 0f, 62f, 0.12f, 0.5f)
            grains(it, 0f, 0.07f, 12, 1800f, 6500f, 0.25f, 5)                        // grit under the shoes
        }.let { finish(it, 0.7f, 0.18f, 0.6f, lp = 5000f) }
        STEP -> buf(0.22f).also {
            burst(it, 0f, 0.05f, LP, 420f, 0.9f, 70f, 0.9f, 6)
            burst(it, 0.012f, 0.06f, BP, 1500f, 0.9f, 45f, 0.3f, 7)
            grains(it, 0f, 0.03f, 3, 1800f, 4500f, 0.1f, 8)
        }.let { finish(it, 0.4f, 0.1f, 0.5f, lp = 3200f) }
        SPLASH -> buf(1.1f).also {
            burst(it, 0f, 0.25f, LP, 1100f, 0.7f, 16f, 0.8f, 9)                       // the impact
            burst(it, 0.005f, 0.5f, BP, 4200f, 0.6f, 7f, 0.4f, 10, attack = 0.01f)   // spray
            val r = Random(11)
            for (i in 0 until 34) {
                val t = 0.02f + 0.7f * r.nextFloat().pow(1.8f)
                bubble(it, t, 300f + 1300f * r.nextFloat().pow(1.5f), 0.12f + 0.2f * r.nextFloat() * (1f - t))
            }
        }.let { finish(it, 0.7f, 0.2f, 0.7f) }
        SLOSH -> buf(0.8f).also {
            // standing / wading in liquid: lapping and a few bubbles
            sweep(it, 0f, 0.55f, 260f, 520f, 0.9f, 0.45f, 12) { k -> sin(k * PI.toFloat()).pow(1.5f) }
            sweep(it, 0.05f, 0.45f, 1800f, 2800f, 1.2f, 0.12f, 13) { k -> sin(k * PI.toFloat()) }
            val r = Random(14)
            for (i in 0 until 7) bubble(it, 0.03f + 0.5f * r.nextFloat(), 220f + 700f * r.nextFloat(), 0.1f + 0.15f * r.nextFloat())
        }.let { finish(it, 0.45f, 0.18f, 0.6f, lp = 3500f) }
        DIE -> buf(1.4f).also {
            val r = Random(15)
            for (i in 0 until 70) {                                                    // electrical crackle
                val t = 0.45f * r.nextFloat().pow(1.4f)
                burst(it, t, 0.008f, BP, 2500f + 3000f * r.nextFloat(), 2f, 400f, 0.4f * (1f - t), 100 + i)
            }
            burst(it, 0f, 0.5f, HP, 4000f, 0.7f, 5f, 0.18f, 16, attack = 0.01f)       // sizzle
            burst(it, 0.04f, 0.3f, LP, 160f, 0.8f, 12f, 0.9f, 17)                      // body falls
            mode(it, 0.04f, 55f, 0.3f, 0.5f)
            sweep(it, 0.1f, 0.9f, 2600f, 400f, 3f, 0.2f, 18) { k -> (1f - k) * sm(0f, 0.1f, k) }
        }.let { finish(it, 0.8f, 0.3f, 0.8f) }
        GEM -> buf(1.8f).also {
            // a struck crystal: inharmonic glass partials, then a second higher tap
            val ratios = floatArrayOf(1f, 2.32f, 4.25f, 6.63f, 9.38f); val t60 = floatArrayOf(1.3f, 0.85f, 0.55f, 0.35f, 0.22f); val amps = floatArrayOf(1f, 0.5f, 0.3f, 0.18f, 0.1f)
            for (k in ratios.indices) mode(it, 0f, 2093f * ratios[k], t60[k], amps[k] * 0.5f)
            for (k in ratios.indices) mode(it, 0.075f, 3136f * ratios[k], t60[k] * 0.8f, amps[k] * 0.32f)
            burst(it, 0f, 0.006f, HP, 6000f, 0.7f, 300f, 0.3f, 19)
        }.let { finish(it, 0.5f, 0.3f, 0.8f) }
        LEVER -> buf(0.7f).also {
            for ((j, t) in floatArrayOf(0f, 0.028f, 0.055f).withIndex()) {           // ratchet teeth
                mode(it, t, 2400f + j * 90f, 0.05f, 0.35f); mode(it, t, 3900f, 0.04f, 0.25f); mode(it, t, 5600f, 0.03f, 0.15f)
                burst(it, t, 0.004f, HP, 3000f, 0.7f, 600f, 0.4f, 20 + j)
            }
            mode(it, 0.09f, 140f, 0.16f, 0.8f); mode(it, 0.09f, 330f, 0.11f, 0.45f); mode(it, 0.09f, 610f, 0.08f, 0.3f)  // the clunk
            burst(it, 0.09f, 0.08f, LP, 520f, 0.8f, 40f, 0.5f, 24)
        }.let { finish(it, 0.6f, 0.22f, 0.6f) }
        PLATE -> buf(0.6f).also {
            burst(it, 0f, 0.12f, LP, 340f, 0.8f, 22f, 0.9f, 25)
            mode(it, 0f, 160f, 0.13f, 0.45f); mode(it, 0f, 390f, 0.09f, 0.25f)
            grains(it, 0f, 0.08f, 8, 1200f, 4500f, 0.18f, 26)
        }.let { finish(it, 0.6f, 0.22f, 0.6f) }
        BUTTON -> buf(0.4f).also {
            mode(it, 0f, 1800f, 0.03f, 0.4f); mode(it, 0f, 3300f, 0.02f, 0.25f); burst(it, 0f, 0.03f, LP, 320f, 0.8f, 80f, 0.6f, 27)
            mode(it, 0.085f, 2100f, 0.025f, 0.22f); burst(it, 0.085f, 0.004f, HP, 4000f, 0.7f, 600f, 0.2f, 28)
        }.let { finish(it, 0.5f, 0.15f, 0.5f) }
        SPRING -> buf(1.1f).also {
            val f = floatArrayOf(190f, 520f, 1010f, 1730f, 2650f); val t = floatArrayOf(0.75f, 0.5f, 0.35f, 0.25f, 0.18f)
            for (k in f.indices) mode(it, 0f, f[k], t[k], 0.5f / (k + 1), wobble = 0.03f, wobHz = 9f)
            for ((j, at) in floatArrayOf(0f, 0.09f, 0.18f).withIndex()) {              // dispersive coil chirps
                var ph = 0.0; val s = idx(at); val n = idx(0.07f)
                for (i in 0 until n) { if (s + i >= it.size) break; val k = i.toFloat() / n; ph += 2 * PI * (4200f * (300f / 4200f).pow(k)) / RATE; it[s + i] += (sin(ph) * 0.25f * (1f - k) / (j + 1)).toFloat() }
            }
            burst(it, 0f, 0.02f, LP, 400f, 0.8f, 100f, 0.5f, 29)
        }.let { finish(it, 0.55f, 0.15f, 0.6f) }
        TELEPORT -> buf(1.3f).also {
            sweep(it, 0f, 0.9f, 200f, 5200f, 4f, 0.5f, 30) { k -> sin(k * PI.toFloat()) }
            sweep(it, 0f, 0.9f, 300f, 7000f, 6f, 0.25f, 31) { k -> sin(k * PI.toFloat()).pow(2f) }
            var ph = 0.0
            for (i in 0 until idx(0.9f)) { val t = i.toFloat() / RATE; ph += 2 * PI * (80f + 90f * t) / RATE; it[i] += (sin(ph) * 0.3f * sin(PI * t / 0.9f)).toFloat() }
            for (f in floatArrayOf(1200f, 1800f, 2700f)) mode(it, 0.35f, f, 0.6f, 0.06f, wobble = 0.01f, wobHz = 30f)
        }.let { finish(it, 0.55f, 0.35f, 0.9f) }
        KEY -> buf(0.9f).also {
            val r = Random(32)
            for (i in 0 until 8) {                                                     // a bunch of keys jingling
                val t = 0.28f * r.nextFloat(); val f = 2800f + 4200f * r.nextFloat()
                mode(it, t, f, 0.15f + 0.12f * r.nextFloat(), 0.25f); mode(it, t, f * 1.58f, 0.1f, 0.14f); mode(it, t, f * 2.41f, 0.07f, 0.08f)
            }
        }.let { finish(it, 0.5f, 0.22f, 0.6f) }
        UNLOCK -> buf(1.0f).also {
            mode(it, 0f, 2500f, 0.04f, 0.35f); mode(it, 0f, 4000f, 0.03f, 0.2f); burst(it, 0f, 0.004f, HP, 3000f, 0.7f, 600f, 0.4f, 33)
            burst(it, 0.04f, 0.13f, BP, 1300f, 1.5f, 6f, 0.35f, 34, attack = 0.02f)   // bolt slides
            mode(it, 0.2f, 110f, 0.2f, 0.9f); mode(it, 0.2f, 260f, 0.14f, 0.5f); mode(it, 0.2f, 520f, 0.1f, 0.3f)
            burst(it, 0.2f, 0.08f, LP, 500f, 0.8f, 40f, 0.5f, 35)
        }.let { finish(it, 0.65f, 0.25f, 0.7f) }
        CRUMBLE -> buf(1.3f).also {
            grains(it, 0f, 0.75f, 80, 250f, 3000f, 0.55f, 36)
            burst(it, 0f, 0.9f, LP, 120f, 0.7f, 4f, 0.5f, 37, attack = 0.02f)          // rumble
            burst(it, 0.05f, 0.9f, HP, 3000f, 0.6f, 3f, 0.06f, 38, attack = 0.05f)     // dust
        }.let { finish(it, 0.7f, 0.3f, 0.8f) }
        DOOR -> buf(1.3f).also {
            val r = Random(39); val lp = Biquad().set(LP, 260f, 0.8f); val bp = Biquad().set(BP, 900f, 1.2f)
            val n = idx(0.78f)
            for (i in 0 until n) {                                                     // stone grinding on stone
                val t = i.toFloat() / RATE
                val env = sm(0f, 0.06f, t) * (1f - sm(0.65f, 0.78f, t))
                val mod = 0.6f + 0.25f * sin(2f * PI.toFloat() * 13f * t) + 0.15f * sin(2f * PI.toFloat() * 31f * t + 1f)
                val n0 = r.nextFloat() * 2f - 1f
                it[i] += (lp.p(n0) * 1.1f + bp.p(n0) * 0.25f * (0.5f + r.nextFloat())) * env * mod
            }
            burst(it, 0.78f, 0.2f, LP, 150f, 0.8f, 18f, 0.9f, 40); mode(it, 0.78f, 70f, 0.25f, 0.5f)
        }.let { finish(it, 0.6f, 0.3f, 0.8f) }
        CLICK -> buf(0.06f).also { mode(it, 0f, 3000f, 0.012f, 0.4f); mode(it, 0f, 5200f, 0.008f, 0.2f); burst(it, 0f, 0.01f, LP, 900f, 0.7f, 300f, 0.3f, 41) }
            .let { finish(it, 0.28f, 0f) }
        PING -> buf(1.0f).also { mode(it, 0f, 1568f, 0.9f, 0.5f); mode(it, 0f, 1568f * 2.76f, 0.4f, 0.2f); mode(it, 0f, 1568f * 5.4f, 0.2f, 0.08f) }
            .let { finish(it, 0.4f, 0.3f, 0.7f) }
        BEEP -> buf(0.15f).also {
            var ph = 0.0
            for (i in it.indices) { val t = i.toFloat() / RATE; ph += 2 * PI * 2900f / RATE; val env = sm(0f, 0.003f, t) * (1f - sm(0.06f, 0.085f, t)); it[i] += ((sin(ph) + 0.2 * sin(2 * ph) + 0.08 * sin(3 * ph)) * env * 0.4).toFloat() }
        }.let { finish(it, 0.32f, 0.12f, 0.5f) }
        BOOM -> buf(2.6f).also {
            burst(it, 0f, 0.012f, HP, 800f, 0.6f, 100f, 1f, 42)                       // the crack
            val r = Random(43); val lp = Biquad()
            for (i in 0 until idx(1.4f)) {                                             // the blast body, darkening
                val t = i.toFloat() / RATE
                if (i % 32 == 0) lp.set(LP, 3000f * (200f / 3000f).pow(min(1f, t / 0.6f)), 0.7f)
                it[i] += lp.p(r.nextFloat() * 2f - 1f) * exp(-3f * t) * min(1f, t / 0.003f) * 1.2f
            }
            var ph = 0.0
            for (i in 0 until idx(1.5f)) { val t = i.toFloat() / RATE; ph += 2 * PI * (48f - 18f * min(1f, t)) / RATE; it[i] += (sin(ph) * 0.9f * exp(-3f * t)).toFloat() }
            grains(it, 0.15f, 1.3f, 90, 300f, 4000f, 0.3f, 44)                         // debris raining down
        }.let { finish(it, 0.95f, 0.45f, 1f) }
        WIN -> buf(3.2f).also {
            val notes = floatArrayOf(523.3f, 659.3f, 784f, 1046.5f)
            for ((i, f) in notes.withIndex()) { val t = i * 0.13f; mode(it, t, f, 2.2f, 0.3f); mode(it, t, f * 2.76f, 0.9f, 0.1f); mode(it, t, f * 5.4f, 0.4f, 0.04f) }
            for (f in floatArrayOf(261.6f, 329.6f, 392f)) {
                var ph = 0.0
                for (i in 0 until idx(2.6f)) { val t = i.toFloat() / RATE; ph += 2 * PI * f / RATE; it[i] += (sin(ph) * 0.06f * sm(0f, 0.5f, t) * (1f - sm(1.6f, 2.6f, t))).toFloat() }
            }
        }.let { finish(it, 0.6f, 0.4f, 1f) }
        STEP_WOOD -> buf(0.3f).also {
            // hollow plank: knock with a woody resonance
            burst(it, 0f, 0.03f, LP, 900f, 0.8f, 90f, 0.6f, 50)
            mode(it, 0f, 210f, 0.09f, 0.5f); mode(it, 0f, 470f, 0.06f, 0.3f); mode(it, 0f, 980f, 0.035f, 0.15f)
            burst(it, 0.01f, 0.05f, BP, 2200f, 1.2f, 60f, 0.12f, 51)
        }.let { finish(it, 0.42f, 0.12f, 0.5f, lp = 4500f) }
        STEP_METAL -> buf(0.45f).also {
            // boot on a steel deck: a dull clank with ringing plate modes
            burst(it, 0f, 0.02f, LP, 1500f, 0.8f, 120f, 0.6f, 52)
            for ((k, f) in floatArrayOf(380f, 870f, 1460f, 2330f, 3410f).withIndex()) mode(it, 0f, f, 0.18f / (1f + k * 0.4f), 0.22f / (1f + k * 0.5f))
        }.let { finish(it, 0.42f, 0.15f, 0.55f, lp = 6000f) }
        LASER_HUM -> buf(1.15f).also {
            // mains-like buzz of the emitter, a thin high whine and sparse crackle
            val r = Random(53); var ph = 0.0
            val whine = Biquad().set(BP, 3600f, 8f)
            for (i in it.indices) {
                val t = i.toFloat() / RATE
                ph += 2 * PI * 120.0 / RATE
                var v = 0.0
                for (h in 1..9) v += sin(ph * h) / (h * (if (h % 2 == 0) 1.6 else 1.0))
                val flutter = 1f + 0.12f * sin(2f * PI.toFloat() * 7f * t)
                it[i] = (v * 0.22 * flutter).toFloat() + whine.p(r.nextFloat() * 2f - 1f) * 0.5f + sin(2.0 * PI * 3720.0 * t).toFloat() * 0.02f
            }
            for (k in 0 until 14) burst(it, r.nextFloat() * 1.1f, 0.006f, BP, 3000f + 3000f * r.nextFloat(), 2f, 500f, 0.25f, 60 + k)
        }.let { loopify(finish(it, 0.5f, 0f, lp = 9000f), idx(0.15f)) }
        LASER_ON -> buf(0.6f).also {
            // capacitor charge whine, a hard click and the beam igniting
            var ph = 0.0
            for (i in 0 until idx(0.12f)) { val k = i / (0.12f * RATE); ph += 2 * PI * (800f + 5200f * k * k) / RATE; it[i] += (sin(ph) * 0.18f * k).toFloat() }
            burst(it, 0.12f, 0.006f, HP, 2000f, 0.7f, 500f, 0.9f, 70)
            mode(it, 0.12f, 2600f, 0.05f, 0.3f); mode(it, 0.12f, 4100f, 0.035f, 0.2f)
            var ph2 = 0.0
            for (i in idx(0.12f) until it.size) { val t = (i - idx(0.12f)).toFloat() / RATE; ph2 += 2 * PI * 120.0 / RATE; var v = 0.0; for (h in 1..7) v += sin(ph2 * h) / h; it[i] += (v * 0.35 * exp(-6.0 * t)).toFloat() }
            burst(it, 0.12f, 0.3f, BP, 4500f, 3f, 12f, 0.3f, 71)
        }.let { finish(it, 0.6f, 0.2f, 0.6f) }
        FAN -> buf(1.2f).also {
            // air rushing through a grate, chopped by the blades, over a motor hum
            val r = Random(54); val lp = Biquad().set(LP, 1100f, 0.7f); val bp = Biquad().set(BP, 2400f, 1.5f)
            for (i in it.indices) {
                val t = i.toFloat() / RATE
                val blade = 0.75f + 0.25f * sin(2f * PI.toFloat() * 24f * t)
                val n = r.nextFloat() * 2f - 1f
                it[i] = (lp.p(n) * 0.9f + bp.p(n) * 0.15f) * blade + sin(2f * PI.toFloat() * 50f * t) * 0.05f + sin(2f * PI.toFloat() * 100f * t) * 0.03f
            }
        }.let { loopify(finish(it, 0.5f, 0f), idx(0.2f)) }
        DRONE -> buf(1.15f).also {
            // hovering rotor: a buzzing blade-pass tone with harmonics and turbulence
            val r = Random(55); val lp = Biquad().set(LP, 2200f, 0.7f); val nz = Biquad().set(BP, 900f, 1f)
            var ph = 0.0
            for (i in it.indices) {
                val t = i.toFloat() / RATE
                ph += 2 * PI * (180.0 + 4.0 * sin(2 * PI * 0.9 * t)) / RATE
                val saw = ((ph / (2 * PI)) % 1.0 * 2 - 1).toFloat()
                it[i] = lp.p(saw) * 0.5f * (0.8f + 0.2f * sin(2f * PI.toFloat() * 30f * t)) + nz.p(r.nextFloat() * 2f - 1f) * 0.25f
            }
        }.let { loopify(finish(it, 0.45f, 0f), idx(0.15f)) }
        SAVE -> buf(2.2f).also {
            // a warm rising pair of glass bells: progress kept
            for ((i, f) in floatArrayOf(784f, 1175f, 1568f).withIndex()) { mode(it, i * 0.11f, f, 1.6f, 0.3f); mode(it, i * 0.11f, f * 2.76f, 0.6f, 0.08f) }
        }.let { finish(it, 0.45f, 0.4f, 1f) }
        RESPAWN -> buf(1.4f).also {
            sweep(it, 0f, 0.7f, 4000f, 300f, 3f, 0.3f, 57) { k -> sin(k * PI.toFloat()) }
            for ((i, f) in floatArrayOf(523f, 659f, 784f).withIndex()) mode(it, 0.25f + i * 0.07f, f, 1f, 0.22f)
        }.let { finish(it, 0.45f, 0.35f, 0.9f) }
        CHAIN -> buf(0.8f).also {
            // heavy chain snapping taut: a jangle of steel links and a dull clunk
            val r = Random(58)
            for (i in 0 until 9) {
                val t = 0.09f * r.nextFloat(); val f = 1400f + 2600f * r.nextFloat()
                mode(it, t, f, 0.12f + 0.1f * r.nextFloat(), 0.22f); mode(it, t, f * 1.47f, 0.08f, 0.12f); mode(it, t, f * 2.3f, 0.05f, 0.06f)
            }
            mode(it, 0f, 180f, 0.15f, 0.5f); burst(it, 0f, 0.05f, LP, 600f, 0.8f, 60f, 0.5f, 59)
        }.let { finish(it, 0.5f, 0.2f, 0.6f) }
        SHIELD -> buf(1.2f).also {
            // a crystal shell shattering: bright glassy partials and a burst of shards
            for ((i, f) in floatArrayOf(2637f, 3520f, 4186f, 5274f).withIndex()) mode(it, i * 0.012f, f, 0.5f, 0.25f)
            val r = Random(60)
            for (k in 0 until 30) { val t = 0.25f * r.nextFloat(); mode(it, t, 3000f + 6000f * r.nextFloat(), 0.08f, 0.08f) }
            burst(it, 0f, 0.15f, HP, 3000f, 0.7f, 20f, 0.4f, 61)
            mode(it, 0f, 300f, 0.3f, 0.3f)
        }.let { finish(it, 0.55f, 0.3f, 0.8f) }
        COIN -> buf(0.8f).also { mode(it, 0f, 1975f, 0.5f, 0.4f); mode(it, 0.06f, 2637f, 0.6f, 0.35f); mode(it, 0.06f, 2637f * 2.76f, 0.2f, 0.08f) }
            .let { finish(it, 0.4f, 0.25f, 0.6f) }
        SHOT -> buf(0.9f).also {
            // compressed-air bolt gun: valve click, a chesty thump, the crack of the bolt leaving, a rattle in the housing
            burst(it, 0f, 0.004f, HP, 4000f, 0.7f, 900f, 0.5f, 70)
            burst(it, 0.002f, 0.09f, LP, 420f, 0.9f, 40f, 1.1f, 71)
            var ph = 0.0
            for (i in 0 until idx(0.12f)) { val t = i.toFloat() / RATE; ph += 2 * PI * (110f - 300f * t) / RATE; it[i] += (sin(ph) * 0.7f * exp(-30f * t)).toFloat() }
            burst(it, 0.004f, 0.03f, BP, 2600f, 1.4f, 120f, 0.6f, 72)
            for ((k, f) in floatArrayOf(1230f, 2710f, 4390f).withIndex()) mode(it, 0.003f, f, 0.08f, 0.08f / (1 + k))
        }.let { finish(it, 0.5f, 0.35f, 0.8f, lp = 9000f) }
        SPREAD_SHOT -> buf(1.2f).also {
            // several barrels at once: a fat blast smeared over a few milliseconds
            for (k in 0 until 5) burst(it, k * 0.006f, 0.12f, LP, 700f + k * 150f, 0.8f, 30f, 0.55f, 73 + k)
            var ph = 0.0
            for (i in 0 until idx(0.2f)) { val t = i.toFloat() / RATE; ph += 2 * PI * (70f - 120f * t) / RATE; it[i] += (sin(ph) * 0.8f * exp(-18f * t)).toFloat() }
            burst(it, 0.01f, 0.25f, BP, 1800f, 0.8f, 18f, 0.25f, 79)
            grains(it, 0.05f, 0.3f, 14, 2000f, 6000f, 0.12f, 80)
        }.let { finish(it, 0.55f, 0.4f, 0.9f, lp = 8000f) }
        SNIPE -> buf(1.6f).also {
            // a rifle in a cave: the N-wave crack, the muzzle boom, and the slap coming back off the walls
            burst(it, 0f, 0.003f, HP, 2500f, 0.6f, 1500f, 1f, 81)
            burst(it, 0.003f, 0.15f, LP, 900f, 0.8f, 25f, 0.9f, 82)
            burst(it, 0.11f, 0.08f, LP, 1400f, 0.8f, 40f, 0.3f, 83)
            burst(it, 0.23f, 0.1f, LP, 1000f, 0.8f, 30f, 0.15f, 84)
        }.let { finish(it, 0.55f, 0.55f, 1f) }
        LAUNCH -> buf(1.8f).also {
            // ignition pop, then the motor: a hissing roar that thins out as it flies away
            burst(it, 0f, 0.01f, HP, 1500f, 0.7f, 300f, 0.6f, 85)
            sweep(it, 0.01f, 1.6f, 900f, 2600f, 0.9f, 0.6f, 86) { k -> sm(0f, 0.05f, k) * (1f - k) * (1f - k) }
            sweep(it, 0.01f, 1.4f, 160f, 260f, 1.2f, 0.7f, 87) { k -> sm(0f, 0.04f, k) * (1f - k).pow(3f) }
            grains(it, 0.05f, 1.1f, 60, 1500f, 5000f, 0.08f, 88)
        }.let { finish(it, 0.5f, 0.3f, 0.8f) }
        RICOCHET -> buf(0.7f).also {
            // bullet on stone: a hard chip, grit, and a whining ricochet
            burst(it, 0f, 0.006f, HP, 3000f, 0.7f, 600f, 0.7f, 89)
            grains(it, 0.003f, 0.08f, 10, 1500f, 5000f, 0.25f, 90)
            var ph = 0.0
            for (i in 0 until idx(0.35f)) { val t = i.toFloat() / RATE; ph += 2 * PI * (3400f - 2200f * t) / RATE; it[i] += (sin(ph) * 0.12f * sm(0f, 0.01f, t) * exp(-9f * t)).toFloat() }
        }.let { finish(it, 0.35f, 0.3f, 0.7f) }
        DRIP -> buf(1.2f).also {
            // a water drop hitting a puddle: a tiny tick and a rising "plink" in a big cave
            burst(it, 0f, 0.004f, HP, 3000f, 0.7f, 800f, 0.3f, 56)
            bubble(it, 0.002f, 1500f, 0.6f, rise = 0.9f)
            bubble(it, 0.05f, 1050f, 0.2f, rise = 0.7f)
        }.let { finish(it, 0.4f, 0.55f, 1f) }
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
        // the cave itself: distant wind, water dripping into puddles, a far-off rumble
        val r = Random(77)
        val wind = Biquad().set(LP, 380f, 0.7f); val wind2 = Biquad().set(BP, 900f, 2.5f)
        for (i in out.indices) {
            val t = i.toFloat() / RATE
            val gust = 0.55f + 0.3f * sin(2f * PI.toFloat() * t / 11f) + 0.15f * sin(2f * PI.toFloat() * t / 3.7f + 1f)
            val n = r.nextFloat() * 2f - 1f
            out[i] += (wind.p(n) * 0.05f + wind2.p(n) * 0.012f * gust) * gust
        }
        for (k in 0 until 26) {
            val t = 0.5f + (sec - 1.5f) * r.nextFloat()
            val f = 900f + 2200f * r.nextFloat()
            bubble(out, t, f, 0.05f + 0.06f * r.nextFloat(), rise = 0.6f)
            if (r.nextFloat() < 0.5f) bubble(out, t + 0.09f + 0.05f * r.nextFloat(), f * 0.7f, 0.025f, rise = 0.5f)
        }
        burst(out, sec * 0.55f, 3f, LP, 70f, 0.7f, 1.2f, 0.12f, 78, attack = 0.8f)
        val rev = reverb(out, 0.5f, 1f, 0.45f)
        System.arraycopy(rev, 0, out, 0, out.size)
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
