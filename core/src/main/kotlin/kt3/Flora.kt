package kt3

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * The living layer of a level: grass and flowers that sway in the cave draft
 * and bend away from passing characters, hanging roots and vines that swing
 * like pendulums, water dripping from the ceiling, and soft light shafts with
 * floating dust. Built once per level, animated every frame.
 */
class Flora(val level: Level) {
    private val world = level.world.coerceIn(0, 4)

    // grass blades: x, y (root), height, colour, phase
    private val bx = ArrayList<Float>(); private val by = ArrayList<Float>(); private val bh = ArrayList<Float>()
    private val bc = ArrayList<Int>(); private val bp = ArrayList<Float>()
    // flowers: x, y, stem height, colour
    private val fx = ArrayList<Float>(); private val fy = ArrayList<Float>(); private val fh = ArrayList<Float>(); private val fc = ArrayList<Int>()
    // hanging roots / vines: x, y, length, tip colour (0 = none)
    private val vx = ArrayList<Float>(); private val vy = ArrayList<Float>(); private val vl = ArrayList<Float>(); private val vc = ArrayList<Int>()
    // drips: x, ceiling y, landing y, period, phase, lands in a pool
    private val dx = ArrayList<Float>(); private val dy = ArrayList<Float>(); private val dLand = ArrayList<Float>()
    private val dPer = ArrayList<Float>(); private val dPh = ArrayList<Float>(); private val dPool = ArrayList<Int>()
    private val dCycle = ArrayList<Int>()
    // light shafts: x at the top, width, slant
    private val sx = ArrayList<Float>(); private val sw = ArrayList<Float>()

    /** The visible world rectangle: plants outside it are not drawn (big scrolling maps). */
    var viewL = -1e9f; var viewT = -1e9f; var viewR = 1e9f; var viewB = 1e9f
    private fun off(x: Float, y: Float) = x < viewL || x > viewR || y < viewT || y > viewB

    /** Drips that just hit the ground this frame: x, y, pool tile (0 = stone). Consumed by the app for sound. */
    val landed = ArrayList<FloatArray>()

    private fun solid(cx: Int, cy: Int): Boolean {
        val t = level.tile(cx, cy)
        return t == T.SOLID || t == T.CONV_L || t == T.CONV_R
    }

    init {
        for (cy in 0 until level.rows) for (cx in 0 until level.cols) {
            val t = level.tile(cx, cy)
            val x = cx.toFloat(); val y = cy.toFloat()
            // growth on top surfaces
            if (t == T.SOLID && !solid(cx, cy - 1) && level.tile(cx, cy - 1) == T.EMPTY) {
                val dn = hash(cx, cy, 120)
                when (world) {
                    3 -> {
                        for (k in 0 until 11) addBlade(x + (k + hash(cx, cy, 180 + k)) / 11f, y, 0.07f + 0.15f * hash(cx, cy, 190 + k),
                            Col.mix(Col.rgb(0x2E5A30), Col.rgb(0x7AAE4A), hash(cx, cy, 200 + k)), cx * 7 + k)
                        if (dn > 0.55f) addFlower(x + 0.2f + 0.6f * hash(cx, cy, 122), y, 0.18f + 0.08f * hash(cx, cy, 123), if (dn > 0.8f) 0xF08ACA else 0xF0D870)
                    }
                    0 -> if (dn > 0.35f) {
                        val mx = x + 0.1f + 0.5f * hash(cx, cy, 125); val mw = 0.25f + 0.35f * hash(cx, cy, 126)
                        for (k in 0 until 6) addBlade(mx + mw * hash(cx, cy, 130 + k), y, 0.05f + 0.1f * hash(cx, cy, 140 + k), Col.argb(230, 70, 120, 84), cx * 5 + k)
                    }
                    4 -> if (dn > 0.6f) for (k in 0 until 4) addBlade(x + 0.2f + 0.6f * hash(cx, cy, 130 + k), y, 0.05f + 0.07f * hash(cx, cy, 140 + k), Col.argb(220, 120, 90, 170), cx * 3 + k)
                }
            }
            // things hanging from ceilings
            if (solid(cx, cy) && cy < level.rows - 1 && !solid(cx, cy + 1) && cx in 1 until level.cols - 1) {
                val n = hash(cx, cy, 77)
                if ((world == 0 || world == 3) && n > 0.55f) {
                    vx += x + 0.2f + 0.6f * hash(cx, cy, 79); vy += y + 1f; vl += 0.25f + 0.6f * hash(cx, cy, 78)
                    vc += if (world == 3) (if (n > 0.8f) 0xFFB8E8 else 0xFFE070) else 0x7FF0C8
                }
                // water seeps through the rock and drips
                if (world != 1 && hash(cx, cy, 81) > 0.8f) {
                    var ly = cy + 1; var pool = 0
                    while (ly < level.rows) {
                        val lt = level.tile(cx, ly)
                        if (T.isPool(lt)) { pool = lt; break }
                        if (lt == T.SOLID || lt == T.CONV_L || lt == T.CONV_R || lt == T.ONEWAY || lt == T.CRUMBLE || lt == T.SPRING || lt == T.LOCK) break
                        ly++
                    }
                    if (ly < level.rows && ly - cy >= 2) {
                        dx += x + 0.25f + 0.5f * hash(cx, cy, 82); dy += y + 1f
                        dLand += ly + (if (pool != 0) Phys.POOL_TOP else 0f); dPool += pool
                        dPer += 2.5f + 4f * hash(cx, cy, 83); dPh += 9f * hash(cx, cy, 84); dCycle += -1
                    }
                }
            }
        }
        // a few light shafts falling through the cave (not in the lab)
        if (world != 2) for (i in 0 until 3 * ((level.cols + 31) / 32)) { sx += 4f + (level.cols - 8f) * hash(i, 33, world + 7 * level.index); sw += 0.8f + 1.2f * hash(i, 34, world) }
    }

    // 2.5D: plants grow all over the floor's top face, not just on its front edge; far ones are smaller and in shade
    private fun addBlade(x: Float, y: Float, h: Float, c: Int, seed: Int) {
        val d = hash(seed, 11) * 0.9f
        bx += x; by += y - d * TileBaker.FACE; bh += h * (1f - 0.3f * d); bc += Col.darken(c, d * 0.35f); bp += hash(seed, 5) * 6.28f
    }
    private fun addFlower(x: Float, y: Float, h: Float, c: Int) {
        val d = hash((x * 97f).toInt(), (y * 31f).toInt(), 12) * 0.8f
        fx += x; fy += y - d * TileBaker.FACE; fh += h * (1f - 0.25f * d); fc += Col.darken(Col.rgb(c), d * 0.3f)
    }

    private val xs = FloatArray(8); private val ys = FloatArray(8)

    /** How much a plant at (x, y) is pushed sideways by nearby characters. */
    private fun push(x: Float, y: Float, px: FloatArray, py: FloatArray): Float {
        var p = 0f
        for (i in 0..1) {
            if (px[i].isNaN()) continue
            val ddx = x - px[i]; val ddy = y - py[i]
            if (abs(ddy) < 0.35f && abs(ddx) < 0.55f) p += (if (ddx >= 0f) 1f else -1f) * (0.55f - abs(ddx)) * 1.6f
        }
        return p.coerceIn(-0.9f, 0.9f)
    }

    /** Light shafts and drips behind the characters. */
    fun drawBack(g: Gfx, time: Float, theme: Theme) {
        if (sx.isNotEmpty()) {
            g.setAdditive(true)
            for (i in sx.indices) {
                val a = 0.05f + 0.025f * sin(time * 0.35f + i * 2.1f)
                val x0 = sx[i]; val w0 = sw[i] * 0.35f; val w1 = sw[i]; val slant = 3.5f
                xs[0] = x0 - w0; ys[0] = 0f; xs[1] = x0 + w0; ys[1] = 0f
                xs[2] = x0 + slant + w1; ys[2] = level.rows.toFloat(); xs[3] = x0 + slant - w1; ys[3] = level.rows.toFloat()
                g.fillPoly(xs, ys, 4, Fill.linear(x0, 0f, Col.alpha(theme.topLight, a), x0 + slant * 0.6f, level.rows * 0.8f, Col.withA(theme.topLight, 0)))
                // dust turning slowly inside the beam
                for (k in 0 until 10) {
                    val t = ((time * (0.03f + 0.02f * hash(k, i, 3)) + hash(k, i, 1)) % 1f)
                    val yy = t * level.rows * 0.8f
                    val xx = x0 + slant * yy / level.rows + (hash(k, i, 2) - 0.5f) * (w0 + (w1 - w0) * yy / level.rows) * 1.6f + 0.15f * sin(time * 0.7f + k)
                    val al = (0.5f + 0.5f * sin(time * 1.3f + k * 1.7f)) * (1f - t) * 0.5f
                    g.fillOval(xx - 0.025f, yy - 0.025f, 0.05f, 0.05f, Fill.solid(Col.alpha(theme.dust, al)))
                }
            }
            g.setAdditive(false)
        }
        // drips: a bead swells under the rock, lets go and falls
        landed.clear()
        for (i in dx.indices) {
            val per = dPer[i]; val tt = time + dPh[i]
            val cycle = (tt / per).toInt(); val ph = tt - cycle * per
            val grow = 0.9f
            val x = dx[i]
            if (ph < grow) {
                if (off(x, dy[i])) continue
                val r = 0.012f + 0.022f * (ph / grow)
                g.fillOval(x - r, dy[i] - 0.005f, r * 2, r * 2.3f, Fill.radial(x - r * 0.3f, dy[i] + r * 0.6f, r * 1.4f, Col.argb(200, 220, 240, 255), Col.argb(120, 120, 160, 200)))
            } else {
                val ft = ph - grow
                val y = dy[i] + 0.5f * 22f * ft * ft
                if (y < dLand[i]) {
                    if (off(x, y)) continue
                    val v = 22f * ft
                    val len = min(0.16f, 0.02f + v * 0.012f)
                    g.line(x, y - len, x, y, 0.028f, Col.argb(170, 210, 235, 255))
                } else if (dCycle[i] != cycle) {
                    dCycle[i] = cycle
                    landed += floatArrayOf(x, dLand[i], dPool[i].toFloat())
                }
            }
        }
    }

    /** Plants, drawn over the rock in front of the back wall. */
    fun draw(g: Gfx, time: Float, px: FloatArray, py: FloatArray) {
        val gust = 0.5f + 0.5f * sin(time * 0.37f) * sin(time * 0.23f + 1f)
        // hanging roots: a short chain of segments swinging like a pendulum
        for (i in vx.indices) {
            val x0 = vx[i]; val y0 = vy[i]; val len = vl[i]
            if (off(x0, y0)) continue
            val sw = sin(time * (1.1f + len) + x0 * 2.3f) * 0.12f * (0.6f + gust) + push(x0, y0 + len, px, py) * 0.6f
            var x = x0; var y = y0
            val segs = 5
            val c = Col.darken(Pal.THEMES[world].top, 0.35f)
            for (k in 1..segs) {
                val a = sw * k / segs + sin(time * 2f + k + x0) * 0.04f
                val nx = x + sin(a) * len / segs; val ny = y + cos(a) * len / segs
                g.line(x, y, nx, ny, 0.035f - k * 0.003f, c)
                if (k == 2 && world == 3) g.fillOval(nx - 0.04f, ny - 0.02f, 0.06f, 0.035f, Fill.solid(Col.rgb(0x3E7A3A)))
                x = nx; y = ny
            }
            val tip = vc[i]
            if (world == 3) {
                g.fillOval(x - 0.06f, y - 0.03f, 0.12f, 0.12f, Fill.radial(x - 0.02f, y + 0.01f, 0.07f, Col.lighten(Col.rgb(tip), 0.4f), Col.rgb(tip)))
            } else {
                g.setAdditive(true)
                g.fillOval(x - 0.12f, y - 0.1f, 0.24f, 0.24f, Fill.radial(x, y + 0.02f, 0.12f, Col.argb(110, 127, 240, 200), Col.argb(0, 127, 240, 200)))
                g.setAdditive(false)
                g.fillOval(x - 0.035f, y - 0.01f, 0.07f, 0.07f, Fill.solid(Col.rgb(tip)))
            }
        }
        // grass: each blade a slightly curved stroke, bending with the draft and away from feet
        for (i in bx.indices) {
            val x = bx[i]; val y = by[i]; val h = bh[i]
            if (off(x, y)) continue
            val bend = sin(time * 1.7f + bp[i] + x * 0.8f) * 0.18f * (0.5f + gust) + push(x, y - 0.1f, px, py)
            val mx = x + bend * h * 0.4f; val my = y - h * 0.55f
            val tx = x + bend * h; val ty = y - h * (1f - 0.25f * abs(bend))
            g.line(x, y + 0.02f, mx, my, 0.022f, bc[i])
            g.line(mx, my, tx, ty, 0.016f, Col.lighten(bc[i], 0.15f))
        }
        // flowers nod on their stems
        for (i in fx.indices) {
            val x = fx[i]; val y = fy[i]; val h = fh[i]
            if (off(x, y)) continue
            val bend = sin(time * 1.3f + x * 1.7f) * 0.12f * (0.5f + gust) + push(x, y - 0.1f, px, py) * 0.8f
            val tx = x + bend * h; val ty = y - h
            g.line(x, y, x + bend * h * 0.4f, y - h * 0.5f, 0.022f, Col.rgb(0x3A7A3A))
            g.line(x + bend * h * 0.4f, y - h * 0.5f, tx, ty, 0.02f, Col.rgb(0x3A7A3A))
            g.fillOval(x + bend * h * 0.3f - 0.05f, y - h * 0.35f - 0.015f, 0.06f, 0.03f, Fill.solid(Col.rgb(0x4A8A3A)))
            for (k in 0 until 5) {
                val an = k * 1.2566f + bend
                g.fillOval(tx + cos(an) * 0.045f - 0.035f, ty + sin(an) * 0.045f - 0.035f, 0.07f, 0.07f, Fill.radial(tx + cos(an) * 0.05f, ty + sin(an) * 0.05f, 0.05f, Col.lighten(fc[i], 0.3f), fc[i]))
            }
            g.fillOval(tx - 0.022f, ty - 0.022f, 0.044f, 0.044f, Fill.radial(tx - 0.008f, ty - 0.008f, 0.03f, Col.rgb(0xFFE08A), Col.rgb(0xB07A20)))
        }
    }

    companion object { const val TAU = (2 * PI).toFloat() }
}
