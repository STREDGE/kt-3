package kt3

import kotlin.math.roundToLong

/** Render-thread clock shared by the interface, 2D and the 3D world. */
class FrameCadence {
    companion object {
        fun targetHz(displayHz: Float, cap60: Boolean, halfRate: Boolean): Float {
            val hz = if (displayHz.isFinite() && displayHz > 0f) displayHz else 60f
            val target = if (halfRate && hz > 100f) hz * 0.5f else hz
            return if (cap60) minOf(60f, target) else target
        }
    }

    private var rate = 0f
    private var period = 0L
    private var next = 0L

    /** Call once per frame. Zero delegates pacing to the display. Allow small wake-up
     * jitter without accumulating drift, but never catch up in bursts after a stall. */
    fun startNanos(now: Long, limitHz: Float): Long {
        if (limitHz <= 0f) { rate = 0f; return now }
        if (rate != limitHz) {
            rate = limitHz
            period = (1_000_000_000.0 / rate).roundToLong()
            next = now
        }
        if (now - next > period / 4) next = now
        val start = next
        next += period
        return maxOf(now, start)
    }
}
