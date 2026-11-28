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
    fun drawBackground(g: Gfx, theme: Theme, world: Int, time: Float) {
        val key = "${g.width.toInt()}x${g.height.toInt()}:$world"
        if (bgImg == null || bgKey != key) {
            val img = g.createImage(g.width.toInt().coerceAtLeast(1), g.height.toInt().coerceAtLeast(1))
            paintBackground(g.imageGfx(img), theme, world)
            bgImg = img; bgKey = key
        }
        g.drawImage(bgImg!!, 0f, 0f, g.width, g.height)
        // drifting motes
        g.setAdditive(true)
        for (i in 0 until 40) {
            val sp = 0.2f + hash(i, 7) * 0.6f
            val x = ((hash(i, 1) * g.width + time * 12f * sp) % (g.width + 20f)) - 10f
            val y = ((hash(i, 2) * g.height - time * 18f * sp) % g.height + g.height) % g.height
            val r = (1.2f + hash(i, 3) * 2.5f) * g.height / 720f
            val a = 0.25f + 0.25f * sin(time * (0.7f + sp) + i)
            g.fillOval(x - r * 3, y - r * 3, r * 6, r * 6, Fill.radial(x, y, r * 3, Col.alpha(theme.dust, a * 0.5f), Col.withA(theme.dust, 0)))
        }
        g.setAdditive(false)
    }

    private fun paintBackground(g: Gfx, th: Theme, world: Int) {
        val w = g.width; val h = g.height
        g.fillRect(0f, 0f, w, h, Fill.linear(0f, 0f, th.bgTop, 0f, h, th.bgBottom))
        // far silhouettes (stalactites / pillars)
        for (layer in 0..1) {
            val c = if (layer == 0) th.far else th.near
            val n = 14 + layer * 6
            for (i in 0 until n) {
                val cx = hash(i, layer, world) * w
                val bw = w * (0.03f + hash(i, layer + 5, world) * 0.05f) * (1 + layer * 0.3f)
                val top = hash(i, layer + 9, world) < 0.5f
                val len = h * (0.12f + hash(i, layer + 11, world) * (0.25f + layer * 0.1f))
                xs[0] = cx - bw; xs[1] = cx + bw; xs[2] = cx + bw * 0.15f; xs[3] = cx - bw * 0.2f
                if (top) { ys[0] = 0f; ys[1] = 0f; ys[2] = len; ys[3] = len * 0.92f }
                else { ys[0] = h; ys[1] = h; ys[2] = h - len; ys[3] = h - len * 0.9f }
                g.fillPoly(xs, ys, 4, Fill.solid(Col.alpha(c, 0.75f)))
            }
        }
        // soft light pools
        for (i in 0 until 5) {
            val cx = hash(i, 21, world) * w; val cy = hash(i, 22, world) * h; val r = h * (0.25f + hash(i, 23, world) * 0.3f)
            g.fillOval(cx - r, cy - r, r * 2, r * 2, Fill.radial(cx, cy, r, Col.alpha(th.top, 0.10f), Col.withA(th.top, 0)))
        }
        // vignette
        val r = max(w, h) * 0.75f
        g.fillRect(0f, 0f, w, h, Fill.radial(w / 2, h / 2, r, Col.withA(0, 0), Col.withA(0, 170)))
    }

    // ------------------------------------------------------------------ static tiles
    private fun ensureStatic(g: Gfx, level: Level) {
        if (staticImg != null && staticLevel === level && staticScale == scale) return
        val iw = (Level.W * scale).toInt().coerceAtLeast(1); val ih = (Level.H * scale).toInt().coerceAtLeast(1)
        val img = g.createImage(iw, ih)
        val ig = g.imageGfx(img)
        ig.save(); ig.scale(scale, scale)
        paintStatic(ig, level)
        ig.restore()
        staticImg = img; staticLevel = level; staticScale = scale
    }

    private fun isSolidish(t: Int) = t == T.SOLID || t == T.CONV_L || t == T.CONV_R

    private fun paintStatic(g: Gfx, level: Level) {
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

        // backdrop wall behind the level: subtle bricks
        for (cy in 0 until Level.H) for (cx in 0 until Level.W) {
            if (solid(cx, cy)) continue
            val n = hash(cx, cy, 99)
            g.fillRect(cx.toFloat(), cy.toFloat(), 1f, 1f, Fill.solid(Col.alpha(th.stoneDark, 0.16f + n * 0.08f)))
            if ((cx + cy) % 2 == 0) g.fillRect(cx + 0.06f, cy + 0.06f, 0.88f, 0.88f, Fill.solid(Col.alpha(th.mortar, 0.05f)))
        }

        for (cy in 0 until Level.H) for (cx in 0 until Level.W) {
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
            // mortar lines (bricks)
            if (d <= 2) {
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
        }
        // moss / glow strips on top surfaces
        for (cy in 0 until Level.H) for (cx in 0 until Level.W) {
            val t = level.tile(cx, cy)
            if (!isSolidish(t) || solid(cx, cy - 1)) continue
            if (t == T.CONV_L || t == T.CONV_R) continue
            val x = cx.toFloat(); val y = cy.toFloat()
            g.fillRect(x, y - 0.02f, 1f, 0.12f, Fill.linear(x, y, th.topLight, x, y + 0.14f, th.top))
            for (k in 0 until 4) {
                val bx = x + 0.1f + k * 0.25f + hash(cx, cy, k) * 0.08f
                val bh = 0.08f + hash(cx, cy, k + 10) * 0.12f
                g.fillOval(bx - 0.06f, y + 0.04f, 0.12f, bh + 0.06f, Fill.solid(th.top))
                if (hash(cx, cy, k + 20) > 0.8f) {
                    // tiny tufts
                    g.line(bx, y, bx - 0.04f, y - 0.12f, 0.03f, th.topLight)
                    g.line(bx + 0.05f, y, bx + 0.08f, y - 0.09f, 0.03f, th.top)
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
        drawDynamicTiles(g, sim, time)
        drawObjects(g, sim, time)
        drawExitsGlow(g, sim, time)
        drawGems(g, sim, time)
        drawTether(g, sim, time)
        drawPlayers(g, sim, time, dtFrame)
        drawKeys(g, sim, time)
        drawPools(g, sim, time)
        val dark = sim.dark && !noDark
        shakeT += dtFrame; shake = (shake - dtFrame * 1.6f).coerceAtLeast(0f)
        drawMines(g, sim, time, false)
        if (!dark) { drawLasers(g, sim, time); drawDrones(g, sim, time) }
        particles.update(dtFrame)
        particles.draw(g)
        ambientParticles(sim, time, th)
        if (dark) {
            drawDarkness(g, sim, local, time)
            drawLasers(g, sim, time) // beams and guards glow through the dark
            drawDrones(g, sim, time)
            drawMines(g, sim, time, true)
        }
        drawPings(g, dtFrame)
        endWorld(g)
    }

    private fun ambientParticles(sim: Sim, time: Float, th: Theme) {
        val lv = sim.level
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

    private fun drawPools(g: Gfx, sim: Sim, time: Float) {
        val lv = sim.level
        for (cy in 0 until Level.H) for (cx in 0 until Level.W) {
            val t = lv.tiles[cy * Level.W + cx]
            if (!T.isPool(t)) continue
            val (top, mid, deep) = when (t) {
                T.PLASMA -> Triple(Pal.PLASMA_TOP, Pal.PLASMA, Pal.PLASMA_DEEP)
                T.GOO -> Triple(Pal.GOO_TOP, Pal.GOO, Pal.GOO_DEEP)
                else -> Triple(Pal.VOID_TOP, Pal.VOID, Pal.VOID_DEEP)
            }
            val x = cx.toFloat(); val y = cy.toFloat()
            val sy = y + Phys.POOL_TOP - 0.06f
            // basin
            g.fillRect(x, y + 0.3f, 1f, 0.7f, Fill.solid(Col.rgb(0x15151E)))
            val n = 8
            for (k in 0..n) {
                val wx = x + k / n.toFloat()
                xs[k] = wx
                ys[k] = sy + 0.05f * sin(wx * 4.5f + time * 3.2f) + 0.03f * sin(wx * 9f - time * 2.1f)
            }
            xs[n + 1] = x + 1f; ys[n + 1] = y + 0.95f
            xs[n + 2] = x; ys[n + 2] = y + 0.95f
            g.fillPoly(xs, ys, n + 3, Fill.linear(x, sy, mid, x, y + 1f, deep))
            g.strokePoly(xs, ys, n + 1, false, 0.06f, top)
            // glow
            g.setAdditive(true)
            g.fillRect(x, sy - 0.5f, 1f, 0.6f, Fill.linear(x, sy - 0.5f, Col.withA(mid, 0), x, sy + 0.1f, Col.alpha(mid, 0.35f)))
            g.setAdditive(false)
            // edges merge into the floor
            if (!T.isPool(lv.tile(cx - 1, cy))) g.fillRect(x - 0.04f, y + 0.3f, 0.08f, 0.7f, Fill.solid(Col.rgb(0x2A2A36)))
            if (!T.isPool(lv.tile(cx + 1, cy))) g.fillRect(x + 0.96f, y + 0.3f, 0.08f, 0.7f, Fill.solid(Col.rgb(0x2A2A36)))
        }
    }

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
            g.fillRect(x, y, w, h, Fill.linear(x, y, Col.rgb(0x7A8094), x + w, y, Col.rgb(0x3C4050)))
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
            val x = sim.platX(i); val y = sim.platY(i)
            val c = chColor(p.ch)
            // path hint
            if (p.ch >= 0 || true) {
                val x0 = p.x + p.w / 2; val y0 = p.y + p.h / 2
                g.line(x0, y0, x0 + p.dx, y0 + p.dy, 0.04f, Col.alpha(c, 0.18f))
            }
            g.fillRoundRect(x, y, p.w, p.h, 0.12f, Fill.linear(x, y, Col.rgb(0x9AA2B8), x, y + p.h, Col.rgb(0x454B5E)))
            g.fillRect(x + 0.1f, y + 0.06f, p.w - 0.2f, 0.06f, Fill.solid(Col.alpha(Col.WHITE, 0.4f)))
            val active = sim.active(p)
            for (k in 0 until p.w.toInt()) {
                val lx = x + k + 0.5f
                g.fillOval(lx - 0.09f, y + p.h * 0.5f - 0.05f, 0.18f, 0.18f, Fill.solid(if (active) c else Col.darken(c, 0.6f)))
            }
        }
        // boxes
        lv.boxes.forEachIndexed { i, b ->
            val x = sim.bx[i]; val y = sim.by[i]
            if (b.heavy) {
                g.fillRoundRect(x, y, b.w, b.h, 0.08f, Fill.linear(x, y, Col.rgb(0x6A7088), x, y + b.h, Col.rgb(0x2E3242)))
                g.strokeRoundRect(x + 0.06f, y + 0.06f, b.w - 0.12f, b.h - 0.12f, 0.06f, 0.06f, Col.rgb(0x22252F))
                for ((rx, ry) in listOf(0.16f to 0.16f, 0.8f to 0.16f, 0.16f to 0.8f, 0.8f to 0.8f)) g.fillOval(x + rx - 0.05f, y + ry - 0.05f, 0.1f, 0.1f, Fill.solid(Col.rgb(0xB0B8D0)))
                // two-person icon
                g.fillOval(x + 0.26f, y + 0.3f, 0.16f, 0.16f, Fill.solid(Pal.ION))
                g.fillOval(x + 0.56f, y + 0.3f, 0.16f, 0.16f, Fill.solid(Pal.SPORE))
                g.fillRoundRect(x + 0.22f, y + 0.48f, 0.24f, 0.22f, 0.08f, Fill.solid(Pal.ION))
                g.fillRoundRect(x + 0.52f, y + 0.48f, 0.24f, 0.22f, 0.08f, Fill.solid(Pal.SPORE))
            } else {
                g.fillRoundRect(x, y, b.w, b.h, 0.06f, Fill.linear(x, y, Col.rgb(0xC9935A), x, y + b.h, Col.rgb(0x7A4E28)))
                g.strokeRoundRect(x + 0.05f, y + 0.05f, b.w - 0.1f, b.h - 0.1f, 0.04f, 0.06f, Col.rgb(0x5A3618))
                g.line(x + 0.1f, y + 0.1f, x + b.w - 0.1f, y + b.h - 0.1f, 0.08f, Col.rgb(0x5A3618))
                g.line(x + 0.1f, y + b.h - 0.1f, x + b.w - 0.1f, y + 0.1f, 0.08f, Col.rgb(0x5A3618))
                g.fillRect(x + 0.05f, y + 0.05f, b.w - 0.1f, 0.06f, Fill.solid(Col.alpha(Col.WHITE, 0.25f)))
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
            val cx = sim.droneX(i); val cy = sim.droneY(i)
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
            val (cx, cy) = if (st >= 0) (sim.px[st] + Phys.PW / 2) to (sim.py[st] - 0.35f + 0.05f * sin(time * 4)) else (o.x + 0.5f) to (o.y + 0.5f + 0.08f * sin(time * 2))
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
        val ax = sim.px[0] + Phys.PW / 2; val ay = sim.py[0] + Phys.PH * 0.5f
        val bx = sim.px[1] + Phys.PW / 2; val by = sim.py[1] + Phys.PH * 0.5f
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
            // gentle visual smoothing to hide network corrections
            val tx = sim.px[p]; val ty = sim.py[p]
            if (v.rx.isNaN() || abs(v.rx - tx) > 1.5f || abs(v.ry - ty) > 1.5f) { v.rx = tx; v.ry = ty }
            else { v.rx += (tx - v.rx) * 0.5f; v.ry += (ty - v.ry) * 0.5f }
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
        val main = if (who == ION) Pal.ION else Pal.SPORE
        val dark = if (who == ION) Pal.ION_DARK else Pal.SPORE_DARK
        val glow = if (who == ION) Pal.ION_GLOW else Pal.SPORE_GLOW
        // glow
        g.setAdditive(true)
        g.fillOval(fx - 1.0f, fy - h / 2 - 1.0f, 2f, 2f, Fill.radial(fx, fy - h / 2, 1.0f, Col.alpha(glow, 0.35f), Col.withA(glow, 0)))
        g.setAdditive(false)
        // feet
        val step = sin(walk) * 0.08f
        g.fillOval(fx - w * 0.38f + step, fy - 0.12f, w * 0.32f, 0.14f, Fill.solid(Col.darken(dark, 0.3f)))
        g.fillOval(fx + w * 0.06f - step, fy - 0.12f, w * 0.32f, 0.14f, Fill.solid(Col.darken(dark, 0.3f)))
        val lean = (vx / Phys.RUN) * 0.06f
        g.save()
        g.translate(fx, fy)
        g.rotate(lean)
        g.translate(-fx, -fy)
        if (who == ION && skin == 1) drawNova(g, x, y, w, h, fx, time, seed)
        else if (who == ION && skin == 2) drawVolt(g, x, y, w, h, fx, time, seed)
        else if (who == SPORE && skin == 1) drawLiana(g, x, y, w, h, fx, time, seed)
        else if (who == SPORE && skin == 2) drawJelly(g, x, y, w, h, fx, time, seed)
        else if (who == ION) {
            // body
            g.fillRoundRect(x, y + h * 0.12f, w, h * 0.86f, w * 0.45f, Fill.radial(x + w * 0.35f, y + h * 0.35f, h * 0.9f, Col.lighten(main, 0.35f), dark))
            // core
            g.setAdditive(true)
            g.fillOval(fx - w * 0.2f, y + h * 0.5f, w * 0.4f, w * 0.4f, Fill.radial(fx, y + h * 0.5f + w * 0.2f, w * 0.2f, Col.alpha(Col.WHITE, 0.8f), Col.withA(main, 0)))
            g.setAdditive(false)
            // crest: lightning spikes
            val fl = 0.03f * sin(time * 25f + seed)
            xs[0] = fx - w * 0.3f; ys[0] = y + h * 0.18f
            xs[1] = fx - w * 0.12f; ys[1] = y - h * 0.12f + fl
            xs[2] = fx - w * 0.02f; ys[2] = y + h * 0.08f
            xs[3] = fx + w * 0.14f; ys[3] = y - h * 0.2f - fl
            xs[4] = fx + w * 0.22f; ys[4] = y + h * 0.06f
            xs[5] = fx + w * 0.36f; ys[5] = y - h * 0.04f + fl
            xs[6] = fx + w * 0.34f; ys[6] = y + h * 0.2f
            g.fillPoly(xs, ys, 7, Fill.linear(fx, y - h * 0.2f, Col.rgb(0xFFFFC0), fx, y + h * 0.2f, Col.rgb(0xFFD23A)))
            g.strokePoly(xs, ys, 7, true, 0.025f, Col.rgb(0xC89A10))
        } else {
            // body
            g.fillRoundRect(x + w * 0.06f, y + h * 0.3f, w * 0.88f, h * 0.68f, w * 0.38f, Fill.radial(x + w * 0.35f, y + h * 0.5f, h * 0.8f, Col.lighten(main, 0.3f), dark))
            // cap
            val capY = y + h * 0.04f
            g.fillOval(x - w * 0.12f, capY, w * 1.24f, h * 0.6f, Fill.linear(x, capY, Col.lighten(Pal.SPORE_CAP, 0.25f), x, capY + h * 0.5f, Col.darken(Pal.SPORE_CAP, 0.3f)))
            g.fillRect(x - w * 0.1f, capY + h * 0.36f, w * 1.2f, h * 0.06f, Fill.solid(Col.alpha(Col.darken(Pal.SPORE_CAP, 0.5f), 0.6f)))
            // glowing spots
            g.setAdditive(true)
            for (k in 0 until 4) {
                val sx2 = x + w * (0.12f + k * 0.25f); val sy2 = capY + h * (0.12f + (k % 2) * 0.1f)
                val pr = w * (0.08f + 0.02f * sin(time * 3 + k + seed))
                g.fillOval(sx2 - pr * 2, sy2 - pr * 2, pr * 4, pr * 4, Fill.radial(sx2, sy2, pr * 2, Col.alpha(Pal.SPORE_GLOW, 0.9f), Col.withA(Pal.SPORE_GLOW, 0)))
            }
            g.setAdditive(false)
        }
        // eyes
        val blink = ((time + seed * 1.7f) % 3.3f) < 0.12f
        val ey = when {
            who == ION && skin == 0 -> y + h * 0.42f
            who == ION && skin == 1 -> y + h * 0.5f
            who == ION -> y + h * 0.45f
            skin == 1 -> y + h * 0.6f
            skin == 2 -> y + h * 0.55f
            else -> y + h * 0.58f
        }
        val ex = fx + face * w * 0.1f
        if (who == ION && skin == 2) {
            // robot: LED eyes on a visor
            for (s in -1..1 step 2) {
                val cx = ex + s * w * 0.16f
                val eh = if (blink) h * 0.02f else h * 0.1f
                g.setAdditive(true)
                g.fillOval(cx - w * 0.14f, ey - h * 0.12f, w * 0.28f, h * 0.24f, Fill.radial(cx, ey, w * 0.14f, Col.argb(120, 120, 240, 255), Col.argb(0, 120, 240, 255)))
                g.setAdditive(false)
                g.fillRoundRect(cx - w * 0.06f, ey - eh / 2, w * 0.12f, eh, w * 0.04f, Fill.solid(Col.rgb(0xB8F6FF)))
            }
            g.restore()
            return
        }
        for (s in -1..1 step 2) {
            val cx = ex + s * w * 0.17f
            if (blink) g.line(cx - w * 0.08f, ey, cx + w * 0.08f, ey, 0.035f, Col.rgb(0x10202A))
            else {
                g.fillOval(cx - w * 0.1f, ey - h * 0.09f, w * 0.2f, h * 0.18f, Fill.solid(Col.WHITE))
                g.fillOval(cx - w * 0.05f + face * w * 0.035f, ey - h * 0.045f, w * 0.1f, h * 0.1f, Fill.solid(Col.rgb(0x0A1420)))
                g.fillOval(cx - w * 0.02f + face * w * 0.035f, ey - h * 0.04f, w * 0.035f, h * 0.035f, Fill.solid(Col.WHITE))
            }
        }
        g.restore()
    }

    private fun drawNova(g: Gfx, x: Float, y: Float, w: Float, h: Float, fx: Float, time: Float, seed: Int) {
        // faceted crystal body
        val cy = y + h * 0.58f
        val n = 6
        for (i in 0 until n) {
            val a = -PI.toFloat() / 2 + i * 2 * PI.toFloat() / n
            xs[i] = fx + cos(a) * w * 0.55f; ys[i] = cy + sin(a) * h * 0.46f
        }
        g.fillPoly(xs, ys, n, Fill.linear(fx - w / 2, y, Col.rgb(0xC8F6FF), fx + w / 2, y + h, Pal.ION_DARK))
        for (i in 0 until n) g.line(fx, cy, xs[i], ys[i], 0.02f, Col.argb(90, 255, 255, 255))
        g.strokePoly(xs, ys, n, true, 0.035f, Col.rgb(0x9FEFFF))
        g.setAdditive(true)
        g.fillOval(fx - w * 0.25f, cy - h * 0.1f, w * 0.5f, h * 0.35f, Fill.radial(fx, cy + h * 0.05f, w * 0.3f, Col.argb(170, 255, 255, 255), Col.argb(0, 120, 230, 255)))
        // orbiting star
        val a = time * 2.5f + seed
        val sx = fx + cos(a) * w * 0.75f; val sy = y - h * 0.05f + sin(a) * h * 0.12f
        for (k in 0 until 8) {
            val aa = -PI.toFloat() / 2 + k * PI.toFloat() / 4
            val rr = if (k % 2 == 0) w * 0.16f else w * 0.06f
            xs[k] = sx + cos(aa) * rr; ys[k] = sy + sin(aa) * rr
        }
        g.fillPoly(xs, ys, 8, Fill.solid(Col.rgb(0xFFF4A0)))
        g.fillOval(sx - w * 0.3f, sy - w * 0.3f, w * 0.6f, w * 0.6f, Fill.radial(sx, sy, w * 0.3f, Col.argb(140, 255, 240, 150), Col.argb(0, 255, 240, 150)))
        g.setAdditive(false)
    }

    private fun drawVolt(g: Gfx, x: Float, y: Float, w: Float, h: Float, fx: Float, time: Float, seed: Int) {
        val by = y + h * 0.22f
        // antenna
        g.line(fx, by, fx + w * 0.08f, y - h * 0.08f, 0.04f, Col.rgb(0xA8B8D8))
        val glow = 0.6f + 0.4f * sin(time * 9f + seed)
        g.setAdditive(true)
        g.fillOval(fx + w * 0.08f - w * 0.3f, y - h * 0.08f - w * 0.3f, w * 0.6f, w * 0.6f, Fill.radial(fx + w * 0.08f, y - h * 0.08f, w * 0.3f, Col.argb((180 * glow).toInt(), 255, 230, 90), Col.argb(0, 255, 230, 90)))
        g.setAdditive(false)
        g.fillOval(fx + w * 0.08f - w * 0.09f, y - h * 0.08f - w * 0.09f, w * 0.18f, w * 0.18f, Fill.solid(Col.rgb(0xFFE45A)))
        // metal body
        g.fillRoundRect(x + w * 0.02f, by, w * 0.96f, h * 0.76f, w * 0.2f, Fill.linear(x, by, Col.rgb(0xB8D8FF), x, by + h * 0.76f, Col.rgb(0x2A5AA8)))
        g.strokeRoundRect(x + w * 0.02f, by, w * 0.96f, h * 0.76f, w * 0.2f, 0.03f, Col.rgb(0x1A3A78))
        // visor
        g.fillRoundRect(x + w * 0.12f, by + h * 0.1f, w * 0.76f, h * 0.26f, w * 0.1f, Fill.solid(Col.rgb(0x0C1830)))
        // chest light and bolts
        g.fillOval(fx - w * 0.07f, by + h * 0.46f, w * 0.14f, w * 0.14f, Fill.solid(Pal.ION_GLOW))
        g.fillOval(x + w * 0.08f, by + h * 0.58f, w * 0.08f, w * 0.08f, Fill.solid(Col.rgb(0x6A88C0)))
        g.fillOval(x + w * 0.84f, by + h * 0.58f, w * 0.08f, w * 0.08f, Fill.solid(Col.rgb(0x6A88C0)))
    }

    private fun drawLiana(g: Gfx, x: Float, y: Float, w: Float, h: Float, fx: Float, time: Float, seed: Int) {
        // leaves swaying on top
        for (s in -1..1 step 2) {
            g.save()
            g.translate(fx + s * w * 0.12f, y + h * 0.32f)
            g.rotate(s * (0.55f + 0.15f * sin(time * 3f + seed + s)))
            leaf(g, 0f, -h * 0.2f, h * 0.2f, Col.rgb(0x4FCB4A))
            g.restore()
        }
        g.line(fx, y + h * 0.36f, fx, y + h * 0.12f, 0.04f, Col.rgb(0x2E8A2E))
        // round body with a flower
        g.fillOval(x, y + h * 0.3f, w, h * 0.7f, Fill.radial(x + w * 0.35f, y + h * 0.5f, h * 0.7f, Col.rgb(0xB8F07A), Pal.SPORE_DARK))
        val bx = x + w * 0.82f; val bby = y + h * 0.42f
        for (k in 0 until 5) {
            val a = k * 2 * PI.toFloat() / 5 + time * 0.5f
            g.fillOval(bx + cos(a) * w * 0.08f - w * 0.07f, bby + sin(a) * w * 0.08f - w * 0.07f, w * 0.14f, w * 0.14f, Fill.solid(Col.rgb(0xFF9AD8)))
        }
        g.fillOval(bx - w * 0.05f, bby - w * 0.05f, w * 0.1f, w * 0.1f, Fill.solid(Col.rgb(0xFFE070)))
    }

    private fun drawJelly(g: Gfx, x: Float, y: Float, w: Float, h: Float, fx: Float, time: Float, seed: Int) {
        val wob = sin(time * 6f + seed) * 0.05f
        val jw = w * (1.04f + wob); val jh = h * (0.82f - wob)
        val jx = fx - jw / 2; val jy = y + h - jh
        g.fillRoundRect(jx, jy, jw, jh, jw * 0.28f, Fill.linear(jx, jy, Col.argb(230, 200, 255, 140), jx, jy + jh, Col.argb(235, 60, 160, 50)))
        g.strokeRoundRect(jx, jy, jw, jh, jw * 0.28f, 0.03f, Col.argb(200, 230, 255, 190))
        // bubbles inside
        for (k in 0 until 3) {
            val bx = jx + jw * (0.25f + 0.25f * k)
            val bby = jy + jh * (0.85f - ((time * 0.4f + k * 0.33f + seed * 0.1f) % 1f) * 0.6f)
            g.strokeOval(bx - jw * 0.05f, bby - jw * 0.05f, jw * 0.1f, jw * 0.1f, 0.02f, Col.argb(170, 255, 255, 255))
        }
        g.fillRoundRect(jx + jw * 0.14f, jy + jh * 0.08f, jw * 0.3f, jh * 0.08f, jh * 0.04f, Fill.solid(Col.argb(150, 255, 255, 255)))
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
