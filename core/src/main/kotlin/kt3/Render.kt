package kt3

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

class Theme(
    val name: String,
    val bgTop: Int, val bgBottom: Int,
    val far: Int, val near: Int,
    val stone: Int, val stoneDark: Int, val mortar: Int,
    val top: Int, val topLight: Int,
    val dust: Int,
)

object Pal {
    val ION = Col.rgb(0x3FD8FF)
    val ION_DARK = Col.rgb(0x1466C8)
    val ION_GLOW = Col.rgb(0x7FEBFF)
    val SPORE = Col.rgb(0x9BEA4C)
    val SPORE_DARK = Col.rgb(0x2C8A3E)
    val SPORE_CAP = Col.rgb(0x1E7A6A)
    val SPORE_GLOW = Col.rgb(0xD8FF7A)
    val PLASMA_TOP = Col.rgb(0x8AF0FF)
    val PLASMA = Col.rgb(0x1E8FFF)
    val PLASMA_DEEP = Col.rgb(0x0A3C9A)
    val GOO_TOP = Col.rgb(0xD6FF6E)
    val GOO = Col.rgb(0x5CC92A)
    val GOO_DEEP = Col.rgb(0x1F6A1C)
    val VOID_TOP = Col.rgb(0xC77DFF)
    val VOID = Col.rgb(0x4A1470)
    val VOID_DEEP = Col.rgb(0x14051F)
    val LASER = Col.rgb(0xFF3B5C)
    val GOLD = Col.rgb(0xFFC43D)

    val CHANNEL = intArrayOf(
        Col.rgb(0xFF5D5D), Col.rgb(0xFFB547), Col.rgb(0xFFF06A), Col.rgb(0x5DFFB0),
        Col.rgb(0x6AB8FF), Col.rgb(0xC77DFF), Col.rgb(0xFF7AD9), Col.rgb(0xFFFFFF),
        Col.rgb(0xFF8A5D), Col.rgb(0xA0FF5D), Col.rgb(0x5DFFF0), Col.rgb(0x8A8AFF),
        Col.rgb(0xFFD0A0), Col.rgb(0xB0B0B0), Col.rgb(0xFF4040), Col.rgb(0x40FF80),
    )

    val THEMES = arrayOf(
        Theme("Глубинные пещеры", Col.rgb(0x0E1430), Col.rgb(0x1E2A55), Col.rgb(0x1A2348), Col.rgb(0x222E5C),
            Col.rgb(0x4A5578), Col.rgb(0x262C46), Col.rgb(0x363F60), Col.rgb(0x2FB59A), Col.rgb(0x7FF0C8), Col.rgb(0x9FD8FF)),
        Theme("Старая кузня", Col.rgb(0x1A0F0C), Col.rgb(0x3A2018), Col.rgb(0x2C1A14), Col.rgb(0x3E241A),
            Col.rgb(0x7A5A48), Col.rgb(0x3A281F), Col.rgb(0x553D30), Col.rgb(0xD9792E), Col.rgb(0xFFC27A), Col.rgb(0xFFB070)),
        Theme("Лаборатория", Col.rgb(0x07161A), Col.rgb(0x10333A), Col.rgb(0x0E2A30), Col.rgb(0x15404A),
            Col.rgb(0x52707A), Col.rgb(0x22343A), Col.rgb(0x3A5058), Col.rgb(0x33E6FF), Col.rgb(0xB8F8FF), Col.rgb(0x7FFFE6)),
        Theme("Сад связи", Col.rgb(0x150C22), Col.rgb(0x2A1840), Col.rgb(0x241536), Col.rgb(0x33204A),
            Col.rgb(0x5E5070), Col.rgb(0x2C2238), Col.rgb(0x433652), Col.rgb(0xE05FB0), Col.rgb(0xFFB8E8), Col.rgb(0xFFB8E8)),
        Theme("Царство тьмы", Col.rgb(0x05040A), Col.rgb(0x120B1E), Col.rgb(0x0E0918), Col.rgb(0x170F26),
            Col.rgb(0x3A3248), Col.rgb(0x16121E), Col.rgb(0x2A2336), Col.rgb(0x8A4DFF), Col.rgb(0xD2B8FF), Col.rgb(0xB89CFF)),
    )
}

fun hash(x: Int, y: Int, k: Int = 0): Float {
    var h = x * 374761393 + y * 668265263 + k * 1442695041
    h = (h xor (h ushr 13)) * 1274126177
    h = h xor (h ushr 16)
    return (h and 0xFFFFFF) / 16777216f
}

/** Visual-only per-player state (squash & stretch, blinking). */
class PlayerVis {
    var squash = 0f
    var lastGround = true
    var walk = 0f
    var rx = Float.NaN
    var ry = Float.NaN
    val tx = FloatArray(8); val ty = FloatArray(8)
    var tn = 0
}

class Particles {
    val n = 900
    val x = FloatArray(n); val y = FloatArray(n); val vx = FloatArray(n); val vy = FloatArray(n)
    val life = FloatArray(n); val max = FloatArray(n); val size = FloatArray(n); val color = IntArray(n); val grav = FloatArray(n)
    private var next = 0
    private var seed = 12345

    fun rnd(): Float { seed = seed * 1103515245 + 12345; return ((seed ushr 8) and 0xFFFF) / 65536f }

    fun add(px: Float, py: Float, pvx: Float, pvy: Float, l: Float, s: Float, c: Int, g: Float = 0f) {
        val i = next; next = (next + 1) % n
        x[i] = px; y[i] = py; vx[i] = pvx; vy[i] = pvy; life[i] = l; max[i] = l; size[i] = s; color[i] = c; grav[i] = g
    }

    fun burst(px: Float, py: Float, count: Int, speed: Float, l: Float, s: Float, c: Int, g: Float = 0f) {
        repeat(count) {
            val a = rnd() * 2 * PI.toFloat(); val v = speed * (0.3f + rnd() * 0.7f)
            add(px, py, cos(a) * v, sin(a) * v, l * (0.6f + rnd() * 0.4f), s * (0.6f + rnd() * 0.6f), c, g)
        }
    }

    fun update(dt: Float) {
        for (i in 0 until n) {
            if (life[i] <= 0f) continue
            life[i] -= dt
            vy[i] += grav[i] * dt
            x[i] += vx[i] * dt; y[i] += vy[i] * dt
            vx[i] *= 0.985f; vy[i] *= 0.985f
        }
    }

    fun draw(g: Gfx) {
        g.setAdditive(true)
        for (i in 0 until n) {
            if (life[i] <= 0f) continue
            val k = life[i] / max[i]
            val s = size[i] * (0.4f + 0.6f * k)
            g.fillOval(x[i] - s, y[i] - s, s * 2, s * 2, Fill.solid(Col.alpha(color[i], k)))
        }
        g.setAdditive(false)
    }

    fun clear() { life.fill(0f) }
}

class Ping(val x: Float, val y: Float, val who: Int, var t: Float = 0f)

/** Playable characters: three looks for each element team. */
object Skins {
    const val COUNT = 3
    val NAMES = arrayOf(arrayOf("Ион", "Нова", "Вольт"), arrayOf("Спора", "Лиана", "Желе"))
    val ABOUT = arrayOf(
        arrayOf("Искра-попрыгун с молнией на макушке", "Живой кристалл, за ней летает звезда", "Маленький робот с антенной"),
        arrayOf("Светящийся гриб-путешественник", "Росток, что шелестит листьями", "Дрожащий кубик слизи"),
    )
    fun name(who: Int, skin: Int) = NAMES[who][skin.coerceIn(0, COUNT - 1)]
}

/**
 * Draws the world. All world drawing happens in tile units after [beginWorld].
 */
class Renderer {
    private var staticImg: GImage? = null
    private var staticLevel: Level? = null
    private var staticScale = 0f
    private var bgImg: GImage? = null
    private var bgKey = ""

    var scale = 1f; var ox = 0f; var oy = 0f
    val vis = arrayOf(PlayerVis(), PlayerVis())
    val particles = Particles()
    val pings = ArrayList<Ping>()
    var shake = 0f
    /** Interpolation factor between the previous and current simulation step (0..1). */
    var alpha = 1f
    private fun lerpSnap(a: Float, b: Float) = if (abs(b - a) > 2f) b else a + (b - a) * alpha
    fun ipx(sim: Sim, p: Int) = lerpSnap(sim.prevPx[p], sim.px[p])
    fun ipy(sim: Sim, p: Int) = lerpSnap(sim.prevPy[p], sim.py[p])
    private fun iplatX(sim: Sim, i: Int): Float { val p = sim.level.platforms[i]; return p.x + p.dx * lerpSnap(sim.prevPlatT[i], sim.platT[i]) }
    private fun iplatY(sim: Sim, i: Int): Float { val p = sim.level.platforms[i]; return p.y + p.dy * lerpSnap(sim.prevPlatT[i], sim.platT[i]) }
    private fun dt(sim: Sim) = sim.tick - 1 + alpha
    private var shakeT = 0f
    /** Selected look for each team (index into [Skins]). */
    val skins = IntArray(2)
    /** Debug/preview: draw dark levels fully lit. */
    var noDark = false
    private val xs = FloatArray(64); private val ys = FloatArray(64)

    fun layout(g: Gfx, topBar: Float = 0f) {
        val availH = g.height - topBar
        scale = min(g.width / Level.W, availH / Level.H)
        ox = (g.width - Level.W * scale) / 2f
        oy = topBar + (availH - Level.H * scale) / 2f
    }

    fun toWorldX(sx: Float) = (sx - ox) / scale
    fun toWorldY(sy: Float) = (sy - oy) / scale

    fun resetVisuals() {
        particles.clear(); pings.clear()
        for (v in vis) { v.squash = 0f; v.rx = Float.NaN; v.ry = Float.NaN }
    }

    // ------------------------------------------------------------------ background
    /** Where the players are (0..1 of the level), used for parallax. */
    private var focusX = 0.5f
    private var focusY = 0.5f

    fun drawBackground(g: Gfx, theme: Theme, world: Int, time: Float) {
        val key = "${g.width.toInt()}x${g.height.toInt()}:$world"
        val m = 0.06f
        if (bgImg == null || bgKey != key) {
            val iw = (g.width * (1 + m)).toInt().coerceAtLeast(1); val ih = (g.height * (1 + m)).toInt().coerceAtLeast(1)
            val img = g.createImage(iw, ih)
            paintBackground(g.imageGfx(img), theme, world)
            bgImg = img; bgKey = key
        }
        val img = bgImg!!
        // gentle parallax: the far backdrop drifts against the players' movement
        val px = -g.width * m / 2 + (0.5f - focusX) * g.width * m * 0.8f
        val py = -g.height * m / 2 + (0.5f - focusY) * g.height * m * 0.8f
        g.drawImage(img, px, py, g.width * (1 + m), g.height * (1 + m))
        val w = g.width; val h = g.height
        // light shafts from above
        g.setAdditive(true)
        for (i in 0 until 5) {
            val cx = w * (0.1f + 0.2f * i + 0.05f * hash(i, 31, world)) + (0.5f - focusX) * w * 0.03f
            val a = 0.05f + 0.035f * sin(time * (0.25f + 0.07f * i) + i * 1.7f)
            val tw = w * (0.03f + 0.03f * hash(i, 32, world)); val bw = tw * 3.5f
            val slant = w * 0.12f
            xs[0] = cx - tw; ys[0] = 0f; xs[1] = cx + tw; ys[1] = 0f
            xs[2] = cx + slant + bw; ys[2] = h; xs[3] = cx + slant - bw; ys[3] = h
            g.fillPoly(xs, ys, 4, Fill.linear(cx, 0f, Col.alpha(theme.topLight, a), cx, h, Col.withA(theme.topLight, 0)))
        }
        // drifting motes
        for (i in 0 until 46) {
            val sp = 0.2f + hash(i, 7) * 0.6f
            val x = ((hash(i, 1) * w + time * 12f * sp) % (w + 20f)) - 10f
            val y = ((hash(i, 2) * h - time * 18f * sp) % h + h) % h
            val r = (1.2f + hash(i, 3) * 2.5f) * h / 720f
            val al = 0.25f + 0.25f * sin(time * (0.7f + sp) + i)
            g.fillOval(x - r * 3, y - r * 3, r * 6, r * 6, Fill.radial(x, y, r * 3, Col.alpha(theme.dust, al * 0.5f), Col.withA(theme.dust, 0)))
        }
        g.setAdditive(false)
        // low fog
        val fy = h * 0.72f
        g.fillRect(0f, fy, w, h - fy, Fill.linear(0f, fy, Col.withA(theme.bgBottom, 0), 0f, h, Col.alpha(Col.lighten(theme.bgBottom, 0.12f), 0.55f)))
    }

    private fun paintBackground(g: Gfx, th: Theme, world: Int) {
        val w = g.width; val h = g.height
        g.fillRect(0f, 0f, w, h, Fill.linear(0f, 0f, th.bgTop, 0f, h, th.bgBottom))
        // horizon glow
        g.fillRect(0f, h * 0.35f, w, h * 0.5f, Fill.linear(0f, h * 0.35f, Col.withA(th.top, 0), 0f, h * 0.6f, Col.alpha(th.top, 0.07f)))
        g.fillRect(0f, h * 0.6f, w, h * 0.4f, Fill.linear(0f, h * 0.6f, Col.alpha(th.top, 0.07f), 0f, h, Col.withA(th.top, 0)))
        // three depth layers; farther layers are lighter (atmospheric perspective)
        for (layer in 0..2) {
            val c = Col.mix(Col.lighten(th.far, 0.10f), th.near, layer / 2f)
            val alpha = 0.55f + layer * 0.15f
            when (world) {
                0 -> caveLayer(g, w, h, layer, world, c, alpha, th)
                1 -> forgeLayer(g, w, h, layer, world, c, alpha, th)
                2 -> labLayer(g, w, h, layer, world, c, alpha, th)
                3 -> gardenLayer(g, w, h, layer, world, c, alpha, th)
                else -> darkLayer(g, w, h, layer, world, c, alpha, th)
            }
        }
        // soft light pools
        for (i in 0 until 6) {
            val cx = hash(i, 21, world) * w; val cy = hash(i, 22, world) * h; val r = h * (0.25f + hash(i, 23, world) * 0.3f)
            g.fillOval(cx - r, cy - r, r * 2, r * 2, Fill.radial(cx, cy, r, Col.alpha(th.top, 0.09f), Col.withA(th.top, 0)))
        }
        // vignette
        val r = max(w, h) * 0.72f
        g.fillRect(0f, 0f, w, h, Fill.radial(w / 2, h / 2, r, Col.withA(0, 0), Col.withA(0, 185)))
    }

    private fun spike(g: Gfx, cx: Float, base: Float, bw: Float, len: Float, down: Boolean, c: Int) {
        xs[0] = cx - bw; ys[0] = base
        xs[1] = cx - bw * 0.35f; ys[1] = base + (if (down) len * 0.55f else -len * 0.55f)
        xs[2] = cx + bw * 0.05f; ys[2] = base + (if (down) len else -len)
        xs[3] = cx + bw * 0.4f; ys[3] = base + (if (down) len * 0.5f else -len * 0.5f)
        xs[4] = cx + bw; ys[4] = base
        g.fillPoly(xs, ys, 5, Fill.solid(c))
    }

    private fun caveLayer(g: Gfx, w: Float, h: Float, layer: Int, world: Int, c: Int, a: Float, th: Theme) {
        val n = 10 + layer * 6
        for (i in 0 until n) {
            val cx = hash(i, layer, world) * w
            val bw = w * (0.02f + hash(i, layer + 5, world) * 0.04f) * (1 + layer * 0.4f)
            val len = h * (0.1f + hash(i, layer + 11, world) * (0.22f + layer * 0.08f))
            spike(g, cx, if (hash(i, layer + 9, world) < 0.55f) 0f else h, bw, len, hash(i, layer + 9, world) < 0.55f, Col.alpha(c, a))
        }
        if (layer == 1) for (i in 0 until 5) {
            // giant glowing crystals
            val cx = hash(i, 40, world) * w; val by = h * (0.75f + 0.25f * hash(i, 41, world))
            for (k in 0 until 3) {
                val kx = cx + (k - 1) * w * 0.018f; val len = h * (0.12f + 0.12f * hash(i, 42 + k, world)); val bw = w * 0.012f
                xs[0] = kx - bw; ys[0] = by; xs[1] = kx - bw * 0.6f; ys[1] = by - len * 0.85f; xs[2] = kx + bw * 0.1f; ys[2] = by - len
                xs[3] = kx + bw; ys[3] = by - len * 0.8f; xs[4] = kx + bw; ys[4] = by
                g.fillPoly(xs, ys, 5, Fill.linear(kx, by - len, Col.alpha(Pal.ION_GLOW, 0.55f), kx, by, Col.alpha(Pal.ION_DARK, 0.25f)))
            }
            g.fillOval(cx - h * 0.2f, by - h * 0.3f, h * 0.4f, h * 0.4f, Fill.radial(cx, by - h * 0.1f, h * 0.2f, Col.alpha(Pal.ION_GLOW, 0.14f), Col.withA(Pal.ION_GLOW, 0)))
        }
    }

    private fun forgeLayer(g: Gfx, w: Float, h: Float, layer: Int, world: Int, c: Int, a: Float, th: Theme) {
        val col = Col.alpha(c, a)
        if (layer == 0) {
            // smokestacks and a lava glow on the horizon
            for (i in 0 until 7) { val x = hash(i, 50, world) * w; val sw = w * 0.025f; val top = h * (0.25f + 0.3f * hash(i, 51, world)); g.fillRect(x, top, sw, h - top, Fill.solid(col)) }
            g.fillRect(0f, h * 0.8f, w, h * 0.2f, Fill.linear(0f, h * 0.8f, Col.argb(0, 255, 120, 40), 0f, h, Col.argb(90, 255, 110, 30)))
        }
        if (layer == 1) for (i in 0 until 6) {
            // big gears
            val cx = hash(i, 52, world) * w; val cy = hash(i, 53, world) * h; val r = h * (0.08f + 0.1f * hash(i, 54, world))
            val teeth = 10
            for (k in 0 until teeth * 2) {
                val an = k * PI.toFloat() / teeth
                val rr = if (k % 2 == 0) r * 1.18f else r
                xs[k] = cx + cos(an) * rr; ys[k] = cy + sin(an) * rr
            }
            g.fillPoly(xs, ys, teeth * 2, Fill.solid(col))
            g.fillOval(cx - r * 0.35f, cy - r * 0.35f, r * 0.7f, r * 0.7f, Fill.solid(Col.alpha(th.bgTop, 0.9f)))
        }
        if (layer == 2) for (i in 0 until 9) {
            // hanging chains
            val x = hash(i, 55, world) * w; val len = h * (0.1f + 0.3f * hash(i, 56, world))
            var y = 0f
            while (y < len) { g.strokeOval(x - w * 0.004f, y, w * 0.008f, h * 0.025f, 2f, col); y += h * 0.02f }
            g.fillRect(x - w * 0.008f, len, w * 0.016f, h * 0.03f, Fill.solid(col))
        }
    }

    private fun labLayer(g: Gfx, w: Float, h: Float, layer: Int, world: Int, c: Int, a: Float, th: Theme) {
        val col = Col.alpha(c, a)
        if (layer == 0) {
            // glowing window grid
            val cw = w / 16f; val ch = h / 9f
            for (i in 0 until 16) for (j in 0 until 9) {
                if (hash(i, j, 60) < 0.72f) continue
                g.fillRect(i * cw + cw * 0.15f, j * ch + ch * 0.2f, cw * 0.7f, ch * 0.5f, Fill.solid(Col.alpha(th.top, 0.05f + 0.08f * hash(i, j, 61))))
            }
        }
        if (layer == 1) for (i in 0 until 7) {
            // pipes
            val y = hash(i, 62, world) * h; val t = h * 0.018f
            g.fillRect(0f, y, w, t, Fill.linear(0f, y, Col.lighten(col, 0.15f), 0f, y + t, col))
            for (k in 0 until 6) { val jx = hash(i, k + 63, world) * w; g.fillRect(jx, y - t * 0.3f, t * 1.4f, t * 1.6f, Fill.solid(col)) }
        }
        if (layer == 2) for (i in 0 until 5) {
            val x = hash(i, 70, world) * w; val t = w * 0.014f
            g.fillRect(x, 0f, t, h, Fill.linear(x, 0f, col, x + t, 0f, Col.lighten(col, 0.1f)))
            g.fillRect(x - t * 0.4f, h * hash(i, 71, world), t * 1.8f, h * 0.05f, Fill.solid(Col.alpha(th.top, 0.25f)))
        }
    }

    private fun gardenLayer(g: Gfx, w: Float, h: Float, layer: Int, world: Int, c: Int, a: Float, th: Theme) {
        val col = Col.alpha(c, a)
        if (layer <= 1) for (i in 0 until 5 + layer * 3) {
            // giant mushrooms
            val x = hash(i, 80 + layer, world) * w; val top = h * (0.35f + 0.4f * hash(i, 82 + layer, world)); val sw = w * 0.012f * (1 + layer)
            g.fillRect(x - sw / 2, top, sw, h - top, Fill.solid(col))
            val capW = w * (0.05f + 0.05f * hash(i, 84, world)) * (1 + layer * 0.5f)
            g.fillOval(x - capW, top - capW * 0.45f, capW * 2, capW * 0.9f, Fill.solid(col))
            for (k in 0 until 4) {
                val sx = x - capW * 0.6f + k * capW * 0.4f; val sy = top - capW * 0.15f
                g.fillOval(sx - capW * 0.06f, sy - capW * 0.06f, capW * 0.12f, capW * 0.12f, Fill.solid(Col.alpha(th.topLight, 0.18f)))
            }
        }
        if (layer == 2) for (i in 0 until 16) {
            // hanging vines
            val x = hash(i, 86, world) * w; val len = h * (0.1f + 0.35f * hash(i, 87, world))
            var y = 0f; var px = x
            while (y < len) { val nx = x + sin(y / h * 20f + i) * w * 0.01f; g.line(px, y, nx, y + h * 0.03f, 3f, col); px = nx; y += h * 0.03f }
            g.fillOval(px - w * 0.006f, len - h * 0.006f, w * 0.012f, w * 0.012f, Fill.solid(Col.alpha(th.top, 0.5f)))
        }
    }

    private fun darkLayer(g: Gfx, w: Float, h: Float, layer: Int, world: Int, c: Int, a: Float, th: Theme) {
        if (layer == 0) for (i in 0 until 120) {
            val x = hash(i, 90, world) * w; val y = hash(i, 91, world) * h * 0.7f; val r = 0.6f + 1.6f * hash(i, 92, world)
            g.fillOval(x - r, y - r, r * 2, r * 2, Fill.solid(Col.argb((60 + 140 * hash(i, 93, world)).toInt(), 220, 200, 255)))
        }
        val n = 7 + layer * 5
        for (i in 0 until n) {
            val cx = hash(i, 94 + layer, world) * w; val bw = w * (0.015f + 0.03f * hash(i, 96, world)) * (1 + layer * 0.3f)
            val len = h * (0.2f + 0.35f * hash(i, 97 + layer, world))
            spike(g, cx, h, bw, len, false, Col.alpha(c, a))
            if (layer == 2 && hash(i, 99, world) > 0.5f) g.fillOval(cx - bw, h - len - bw, bw * 2, bw * 2, Fill.radial(cx, h - len, bw, Col.alpha(th.top, 0.3f), Col.withA(th.top, 0)))
        }
    }

    // ------------------------------------------------------------------ static tiles
    private fun ensureStatic(g: Gfx, level: Level) {
        if (staticImg != null && staticLevel === level && staticScale == scale) return
        val iw = (Level.W * scale).toInt().coerceAtLeast(1); val ih = (Level.H * scale).toInt().coerceAtLeast(1)
        val img = g.createImage(iw, ih)
        val ig = g.imageGfx(img)
        val ppt = scale.toInt().coerceIn(16, 48)
        val baked = g.imageFromPixels(Level.W * ppt, Level.H * ppt, TileBaker.bake(level, ppt))
        ig.drawImage(baked, 0f, 0f, iw.toFloat(), ih.toFloat())
        ig.save(); ig.scale(scale, scale)
        paintStatic(ig, level, textured = true)
        ig.restore()
        staticImg = img; staticLevel = level; staticScale = scale
    }

    private fun isSolidish(t: Int) = t == T.SOLID || t == T.CONV_L || t == T.CONV_R

    private fun paintStatic(g: Gfx, level: Level, textured: Boolean = false) {
        val th = Pal.THEMES[level.world.coerceIn(0, Pal.THEMES.size - 1)]
        // depth from open air, for ambient occlusion
        val depth = IntArray(Level.W * Level.H) { 9 }
        val q = ArrayDeque<Int>()
        for (i in depth.indices) if (!isSolidish(level.tiles[i])) { depth[i] = 0; q.add(i) }
        while (q.isNotEmpty()) {
            val c = q.removeFirst(); val cx = c % Level.W; val cy = c / Level.W
            for ((nx, ny) in listOf(cx + 1 to cy, cx - 1 to cy, cx to cy + 1, cx to cy - 1)) {
                if (nx !in 0 until Level.W || ny !in 0 until Level.H) continue
                val n = ny * Level.W + nx
                if (depth[n] > depth[c] + 1) { depth[n] = depth[c] + 1; q.add(n) }
            }
        }
        fun solid(cx: Int, cy: Int) = if (cx < 0 || cy < 0 || cx >= Level.W || cy >= Level.H) true else isSolidish(level.tiles[cy * Level.W + cx])

        val world = level.world
        // backdrop wall behind the level: large blocks, darker near rock (contact shadow)
        if (!textured) for (cy in 0 until Level.H) for (cx in 0 until Level.W) {
            if (solid(cx, cy)) continue
            val n = hash(cx, cy, 99)
            val x = cx.toFloat(); val y = cy.toFloat()
            g.fillRect(x, y, 1f, 1f, Fill.solid(Col.alpha(th.stoneDark, 0.14f + n * 0.06f)))
            if (world == 2) {
                g.strokeRoundRect(x + 0.04f, y + 0.04f, 0.92f, 0.92f, 0.06f, 0.02f, Col.alpha(th.top, 0.07f))
            } else if ((cx / 2 + cy) % 2 == 0) {
                g.fillRoundRect(x + 0.05f, y + 0.05f, 0.9f, 0.9f, 0.12f, Fill.solid(Col.alpha(th.mortar, 0.06f)))
            }
            if (hash(cx, cy, 98) > 0.86f) g.line(x + 0.2f, y + 0.3f, x + 0.5f, y + 0.6f, 0.025f, Col.alpha(Col.BLACK, 0.18f))
            var near = 0f
            if (solid(cx, cy - 1)) near += 0.22f
            if (solid(cx - 1, cy)) near += 0.12f
            if (solid(cx + 1, cy)) near += 0.08f
            if (near > 0f) {
                if (solid(cx, cy - 1)) g.fillRect(x, y, 1f, 0.6f, Fill.linear(x, y, Col.alpha(Col.BLACK, 0.45f), x, y + 0.6f, Col.withA(0, 0)))
                if (solid(cx - 1, cy)) g.fillRect(x, y, 0.5f, 1f, Fill.linear(x, y, Col.alpha(Col.BLACK, 0.3f), x + 0.5f, y, Col.withA(0, 0)))
                if (solid(cx + 1, cy)) g.fillRect(x + 0.6f, y, 0.4f, 1f, Fill.linear(x + 1f, y, Col.alpha(Col.BLACK, 0.2f), x + 0.6f, y, Col.withA(0, 0)))
            }
        }
        // drop shadows of rock onto the backdrop
        if (!textured) for (cy in 0 until Level.H) for (cx in 0 until Level.W) {
            if (!solid(cx, cy) || cx == 0 || cx == Level.W - 1 || cy == 0) continue
            g.fillRoundRect(cx + 0.16f, cy + 0.2f, 1f, 1f, 0.25f, Fill.solid(Col.alpha(Col.BLACK, 0.22f)))
        }

        if (!textured) for (cy in 0 until Level.H) for (cx in 0 until Level.W) {
            val t = level.tile(cx, cy)
            if (!isSolidish(t)) continue
            val x = cx.toFloat(); val y = cy.toFloat()
            val d = depth[cy * Level.W + cx]
            val upE = !solid(cx, cy - 1); val dnE = !solid(cx, cy + 1); val lE = !solid(cx - 1, cy); val rE = !solid(cx + 1, cy)
            val shade = ((d - 1).coerceIn(0, 4)) / 4f
            val base = Col.mix(th.stone, th.stoneDark, 0.15f + shade * 0.75f)
            val r = 0.28f
            g.fillRoundRect(x, y, 1f, 1f, r, Fill.linear(x, y, Col.lighten(base, 0.08f), x, y + 1, Col.darken(base, 0.12f)))
            // square off corners that are not exposed
            val h = 0.5f
            if (!(upE && lE)) g.fillRect(x, y, h, h, Fill.linear(x, y, Col.lighten(base, 0.08f), x, y + 1, Col.darken(base, 0.12f)))
            if (!(upE && rE)) g.fillRect(x + h, y, h, h, Fill.linear(x, y, Col.lighten(base, 0.08f), x, y + 1, Col.darken(base, 0.12f)))
            if (!(dnE && lE)) g.fillRect(x, y + h, h, h, Fill.linear(x, y, Col.lighten(base, 0.08f), x, y + 1, Col.darken(base, 0.12f)))
            if (!(dnE && rE)) g.fillRect(x + h, y + h, h, h, Fill.linear(x, y, Col.lighten(base, 0.08f), x, y + 1, Col.darken(base, 0.12f)))
            // speckles and grain
            for (k in 0 until 7) {
                val sx = x + 0.08f + hash(cx, cy, 30 + k) * 0.84f; val sy = y + 0.1f + hash(cx, cy, 40 + k) * 0.8f
                val light = hash(cx, cy, 50 + k) > 0.5f
                val sr = 0.025f + 0.03f * hash(cx, cy, 60 + k)
                g.fillOval(sx - sr, sy - sr * 0.7f, sr * 2, sr * 1.4f, Fill.solid(Col.alpha(if (light) Col.lighten(base, 0.3f) else Col.darken(base, 0.35f), 0.45f)))
            }
            if (hash(cx, cy, 70) > 0.8f && d <= 2) {
                val sx = x + 0.2f + hash(cx, cy, 71) * 0.5f
                g.line(sx, y + 0.15f, sx + 0.12f, y + 0.45f, 0.03f, Col.alpha(Col.darken(base, 0.55f), 0.8f))
                g.line(sx + 0.12f, y + 0.45f, sx + 0.05f, y + 0.75f, 0.03f, Col.alpha(Col.darken(base, 0.55f), 0.8f))
            }
            if (world == 1 && hash(cx, cy, 72) > 0.9f && d >= 1) {
                // glowing lava veins in the forge
                val sx = x + 0.15f + hash(cx, cy, 73) * 0.4f
                g.line(sx, y + 0.2f, sx + 0.3f, y + 0.55f, 0.06f, Col.argb(220, 255, 140, 40))
                g.line(sx + 0.3f, y + 0.55f, sx + 0.2f, y + 0.85f, 0.05f, Col.argb(220, 255, 110, 30))
                g.fillOval(sx - 0.3f, y - 0.1f, 1f, 1.1f, Fill.radial(sx + 0.2f, y + 0.5f, 0.55f, Col.argb(90, 255, 120, 30), Col.argb(0, 255, 120, 30)))
            }
            if (world == 2 && d <= 1) {
                // lab panels with bolts
                g.strokeRoundRect(x + 0.08f, y + 0.08f, 0.84f, 0.84f, 0.08f, 0.03f, Col.alpha(Col.lighten(base, 0.3f), 0.5f))
                for ((bx, by) in listOf(0.16f to 0.16f, 0.84f to 0.16f, 0.16f to 0.84f, 0.84f to 0.84f)) g.fillOval(x + bx - 0.035f, y + by - 0.035f, 0.07f, 0.07f, Fill.solid(Col.alpha(Col.lighten(base, 0.45f), 0.7f)))
            }
            // mortar lines (bricks)
            if (d <= 2 && world != 2) {
                val m = Col.alpha(th.mortar, 0.7f)
                g.line(x + 0.04f, y + 0.5f, x + 0.96f, y + 0.5f, 0.035f, m)
                val off = if (cy % 2 == 0) 0.3f else 0.7f
                g.line(x + off, y + 0.04f, x + off, y + 0.5f, 0.035f, m)
                g.line(x + 1f - off, y + 0.5f, x + 1f - off, y + 0.96f, 0.035f, m)
                // pebbles
                val n = hash(cx, cy, 3)
                if (n > 0.55f) {
                    val px = x + 0.2f + hash(cx, cy, 4) * 0.6f; val py = y + 0.2f + hash(cx, cy, 5) * 0.6f
                    g.fillOval(px - 0.06f, py - 0.04f, 0.12f, 0.08f, Fill.solid(Col.alpha(Col.lighten(base, 0.25f), 0.5f)))
                }
            }
            // bevels
            if (upE) g.fillRect(x, y, 1f, 0.07f, Fill.solid(Col.alpha(Col.lighten(base, 0.45f), 0.8f)))
            if (lE) g.fillRect(x, y, 0.05f, 1f, Fill.solid(Col.alpha(Col.lighten(base, 0.25f), 0.5f)))
            if (rE) g.fillRect(x + 0.95f, y, 0.05f, 1f, Fill.solid(Col.alpha(Col.darken(base, 0.4f), 0.6f)))
            if (dnE) g.fillRect(x, y + 0.9f, 1f, 0.1f, Fill.solid(Col.alpha(Col.darken(base, 0.5f), 0.7f)))
            val oc = Col.alpha(Col.BLACK, 0.55f)
            if (upE) g.line(x, y, x + 1f, y, 0.045f, oc)
            if (dnE) g.line(x, y + 1f, x + 1f, y + 1f, 0.045f, oc)
            if (lE) g.line(x, y, x, y + 1f, 0.045f, oc)
            if (rE) g.line(x + 1f, y, x + 1f, y + 1f, 0.045f, oc)
        }
        // roots and vines hanging from ceilings (caves, garden), icicle drips (dark)
        for (cy in 0 until Level.H - 1) for (cx in 1 until Level.W - 1) {
            if (!solid(cx, cy) || solid(cx, cy + 1)) continue
            val x = cx.toFloat(); val y = cy + 1f
            val n = hash(cx, cy, 77)
            if ((world == 0 || world == 3) && n > 0.55f) {
                val len = 0.25f + 0.6f * hash(cx, cy, 78)
                val vx = x + 0.2f + 0.6f * hash(cx, cy, 79)
                g.line(vx, y, vx + 0.06f, y + len * 0.5f, 0.04f, Col.darken(th.top, 0.25f))
                g.line(vx + 0.06f, y + len * 0.5f, vx - 0.02f, y + len, 0.035f, Col.darken(th.top, 0.25f))
                if (world == 3) g.fillOval(vx - 0.07f, y + len - 0.05f, 0.14f, 0.14f, Fill.solid(Col.rgb(if (n > 0.8f) 0xFFB8E8 else 0xFFE070)))
                else g.fillOval(vx - 0.05f, y + len - 0.04f, 0.1f, 0.1f, Fill.solid(Col.alpha(th.topLight, 0.8f)))
            } else if (world == 4 && n > 0.6f) {
                val vx = x + 0.3f + 0.4f * hash(cx, cy, 79)
                xs[0] = vx - 0.08f; ys[0] = y; xs[1] = vx + 0.08f; ys[1] = y; xs[2] = vx; ys[2] = y + 0.35f + 0.3f * hash(cx, cy, 78)
                g.fillPoly(xs, ys, 3, Fill.linear(vx, y, Col.alpha(th.top, 0.9f), vx, ys[2], Col.alpha(th.topLight, 0.4f)))
            } else if (world == 1 && n > 0.85f) {
                // forge: dripping rust
                g.line(x + 0.5f, y, x + 0.5f, y + 0.3f, 0.04f, Col.rgb(0x8A4A20))
            }
        }
        // natural top edges: no stylised strips, just what grows or settles there
        for (cy in 0 until Level.H) for (cx in 0 until Level.W) {
            val t = level.tile(cx, cy)
            if (!isSolidish(t) || solid(cx, cy - 1)) continue
            if (t == T.CONV_L || t == T.CONV_R) continue
            val x = cx.toFloat(); val y = cy.toFloat()
            val dn = hash(cx, cy, 120)
            // light catching the edge
            g.fillRect(x, y, 1f, 0.035f, Fill.solid(Col.argb(60, 255, 255, 255)))
            when (world) {
                0 -> {
                    // sparse dark moss patches with a few blades, and rare crystal shards
                    if (dn > 0.35f) {
                        val mx = x + 0.1f + 0.5f * hash(cx, cy, 125); val mw = 0.25f + 0.35f * hash(cx, cy, 126)
                        g.fillOval(mx, y - 0.04f, mw, 0.1f, Fill.solid(Col.argb(210, 38, 74, 52)))
                        for (k in 0 until 5) {
                            val bx = mx + mw * hash(cx, cy, 130 + k); val bh = 0.05f + 0.1f * hash(cx, cy, 140 + k)
                            g.line(bx, y, bx + (hash(cx, cy, 150 + k) - 0.5f) * 0.06f, y - bh, 0.018f, Col.argb(220, 70, 120, 80))
                        }
                    }
                    if (dn > 0.88f) for (k in 0 until 3) {
                        val kx = x + 0.25f + k * 0.2f; val len = 0.18f + 0.22f * hash(cx, cy, 121 + k)
                        xs[0] = kx - 0.05f; ys[0] = y; xs[1] = kx + (k - 1) * 0.04f; ys[1] = y - len; xs[2] = kx + 0.05f; ys[2] = y
                        g.fillPoly(xs, ys, 3, Fill.linear(kx, y - len, Col.rgb(0xCFF8FF), kx, y, Col.rgb(0x2A7AA8)))
                    }
                }
                1 -> {
                    // soot and ash, a rare smouldering ember
                    g.fillRect(x, y + 0.02f, 1f, 0.07f, Fill.linear(x, y, Col.argb(120, 20, 16, 14), x, y + 0.1f, Col.argb(0, 20, 16, 14)))
                    for (k in 0 until 3) {
                        val ax = x + hash(cx, cy, 160 + k) * 0.9f
                        g.fillOval(ax, y - 0.03f, 0.1f + 0.08f * hash(cx, cy, 170 + k), 0.05f, Fill.solid(Col.argb(170, 70, 66, 62)))
                    }
                    if (dn > 0.9f) {
                        val ex = x + 0.3f + 0.4f * hash(cx, cy, 175)
                        g.fillOval(ex - 0.035f, y - 0.05f, 0.07f, 0.05f, Fill.solid(Col.rgb(0xFF9A40)))
                        g.fillOval(ex - 0.2f, y - 0.2f, 0.4f, 0.3f, Fill.radial(ex, y - 0.03f, 0.2f, Col.argb(90, 255, 120, 40), Col.argb(0, 255, 120, 40)))
                    }
                }
                2 -> if (cx % 3 != 1) {
                    g.fillRect(x + 0.06f, y + 0.03f, 0.88f, 0.025f, Fill.solid(Col.argb(230, 150, 240, 255)))
                    g.fillRect(x, y - 0.12f, 1f, 0.2f, Fill.linear(x, y - 0.12f, Col.argb(0, 80, 220, 255), x, y + 0.04f, Col.argb(70, 80, 220, 255)))
                }
                3 -> {
                    // dense grass with the odd flower
                    for (k in 0 until 9) {
                        val bx = x + (k + hash(cx, cy, 180 + k)) / 9f; val bh = 0.07f + 0.14f * hash(cx, cy, 190 + k)
                        val gc = Col.mix(Col.rgb(0x2E6A34), Col.rgb(0x7AB84A), hash(cx, cy, 200 + k))
                        g.line(bx, y + 0.02f, bx + (hash(cx, cy, 210 + k) - 0.5f) * 0.08f, y - bh, 0.022f, gc)
                    }
                    if (dn > 0.6f) {
                        val fx = x + 0.2f + 0.6f * hash(cx, cy, 122)
                        g.line(fx, y, fx, y - 0.22f, 0.025f, Col.rgb(0x3A7A3A))
                        val fc = if (dn > 0.8f) Col.rgb(0xF08ACA) else Col.rgb(0xF0D870)
                        for (k in 0 until 5) { val an = k * 1.2566f; g.fillOval(fx + cos(an) * 0.05f - 0.04f, y - 0.24f + sin(an) * 0.05f - 0.04f, 0.08f, 0.08f, Fill.solid(fc)) }
                        g.fillOval(fx - 0.025f, y - 0.265f, 0.05f, 0.05f, Fill.solid(Col.rgb(0xB07A20)))
                    }
                }
                else -> if (dn > 0.7f) {
                    val kx = x + 0.3f + 0.4f * hash(cx, cy, 123); val len = 0.25f + 0.3f * hash(cx, cy, 124)
                    xs[0] = kx - 0.07f; ys[0] = y; xs[1] = kx + 0.02f; ys[1] = y - len; xs[2] = kx + 0.07f; ys[2] = y
                    g.fillPoly(xs, ys, 3, Fill.linear(kx, y - len, th.topLight, kx, y, Col.darken(th.top, 0.4f)))
                }
            }
        }
        // static decorations: one-way, spikes, springs, exits frames
        for (cy in 0 until Level.H) for (cx in 0 until Level.W) {
            val x = cx.toFloat(); val y = cy.toFloat()
            when (level.tile(cx, cy)) {
                T.ONEWAY -> {
                    g.fillRoundRect(x - 0.02f, y, 1.04f, 0.26f, 0.08f, Fill.linear(x, y, Col.rgb(0xB0864E), x, y + 0.26f, Col.rgb(0x6A4A26)))
                    g.line(x, y + 0.05f, x + 1, y + 0.05f, 0.03f, Col.rgb(0xE0B878))
                    g.line(x + 0.5f, y + 0.26f, x + 0.5f, y + 0.5f, 0.06f, Col.alpha(Col.rgb(0x4A3218), 0.8f))
                    g.fillOval(x + 0.1f, y + 0.09f, 0.08f, 0.08f, Fill.solid(Col.rgb(0x3A2410)))
                    g.fillOval(x + 0.82f, y + 0.09f, 0.08f, 0.08f, Fill.solid(Col.rgb(0x3A2410)))
                }
                T.SPIKE -> for (k in 0 until 3) {
                    val sx = x + 0.05f + k * 0.3f
                    xs[0] = sx; ys[0] = y + 1f; xs[1] = sx + 0.15f; ys[1] = y + 0.5f; xs[2] = sx + 0.3f; ys[2] = y + 1f
                    g.fillPoly(xs, ys, 3, Fill.linear(sx, y + 0.5f, Col.rgb(0xE8E8F0), sx, y + 1f, Col.rgb(0x5A5A6A)))
                    g.line(sx + 0.15f, y + 0.52f, sx + 0.08f, y + 0.95f, 0.025f, Col.WHITE)
                }
                T.CEIL_SPIKE -> for (k in 0 until 3) {
                    val sx = x + 0.05f + k * 0.3f
                    xs[0] = sx; ys[0] = y; xs[1] = sx + 0.15f; ys[1] = y + 0.5f; xs[2] = sx + 0.3f; ys[2] = y
                    g.fillPoly(xs, ys, 3, Fill.linear(sx, y, Col.rgb(0x5A5A6A), sx, y + 0.5f, Col.rgb(0xE8E8F0)))
                }
                T.SPRING -> {
                    g.fillRoundRect(x + 0.1f, y + 0.85f, 0.8f, 0.15f, 0.05f, Fill.solid(Col.rgb(0x40404C)))
                    for (k in 0 until 3) g.line(x + 0.25f, y + 0.82f - k * 0.08f, x + 0.75f, y + 0.78f - k * 0.08f, 0.05f, Col.rgb(0xC0C0D0))
                    g.fillRoundRect(x + 0.05f, y + 0.55f, 0.9f, 0.14f, 0.06f, Fill.linear(x, y + 0.55f, Col.rgb(0xFF8A5D), x, y + 0.7f, Col.rgb(0xC03A2A)))
                }
            }
        }
        // exits: stone arches
        for (e in level.exits) {
            val x = e.x; val y = e.y
            val col = if (e.element == ION) Pal.ION else Pal.SPORE
            g.fillRoundRect(x - 0.15f, y - 0.2f, 1.3f, 2.2f, 0.6f, Fill.linear(x, y, Col.rgb(0x8A8AA0), x, y + 2, Col.rgb(0x40404E)))
            g.fillRoundRect(x + 0.05f, y + 0.02f, 0.9f, 1.98f, 0.45f, Fill.linear(x, y, Col.darken(col, 0.75f), x, y + 2f, Col.darken(col, 0.9f)))
            g.strokeRoundRect(x - 0.15f, y - 0.2f, 1.3f, 2.2f, 0.6f, 0.04f, Col.alpha(col, 0.8f))
        }
    }

    // ------------------------------------------------------------------ world
    fun beginWorld(g: Gfx) {
        g.save(); g.translate(ox, oy); g.scale(scale, scale)
        if (shake > 0f) g.translate(sin(shakeT * 83f) * shake * 0.3f, cos(shakeT * 71f) * shake * 0.3f)
    }
    fun endWorld(g: Gfx) { g.restore() }

    fun drawWorld(g: Gfx, sim: Sim, time: Float, local: Int, dtFrame: Float) {
        val level = sim.level
        val th = Pal.THEMES[level.world.coerceIn(0, Pal.THEMES.size - 1)]
        ensureStatic(g, level)
        g.drawImage(staticImg!!, ox, oy, Level.W * scale, Level.H * scale)
        beginWorld(g)
        focusX = ((sim.px[0] + sim.px[1]) / 2f / Level.W).coerceIn(0f, 1f)
        focusY = ((sim.py[0] + sim.py[1]) / 2f / Level.H).coerceIn(0f, 1f)
        drawDynamicTiles(g, sim, time)
        drawObjects(g, sim, time)
        drawExitsGlow(g, sim, time)
        drawGems(g, sim, time)
        drawTether(g, sim, time)
        drawGroundShadows(g, sim)
        drawTrails(g, sim)
        drawPlayers(g, sim, time, dtFrame)
        drawKeys(g, sim, time)
        drawPools(g, sim, time)
        val dark = sim.dark && !noDark
        shakeT += dtFrame; shake = (shake - dtFrame * 1.6f).coerceAtLeast(0f)
        drawMines(g, sim, time, false)
        drawDrones(g, sim, time)
        if (dark) drawDarkness(g, sim, local, time) else drawLighting(g, sim, time, th)
        drawLasers(g, sim, time) // beams glow over the light map
        drawMines(g, sim, time, true)
        if (dark) drawDrones(g, sim, time)
        particles.update(dtFrame)
        particles.draw(g)
        ambientParticles(sim, time, th)
        drawPings(g, dtFrame)
        // cinematic grade: cool top, warm floor glow
        g.fillRect(0f, 0f, Level.W.toFloat(), 4f, Fill.linear(0f, 0f, Col.argb(70, 0, 0, 10), 0f, 4f, Col.argb(0, 0, 0, 10)))
        g.fillRect(0f, Level.H - 3f, Level.W.toFloat(), 3f, Fill.linear(0f, Level.H - 3f, Col.withA(th.top, 0), 0f, Level.H.toFloat(), Col.alpha(th.top, 0.08f)))
        endWorld(g)
    }

    private val lightBuf = FloatArray(3 * 160)

    /** Dims the scene and lets light sources punch soft holes into the gloom. */
    private fun drawLighting(g: Gfx, sim: Sim, time: Float, th: Theme) {
        val lv = sim.level
        var n = 0
        fun light(x: Float, y: Float, r: Float) { if (n < 160) { lightBuf[n * 3] = x; lightBuf[n * 3 + 1] = y; lightBuf[n * 3 + 2] = r; n++ } }
        for (p in 0..1) {
            if (sim.phase == Sim.DEAD && sim.deadWho == p) continue
            val x = (vis[p].rx.takeIf { !it.isNaN() } ?: sim.px[p]) + Phys.PW / 2
            val y = (vis[p].ry.takeIf { !it.isNaN() } ?: sim.py[p]) + Phys.PH / 2
            light(x, y, 4.6f + 0.2f * sin(time * 2f + p))
        }
        for (e in lv.exits) light(e.x + 0.5f, e.y + 1f, 2.6f)
        lv.gems.forEachIndexed { i, o -> if ((sim.gems shr i) and 1L == 0L) light(o.x + 0.5f, o.y + 0.5f, 1.4f) }
        lv.keys.forEachIndexed { i, o -> if (sim.keyState[i] == -1) light(o.x + 0.5f, o.y + 0.5f, 1.3f) }
        for (cy in 0 until Level.H) for (cx in 0 until Level.W) {
            val t = lv.tiles[cy * Level.W + cx]
            if (T.isPool(t) && (cx % 2 == 0 || !T.isPool(lv.tile(cx + 1, cy)))) light(cx + 0.5f, cy + 0.2f, 1.9f)
            if (t == T.FIELD_ION || t == T.FIELD_SPORE) if ((cx + cy) % 2 == 0) light(cx + 0.5f, cy + 0.5f, 1.2f)
        }
        lv.lasers.forEachIndexed { i, o ->
            light(o.x + 0.5f, o.y + 0.5f, 1.1f)
            val len = sim.laserLen[i]
            if (len > 0f) {
                val ddx = when (o.dir) { 0 -> 1f; 2 -> -1f; else -> 0f }; val ddy = when (o.dir) { 1 -> 1f; 3 -> -1f; else -> 0f }
                var d = 1f
                while (d < len) { light(o.x + 0.5f + ddx * (0.5f + d), o.y + 0.5f + ddy * (0.5f + d), 1.3f); d += 2f }
            }
        }
        lv.mines.forEachIndexed { i, m -> if (sim.mineT[i] >= 0) light(m.x + 0.5f, m.y + 0.7f, if (sim.mineT[i] > 0) 2.2f else 0.9f) }
        if (sim.dronesActive) lv.drones.indices.forEach { light(sim.droneX(it, dt(sim)), sim.droneY(it, dt(sim)), 1.8f) }
        for (t in lv.teleports) light(t.x + 0.5f, t.y + 0.6f, 1.6f)
        lv.fans.forEachIndexed { i, f -> if (sim.active(f)) light(f.x + 0.5f, f.y + 0.5f, 1.4f) }
        lv.receivers.forEachIndexed { i, o -> if (sim.recvHit[i]) light(o.x + 0.5f, o.y + 0.5f, 2f) }
        val amb = when (lv.world) { 1 -> 92; 2 -> 100; else -> 108 }
        g.darkness(-2f, -2f, Level.W + 4f, Level.H + 4f, Col.argb(amb, 4, 5, 18), lightBuf, n)
        scatter(g, sim, time)
    }

    /** Coloured light that spills onto nearby rock: plasma glows blue, goo green, lasers red… */
    private fun scatter(g: Gfx, sim: Sim, time: Float) {
        val lv = sim.level
        g.setAdditive(true)
        fun glow(x: Float, y: Float, r: Float, c: Int, a: Float) = g.fillOval(x - r, y - r, r * 2, r * 2, Fill.radial(x, y, r, Col.alpha(c, a), Col.withA(c, 0)))
        for (cy in 0 until Level.H) for (cx in 0 until Level.W) {
            val t = lv.tiles[cy * Level.W + cx]
            if (T.isPool(t) && cx % 2 == 0) {
                val c = when (t) { T.PLASMA -> Pal.PLASMA; T.GOO -> Pal.GOO; else -> Pal.VOID_TOP }
                glow(cx + 1f, cy + 0.3f, 2.4f, c, 0.16f + 0.03f * sin(time * 2f + cx))
            }
        }
        for (p in 0..1) {
            if (sim.phase == Sim.DEAD && sim.deadWho == p) continue
            glow(ipx(sim, p) + Phys.PW / 2, ipy(sim, p) + Phys.PH / 2, 2.6f, if (p == ION) Pal.ION else Pal.SPORE, 0.13f)
        }
        for (e in lv.exits) glow(e.x + 0.5f, e.y + 1f, 2.6f, if (e.element == ION) Pal.ION else Pal.SPORE, 0.12f)
        lv.lasers.forEachIndexed { i, o ->
            val len = sim.laserLen[i]
            if (len <= 0f) return@forEachIndexed
            val ddx = when (o.dir) { 0 -> 1f; 2 -> -1f; else -> 0f }; val ddy = when (o.dir) { 1 -> 1f; 3 -> -1f; else -> 0f }
            var d = 0.5f
            while (d < len) { glow(o.x + 0.5f + ddx * (0.5f + d), o.y + 0.5f + ddy * (0.5f + d), 1.3f, Pal.LASER, 0.1f); d += 1.5f }
        }
        if (sim.dronesActive) lv.drones.indices.forEach { glow(sim.droneX(it, dt(sim)), sim.droneY(it, dt(sim)), 1.7f, Pal.LASER, 0.16f) }
        lv.mines.forEachIndexed { i, m -> if (sim.mineT[i] > 0) glow(m.x + 0.5f, m.y + 0.7f, 2.2f, Pal.LASER, 0.2f) }
        g.setAdditive(false)
    }

    private fun groundBelow(sim: Sim, x: Float, y: Float): Float {
        val lv = sim.level
        val cx = x.toInt().coerceIn(0, Level.W - 1)
        var cy = y.toInt().coerceAtLeast(0)
        while (cy < Level.H) {
            val t = lv.tiles[cy * Level.W + cx]
            if (cy + 0f >= y - 0.01f) when (t) {
                T.SOLID, T.CONV_L, T.CONV_R, T.CRUMBLE, T.LOCK, T.ONEWAY -> return cy.toFloat()
                T.PLASMA, T.GOO, T.VOID -> return cy + Phys.POOL_TOP
                T.SPRING -> return cy + 0.55f
            }
            cy++
        }
        return Float.NaN
    }

    private fun drawGroundShadows(g: Gfx, sim: Sim) {
        for (p in 0..1) {
            if (sim.phase == Sim.DEAD && sim.deadWho == p) continue
            val x = (vis[p].rx.takeIf { !it.isNaN() } ?: sim.px[p]) + Phys.PW / 2
            val feet = (vis[p].ry.takeIf { !it.isNaN() } ?: sim.py[p]) + Phys.PH
            val gy = if (sim.pground[p] != 0) feet else groundBelow(sim, x, feet)
            if (gy.isNaN()) continue
            val hgt = (gy - feet).coerceAtLeast(0f)
            if (hgt > 7f) continue
            val k = 1f - hgt / 7f
            val sw = 0.95f * (0.5f + 0.5f * k)
            g.fillOval(x - sw / 2, gy - 0.09f, sw, 0.18f, Fill.radial(x, gy, sw / 2, Col.argb((150 * k).toInt(), 0, 0, 0), Col.argb(0, 0, 0, 0)))
        }
    }

    private fun drawTrails(g: Gfx, sim: Sim) {
        g.setAdditive(true)
        for (p in 0..1) {
            val v = vis[p]
            if (v.rx.isNaN() || (sim.phase == Sim.DEAD && sim.deadWho == p)) { v.tn = 0; continue }
            for (k in v.tx.size - 1 downTo 1) { v.tx[k] = v.tx[k - 1]; v.ty[k] = v.ty[k - 1] }
            v.tx[0] = v.rx + Phys.PW / 2; v.ty[0] = v.ry + Phys.PH * 0.55f
            if (v.tn < v.tx.size) v.tn++
            val speed = abs(sim.pvx[p]) + abs(sim.pvy[p])
            if (speed < 5f) continue
            val c = if (p == ION) Pal.ION_GLOW else Pal.SPORE_GLOW
            val k0 = ((speed - 5f) / 10f).coerceIn(0f, 1f)
            for (k in 1 until v.tn) {
                val f = 1f - k / v.tx.size.toFloat()
                val r = 0.32f * f
                g.fillOval(v.tx[k] - r, v.ty[k] - r, r * 2, r * 2, Fill.radial(v.tx[k], v.ty[k], r, Col.alpha(c, 0.35f * f * k0), Col.withA(c, 0)))
            }
        }
        g.setAdditive(false)
    }

    private fun ambientParticles(sim: Sim, time: Float, th: Theme) {
        val lv = sim.level
        if (particles.rnd() < 0.5f) {
            val x = particles.rnd() * Level.W; val y = particles.rnd() * Level.H
            if (!isSolidish(lv.tile(x.toInt(), y.toInt()))) when (lv.world) {
                0 -> particles.add(x, y, (particles.rnd() - 0.5f) * 0.3f, -0.25f, 3f, 0.05f, Col.alpha(Pal.ION_GLOW, 0.6f))
                1 -> particles.add(x, Level.H - 1f, (particles.rnd() - 0.5f) * 0.8f, -1.5f - particles.rnd() * 2f, 3f, 0.05f, Col.rgb(0xFF9A40))
                2 -> particles.add(x, y, 0f, 0.8f + particles.rnd(), 1.2f, 0.035f, Col.alpha(Col.rgb(0x7FFFF0), 0.8f))
                3 -> particles.add(x, y, (particles.rnd() - 0.5f) * 0.8f, (particles.rnd() - 0.5f) * 0.8f, 2.5f, 0.06f, Col.rgb(0xE8FF7A))
                else -> particles.add(x, y, 0f, -0.15f, 3f, 0.05f, Col.alpha(Col.rgb(0xB89CFF), 0.6f))
            }
        }
        // pool bubbles
        if (particles.rnd() < 0.5f) {
            val c = (particles.rnd() * lv.tiles.size).toInt().coerceIn(0, lv.tiles.size - 1)
            val t = lv.tiles[c]
            if (T.isPool(t)) {
                val col = when (t) { T.PLASMA -> Pal.PLASMA_TOP; T.GOO -> Pal.GOO_TOP; else -> Pal.VOID_TOP }
                particles.add(c % Level.W + particles.rnd(), c / Level.W + Phys.POOL_TOP + 0.1f, 0f, -0.6f - particles.rnd(), 0.8f, 0.05f, col)
            }
        }
        // fan wind
        lv.fans.forEachIndexed { i, f ->
            if (sim.active(f) && particles.rnd() < 0.6f) {
                particles.add(f.x + 0.15f + particles.rnd() * 0.7f, f.y + 0.6f, 0f, -5f - particles.rnd() * 3f, lv.fanReach[i] / 7f, 0.035f, Col.alpha(Col.WHITE, 0.6f))
            }
        }
        // player auras
        for (p in 0..1) {
            if (sim.phase == Sim.DEAD && sim.deadWho == p) continue
            if (particles.rnd() < 0.25f) {
                val c = if (p == ION) Pal.ION_GLOW else Pal.SPORE_GLOW
                particles.add(sim.px[p] + particles.rnd() * Phys.PW, sim.py[p] + 0.2f + particles.rnd() * 0.6f, (particles.rnd() - 0.5f) * 0.6f, -0.5f, 0.7f, 0.04f, c)
            }
        }
    }

    private fun drawDynamicTiles(g: Gfx, sim: Sim, time: Float) {
        val lv = sim.level
        for (cy in 0 until Level.H) for (cx in 0 until Level.W) {
            val t = lv.tiles[cy * Level.W + cx]
            val x = cx.toFloat(); val y = cy.toFloat()
            when (t) {
                T.FIELD_ION, T.FIELD_SPORE -> {
                    val c = if (t == T.FIELD_ION) Pal.ION else Pal.SPORE
                    g.fillRect(x, y, 1f, 1f, Fill.solid(Col.alpha(c, 0.16f + 0.05f * sin(time * 3 + cx + cy))))
                    for (k in 0 until 3) {
                        val lx = x + ((k * 0.33f + time * 0.4f + hash(cx, cy, k) * 0.3f) % 1f)
                        g.line(lx, y, lx, y + 1f, 0.03f, Col.alpha(c, 0.45f))
                    }
                    if (lv.tile(cx, cy - 1) != t) g.line(x, y + 0.02f, x + 1, y + 0.02f, 0.05f, Col.alpha(Col.lighten(c, 0.5f), 0.9f))
                    if (lv.tile(cx, cy + 1) != t) g.line(x, y + 0.98f, x + 1, y + 0.98f, 0.05f, Col.alpha(Col.lighten(c, 0.5f), 0.9f))
                    // emblem
                    if ((cx + cy) % 3 == 0) {
                        if (t == T.FIELD_ION) bolt(g, x + 0.5f, y + 0.5f, 0.22f, Col.alpha(Col.WHITE, 0.35f))
                        else leaf(g, x + 0.5f, y + 0.5f, 0.2f, Col.alpha(Col.WHITE, 0.35f))
                    }
                }
                T.CRUMBLE -> {
                    val k = sim.crumbleT[lv.crumbleIndex[cy * Level.W + cx]]
                    if (k < 0) {
                        if (k > -30) g.fillRoundRect(x + 0.05f, y + 0.05f, 0.9f, 0.9f, 0.1f, Fill.solid(Col.withA(0xB08860, (-k) * 4)))
                        g.strokeRoundRect(x + 0.08f, y + 0.08f, 0.84f, 0.84f, 0.1f, 0.025f, Col.alpha(Col.rgb(0xB08860), 0.25f))
                        continue
                    }
                    val sh = if (k > 0) (hash(cx, cy, sim.tick) - 0.5f) * 0.08f else 0f
                    g.fillRoundRect(x + 0.03f + sh, y + 0.03f, 0.94f, 0.94f, 0.12f, Fill.linear(x, y, Col.rgb(0xD8B078), x, y + 1, Col.rgb(0x8A6238)))
                    g.line(x + 0.2f + sh, y + 0.15f, x + 0.45f + sh, y + 0.5f, 0.04f, Col.rgb(0x5A3A1A))
                    g.line(x + 0.45f + sh, y + 0.5f, x + 0.35f + sh, y + 0.85f, 0.04f, Col.rgb(0x5A3A1A))
                    g.line(x + 0.45f + sh, y + 0.5f, x + 0.8f + sh, y + 0.6f, 0.04f, Col.rgb(0x5A3A1A))
                    g.fillRect(x + 0.03f + sh, y + 0.03f, 0.94f, 0.08f, Fill.solid(Col.alpha(Col.WHITE, 0.25f)))
                }
                T.CONV_L, T.CONV_R -> {
                    g.fillRoundRect(x, y, 1f, 1f, 0.12f, Fill.linear(x, y, Col.rgb(0x3A3A46), x, y + 1, Col.rgb(0x1A1A22)))
                    g.fillRect(x, y, 1f, 0.22f, Fill.solid(Col.rgb(0x22222A)))
                    val dir = if (t == T.CONV_R) 1f else -1f
                    val off = ((time * 3f * dir) % 1f + 1f) % 1f
                    for (k in -1..1) {
                        val ax = x + ((k * 0.5f + off * 0.5f) % 1f + 1f) % 1f
                        if (ax < x + 0.1f || ax > x + 0.9f) continue
                        xs[0] = ax - 0.06f * dir; ys[0] = y + 0.04f; xs[1] = ax + 0.06f * dir; ys[1] = y + 0.11f; xs[2] = ax - 0.06f * dir; ys[2] = y + 0.18f
                        g.strokePoly(xs, ys, 3, false, 0.04f, Pal.CHANNEL[1])
                    }
                    g.fillOval(x + 0.3f, y + 0.4f, 0.4f, 0.4f, Fill.solid(Col.rgb(0x55556A)))
                    g.fillOval(x + 0.42f, y + 0.52f, 0.16f, 0.16f, Fill.solid(Col.rgb(0x9090A8)))
                }
                T.HSPIKE -> if (sim.diff != Diff.NORMAL) for (k in 0 until 3) {
                    val sx = x + 0.05f + k * 0.3f
                    xs[0] = sx; ys[0] = y + 1f; xs[1] = sx + 0.15f; ys[1] = y + 0.5f; xs[2] = sx + 0.3f; ys[2] = y + 1f
                    g.fillPoly(xs, ys, 3, Fill.linear(sx, y + 0.5f, Col.rgb(0xFF9A9A), sx, y + 1f, Col.rgb(0x7A1A2A)))
                    g.line(sx + 0.15f, y + 0.52f, sx + 0.08f, y + 0.95f, 0.025f, Col.WHITE)
                }
                T.LOCK -> {
                    val open = (sim.locksOpen shr lv.lockGroup[cy * Level.W + cx]) and 1L != 0L
                    if (open) continue
                    g.fillRoundRect(x + 0.02f, y + 0.02f, 0.96f, 0.96f, 0.12f, Fill.linear(x, y, Col.rgb(0xFFD66A), x, y + 1, Col.rgb(0xB07A16)))
                    g.strokeRoundRect(x + 0.08f, y + 0.08f, 0.84f, 0.84f, 0.1f, 0.04f, Col.rgb(0x7A4E0A))
                    g.fillOval(x + 0.4f, y + 0.3f, 0.2f, 0.2f, Fill.solid(Col.rgb(0x3A2404)))
                    xs[0] = x + 0.44f; ys[0] = y + 0.42f; xs[1] = x + 0.56f; ys[1] = y + 0.42f; xs[2] = x + 0.6f; ys[2] = y + 0.72f; xs[3] = x + 0.4f; ys[3] = y + 0.72f
                    g.fillPoly(xs, ys, 4, Fill.solid(Col.rgb(0x3A2404)))
                }
            }
        }
    }

    /** Surface height offset of a liquid at x (several overlapping waves). */
    private fun wave(t: Int, x: Float, time: Float): Float = when (t) {
        T.GOO -> 0.03f * sin(x * 1.6f + time * 1.1f) + 0.014f * sin(x * 3.7f - time * 1.6f)
        T.PLASMA -> 0.028f * sin(x * 2.3f + time * 2.4f) + 0.016f * sin(x * 5.1f - time * 3.3f) + 0.008f * sin(x * 11f + time * 6f)
        else -> 0.02f * sin(x * 1.3f + time * 0.7f) + 0.01f * sin(x * 2.9f - time * 0.9f)
    }

    private fun drawPools(g: Gfx, sim: Sim, time: Float) {
        val lv = sim.level
        for (cy in 0 until Level.H) {
            var cx = 0
            while (cx < Level.W) {
                val t = lv.tiles[cy * Level.W + cx]
                if (!T.isPool(t)) { cx++; continue }
                var ex = cx
                while (ex + 1 < Level.W && lv.tiles[cy * Level.W + ex + 1] == t) ex++
                drawLiquid(g, sim, t, cx.toFloat(), ex + 1f, cy, time)
                cx = ex + 1
            }
        }
    }

    private fun drawLiquid(g: Gfx, sim: Sim, t: Int, x0: Float, x1: Float, cy: Int, time: Float) {
        val (top, mid, deep) = when (t) {
            T.PLASMA -> Triple(Pal.PLASMA_TOP, Pal.PLASMA, Pal.PLASMA_DEEP)
            T.GOO -> Triple(Pal.GOO_TOP, Pal.GOO, Pal.GOO_DEEP)
            else -> Triple(Pal.VOID_TOP, Pal.VOID, Pal.VOID_DEEP)
        }
        val base = cy + Phys.POOL_TOP - 0.03f
        val bottom = cy + 0.97f
        val w = x1 - x0
        // basin: dark stone walls with a wet rim
        g.fillRect(x0, cy + 0.25f, w, 0.75f, Fill.linear(x0, cy + 0.25f, Col.rgb(0x1A1A22), x0, cy + 1f, Col.rgb(0x0C0C12)))
        val n = (w * 12).toInt().coerceAtLeast(4)
        val sx = FloatArray(n + 3); val sy = FloatArray(n + 3)
        for (k in 0..n) { val x = x0 + w * k / n; sx[k] = x; sy[k] = base + wave(t, x, time) }
        // meniscus: liquid climbs a little at the walls
        sy[0] -= 0.035f; sy[n] -= 0.035f
        sx[n + 1] = x1; sy[n + 1] = bottom; sx[n + 2] = x0; sy[n + 2] = bottom
        // body: lighter near the surface, deep and dense below
        g.fillPoly(sx, sy, n + 3, Fill.linear(x0, base, Col.alpha(mid, 0.92f), x0, bottom, Col.alpha(deep, 0.98f)))
        // reflections of characters standing above
        g.save(); g.clipRect(x0, base - 0.05f, w, bottom - base + 0.05f)
        for (p in 0..1) {
            if (sim.phase == Sim.DEAD && sim.deadWho == p) continue
            val v = vis[p]
            if (v.rx.isNaN()) continue
            val fx = v.rx + Phys.PW / 2; val feet = v.ry + Phys.PH
            val hgt = base - feet
            if (fx < x0 - 0.4f || fx > x1 + 0.4f || hgt < -0.3f || hgt > 3.5f) continue
            g.save(); g.translate(0f, 2 * base); g.scale(1f, -1f)
            drawCharacter(g, p, fx, feet, 1f, 1f, sim.pface[p], 0f, 0f, time, p)
            g.restore()
        }
        g.restore()
        // liquid over the reflection (it fades with depth)
        g.fillPoly(sx, sy, n + 3, Fill.linear(x0, base, Col.alpha(mid, 0.45f), x0, bottom, Col.alpha(deep, 0.92f)))
        g.setAdditive(true)
        // caustics: wandering light bands under the surface
        val speed = if (t == T.GOO) 0.5f else 1f
        for (b in 0 until 4) {
            val m = (w * 6).toInt().coerceAtLeast(3)
            val cxs = FloatArray(m + 1); val cys = FloatArray(m + 1)
            for (k in 0..m) {
                val x = x0 + w * k / m
                cxs[k] = x
                cys[k] = base + 0.1f + b * 0.12f + 0.04f * sin(x * (3f + b) + time * speed * (1.3f + b * 0.4f)) + 0.02f * sin(x * 7.3f - time * speed * 2f)
            }
            g.strokePoly(cxs, cys, m + 1, false, 0.03f, Col.alpha(top, 0.16f - b * 0.03f))
        }
        when (t) {
            T.PLASMA -> {
                // electric arcs flickering inside
                val seed = (time * 9f).toInt()
                for (a in 0 until (w * 0.8f).toInt().coerceAtLeast(1)) {
                    if (hash(a, seed, cy) < 0.55f) continue
                    val ax = x0 + hash(a, seed, 3) * w
                    val m = 6
                    val axs = FloatArray(m); val ays = FloatArray(m)
                    for (k in 0 until m) { axs[k] = ax + (k - m / 2f) * 0.09f; ays[k] = base + 0.15f + (hash(a * 7 + k, seed, 5) - 0.5f) * 0.18f + k * 0.03f }
                    g.strokePoly(axs, ays, m, false, 0.02f, Col.argb(220, 210, 245, 255))
                }
            }
            T.GOO -> {
                // thick bubbles rising and popping
                for (bb in 0 until (w * 2).toInt()) {
                    val ph = (time * 0.35f + hash(bb, cy, 9)) % 1f
                    val bx = x0 + (bb + 0.5f) / (w * 2) * w + sin(time + bb) * 0.04f
                    val r = 0.035f + 0.05f * hash(bb, cy, 10)
                    val by = bottom - 0.08f - ph * (bottom - base - 0.08f)
                    g.strokeOval(bx - r, by - r, r * 2, r * 2, 0.02f, Col.alpha(top, 0.55f * (1f - ph)))
                    g.fillOval(bx - r * 0.4f, by - r * 0.6f, r * 0.5f, r * 0.4f, Fill.solid(Col.argb((160 * (1f - ph)).toInt(), 255, 255, 230)))
                    if (ph > 0.93f) g.strokeOval(bx - r * 2.5f, base - r, r * 5f, r * 2f, 0.02f, Col.alpha(top, 0.6f))
                }
            }
            else -> {
                // the void: slow swirl with violet sparks
                for (k in 0 until (w * 4).toInt()) {
                    val a = time * 0.6f + k * 1.7f
                    val px = x0 + w * hash(k, cy, 11) + cos(a) * 0.08f; val py = base + 0.1f + (bottom - base - 0.15f) * hash(k, cy, 12) + sin(a) * 0.05f
                    val tw = 0.5f + 0.5f * sin(time * 3f + k)
                    g.fillOval(px - 0.025f, py - 0.025f, 0.05f, 0.05f, Fill.solid(Col.argb((200 * tw).toInt(), 200, 150, 255)))
                }
            }
        }
        // glossy surface film with moving glints
        g.strokePoly(sx, sy, n + 1, false, 0.045f, Col.alpha(Col.lighten(top, 0.3f), 0.9f))
        for (k in 0 until (w * 1.5f).toInt().coerceAtLeast(1)) {
            val gx = x0 + ((time * (0.15f + 0.1f * hash(k, cy, 13)) + hash(k, cy, 14)) % 1f) * w
            val gy = base + wave(t, gx, time) + 0.02f
            g.line(gx - 0.12f, gy, gx + 0.12f, gy, 0.03f, Col.argb(180, 255, 255, 255))
        }
        // soft glow over the surface
        g.fillRect(x0, base - 0.6f, w, 0.65f, Fill.linear(x0, base - 0.6f, Col.withA(mid, 0), x0, base + 0.05f, Col.alpha(mid, 0.28f)))
        g.setAdditive(false)
    }

    private val objImg = HashMap<String, GImage>()
    private fun objTex(g: Gfx, name: String): GImage = objImg.getOrPut(name) { g.imageFromPixels(96, 96, TileBaker.objectPixels(name, 96)) }

    private fun chColor(ch: Int) = if (ch < 0) Col.WHITE else Pal.CHANNEL[ch % Pal.CHANNEL.size]

    private fun drawObjects(g: Gfx, sim: Sim, time: Float) {
        val lv = sim.level
        val tmp = FloatArray(4)
        // doors
        lv.doors.forEachIndexed { i, d ->
            val c = chColor(d.ch)
            // frame
            g.fillRect(d.x, d.y, d.w, d.h, Fill.solid(Col.alpha(c, 0.08f)))
            if (!sim.doorRect(i, tmp)) return@forEachIndexed
            val (x, y, w, h) = tmp
            g.save(); g.clipRect(x, y, w, h)
            var ty2 = d.y
            while (ty2 < d.y + d.h) { var tx3 = d.x; while (tx3 < d.x + d.w) { g.drawImage(objTex(g, "steel"), tx3, ty2, 1f, 1f); tx3 += 1f }; ty2 += 1f }
            g.restore()
            g.fillRect(x, y, w, h, Fill.linear(x, y, Col.argb(60, 255, 255, 255), x + w, y, Col.argb(120, 0, 0, 0)))
            // stripes
            g.save(); g.clipRect(x, y, w, h)
            var sx = d.x - 2f
            while (sx < d.x + d.w + 2f) {
                xs[0] = sx; ys[0] = d.y + d.h; xs[1] = sx + 0.25f; ys[1] = d.y + d.h; xs[2] = sx + 0.25f + d.h; ys[2] = d.y; xs[3] = sx + d.h; ys[3] = d.y
                if (d.w <= d.h) { g.fillRect(x, sx + d.h, w, 0.12f, Fill.solid(Col.alpha(Col.BLACK, 0.25f))); sx += 0.5f; continue }
                g.fillPoly(xs, ys, 4, Fill.solid(Col.alpha(Col.BLACK, 0.2f))); sx += 0.6f
            }
            g.restore()
            if (d.w <= d.h) {
                g.fillRect(x + w * 0.35f, y, w * 0.3f, h, Fill.solid(Col.alpha(c, 0.55f)))
                g.fillRect(x + w * 0.42f, y, w * 0.16f, h, Fill.solid(Col.alpha(Col.WHITE, 0.45f)))
                g.fillRect(x - 0.03f, y + h - 0.15f, w + 0.06f, 0.15f, Fill.solid(Col.rgb(0x2A2C36)))
            } else {
                g.fillRect(x, y + h * 0.35f, w, h * 0.3f, Fill.solid(Col.alpha(c, 0.55f)))
                g.fillRect(x, y - 0.02f, 0.15f, h + 0.04f, Fill.solid(Col.rgb(0x2A2C36)))
            }
            g.strokeRoundRect(x, y, w, h, 0.05f, 0.04f, Col.alpha(Col.BLACK, 0.5f))
            if (d.need > 1) g.text("×${d.need}", x + w / 2, y + 0.45f, 0.36f, Col.WHITE, 1, true)
        }
        // platforms
        lv.platforms.forEachIndexed { i, p ->
            val x = iplatX(sim, i); val y = iplatY(sim, i)
            val c = chColor(p.ch)
            // path hint
            if (p.ch >= 0 || true) {
                val x0 = p.x + p.w / 2; val y0 = p.y + p.h / 2
                g.line(x0, y0, x0 + p.dx, y0 + p.dy, 0.04f, Col.alpha(c, 0.18f))
            }
            g.fillRoundRect(x + 0.06f, y + 0.12f, p.w, p.h, 0.12f, Fill.solid(Col.alpha(Col.BLACK, 0.3f)))
            g.save(); g.clipRect(x, y, p.w, p.h)
            var tx2 = x
            while (tx2 < x + p.w) { g.drawImage(objTex(g, "plate"), tx2, y, 1f, p.h); tx2 += 1f }
            g.restore()
            g.fillRect(x, y, p.w, p.h, Fill.linear(x, y, Col.argb(60, 255, 255, 255), x, y + p.h, Col.argb(110, 0, 0, 0)))
            g.strokeRoundRect(x, y, p.w, p.h, 0.1f, 0.04f, Col.rgb(0x2A2E3A))
            g.fillRect(x + 0.1f, y + 0.05f, p.w - 0.2f, 0.04f, Fill.solid(Col.alpha(Col.WHITE, 0.45f)))
            for (k in 0..p.w.toInt()) g.fillOval(x + k * (p.w - 0.16f) / p.w.coerceAtLeast(1f) + 0.04f, y + p.h - 0.14f, 0.08f, 0.08f, Fill.solid(Col.rgb(0x2A2E3A)))
            val active = sim.active(p)
            for (k in 0 until p.w.toInt()) {
                val lx = x + k + 0.5f
                g.fillOval(lx - 0.09f, y + p.h * 0.5f - 0.05f, 0.18f, 0.18f, Fill.solid(if (active) c else Col.darken(c, 0.6f)))
            }
        }
        // boxes
        lv.boxes.forEachIndexed { i, b ->
            val x = lerpSnap(sim.prevBx[i], sim.bx[i]); val y = lerpSnap(sim.prevBy[i], sim.by[i])
            g.fillRoundRect(x + 0.08f, y + 0.12f, b.w, b.h, 0.08f, Fill.solid(Col.alpha(Col.BLACK, 0.35f)))
            if (b.heavy) {
                g.drawImage(objTex(g, "steel"), x, y, b.w, b.h)
                g.fillRect(x, y, b.w, b.h, Fill.linear(x, y, Col.argb(40, 255, 255, 255), x, y + b.h, Col.argb(70, 0, 0, 0)))
                g.strokeRoundRect(x + 0.03f, y + 0.03f, b.w - 0.06f, b.h - 0.06f, 0.06f, 0.07f, Col.rgb(0x22252F))
                g.strokeRoundRect(x + 0.06f, y + 0.06f, b.w - 0.12f, b.h - 0.12f, 0.06f, 0.06f, Col.rgb(0x22252F))
                for ((rx, ry) in listOf(0.16f to 0.16f, 0.8f to 0.16f, 0.16f to 0.8f, 0.8f to 0.8f)) g.fillOval(x + rx - 0.05f, y + ry - 0.05f, 0.1f, 0.1f, Fill.solid(Col.rgb(0xB0B8D0)))
                // two-person icon
                g.fillOval(x + 0.26f, y + 0.3f, 0.16f, 0.16f, Fill.solid(Pal.ION))
                g.fillOval(x + 0.56f, y + 0.3f, 0.16f, 0.16f, Fill.solid(Pal.SPORE))
                g.fillRoundRect(x + 0.22f, y + 0.48f, 0.24f, 0.22f, 0.08f, Fill.solid(Pal.ION))
                g.fillRoundRect(x + 0.52f, y + 0.48f, 0.24f, 0.22f, 0.08f, Fill.solid(Pal.SPORE))
            } else {
                g.drawImage(objTex(g, "wood"), x, y, b.w, b.h)
                // frame, diagonal brace and steel corner brackets
                g.strokeRoundRect(x + 0.05f, y + 0.05f, b.w - 0.1f, b.h - 0.1f, 0.04f, 0.09f, Col.rgb(0x4A2C12))
                g.line(x + 0.14f, y + b.h - 0.14f, x + b.w - 0.14f, y + 0.14f, 0.12f, Col.rgb(0x5A3618))
                g.line(x + 0.14f, y + b.h - 0.14f, x + b.w - 0.14f, y + 0.14f, 0.04f, Col.alpha(Col.rgb(0xD8A060), 0.6f))
                for ((cx2, cy2) in listOf(0f to 0f, b.w - 0.2f to 0f, 0f to b.h - 0.2f, b.w - 0.2f to b.h - 0.2f)) {
                    g.fillRoundRect(x + cx2, y + cy2, 0.2f, 0.2f, 0.04f, Fill.linear(x + cx2, y + cy2, Col.rgb(0xB0B4C0), x + cx2, y + cy2 + 0.2f, Col.rgb(0x50545E)))
                    g.fillOval(x + cx2 + 0.07f, y + cy2 + 0.07f, 0.06f, 0.06f, Fill.solid(Col.rgb(0x2A2A30)))
                }
                g.fillRect(x, y, b.w, b.h, Fill.linear(x, y, Col.argb(35, 255, 230, 200), x, y + b.h, Col.argb(60, 0, 0, 0)))
            }
        }
        // plates
        lv.plates.forEachIndexed { i, o ->
            val c = chColor(o.ch)
            val down = sim.plateDown[i]
            val h = if (down) 0.06f else 0.14f
            g.fillRoundRect(o.x + 0.05f, o.y + 0.92f, o.w - 0.1f, 0.08f, 0.03f, Fill.solid(Col.rgb(0x2A2A34)))
            g.fillRoundRect(o.x + 0.12f, o.y + 1f - 0.06f - h, o.w - 0.24f, h, 0.05f, Fill.linear(o.x, o.y + 0.8f, Col.lighten(c, 0.3f), o.x, o.y + 1f, Col.darken(c, 0.3f)))
            if (down) { g.setAdditive(true); g.fillOval(o.x - 0.2f, o.y + 0.5f, o.w + 0.4f, 0.8f, Fill.radial(o.x + o.w / 2, o.y + 0.9f, o.w * 0.7f, Col.alpha(c, 0.5f), Col.withA(c, 0))); g.setAdditive(false) }
        }
        // levers
        lv.levers.forEachIndexed { i, o ->
            val c = chColor(o.ch)
            val cx = o.x + 0.5f; val by = o.y + 1f
            val a = if (sim.leverOn[i]) 0.6f else -0.6f
            val ex = cx + sin(a) * 0.55f; val ey = by - 0.15f - cos(a) * 0.55f
            g.line(cx, by - 0.15f, ex, ey, 0.08f, Col.rgb(0xA0A0B0))
            g.fillOval(ex - 0.12f, ey - 0.12f, 0.24f, 0.24f, Fill.radial(ex - 0.04f, ey - 0.04f, 0.14f, Col.lighten(c, 0.5f), c))
            g.fillRoundRect(o.x + 0.2f, by - 0.22f, 0.6f, 0.22f, 0.1f, Fill.linear(o.x, by - 0.22f, Col.rgb(0x6A6A7A), o.x, by, Col.rgb(0x2E2E38)))
            g.fillOval(cx - 0.06f, by - 0.18f, 0.12f, 0.12f, Fill.solid(if (sim.leverOn[i]) c else Col.darken(c, 0.6f)))
        }
        // timed buttons
        lv.buttons.forEachIndexed { i, o ->
            val c = chColor(o.ch)
            val on = sim.buttonT[i] > 0
            val cx = o.x + 0.5f; val by = o.y + 1f
            g.fillRoundRect(o.x + 0.15f, by - 0.12f, 0.7f, 0.12f, 0.04f, Fill.solid(Col.rgb(0x2A2A34)))
            g.fillOval(cx - 0.25f, by - (if (on) 0.2f else 0.3f), 0.5f, 0.3f, Fill.radial(cx, by - 0.25f, 0.3f, Col.lighten(c, 0.4f), Col.darken(c, 0.3f)))
            if (on) {
                val frac = sim.buttonT[i] / (o.time * 60f)
                val n = 16
                for (k in 0..n) { val a = -PI.toFloat() / 2 + 2 * PI.toFloat() * frac * k / n; xs[k] = cx + cos(a) * 0.42f; ys[k] = by - 0.75f + sin(a) * 0.2f * 2 }
                g.strokePoly(xs, ys, n + 1, false, 0.06f, c)
            }
        }
        // fans
        lv.fans.forEachIndexed { i, f ->
            val c = chColor(f.ch)
            val on = sim.active(f)
            val x = f.x; val y = f.y + 0.6f
            g.fillRoundRect(x, y, 1f, 0.4f, 0.08f, Fill.linear(x, y, Col.rgb(0x707888), x, y + 0.4f, Col.rgb(0x30343E)))
            val sp = if (on) time * 14f else 0.3f
            for (k in 0 until 3) {
                val a = sp + k * 2.094f
                val bw = abs(cos(a)) * 0.42f
                g.fillOval(x + 0.5f - bw, y - 0.06f, bw * 2, 0.12f, Fill.solid(Col.rgb(0xC8D0E0)))
            }
            g.fillOval(x + 0.4f, y - 0.06f, 0.2f, 0.12f, Fill.solid(c))
            if (on) {
                g.setAdditive(true)
                val top = y - lv.fanReach[i]
                g.fillRect(x + 0.05f, top, 0.9f, y - top, Fill.linear(x, y, Col.alpha(Col.WHITE, 0.10f), x, top, Col.withA(Col.WHITE, 0)))
                g.setAdditive(false)
            }
        }
        // receivers
        lv.receivers.forEachIndexed { i, o ->
            val c = chColor(o.ch)
            val hit = sim.recvHit[i]
            g.fillRoundRect(o.x + 0.1f, o.y + 0.1f, 0.8f, 0.8f, 0.12f, Fill.linear(o.x, o.y, Col.rgb(0x5A6070), o.x, o.y + 1, Col.rgb(0x2A2E38)))
            val cx = o.x + 0.5f; val cy = o.y + 0.5f
            xs[0] = cx; ys[0] = cy - 0.28f; xs[1] = cx + 0.2f; ys[1] = cy; xs[2] = cx; ys[2] = cy + 0.28f; xs[3] = cx - 0.2f; ys[3] = cy
            g.fillPoly(xs, ys, 4, Fill.solid(if (hit) Col.lighten(c, 0.3f) else Col.darken(c, 0.55f)))
            if (hit) { g.setAdditive(true); g.fillOval(cx - 0.8f, cy - 0.8f, 1.6f, 1.6f, Fill.radial(cx, cy, 0.8f, Col.alpha(c, 0.6f), Col.withA(c, 0))); g.setAdditive(false) }
        }
        // laser emitters
        lv.lasers.forEach { o ->
            g.fillRoundRect(o.x + 0.04f, o.y + 0.04f, 0.92f, 0.92f, 0.14f, Fill.linear(o.x, o.y, Col.rgb(0x6A5060), o.x, o.y + 1, Col.rgb(0x30202A)))
            val lx = o.x + 0.5f + when (o.dir) { 0 -> 0.32f; 2 -> -0.32f; else -> 0f }
            val ly = o.y + 0.5f + when (o.dir) { 1 -> 0.32f; 3 -> -0.32f; else -> 0f }
            g.fillOval(lx - 0.14f, ly - 0.14f, 0.28f, 0.28f, Fill.radial(lx, ly, 0.14f, Col.WHITE, Pal.LASER))
            if (o.ch >= 0) g.fillOval(o.x + 0.38f, o.y + 0.38f, 0.24f, 0.24f, Fill.solid(chColor(o.ch)))
            if (o.blinkOn > 0f && sim.diff != Diff.NORMAL) {
                val w = sim.blinkWarn(o)
                g.strokeRoundRect(o.x + 0.08f, o.y + 0.08f, 0.84f, 0.84f, 0.12f, 0.06f, Col.alpha(Col.rgb(0xFFD23A), 0.35f + 0.65f * w * (0.5f + 0.5f * sin(time * 40f))))
            }
        }
        // teleports
        lv.teleports.forEach { o ->
            val c = Pal.CHANNEL[(o.pair + 4) % Pal.CHANNEL.size]
            val cx = o.x + 0.5f; val by = o.y + 1f
            g.fillOval(cx - 0.45f, by - 0.16f, 0.9f, 0.2f, Fill.solid(Col.rgb(0x2A2A36)))
            g.setAdditive(true)
            for (k in 0 until 3) {
                val ph = ((time * 0.8f + k / 3f) % 1f)
                val ry = by - 0.1f - ph * 1.1f
                val rw = 0.4f * (1 - ph * 0.5f)
                g.strokeOval(cx - rw, ry - 0.06f, rw * 2, 0.12f, 0.04f, Col.alpha(c, 1f - ph))
            }
            g.fillOval(cx - 0.4f, by - 1.2f, 0.8f, 1.2f, Fill.radial(cx, by - 0.3f, 0.7f, Col.alpha(c, 0.35f), Col.withA(c, 0)))
            g.setAdditive(false)
        }
    }

    private fun drawLasers(g: Gfx, sim: Sim, time: Float) {
        val lv = sim.level
        g.setAdditive(true)
        lv.lasers.forEachIndexed { i, o ->
            val len = sim.laserLen[i]
            if (len <= 0f) return@forEachIndexed
            val ddx = when (o.dir) { 0 -> 1f; 2 -> -1f; else -> 0f }
            val ddy = when (o.dir) { 1 -> 1f; 3 -> -1f; else -> 0f }
            val sx = o.x + 0.5f + ddx * 0.5f; val sy = o.y + 0.5f + ddy * 0.5f
            val ex = sx + ddx * len; val ey = sy + ddy * len
            val w = 0.22f + 0.05f * sin(time * 30f)
            g.line(sx, sy, ex, ey, w, Col.alpha(Pal.LASER, 0.35f))
            g.line(sx, sy, ex, ey, w * 0.45f, Col.alpha(Pal.LASER, 0.8f))
            g.line(sx, sy, ex, ey, w * 0.15f, Col.WHITE)
            g.fillOval(ex - 0.25f, ey - 0.25f, 0.5f, 0.5f, Fill.radial(ex, ey, 0.25f, Col.alpha(Col.WHITE, 0.9f), Col.withA(Pal.LASER, 0)))
            if (particles.rnd() < 0.3f) particles.add(ex, ey, (particles.rnd() - 0.5f) * 3f, (particles.rnd() - 0.5f) * 3f, 0.3f, 0.05f, Pal.LASER)
        }
        g.setAdditive(false)
    }

    /** Mines; lightsOnly draws just the blinking lamps (over the darkness). */
    private fun drawMines(g: Gfx, sim: Sim, time: Float, lightsOnly: Boolean) {
        sim.level.mines.forEachIndexed { i, m ->
            val t = sim.mineT[i]
            val cx = m.x + 0.5f; val by = m.y + 1f
            if (t < 0) {
                if (!lightsOnly) g.fillOval(cx - 0.55f, by - 0.12f, 1.1f, 0.2f, Fill.radial(cx, by - 0.02f, 0.55f, Col.argb(200, 20, 14, 10), Col.argb(0, 20, 14, 10)))
                return@forEachIndexed
            }
            val armed = t > 0
            val lamp = if (armed) ((t / 4) % 2 == 0) else (time * 1.5f + i) % 1f < 0.2f
            if (!lightsOnly) {
                if (armed) {
                    val k = 1f - t / Diff.mineFuse(sim.diff).toFloat()
                    val r = Diff.mineRadius(sim.diff)
                    g.strokeOval(cx - r, by - 0.15f - r, r * 2, r * 2, 0.05f, Col.alpha(Pal.LASER, 0.3f + 0.5f * k))
                    g.fillOval(cx - r, by - 0.15f - r, r * 2, r * 2, Fill.radial(cx, by - 0.15f, r, Col.argb((60 * k).toInt(), 255, 60, 40), Col.argb(0, 255, 60, 40)))
                }
                g.fillRoundRect(cx - 0.36f, by - 0.12f, 0.72f, 0.12f, 0.04f, Fill.solid(Col.rgb(0x2A2A30)))
                g.fillOval(cx - 0.3f, by - 0.32f, 0.6f, 0.4f, Fill.linear(cx, by - 0.32f, Col.rgb(0x6A6A78), cx, by, Col.rgb(0x26262E)))
                for (k in -1..1) g.line(cx + k * 0.2f, by - 0.2f, cx + k * 0.26f, by - 0.36f, 0.04f, Col.rgb(0x9A9AA8))
            }
            g.setAdditive(true)
            val lc = if (lamp) Col.rgb(0xFF3030) else Col.rgb(0x501010)
            g.fillOval(cx - 0.07f, by - 0.38f, 0.14f, 0.14f, Fill.solid(lc))
            if (lamp) g.fillOval(cx - 0.45f, by - 0.76f, 0.9f, 0.9f, Fill.radial(cx, by - 0.31f, 0.45f, Col.argb(150, 255, 40, 40), Col.argb(0, 255, 40, 40)))
            g.setAdditive(false)
        }
    }

    private fun drawDrones(g: Gfx, sim: Sim, time: Float) {
        if (!sim.dronesActive) return
        sim.level.drones.forEachIndexed { i, d ->
            // patrol route
            g.line(d.x, d.y, d.x + d.dx, d.y + d.dy, 0.05f, Col.argb(45, 255, 80, 80))
            val cx = sim.droneX(i, dt(sim)); val cy = sim.droneY(i, dt(sim))
            val r = Sim.DRONE_R
            g.setAdditive(true)
            g.fillOval(cx - 0.9f, cy - 0.9f, 1.8f, 1.8f, Fill.radial(cx, cy, 0.9f, Col.argb(110, 255, 60, 60), Col.argb(0, 255, 60, 60)))
            g.setAdditive(false)
            val n = 10
            val rot = time * 5f + i
            for (k in 0 until n) {
                val a = rot + k * 2f * PI.toFloat() / n
                val a1 = a - 0.22f; val a2 = a + 0.22f
                xs[k * 3] = cx + cos(a1) * r * 0.8f; ys[k * 3] = cy + sin(a1) * r * 0.8f
                xs[k * 3 + 1] = cx + cos(a) * r * 1.45f; ys[k * 3 + 1] = cy + sin(a) * r * 1.45f
                xs[k * 3 + 2] = cx + cos(a2) * r * 0.8f; ys[k * 3 + 2] = cy + sin(a2) * r * 0.8f
            }
            g.fillPoly(xs, ys, n * 3, Fill.solid(Col.rgb(0x5A1020)))
            g.fillOval(cx - r, cy - r, r * 2, r * 2, Fill.radial(cx - r * 0.3f, cy - r * 0.3f, r * 1.3f, Col.rgb(0xFF6A5A), Col.rgb(0x8A0A1A)))
            // eye tracks the nearest player
            var tx = sim.px[0] + Phys.PW / 2; var ty = sim.py[0] + Phys.PH / 2
            val ox = sim.px[1] + Phys.PW / 2; val oy = sim.py[1] + Phys.PH / 2
            if ((ox - cx) * (ox - cx) + (oy - cy) * (oy - cy) < (tx - cx) * (tx - cx) + (ty - cy) * (ty - cy)) { tx = ox; ty = oy }
            val dl = sqrt((tx - cx) * (tx - cx) + (ty - cy) * (ty - cy)).coerceAtLeast(0.01f)
            val ex = cx + (tx - cx) / dl * r * 0.3f; val ey = cy + (ty - cy) / dl * r * 0.3f
            g.fillOval(ex - r * 0.45f, ey - r * 0.38f, r * 0.9f, r * 0.76f, Fill.solid(Col.rgb(0xFFF2C0)))
            g.fillOval(ex - r * 0.18f + (tx - cx) / dl * r * 0.12f, ey - r * 0.22f, r * 0.36f, r * 0.44f, Fill.solid(Col.rgb(0x200008)))
        }
    }

    private fun drawExitsGlow(g: Gfx, sim: Sim, time: Float) {
        for (p in 0..1) {
            val e = sim.level.exits[p]
            val col = if (p == ION) Pal.ION else Pal.SPORE
            val inside = sim.inExit(p)
            val k = if (inside) 1f else 0.35f + 0.1f * sin(time * 2f + p)
            g.setAdditive(true)
            g.fillOval(e.x - 0.6f, e.y - 0.5f, 2.2f, 3f, Fill.radial(e.x + 0.5f, e.y + 1f, 1.4f, Col.alpha(col, 0.45f * k), Col.withA(col, 0)))
            g.setAdditive(false)
            // swirling portal inside the arch
            g.save(); g.clipRect(e.x + 0.06f, e.y + 0.03f, 0.88f, 1.96f)
            g.fillRoundRect(e.x + 0.05f, e.y + 0.02f, 0.9f, 1.98f, 0.45f, Fill.radial(e.x + 0.5f, e.y + 1.1f, 1.1f, Col.alpha(Col.lighten(col, 0.2f), 0.35f * k + 0.1f), Col.alpha(Col.darken(col, 0.85f), 0.2f)))
            g.setAdditive(true)
            for (r in 0 until 4) {
                val ph = time * (1.2f + 0.3f * r) * (if (p == ION) 1f else -1f) + r
                val rw = 0.18f + r * 0.08f; val rh = 0.5f + r * 0.18f
                val cy = e.y + 1.05f + sin(ph) * 0.1f
                g.strokeOval(e.x + 0.5f - rw + cos(ph) * 0.05f, cy - rh, rw * 2, rh * 2, 0.04f, Col.alpha(Col.lighten(col, 0.4f), (0.25f + 0.15f * r / 3f) * (0.5f + k)))
            }
            g.setAdditive(false)
            g.restore()
            if (p == ION) bolt(g, e.x + 0.5f, e.y + 0.6f, 0.3f, Col.alpha(Col.lighten(col, 0.5f), 0.6f + 0.4f * k))
            else leaf(g, e.x + 0.5f, e.y + 0.6f, 0.28f, Col.alpha(Col.lighten(col, 0.5f), 0.6f + 0.4f * k))
            if (inside && sim.exitT > 0) {
                val f = (sim.exitT / 40f).coerceIn(0f, 1f)
                g.fillRoundRect(e.x + 0.1f, e.y + 1.9f - f * 1.8f, 0.8f, f * 1.8f, 0.3f, Fill.solid(Col.alpha(col, 0.35f)))
            }
        }
    }

    private fun drawGems(g: Gfx, sim: Sim, time: Float) {
        sim.level.gems.forEachIndexed { i, o ->
            if ((sim.gems shr i) and 1L != 0L) return@forEachIndexed
            val c = if (o.element == ION) Pal.ION else Pal.SPORE
            val cx = o.x + 0.5f; val cy = o.y + 0.5f + 0.06f * sin(time * 2.5f + i)
            val sw = 0.26f * (0.35f + 0.65f * abs(cos(time * 1.6f + i)))
            g.setAdditive(true)
            g.fillOval(cx - 0.55f, cy - 0.55f, 1.1f, 1.1f, Fill.radial(cx, cy, 0.55f, Col.alpha(c, 0.5f), Col.withA(c, 0)))
            g.setAdditive(false)
            xs[0] = cx; ys[0] = cy - 0.32f; xs[1] = cx + sw; ys[1] = cy - 0.08f; xs[2] = cx; ys[2] = cy + 0.32f; xs[3] = cx - sw; ys[3] = cy - 0.08f
            g.fillPoly(xs, ys, 4, Fill.linear(cx - sw, cy - 0.3f, Col.lighten(c, 0.6f), cx + sw, cy + 0.3f, Col.darken(c, 0.35f)))
            g.strokePoly(xs, ys, 4, true, 0.035f, Col.lighten(c, 0.7f))
            if (((time * 2 + i) % 3f) < 0.15f) {
                val s = 0.2f
                g.line(cx + 0.12f - s, cy - 0.15f, cx + 0.12f + s, cy - 0.15f, 0.03f, Col.WHITE)
                g.line(cx + 0.12f, cy - 0.15f - s, cx + 0.12f, cy - 0.15f + s, 0.03f, Col.WHITE)
            }
        }
    }

    private fun drawKeys(g: Gfx, sim: Sim, time: Float) {
        sim.level.keys.forEachIndexed { i, o ->
            val st = sim.keyState[i]
            if (st == -2) return@forEachIndexed
            val (cx, cy) = if (st >= 0) (ipx(sim, st) + Phys.PW / 2) to (ipy(sim, st) - 0.35f + 0.05f * sin(time * 4)) else (o.x + 0.5f) to (o.y + 0.5f + 0.08f * sin(time * 2))
            g.setAdditive(true)
            g.fillOval(cx - 0.5f, cy - 0.5f, 1f, 1f, Fill.radial(cx, cy, 0.5f, Col.alpha(Pal.GOLD, 0.45f), Col.withA(Pal.GOLD, 0)))
            g.setAdditive(false)
            g.strokeOval(cx - 0.3f, cy - 0.14f, 0.26f, 0.26f, 0.07f, Pal.GOLD)
            g.line(cx - 0.04f, cy, cx + 0.3f, cy, 0.08f, Pal.GOLD)
            g.line(cx + 0.18f, cy, cx + 0.18f, cy + 0.12f, 0.07f, Pal.GOLD)
            g.line(cx + 0.28f, cy, cx + 0.28f, cy + 0.1f, 0.07f, Pal.GOLD)
        }
    }

    private fun drawTether(g: Gfx, sim: Sim, time: Float) {
        if (sim.level.tether <= 0f) return
        if (sim.phase == Sim.DEAD && sim.cause == Cause.TETHER) return
        val ax = ipx(sim, 0) + Phys.PW / 2; val ay = ipy(sim, 0) + Phys.PH * 0.5f
        val bx = ipx(sim, 1) + Phys.PW / 2; val by = ipy(sim, 1) + Phys.PH * 0.5f
        val k = sim.tetherTension()
        val sag = (1f - k) * 1.2f
        val c = if (k > 0.8f) Col.mix(Col.rgb(0xFFE070), Pal.LASER, (k - 0.8f) / 0.2f) else Col.mix(Pal.ION_GLOW, Pal.SPORE_GLOW, 0.5f)
        val n = 24
        for (i in 0..n) {
            val t = i / n.toFloat()
            val wob = if (k > 0.85f) sin(time * 40f + t * 20f) * 0.05f else sin(time * 3f + t * 6f) * 0.04f
            xs[i] = ax + (bx - ax) * t
            ys[i] = ay + (by - ay) * t + sag * 4 * t * (1 - t) + wob
        }
        g.setAdditive(true)
        g.strokePoly(xs, ys, n + 1, false, 0.16f, Col.alpha(c, 0.25f))
        g.strokePoly(xs, ys, n + 1, false, 0.05f, Col.alpha(c, 0.9f))
        g.setAdditive(false)
    }

    fun drawPlayers(g: Gfx, sim: Sim, time: Float, dt: Float) {
        for (p in 0..1) {
            val v = vis[p]
            val dead = sim.phase == Sim.DEAD && sim.deadWho == p
            if (dead) continue
            // generated in-between frame: interpolate between simulation steps
            v.rx = ipx(sim, p); v.ry = ipy(sim, p)
            val grounded = sim.pground[p] != 0
            if (grounded && !v.lastGround) v.squash = 0.28f
            v.lastGround = grounded
            v.squash *= 0.82f
            val stretch = if (!grounded) (-sim.pvy[p] / 40f).coerceIn(-0.12f, 0.15f) else 0f
            if (grounded && abs(sim.pvx[p]) > 0.5f) v.walk += dt * 14f else v.walk *= 0.8f
            val sx = 1f + v.squash - stretch * 0.6f
            val sy = 1f - v.squash + stretch
            drawCharacter(g, p, v.rx + Phys.PW / 2, v.ry + Phys.PH, sx, sy, sim.pface[p], sim.pvx[p], v.walk, time, p)
            if (sim.ppush[p]) {
                if (particles.rnd() < 0.3f) particles.add(v.rx + Phys.PW / 2 - sim.pface[p] * 0.3f, v.ry + Phys.PH, -sim.pface[p] * 0.5f, -0.4f, 0.4f, 0.05f, Col.alpha(Col.WHITE, 0.5f))
            }
        }
    }

    /** Draws a character with feet at (fx, fy). Public for menus. */
    fun drawCharacter(g: Gfx, who: Int, fx: Float, fy: Float, sx: Float, sy: Float, face: Int, vx: Float, walk: Float, time: Float, seed: Int, skinOverride: Int = -1) {
        val skin = (if (skinOverride >= 0) skinOverride else skins[who]).coerceIn(0, Skins.COUNT - 1)
        val w = Phys.PW * sx; val h = Phys.PH * sy
        val x = fx - w / 2; val y = fy - h
        val glow = if (who == ION) Pal.ION_GLOW else Pal.SPORE_GLOW
        val ink = if (who == ION) Col.rgb(0x0B1E3A) else Col.rgb(0x0E2A14)
        // aura
        g.setAdditive(true)
        g.fillOval(fx - 1.0f, fy - h / 2 - 1.0f, 2f, 2f, Fill.radial(fx, fy - h / 2, 1.0f, Col.alpha(glow, 0.3f), Col.withA(glow, 0)))
        g.setAdditive(false)
        val moving = abs(vx) > 0.5f
        val jumping = sy > 1.03f
        val lean = (vx / Phys.RUN) * 0.07f
        val breathe = if (moving) 0f else sin(time * 2.2f + seed) * 0.012f
        // feet / shoes
        val step = sin(walk) * 0.09f
        val lift = if (moving) abs(cos(walk)) * 0.04f else 0f
        for (s in -1..1 step 2) {
            val fxo = fx + s * w * 0.22f + s * step * (if (s < 0) 1f else -1f)
            val shoe = if (who == ION && skin == 2) Col.rgb(0x3A4458) else Col.darken(if (who == ION) Pal.ION_DARK else Pal.SPORE_DARK, 0.35f)
            g.fillOval(fxo - w * 0.17f, fy - 0.13f - (if (s < 0) lift else 0f), w * 0.34f, 0.15f, Fill.linear(fxo, fy - 0.13f, Col.lighten(shoe, 0.25f), fxo, fy, shoe))
            g.strokeOval(fxo - w * 0.17f, fy - 0.13f - (if (s < 0) lift else 0f), w * 0.34f, 0.15f, 0.02f, ink)
        }
        g.save()
        g.translate(fx, fy); g.rotate(lean); g.scale(1f, 1f + breathe); g.translate(-fx, -fy)
        // arms swing while walking (behind the body)
        drawArms(g, who, skin, fx, y, w, h, walk, moving, jumping, ink)
        when {
            who == ION && skin == 1 -> drawNova(g, x, y, w, h, fx, time, seed, ink)
            who == ION && skin == 2 -> drawVolt(g, x, y, w, h, fx, time, seed, ink)
            who == ION -> drawIon(g, x, y, w, h, fx, time, seed, ink)
            skin == 1 -> drawLiana(g, x, y, w, h, fx, time, seed, ink)
            skin == 2 -> drawJelly(g, x, y, w, h, fx, time, seed, ink)
            else -> drawSpore(g, x, y, w, h, fx, time, seed, ink)
        }
        // face
        val ey = when {
            who == ION && skin == 0 -> y + h * 0.45f
            who == ION && skin == 1 -> y + h * 0.52f
            who == ION -> y + h * 0.45f
            skin == 1 -> y + h * 0.6f
            skin == 2 -> y + h * 0.55f
            else -> y + h * 0.62f
        }
        val blink = ((time + seed * 1.7f) % 3.3f) < 0.12f
        if (who == ION && skin == 2) drawLedFace(g, fx + face * w * 0.06f, ey, w, h, blink, jumping, time)
        else {
            drawEyes(g, fx + face * w * 0.06f, ey, w, h, face, blink, if (who == ION) Col.rgb(0x2A8AE0) else Col.rgb(0x5A9A2A), jumping, ink)
            drawMouth(g, fx + face * w * 0.05f, ey + h * 0.17f, w, h, jumping, moving, ink)
        }
        g.restore()
    }

    private fun drawArms(g: Gfx, who: Int, skin: Int, fx: Float, y: Float, w: Float, h: Float, walk: Float, moving: Boolean, jumping: Boolean, ink: Int) {
        val c = when {
            who == ION && skin == 2 -> Col.rgb(0x7A98C8)
            who == ION && skin == 1 -> Col.rgb(0x8FE6FF)
            who == ION -> Pal.ION
            skin == 1 -> Col.rgb(0x6FCB4A)
            skin == 2 -> Col.rgb(0x8FE06A)
            else -> Col.rgb(0xD8E8B0)
        }
        val ay = y + h * (if (who == SPORE && skin == 0) 0.68f else 0.6f)
        for (s in -1..1 step 2) {
            val swing = if (jumping) -0.9f else if (moving) sin(walk + (if (s < 0) 0f else PI.toFloat())) * 0.6f else 0.12f
            g.save()
            g.translate(fx + s * w * 0.5f, ay)
            g.rotate(-s * (0.45f + swing * 0.5f) - (if (jumping) s * 0.9f else 0f))
            g.fillRoundRect(-w * 0.07f, -h * 0.02f, w * 0.14f, h * 0.24f, w * 0.07f, Fill.linear(0f, 0f, Col.lighten(c, 0.2f), 0f, h * 0.24f, Col.darken(c, 0.25f)))
            g.strokeRoundRect(-w * 0.07f, -h * 0.02f, w * 0.14f, h * 0.24f, w * 0.07f, 0.02f, ink)
            g.restore()
        }
    }

    private fun drawEyes(g: Gfx, cx: Float, ey: Float, w: Float, h: Float, face: Int, blink: Boolean, iris: Int, surprised: Boolean, ink: Int) {
        val ew = w * 0.23f; val eh = h * (if (surprised) 0.22f else 0.19f)
        for (s in -1..1 step 2) {
            val ex = cx + s * w * 0.165f
            if (blink) {
                val n = 6
                for (k in 0..n) { val t = k / n.toFloat(); xs[k] = ex - ew / 2 + ew * t; ys[k] = ey + sin(t * PI.toFloat()) * eh * 0.18f }
                g.strokePoly(xs, ys, n + 1, false, 0.03f, ink)
                continue
            }
            // sclera with a soft shadow under the upper lid
            g.fillOval(ex - ew / 2, ey - eh / 2, ew, eh, Fill.linear(ex, ey - eh / 2, Col.rgb(0xDDE6F0), ex, ey + eh / 2, Col.WHITE))
            g.fillOval(ex - ew / 2, ey - eh / 2, ew, eh * 0.45f, Fill.linear(ex, ey - eh / 2, Col.argb(90, 40, 50, 80), ex, ey - eh * 0.05f, Col.argb(0, 40, 50, 80)))
            // iris and pupil follow the facing direction
            val ix = ex + face * ew * 0.14f; val iy = ey + eh * 0.06f
            val ir = ew * 0.34f
            g.fillOval(ix - ir, iy - ir, ir * 2, ir * 2, Fill.radial(ix, iy - ir * 0.3f, ir * 1.1f, Col.lighten(iris, 0.45f), Col.darken(iris, 0.35f)))
            g.strokeOval(ix - ir, iy - ir, ir * 2, ir * 2, 0.012f, Col.darken(iris, 0.6f))
            val pr = ir * (if (surprised) 0.4f else 0.52f)
            g.fillOval(ix - pr, iy - pr, pr * 2, pr * 2, Fill.solid(Col.rgb(0x05080F)))
            // two catch-lights
            g.fillOval(ix - ir * 0.55f, iy - ir * 0.65f, ir * 0.55f, ir * 0.5f, Fill.solid(Col.WHITE))
            g.fillOval(ix + ir * 0.25f, iy + ir * 0.2f, ir * 0.25f, ir * 0.22f, Fill.solid(Col.argb(220, 255, 255, 255)))
            g.strokeOval(ex - ew / 2, ey - eh / 2, ew, eh, 0.022f, ink)
        }
    }

    private fun drawMouth(g: Gfx, cx: Float, my: Float, w: Float, h: Float, open: Boolean, moving: Boolean, ink: Int) {
        if (open) {
            val mw = w * 0.12f; val mh = h * 0.08f
            g.fillOval(cx - mw / 2, my - mh / 2, mw, mh, Fill.solid(Col.rgb(0x3A0A14)))
            g.fillOval(cx - mw * 0.3f, my, mw * 0.6f, mh * 0.45f, Fill.solid(Col.rgb(0xE0607A)))
            g.strokeOval(cx - mw / 2, my - mh / 2, mw, mh, 0.018f, ink)
        } else {
            val mw = w * (if (moving) 0.2f else 0.16f)
            val n = 6
            for (k in 0..n) { val t = k / n.toFloat(); xs[k] = cx - mw / 2 + mw * t; ys[k] = my + sin(t * PI.toFloat()) * h * 0.035f }
            g.strokePoly(xs, ys, n + 1, false, 0.022f, ink)
        }
    }

    private fun drawLedFace(g: Gfx, cx: Float, ey: Float, w: Float, h: Float, blink: Boolean, surprised: Boolean, time: Float) {
        for (s in -1..1 step 2) {
            val ex = cx + s * w * 0.16f
            val eh = if (blink) h * 0.02f else if (surprised) h * 0.13f else h * 0.1f
            g.setAdditive(true)
            g.fillOval(ex - w * 0.15f, ey - h * 0.12f, w * 0.3f, h * 0.24f, Fill.radial(ex, ey, w * 0.15f, Col.argb(130, 120, 240, 255), Col.argb(0, 120, 240, 255)))
            g.setAdditive(false)
            g.fillRoundRect(ex - w * 0.065f, ey - eh / 2, w * 0.13f, eh, w * 0.04f, Fill.linear(ex, ey - eh / 2, Col.WHITE, ex, ey + eh / 2, Col.rgb(0x8FEFFF)))
        }
        // LED mouth: a little equaliser
        for (k in 0 until 5) {
            val bh = h * (0.015f + 0.025f * abs(sin(time * 7f + k * 1.3f)))
            g.fillRect(cx - w * 0.12f + k * w * 0.06f, ey + h * 0.15f - bh / 2, w * 0.035f, bh, Fill.solid(Col.rgb(0x8FEFFF)))
        }
    }

    private fun drawIon(g: Gfx, x: Float, y: Float, w: Float, h: Float, fx: Float, time: Float, seed: Int, ink: Int) {
        val by = y + h * 0.14f; val bh = h * 0.84f; val r = w * 0.46f
        g.fillRoundRect(x, by, w, bh, r, Fill.radial(x + w * 0.3f, y + h * 0.35f, h * 0.95f, Col.rgb(0xB8F4FF), Col.rgb(0x0E4FA8)))
        // energy currents flowing inside
        g.save(); g.clipRect(x + w * 0.1f, by + bh * 0.12f, w * 0.8f, bh * 0.78f)
        g.setAdditive(true)
        for (k in 0 until 3) {
            val n = 10
            for (i in 0..n) {
                val t = i / n.toFloat()
                xs[i] = x + w * t
                ys[i] = by + bh * (0.35f + k * 0.18f) + sin(t * 9f + time * (3f + k) + seed) * bh * 0.06f
            }
            g.strokePoly(xs, ys, n + 1, false, 0.025f, Col.argb(110, 200, 250, 255))
        }
        g.fillOval(fx - w * 0.22f, y + h * 0.52f, w * 0.44f, w * 0.44f, Fill.radial(fx, y + h * 0.52f + w * 0.22f, w * 0.22f, Col.argb(220, 255, 255, 255), Col.argb(0, 120, 220, 255)))
        g.setAdditive(false)
        g.restore()
        // rim light and outline
        g.fillOval(x + w * 0.12f, by + bh * 0.05f, w * 0.45f, bh * 0.22f, Fill.linear(x, by, Col.argb(150, 255, 255, 255), x, by + bh * 0.22f, Col.argb(0, 255, 255, 255)))
        g.strokeRoundRect(x, by, w, bh, r, 0.035f, ink)
        // lightning crest
        val fl = 0.03f * sin(time * 25f + seed)
        xs[0] = fx - w * 0.3f; ys[0] = y + h * 0.2f
        xs[1] = fx - w * 0.13f; ys[1] = y - h * 0.12f + fl
        xs[2] = fx - w * 0.02f; ys[2] = y + h * 0.09f
        xs[3] = fx + w * 0.14f; ys[3] = y - h * 0.22f - fl
        xs[4] = fx + w * 0.22f; ys[4] = y + h * 0.07f
        xs[5] = fx + w * 0.37f; ys[5] = y - h * 0.05f + fl
        xs[6] = fx + w * 0.34f; ys[6] = y + h * 0.21f
        g.fillPoly(xs, ys, 7, Fill.linear(fx, y - h * 0.22f, Col.rgb(0xFFFFD8), fx, y + h * 0.2f, Col.rgb(0xF0B820)))
        g.strokePoly(xs, ys, 7, true, 0.028f, Col.rgb(0x6A4A08))
        // occasional sparks off the crest
        if ((time * 3f + seed) % 1f < 0.18f) {
            g.setAdditive(true)
            g.line(fx + w * 0.14f, y - h * 0.22f, fx + w * 0.3f, y - h * 0.36f, 0.02f, Col.argb(230, 255, 250, 180))
            g.line(fx + w * 0.3f, y - h * 0.36f, fx + w * 0.24f, y - h * 0.44f, 0.018f, Col.argb(200, 255, 250, 180))
            g.setAdditive(false)
        }
    }

    private fun drawSpore(g: Gfx, x: Float, y: Float, w: Float, h: Float, fx: Float, time: Float, seed: Int, ink: Int) {
        // stem body with fibres
        val sx0 = x + w * 0.08f; val sy0 = y + h * 0.36f; val sw = w * 0.84f; val sh = h * 0.62f
        g.fillRoundRect(sx0, sy0, sw, sh, w * 0.36f, Fill.radial(x + w * 0.35f, y + h * 0.55f, h * 0.8f, Col.rgb(0xF4FAD8), Col.rgb(0x8AA868)))
        g.save(); g.clipRect(sx0 + sw * 0.1f, sy0, sw * 0.8f, sh * 0.95f)
        for (k in 0 until 6) { val lx = sx0 + sw * (0.15f + k * 0.14f); g.line(lx, sy0 + sh * 0.25f, lx + (k - 2.5f) * 0.01f, sy0 + sh * 0.92f, 0.012f, Col.argb(45, 60, 80, 30)) }
        g.restore()
        g.strokeRoundRect(sx0, sy0, sw, sh, w * 0.36f, 0.032f, ink)
        // gills under the cap
        val capY = y + h * 0.02f; val capH = h * 0.5f
        g.fillOval(x - w * 0.05f, capY + capH * 0.62f, w * 1.1f, capH * 0.3f, Fill.solid(Col.rgb(0x4A6A40)))
        for (k in 0 until 9) {
            val gx = x + w * (0.02f + k * 0.12f)
            g.line(gx, capY + capH * 0.7f, gx + (k - 4) * 0.008f, capY + capH * 0.86f, 0.012f, Col.argb(160, 30, 50, 28))
        }
        // cap
        g.fillOval(x - w * 0.14f, capY, w * 1.28f, capH * 0.82f, Fill.radial(x + w * 0.3f, capY + capH * 0.2f, w * 1.0f, Col.rgb(0x3AB89A), Col.rgb(0x0C4A3A)))
        g.fillOval(x + w * 0.05f, capY + capH * 0.06f, w * 0.55f, capH * 0.2f, Fill.linear(x, capY, Col.argb(110, 255, 255, 255), x, capY + capH * 0.26f, Col.argb(0, 255, 255, 255)))
        g.strokeOval(x - w * 0.14f, capY, w * 1.28f, capH * 0.82f, 0.034f, ink)
        // glowing spots with halos and a hard core
        val spots = arrayOf(floatArrayOf(0.12f, 0.3f, 0.1f), floatArrayOf(0.45f, 0.15f, 0.12f), floatArrayOf(0.78f, 0.3f, 0.09f), floatArrayOf(0.3f, 0.5f, 0.07f), floatArrayOf(0.64f, 0.52f, 0.07f))
        for ((i, sp) in spots.withIndex()) {
            val px = x + w * sp[0]; val py = capY + capH * sp[1]; val pr = w * sp[2] * (1f + 0.08f * sin(time * 3f + i + seed))
            g.setAdditive(true)
            g.fillOval(px - pr * 2.4f, py - pr * 2.4f, pr * 4.8f, pr * 4.8f, Fill.radial(px, py, pr * 2.4f, Col.argb(120, 220, 255, 140), Col.argb(0, 220, 255, 140)))
            g.setAdditive(false)
            g.fillOval(px - pr, py - pr * 0.8f, pr * 2, pr * 1.6f, Fill.radial(px - pr * 0.3f, py - pr * 0.3f, pr * 1.2f, Col.rgb(0xFAFFD0), Col.rgb(0xB8E860)))
        }
    }

    private fun drawNova(g: Gfx, x: Float, y: Float, w: Float, h: Float, fx: Float, time: Float, seed: Int, ink: Int) {
        val cy = y + h * 0.58f
        val n = 6
        val px = FloatArray(n); val py = FloatArray(n)
        for (i in 0 until n) {
            val a = -PI.toFloat() / 2 + i * 2 * PI.toFloat() / n
            px[i] = fx + cos(a) * w * 0.56f; py[i] = cy + sin(a) * h * 0.47f
        }
        // facets lit by an upper-left light
        val ccx = fx - w * 0.06f; val ccy = cy - h * 0.06f
        for (i in 0 until n) {
            val j = (i + 1) % n
            val mx = (px[i] + px[j]) / 2 - fx; val my = (py[i] + py[j]) / 2 - cy
            val lit = ((-mx * 0.6f - my * 0.8f) / (w * 0.5f)).coerceIn(-1f, 1f)
            val c = Col.mix(Col.rgb(0x1A5AA8), Col.rgb(0xD8FAFF), 0.45f + 0.45f * lit)
            xs[0] = ccx; ys[0] = ccy; xs[1] = px[i]; ys[1] = py[i]; xs[2] = px[j]; ys[2] = py[j]
            g.fillPoly(xs, ys, 3, Fill.linear(ccx, ccy, Col.lighten(c, 0.15f), px[i], py[i], c))
            g.line(ccx, ccy, px[i], py[i], 0.015f, Col.argb(120, 255, 255, 255))
        }
        g.strokePoly(px, py, n, true, 0.034f, ink)
        g.strokePoly(px, py, n, true, 0.012f, Col.argb(200, 200, 245, 255))
        // inner sparkle
        g.setAdditive(true)
        val tw = 0.6f + 0.4f * sin(time * 4f + seed)
        g.fillOval(ccx - w * 0.2f, ccy - w * 0.2f, w * 0.4f, w * 0.4f, Fill.radial(ccx, ccy, w * 0.2f, Col.argb((200 * tw).toInt(), 255, 255, 255), Col.argb(0, 150, 230, 255)))
        // orbiting star
        val a = time * 2.5f + seed
        val ox = fx + cos(a) * w * 0.78f; val oy = y - h * 0.05f + sin(a) * h * 0.12f
        for (k in 0 until 8) {
            val aa = -PI.toFloat() / 2 + k * PI.toFloat() / 4
            val rr = if (k % 2 == 0) w * 0.17f else w * 0.06f
            xs[k] = ox + cos(aa) * rr; ys[k] = oy + sin(aa) * rr
        }
        g.fillPoly(xs, ys, 8, Fill.radial(ox, oy, w * 0.17f, Col.WHITE, Col.rgb(0xFFE070)))
        g.fillOval(ox - w * 0.3f, oy - w * 0.3f, w * 0.6f, w * 0.6f, Fill.radial(ox, oy, w * 0.3f, Col.argb(130, 255, 240, 150), Col.argb(0, 255, 240, 150)))
        g.setAdditive(false)
    }

    private fun drawVolt(g: Gfx, x: Float, y: Float, w: Float, h: Float, fx: Float, time: Float, seed: Int, ink: Int) {
        val by = y + h * 0.22f; val bh = h * 0.76f
        // antenna with a blinking bulb
        g.line(fx, by, fx + w * 0.08f, y - h * 0.06f, 0.035f, Col.rgb(0x8A98B8))
        g.line(fx, by, fx + w * 0.08f, y - h * 0.06f, 0.012f, Col.rgb(0xD8E0F0))
        val glowA = 0.55f + 0.45f * sin(time * 9f + seed)
        g.setAdditive(true)
        g.fillOval(fx + w * 0.08f - w * 0.32f, y - h * 0.06f - w * 0.32f, w * 0.64f, w * 0.64f, Fill.radial(fx + w * 0.08f, y - h * 0.06f, w * 0.32f, Col.argb((190 * glowA).toInt(), 255, 220, 80), Col.argb(0, 255, 220, 80)))
        g.setAdditive(false)
        g.fillOval(fx + w * 0.08f - w * 0.1f, y - h * 0.06f - w * 0.1f, w * 0.2f, w * 0.2f, Fill.radial(fx + w * 0.05f, y - h * 0.09f, w * 0.12f, Col.WHITE, Col.rgb(0xF0B020)))
        // brushed metal shell
        g.fillRoundRect(x + w * 0.02f, by, w * 0.96f, bh, w * 0.2f, Fill.linear(x, by, Col.rgb(0xD8E8FF), x, by + bh, Col.rgb(0x2A4C8A)))
        g.fillRoundRect(x + w * 0.02f, by, w * 0.96f, bh, w * 0.2f, Fill.linear(x, by, Col.argb(70, 255, 255, 255), x + w, by, Col.argb(0, 0, 0, 0)))
        // panel seam and screws
        g.line(x + w * 0.06f, by + bh * 0.58f, x + w * 0.94f, by + bh * 0.58f, 0.015f, Col.argb(150, 20, 40, 80))
        for ((sxp, syp) in listOf(0.12f to 0.08f, 0.88f to 0.08f, 0.12f to 0.9f, 0.88f to 0.9f)) {
            val cx = x + w * sxp; val cy = by + bh * syp
            g.fillOval(cx - w * 0.035f, cy - w * 0.035f, w * 0.07f, w * 0.07f, Fill.radial(cx - w * 0.01f, cy - w * 0.01f, w * 0.04f, Col.rgb(0xE8F0FF), Col.rgb(0x5A6A88)))
            g.line(cx - w * 0.02f, cy, cx + w * 0.02f, cy, 0.008f, Col.rgb(0x30405A))
        }
        // glass visor with a reflection streak
        g.fillRoundRect(x + w * 0.11f, by + bh * 0.09f, w * 0.78f, bh * 0.34f, w * 0.12f, Fill.linear(x, by, Col.rgb(0x18284A), x, by + bh * 0.43f, Col.rgb(0x050A18)))
        g.save(); g.clipRect(x + w * 0.11f, by + bh * 0.09f, w * 0.78f, bh * 0.34f)
        xs[0] = x + w * 0.25f; ys[0] = by + bh * 0.09f; xs[1] = x + w * 0.42f; ys[1] = by + bh * 0.09f; xs[2] = x + w * 0.3f; ys[2] = by + bh * 0.43f; xs[3] = x + w * 0.13f; ys[3] = by + bh * 0.43f
        g.fillPoly(xs, ys, 4, Fill.solid(Col.argb(45, 255, 255, 255)))
        g.restore()
        g.strokeRoundRect(x + w * 0.11f, by + bh * 0.09f, w * 0.78f, bh * 0.34f, w * 0.12f, 0.018f, Col.rgb(0x8FA8D8))
        // chest display
        g.fillRoundRect(fx - w * 0.16f, by + bh * 0.64f, w * 0.32f, bh * 0.16f, w * 0.04f, Fill.solid(Col.rgb(0x0A1426)))
        for (k in 0 until 4) {
            val bhh = bh * 0.12f * (0.3f + 0.7f * abs(sin(time * 5f + k * 1.1f + seed)))
            g.fillRect(fx - w * 0.13f + k * w * 0.07f, by + bh * 0.78f - bhh, w * 0.045f, bhh, Fill.solid(Col.rgb(0x6FFFD0)))
        }
        g.strokeRoundRect(x + w * 0.02f, by, w * 0.96f, bh, w * 0.2f, 0.034f, ink)
    }

    private fun drawLiana(g: Gfx, x: Float, y: Float, w: Float, h: Float, fx: Float, time: Float, seed: Int, ink: Int) {
        // two veined leaves swaying on top
        for (s in -1..1 step 2) {
            g.save()
            g.translate(fx + s * w * 0.1f, y + h * 0.33f)
            g.rotate(s * (0.55f + 0.15f * sin(time * 3f + seed + s)))
            leafDetailed(g, 0f, -h * 0.22f, h * 0.22f, ink)
            g.restore()
        }
        g.line(fx, y + h * 0.37f, fx, y + h * 0.13f, 0.04f, Col.rgb(0x2E7A2E))
        // round body with veins
        val by = y + h * 0.3f
        g.fillOval(x, by, w, h * 0.7f, Fill.radial(x + w * 0.32f, y + h * 0.48f, h * 0.75f, Col.rgb(0xCFF8A0), Col.rgb(0x2E8A3E)))
        g.save(); g.clipRect(x + w * 0.1f, by + h * 0.05f, w * 0.8f, h * 0.6f)
        for (k in 0 until 4) {
            val n = 6
            for (i in 0..n) { val t = i / n.toFloat(); xs[i] = x + w * (0.15f + k * 0.22f) + sin(t * 4f + k) * w * 0.03f; ys[i] = by + h * 0.08f + t * h * 0.55f }
            g.strokePoly(xs, ys, n + 1, false, 0.012f, Col.argb(60, 20, 80, 20))
        }
        g.restore()
        g.fillOval(x + w * 0.12f, by + h * 0.05f, w * 0.4f, h * 0.15f, Fill.linear(x, by, Col.argb(110, 255, 255, 255), x, by + h * 0.2f, Col.argb(0, 255, 255, 255)))
        g.strokeOval(x, by, w, h * 0.7f, 0.034f, ink)
        // flower: layered petals and a textured centre
        val bx = x + w * 0.84f; val bby = y + h * 0.42f
        for (k in 0 until 6) {
            val a = k * PI.toFloat() / 3 + time * 0.4f
            val pxp = bx + cos(a) * w * 0.085f; val pyp = bby + sin(a) * w * 0.085f
            g.fillOval(pxp - w * 0.065f, pyp - w * 0.065f, w * 0.13f, w * 0.13f, Fill.radial(pxp, pyp, w * 0.065f, Col.rgb(0xFFD8F0), Col.rgb(0xE868B0)))
        }
        g.fillOval(bx - w * 0.055f, bby - w * 0.055f, w * 0.11f, w * 0.11f, Fill.radial(bx - w * 0.02f, bby - w * 0.02f, w * 0.07f, Col.rgb(0xFFF0A0), Col.rgb(0xD89A20)))
    }

    private fun leafDetailed(g: Gfx, cx: Float, cy: Float, s: Float, ink: Int) {
        val n = 10
        for (i in 0..n) { val t = i / n.toFloat(); xs[i] = cx + sin(t * PI.toFloat()) * 0.55f * s; ys[i] = cy + s - 2 * s * t }
        for (i in 0..n) { val t = i / n.toFloat(); xs[n + 1 + i] = cx - sin((1 - t) * PI.toFloat()) * 0.55f * s; ys[n + 1 + i] = cy - s + 2 * s * t }
        g.fillPoly(xs, ys, 2 * n + 2, Fill.linear(cx - s * 0.5f, cy, Col.rgb(0x8FE060), cx + s * 0.5f, cy, Col.rgb(0x2E8A2E)))
        g.strokePoly(xs, ys, 2 * n + 2, true, 0.022f, ink)
        g.line(cx, cy + s * 0.9f, cx, cy - s * 0.85f, s * 0.07f, Col.argb(170, 30, 90, 30))
        for (k in 0 until 3) {
            val vy = cy + s * (0.5f - k * 0.45f)
            g.line(cx, vy, cx + s * 0.32f, vy - s * 0.22f, s * 0.04f, Col.argb(140, 30, 90, 30))
            g.line(cx, vy, cx - s * 0.32f, vy - s * 0.22f, s * 0.04f, Col.argb(140, 30, 90, 30))
        }
    }

    private fun drawJelly(g: Gfx, x: Float, y: Float, w: Float, h: Float, fx: Float, time: Float, seed: Int, ink: Int) {
        val wob = sin(time * 6f + seed) * 0.05f
        val jw = w * (1.04f + wob); val jh = h * (0.82f - wob)
        val jx = fx - jw / 2; val jy = y + h - jh
        // translucent body: lighter rim, denser core
        g.fillRoundRect(jx, jy, jw, jh, jw * 0.3f, Fill.linear(jx, jy, Col.argb(215, 200, 255, 150), jx, jy + jh, Col.argb(235, 50, 150, 40)))
        g.fillRoundRect(jx + jw * 0.18f, jy + jh * 0.25f, jw * 0.64f, jh * 0.6f, jw * 0.25f, Fill.radial(fx, jy + jh * 0.6f, jw * 0.45f, Col.argb(120, 40, 120, 30), Col.argb(0, 40, 120, 30)))
        // bubbles of different sizes drifting up
        for (k in 0 until 5) {
            val bx = jx + jw * (0.18f + 0.16f * k)
            val ph = (time * (0.3f + 0.08f * k) + k * 0.31f + seed * 0.1f) % 1f
            val bby = jy + jh * (0.88f - ph * 0.65f)
            val r = jw * (0.03f + 0.025f * (k % 3))
            g.strokeOval(bx - r, bby - r, r * 2, r * 2, 0.014f, Col.argb(190, 240, 255, 220))
            g.fillOval(bx - r * 0.45f, bby - r * 0.55f, r * 0.5f, r * 0.4f, Fill.solid(Col.argb(200, 255, 255, 255)))
        }
        // big specular streak and a small one
        g.fillRoundRect(jx + jw * 0.13f, jy + jh * 0.07f, jw * 0.34f, jh * 0.09f, jh * 0.045f, Fill.linear(jx, jy, Col.argb(200, 255, 255, 255), jx + jw * 0.47f, jy, Col.argb(40, 255, 255, 255)))
        g.fillOval(jx + jw * 0.78f, jy + jh * 0.1f, jw * 0.08f, jh * 0.07f, Fill.solid(Col.argb(170, 255, 255, 255)))
        g.strokeRoundRect(jx, jy, jw, jh, jw * 0.3f, 0.032f, ink)
        // a drip slowly sliding off the bottom edge
        val dph = (time * 0.5f + seed * 0.3f) % 1f
        val dx = jx + jw * 0.72f; val dy = jy + jh - 0.01f + dph * 0.06f
        g.fillOval(dx - jw * 0.05f, dy, jw * 0.1f, jw * (0.08f + dph * 0.06f), Fill.linear(dx, dy, Col.argb(220, 150, 230, 100), dx, dy + jw * 0.14f, Col.argb(230, 60, 160, 40)))
    }

    fun bolt(g: Gfx, cx: Float, cy: Float, s: Float, c: Int) {
        xs[0] = cx + 0.1f * s; ys[0] = cy - s
        xs[1] = cx - 0.45f * s; ys[1] = cy + 0.1f * s
        xs[2] = cx - 0.02f * s; ys[2] = cy + 0.1f * s
        xs[3] = cx - 0.15f * s; ys[3] = cy + s
        xs[4] = cx + 0.45f * s; ys[4] = cy - 0.15f * s
        xs[5] = cx + 0.04f * s; ys[5] = cy - 0.15f * s
        g.fillPoly(xs, ys, 6, Fill.solid(c))
    }

    fun leaf(g: Gfx, cx: Float, cy: Float, s: Float, c: Int) {
        val n = 12
        for (i in 0..n) {
            val t = i / n.toFloat()
            xs[i] = cx + sin(t * PI.toFloat()) * 0.55f * s; ys[i] = cy + s - 2 * s * t
        }
        for (i in 0..n) {
            val t = i / n.toFloat()
            xs[n + 1 + i] = cx - sin((1 - t) * PI.toFloat()) * 0.55f * s; ys[n + 1 + i] = cy - s + 2 * s * t
        }
        g.fillPoly(xs, ys, 2 * n + 2, Fill.solid(c))
        g.line(cx, cy - s * 0.8f, cx, cy + s * 1.1f, s * 0.12f, Col.alpha(Col.BLACK, 0.3f))
    }

    private fun drawPings(g: Gfx, dt: Float) {
        val it = pings.iterator()
        while (it.hasNext()) {
            val p = it.next()
            p.t += dt
            if (p.t > 2.5f) { it.remove(); continue }
            val c = if (p.who == ION) Pal.ION_GLOW else Pal.SPORE_GLOW
            for (k in 0 until 3) {
                val ph = ((p.t * 1.2f + k / 3f) % 1f)
                val r = 0.2f + ph * 1.2f
                g.strokeOval(p.x - r, p.y - r, r * 2, r * 2, 0.07f, Col.alpha(c, (1 - ph) * (1f - p.t / 2.5f)))
            }
            xs[0] = p.x; ys[0] = p.y; xs[1] = p.x - 0.25f; ys[1] = p.y - 0.6f; xs[2] = p.x + 0.25f; ys[2] = p.y - 0.6f
            val bob = sin(p.t * 8f) * 0.1f
            for (i in 0..2) ys[i] -= 0.3f + bob
            g.fillPoly(xs, ys, 3, Fill.solid(Col.alpha(c, 1f - p.t / 2.5f)))
        }
    }

    private val lights = FloatArray(30)

    private fun drawDarkness(g: Gfx, sim: Sim, local: Int, time: Float) {
        var n = 0
        for (p in 0..1) {
            if (sim.phase == Sim.DEAD && sim.deadWho == p) continue
            lights[n * 3] = vis[p].rx.takeIf { !it.isNaN() }?.plus(Phys.PW / 2) ?: (sim.px[p] + Phys.PW / 2)
            lights[n * 3 + 1] = (vis[p].ry.takeIf { !it.isNaN() } ?: sim.py[p]) + Phys.PH / 2
            // you see far around yourself, your partner's light is dimmer
            lights[n * 3 + 2] = if (local < 0 || p == local) 4.2f + 0.15f * sin(time * 2f) else 2.2f
            n++
        }
        // exits and gems glow faintly
        for (e in sim.level.exits) { lights[n * 3] = e.x + 0.5f; lights[n * 3 + 1] = e.y + 1f; lights[n * 3 + 2] = 1.3f; n++ }
        g.darkness(-2f, -2f, Level.W + 4f, Level.H + 4f, Col.argb(242, 3, 2, 8), lights, n)
    }

    // ------------------------------------------------------------------ events → particles
    fun onEvent(type: Int, x: Float, y: Float, who: Int) {
        val c = when (who) { ION -> Pal.ION_GLOW; SPORE -> Pal.SPORE_GLOW; else -> Col.WHITE }
        when (type) {
            Ev.JUMP -> particles.burst(x, y, 8, 2.5f, 0.35f, 0.06f, Col.alpha(Col.WHITE, 0.6f), 2f)
            Ev.LAND -> { particles.burst(x, y, 10, 3f, 0.3f, 0.06f, Col.alpha(Col.WHITE, 0.5f), 3f); if (who in 0..1) vis[who].squash = 0.3f }
            Ev.DIE -> { particles.burst(x, y, 70, 9f, 1.1f, 0.12f, if (who < 0) Pal.LASER else c, 6f); particles.burst(x, y, 30, 4f, 1.4f, 0.2f, Col.WHITE, 0f) }
            Ev.GEM -> particles.burst(x, y, 30, 5f, 0.7f, 0.08f, c, 0f)
            Ev.SPRING -> particles.burst(x, y - 0.4f, 14, 4f, 0.4f, 0.06f, Col.rgb(0xFF8A5D), 0f)
            Ev.TELEPORT -> particles.burst(x, y, 30, 4f, 0.6f, 0.08f, c, -2f)
            Ev.KEY, Ev.UNLOCK -> particles.burst(x, y, 30, 5f, 0.7f, 0.08f, Pal.GOLD, 0f)
            Ev.CRUMBLE -> particles.burst(x, y, 20, 3f, 0.8f, 0.09f, Col.rgb(0xC09868), 9f)
            Ev.WIN -> { particles.burst(x, y, 80, 8f, 1.5f, 0.1f, Pal.ION_GLOW, 1f); particles.burst(x, y, 80, 8f, 1.5f, 0.1f, Pal.SPORE_GLOW, 1f) }
            Ev.LEVER, Ev.PLATE, Ev.BUTTON -> particles.burst(x, y, 8, 2f, 0.3f, 0.05f, Col.alpha(Col.WHITE, 0.8f), 0f)
            Ev.BOOM -> {
                particles.burst(x, y, 90, 11f, 0.8f, 0.14f, Col.rgb(0xFFB040), 8f)
                particles.burst(x, y, 50, 6f, 0.6f, 0.22f, Col.rgb(0xFFF0A0), 0f)
                particles.burst(x, y - 0.3f, 40, 2.5f, 1.6f, 0.3f, Col.argb(160, 90, 80, 80), -1.5f)
                shake = 1f
            }
        }
    }
}
