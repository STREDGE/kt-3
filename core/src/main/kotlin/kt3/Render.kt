package kt3

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sign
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
    val PLASMA = Col.rgb(0x1678D8)
    val PLASMA_DEEP = Col.rgb(0x041C52)
    val GOO_TOP = Col.rgb(0xD6FF6E)
    val GOO = Col.rgb(0x4AA824)
    val GOO_DEEP = Col.rgb(0x0E3810)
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
    /** Lean into acceleration and speed (radians), eased. */
    var lean = 0f
    var lastVx = 0f
    /** Take-off stretch, idle time (for fidgets), time since death, time since (re)appearing. */
    var launch = 0f
    var idle = 0f
    var deadT = -1f
    var spawnT = 0f
    var lastLook = 0f
    var lastGround = true
    var walk = 0f
    val basePose = FloatArray(CharArt.POSE)
    val pose = FloatArray(CharArt.POSE)
    var poseInit = false
    /** Facing, eased so turning around reads as a quick turn rather than a flip. */
    var faceAnim = Float.NaN
    var rx = Float.NaN
    var ry = Float.NaN
    val tx = FloatArray(8); val ty = FloatArray(8)
    var tn = 0
}

class Particles {
    val n = 900
    val x = FloatArray(n); val y = FloatArray(n); val vx = FloatArray(n); val vy = FloatArray(n)
    val life = FloatArray(n); val max = FloatArray(n); val size = FloatArray(n); val color = IntArray(n); val grav = FloatArray(n)
    /** 0 = glowing spark (additive), 1 = dust / smoke (normal blend, billows out), 2 = liquid droplet (normal blend, glossy). */
    val kind = IntArray(n)
    private var next = 0
    private var seed = 12345

    fun rnd(): Float { seed = seed * 1103515245 + 12345; return ((seed ushr 8) and 0xFFFF) / 65536f }

    fun add(px: Float, py: Float, pvx: Float, pvy: Float, l: Float, s: Float, c: Int, g: Float = 0f, k: Int = 0) {
        val i = next; next = (next + 1) % n
        x[i] = px; y[i] = py; vx[i] = pvx; vy[i] = pvy; life[i] = l; max[i] = l; size[i] = s; color[i] = c; grav[i] = g; kind[i] = k
    }

    /** A low puff of dust kicked up from the floor. */
    fun dust(px: Float, py: Float, count: Int, spread: Float, dir: Float = 0f) {
        repeat(count) {
            val side = if (dir != 0f) dir else (if (rnd() < 0.5f) -1f else 1f)
            add(px + (rnd() - 0.5f) * 0.15f, py - 0.03f, side * spread * (0.3f + rnd() * 0.7f), -0.25f - rnd() * 0.35f,
                0.45f + rnd() * 0.4f, 0.04f + rnd() * 0.04f, Col.argb(70, 150, 140, 130), -0.2f, 1)
        }
    }

    /** Droplets thrown out of a liquid. */
    fun droplets(px: Float, py: Float, count: Int, speed: Float, c: Int) {
        repeat(count) {
            val a = -PI.toFloat() / 2 + (rnd() - 0.5f) * 1.9f; val v = speed * (0.35f + rnd() * 0.65f)
            add(px + (rnd() - 0.5f) * 0.3f, py, cos(a) * v, sin(a) * v, 0.5f + rnd() * 0.4f, 0.025f + rnd() * 0.03f, c, 16f, 2)
        }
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
            val drag = if (kind[i] == 1) 0.94f else 0.985f
            vx[i] *= drag; vy[i] *= drag
        }
    }

    fun draw(g: Gfx) {
        // dust and droplets first, with normal blending
        for (i in 0 until n) {
            if (life[i] <= 0f || kind[i] == 0) continue
            val k = life[i] / max[i]
            if (kind[i] == 1) {
                val s = size[i] * (1f + 1.6f * (1f - k))
                g.fillOval(x[i] - s, y[i] - s, s * 2, s * 2, Fill.radial(x[i], y[i], s, Col.alpha(color[i], k), Col.withA(color[i], 0)))
            } else {
                val s = size[i]
                g.fillOval(x[i] - s, y[i] - s * 1.2f, s * 2, s * 2.4f, Fill.radial(x[i] - s * 0.3f, y[i] - s * 0.4f, s * 1.3f, Col.alpha(Col.lighten(color[i], 0.6f), min(1f, k * 1.5f)), Col.alpha(color[i], min(1f, k * 1.5f) * 0.8f)))
            }
        }
        g.setAdditive(true)
        for (i in 0 until n) {
            if (life[i] <= 0f || kind[i] != 0) continue
            val k = life[i] / max[i]
            val s = size[i] * (0.4f + 0.6f * k)
            g.fillOval(x[i] - s, y[i] - s, s * 2, s * 2, Fill.solid(Col.alpha(color[i], k)))
        }
        g.setAdditive(false)
    }

    fun clear() { life.fill(0f) }
}

class Ping(val x: Float, val y: Float, val who: Int, var t: Float = 0f, val z: Float = 0f)

/** Expanding rings. All pools on the same row share the wave fronts for this frame. */
internal class RippleField {
    // Keep the last 25 splashes, adding oldest first to preserve floating-point summation.
    private val events = Array(25) { FloatArray(4) } // x, row, birth time, strength
    private var next = 0
    private var count = 0
    private val origin = FloatArray(events.size)
    private val front = FloatArray(events.size)
    private val amplitude = FloatArray(events.size)
    var activeCount = 0
        private set

    fun add(x: Float, row: Int, time: Float, strength: Float) {
        val r = events[next]
        r[0] = x; r[1] = row.toFloat(); r[2] = time; r[3] = strength
        next = (next + 1) % events.size
        if (count < events.size) count++
    }

    fun prepare(row: Int, time: Float) {
        activeCount = 0
        val start = if (count == events.size) next else 0
        for (i in 0 until count) {
            val r = events[(start + i) % events.size]
            if (r[1].toInt() != row) continue
            val age = time - r[2]
            if (age < 0f || age > 2.5f) continue
            origin[activeCount] = r[0]
            front[activeCount] = age * 1.6f
            amplitude[activeCount] = r[3] * 0.06f * exp(-age * 1.8f)
            activeCount++
        }
    }

    fun sample(x: Float): Float {
        var h = 0f
        for (i in 0 until activeCount) {
            val d = abs(x - origin[i])
            if (d > front[i] + 0.3f) continue
            h += amplitude[i] * exp(-d * 1.4f) * sin((d - front[i]) * 18f)
        }
        return h
    }
}

/** Playable characters: three looks for each element team. */
object Skins {
    const val COUNT = 4
    val NAMES = arrayOf(arrayOf("Ион", "Нова", "Вольт", "Андроид"), arrayOf("Спора", "Лиана", "Желе", "Фея"))
    val ABOUT = arrayOf(
        arrayOf("Сгусток живой плазмы со светящимся ядром", "Живой кристалл кварца, светится изнутри", "Маленький робот из шлифованного металла", "Сервисный андроид с гидравликой"),
        arrayOf("Настоящий гриб со светящимися пятнами", "Пухлый бутон с листьями и цветком", "Кубик живого желе с ядром", "Девочка-грибочек в платье с оборками"),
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

    /** Tiles the view is sized for (normally one screen of 32x18; tests can zoom out to a whole big map). */
    private var viewCols = Level.W; private var viewRows = Level.H
    fun layout(g: Gfx, topBar: Float = 0f, cols: Int = Level.W, rows: Int = Level.H) {
        val availH = g.height - topBar
        viewCols = cols; viewRows = rows
        scale = min(g.width / cols, availH / rows)
        ox = (g.width - cols * scale) / 2f
        oy = topBar + (availH - rows * scale) / 2f
        screenW = g.width; screenH = g.height; topBarH = topBar
    }

    fun toWorldX(sx: Float) = (sx - ox) / scale + camX
    fun toWorldY(sy: Float) = (sy - oy) / scale + camY

    // ------------------------------------------------------------------ camera
    /** World position shown at the view's top-left; stays 0 on single-screen levels, follows the pair on big ones. */
    var camX = 0f; var camY = 0f
    private var camLevel: Level? = null
    private var screenW = 0f; private var screenH = 0f; private var topBarH = 0f
    /** Tiles that can be on screen this frame (clipped to the level). */
    private var vx0 = 0; private var vx1 = Level.W - 1; private var vy0 = 0; private var vy1 = Level.H - 1

    private fun updateCamera(sim: Sim, dtFrame: Float) {
        val lv = sim.level
        if (!lv.big) { camX = 0f; camY = 0f; camLevel = lv }
        else {
            // the whole screen shows the level, not just the 32x18 view
            val mL = ox / scale; val mR = (screenW - ox) / scale - viewCols
            val mT = (oy - topBarH) / scale; val mB = (screenH - oy) / scale - viewRows
            val cx = (ipx(sim, 0) + ipx(sim, 1)) / 2f + Phys.PW / 2f - viewCols / 2f
            val cy = (ipy(sim, 0) + ipy(sim, 1)) / 2f + Phys.PH / 2f - viewRows / 2f + 1f
            fun clampTo(v: Float, lo: Float, hi: Float) = if (hi < lo) (lo + hi) / 2f else v.coerceIn(lo, hi)
            val tx = clampTo(cx, -mL, lv.cols - viewCols + mR)
            val ty = clampTo(cy, -mT, lv.rows - viewRows + mB)
            if (camLevel !== lv || abs(tx - camX) > 30f || abs(ty - camY) > 30f) { camX = tx; camY = ty; camLevel = lv }
            else {
                val k = 1f - exp(-dtFrame * 4.5f)
                camX += (tx - camX) * k; camY += (ty - camY) * k
            }
        }
        vx0 = floor(camX - ox / scale).toInt().coerceAtLeast(0)
        vx1 = ceil(camX + (screenW - ox) / scale).toInt().coerceAtMost(lv.cols - 1)
        vy0 = floor(camY - (oy - topBarH) / scale).toInt().coerceAtLeast(0)
        vy1 = ceil(camY + (screenH - oy) / scale).toInt().coerceAtMost(lv.rows - 1)
        if (!lv.big) { vx0 = 0; vx1 = lv.cols - 1; vy0 = 0; vy1 = lv.rows - 1 }
    }
    /** World rectangle on screen (with a margin). */
    private val viewL get() = camX - ox / scale - 2f
    private val viewT get() = camY - (oy - topBarH) / scale - 2f
    private val viewW get() = screenW / scale + 4f
    private val viewH get() = (screenH - topBarH) / scale + 4f

    fun resetVisuals() {
        particles.clear(); pings.clear(); flashes.clear()
        for (v in vis) {
            v.squash = 0f; v.rx = Float.NaN; v.ry = Float.NaN; v.deadT = -1f; v.spawnT = 0f
            v.lean = 0f; v.launch = 0f; v.idle = 0f; v.walk = 0f; v.lastVx = 0f
            v.poseInit = false; v.faceAnim = Float.NaN; v.lastGround = true
        }
        pickups.clear(); cpRaise.clear()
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
    /** Bake the detailed rock layer on a background thread (the app turns this on; tests bake inline). */
    var asyncBake = false
    private var staticFull = false
    @Volatile private var bakedPx: Array<IntArray>? = null
    @Volatile private var bakedFor: Level? = null
    @Volatile private var bakedPpt = 0
    private var bakingFor: Level? = null
    private var bakingPpt = 0

    /** Pixels per tile of the pre-rendered rock: screen resolution, capped on big maps to keep memory sane. */
    private fun staticRes(level: Level): Float =
        if (!level.big) scale else min(scale, min(sqrt(5_000_000f / (level.cols * level.rows)), 3900f / max(level.cols, level.rows)))

    private fun ensureStatic(g: Gfx, level: Level) {
        val sres = staticRes(level)
        val ppt = sres.toInt().coerceIn(16, 96)
        if (staticImg != null && staticLevel === level && staticScale == scale && staticFull) return
        if (!asyncBake) { buildStatic(g, level, TileBaker.bakeLayers(level, ppt), ppt); return }
        val px = bakedPx
        if (px != null && bakedFor === level && bakedPpt == ppt) { bakedPx = null; buildStatic(g, level, px, ppt); return }
        if (staticImg == null || staticLevel !== level || staticScale != scale) {
            // a quick painted stand-in for the moment the detailed rock is still being baked
            val iw = (level.cols * sres).toInt().coerceAtLeast(1); val ih = (level.rows * sres).toInt().coerceAtLeast(1)
            val img = g.createImage(iw, ih); val ig = g.imageGfx(img)
            ig.save(); ig.scale(sres, sres); paintStatic(ig, level, textured = false); ig.restore()
            staticImg = img; staticLevel = level; staticScale = scale; staticFull = false
        }
        if (bakingFor !== level || bakingPpt != ppt) {
            bakingFor = level; bakingPpt = ppt
            Thread {
                val out = TileBaker.bakeLayers(level, ppt)
                bakedPpt = ppt; bakedFor = level; bakedPx = out
            }.apply { isDaemon = true; start() }
        }
    }

    private fun buildStatic(g: Gfx, level: Level, layers: Array<IntArray>, ppt: Int) {
        val sres = staticRes(level)
        val iw = (level.cols * sres).toInt().coerceAtLeast(1); val ih = (level.rows * sres).toInt().coerceAtLeast(1)
        val img = g.createImage(iw, ih)
        val ig = g.imageGfx(img)
        // back wall, then the rock over it
        ig.drawImage(g.imageFromPixels(level.cols * ppt, level.rows * ppt, layers[0]), 0f, 0f, iw.toFloat(), ih.toFloat())
        ig.drawImage(g.imageFromPixels(level.cols * ppt, level.rows * ppt, layers[1]), 0f, 0f, iw.toFloat(), ih.toFloat())
        ig.save(); ig.scale(sres, sres)
        paintStatic(ig, level, textured = true)
        ig.restore()
        staticImg = img; staticLevel = level; staticScale = scale; staticFull = true
    }

    private fun isSolidish(t: Int) = t == T.SOLID || t == T.CONV_L || t == T.CONV_R

    /** A stone arch: pillars of stacked blocks, wedge-shaped voussoirs and a keystone, with gaps, bevels, chips and moss. */
    private fun drawArch(g: Gfx, x: Float, y: Float, th: Theme, seed: Int, world: Int) {
        val stone = Col.mix(th.stone, Col.rgb(0x8A8478), 0.35f)
        fun block(n: Int, k: Int) {
            val v = hash(k, seed, 300)
            val c = Col.mix(Col.darken(stone, 0.25f), Col.lighten(stone, 0.12f), v)
            g.fillPoly(xs, ys, n, Fill.linear(xs[0], ys[0], Col.lighten(c, 0.12f), xs[n / 2], ys[n / 2], Col.darken(c, 0.3f)))
            // chisel marks and grit
            for (q in 0 until 5) {
                val t1 = hash(k, q, 301); val t2 = hash(k, q, 302)
                val px = xs[0] + (xs[n / 2] - xs[0]) * t1; val py = ys[0] + (ys[n / 2] - ys[0]) * t2
                g.fillOval(px - 0.012f, py - 0.008f, 0.024f, 0.016f, Fill.solid(Col.argb(90, 0, 0, 0)))
            }
            g.strokePoly(xs, ys, n, true, 0.03f, Col.argb(170, 12, 10, 14))
            // bevel: the upper-left edges catch the light
            g.line(xs[0], ys[0], xs[1], ys[1], 0.018f, Col.argb(90, 255, 250, 235))
        }
        val cx = x + 0.5f; val cy = y + 0.55f
        // pillars: three stacked blocks each side, on a plinth
        for (side in 0..1) {
            val px0 = if (side == 0) x - 0.3f else x + 1f
            for (k in 0 until 3) {
                val by0 = cy + k * 0.48f; val by1 = by0 + 0.46f
                xs[0] = px0; ys[0] = by0; xs[1] = px0 + 0.3f; ys[1] = by0; xs[2] = px0 + 0.3f; ys[2] = by1; xs[3] = px0; ys[3] = by1
                block(4, side * 10 + k)
            }
            xs[0] = px0 - 0.06f; ys[0] = y + 1.88f; xs[1] = px0 + 0.36f; ys[1] = y + 1.88f; xs[2] = px0 + 0.36f; ys[2] = y + 2f; xs[3] = px0 - 0.06f; ys[3] = y + 2f
            block(4, side * 10 + 5)
        }
        // arch ring: seven voussoirs, the middle one a taller keystone
        val ri = 0.5f; val ro = 0.8f; val nV = 7
        for (k in 0 until nV) {
            val a0 = PI.toFloat() * (1f + k / nV.toFloat()); val a1 = PI.toFloat() * (1f + (k + 1) / nV.toFloat())
            val ro2 = if (k == nV / 2) ro + 0.1f else ro
            xs[0] = cx + cos(a0) * ro2; ys[0] = cy + sin(a0) * ro2
            xs[1] = cx + cos(a1) * ro2; ys[1] = cy + sin(a1) * ro2
            xs[2] = cx + cos(a1) * ri; ys[2] = cy + sin(a1) * ri
            xs[3] = cx + cos(a0) * ri; ys[3] = cy + sin(a0) * ri
            block(4, 20 + k)
        }
        // moss and drips on the crown of the arch
        if (world == 0 || world == 3) for (k in 0 until 6) {
            val a = PI.toFloat() * (1.2f + 0.6f * hash(k, seed, 310))
            val mx = cx + cos(a) * (ro + 0.02f); val my = cy + sin(a) * (ro + 0.02f)
            g.fillOval(mx - 0.08f, my - 0.03f, 0.16f, 0.07f, Fill.solid(Col.argb(200, 46, 86, 52)))
        }
    }

    private fun paintStatic(g: Gfx, level: Level, textured: Boolean = false) {
        val th = Pal.THEMES[level.world.coerceIn(0, Pal.THEMES.size - 1)]
        // depth from open air, for ambient occlusion
        val depth = IntArray(level.cols * level.rows) { 9 }
        val q = ArrayDeque<Int>()
        for (i in depth.indices) if (!isSolidish(level.tiles[i])) { depth[i] = 0; q.add(i) }
        while (q.isNotEmpty()) {
            val c = q.removeFirst(); val cx = c % level.cols; val cy = c / level.cols
            for ((nx, ny) in listOf(cx + 1 to cy, cx - 1 to cy, cx to cy + 1, cx to cy - 1)) {
                if (nx !in 0 until level.cols || ny !in 0 until level.rows) continue
                val n = ny * level.cols + nx
                if (depth[n] > depth[c] + 1) { depth[n] = depth[c] + 1; q.add(n) }
            }
        }
        fun solid(cx: Int, cy: Int) = if (cx < 0 || cy < 0 || cx >= level.cols || cy >= level.rows) true else isSolidish(level.tiles[cy * level.cols + cx])

        val world = level.world
        // backdrop wall behind the level: large blocks, darker near rock (contact shadow)
        if (!textured) for (cy in 0 until level.rows) for (cx in 0 until level.cols) {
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
        if (!textured) for (cy in 0 until level.rows) for (cx in 0 until level.cols) {
            if (!solid(cx, cy) || cx == 0 || cx == level.cols - 1 || cy == 0) continue
            g.fillRoundRect(cx + 0.16f, cy + 0.2f, 1f, 1f, 0.25f, Fill.solid(Col.alpha(Col.BLACK, 0.22f)))
        }

        if (!textured) for (cy in 0 until level.rows) for (cx in 0 until level.cols) {
            val t = level.tile(cx, cy)
            if (!isSolidish(t)) continue
            val x = cx.toFloat(); val y = cy.toFloat()
            val d = depth[cy * level.cols + cx]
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
        for (cy in 0 until level.rows - 1) for (cx in 1 until level.cols - 1) {
            if (!solid(cx, cy) || solid(cx, cy + 1)) continue
            val x = cx.toFloat(); val y = cy + 1f
            val n = hash(cx, cy, 77)
            if ((world == 0 || world == 3) && n > 0.55f && !textured) {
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
        for (cy in 0 until level.rows) for (cx in 0 until level.cols) {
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
                        if (!textured) for (k in 0 until 5) {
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
                3 -> if (!textured) {
                    // dense grass with the odd flower (animated in Flora when textured)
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
        for (cy in 0 until level.rows) for (cx in 0 until level.cols) {
            val x = cx.toFloat(); val y = cy.toFloat()
            when (level.tile(cx, cy)) {
                T.ONEWAY -> {
                    // iron bracket holding the plank, its shadow, then the textured plank itself
                    g.fillRect(x + 0.08f, y + 0.27f, 0.9f, 0.08f, Fill.linear(x, y + 0.27f, Col.argb(90, 0, 0, 0), x, y + 0.35f, Col.argb(0, 0, 0, 0)))
                    g.line(x + 0.5f, y + 0.24f, x + 0.5f, y + 0.46f, 0.05f, Col.rgb(0x2A2C32))
                    g.line(x + 0.5f, y + 0.46f, x + 0.36f, y + 0.26f, 0.035f, Col.rgb(0x3A3C44))
                    // the walkway's top, receding into the screen
                    topFace(g, x - 0.02f, y + 0.02f, 1.04f, Col.rgb(0xB08458), Col.rgb(0x4A3420))
                    for (q in 1..2) g.line(x - 0.02f, y + 0.02f - TileBaker.FACE * q / 3f, x + 1.02f, y + 0.02f - TileBaker.FACE * q / 3f, 0.012f, Col.argb(110, 40, 26, 14))
                    val v = (hash(cx, cy, 401) * 3).toInt()
                    val img = plankImgs[v] ?: g.imageFromPixels(160, 40, TileBaker.plankPixels(160, 40, v + level.index * 3)).also { plankImgs[v] = it }
                    g.drawImage(img, x - 0.02f, y, 1.04f, 0.26f)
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
        // exits: arches of dressed stone blocks
        for ((ei, e) in level.exits.withIndex()) drawArch(g, e.x, e.y, th, ei, level.world)
    }

    // ------------------------------------------------------------------ world
    fun beginWorld(g: Gfx) {
        g.save(); g.translate(ox, oy); g.scale(scale, scale); g.translate(-camX, -camY)
        if (shake > 0f) g.translate(sin(shakeT * 83f) * shake * 0.3f, cos(shakeT * 71f) * shake * 0.3f)
    }
    fun endWorld(g: Gfx) { g.restore() }

    fun drawWorld(g: Gfx, sim: Sim, time: Float, local: Int, dtFrame: Float) {
        val level = sim.level
        val th = Pal.THEMES[level.world.coerceIn(0, Pal.THEMES.size - 1)]
        ensureStatic(g, level)
        updateCamera(sim, dtFrame)
        if (!level.big) g.drawImage(staticImg!!, ox, oy, Level.W * scale, Level.H * scale)
        beginWorld(g)
        if (level.big) g.drawImage(staticImg!!, 0f, 0f, level.cols.toFloat(), level.rows.toFloat())
        focusX = ((sim.px[0] + sim.px[1]) / 2f / level.cols).coerceIn(0f, 1f)
        focusY = ((sim.py[0] + sim.py[1]) / 2f / level.rows).coerceIn(0f, 1f)
        // living layer: light shafts, drips, swaying plants
        val fl = flora.takeIf { it?.level === level } ?: Flora(level).also { flora = it }
        fl.viewL = viewL; fl.viewT = viewT; fl.viewR = viewL + viewW; fl.viewB = viewT + viewH
        fl.drawBack(g, time, th)
        for (d in fl.landed) {
            if (d[2] > 0f) { ripple(d[0], d[1].toInt(), time, 0.25f); particles.droplets(d[0], d[1], 3, 1.6f, Col.argb(220, 200, 230, 255)) }
            else particles.droplets(d[0], d[1], 4, 1.8f, Col.argb(200, 190, 215, 240))
        }
        for (p in 0..1) {
            val dead = sim.phase == Sim.DEAD && sim.deadWho == p
            plantX[p] = if (dead) Float.NaN else ipx(sim, p) + Phys.PW / 2; plantY[p] = ipy(sim, p) + Phys.PH
        }
        fl.draw(g, time, plantX, plantY)
        drawDynamicTiles(g, sim, time)
        drawObjects(g, sim, time)
        drawTraps(g, sim, time)
        drawGuns(g, sim, time)
        drawExitsGlow(g, sim, time)
        drawGems(g, sim, time)
        drawPickups(g, dtFrame)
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
        drawGunGlow(g, sim, time)
        drawMines(g, sim, time, true)
        if (dark) drawDrones(g, sim, time)
        particles.update(dtFrame)
        particles.draw(g)
        ambientParticles(sim, time, th)
        drawPings(g, dtFrame)
        drawHints(g, sim, time, local)
        // cinematic grade: cool top, warm floor glow
        val lh = level.rows.toFloat()
        g.fillRect(viewL, 0f, viewW, 4f, Fill.linear(0f, 0f, Col.argb(70, 0, 0, 10), 0f, 4f, Col.argb(0, 0, 0, 10)))
        g.fillRect(viewL, lh - 3f, viewW, 3f, Fill.linear(0f, lh - 3f, Col.withA(th.top, 0), 0f, lh, Col.alpha(th.top, 0.08f)))
        endWorld(g)
    }

    private val lightBuf = FloatArray(3 * 160)

    // ------------------------------------------------------------------ ray-traced light
    private var shadows: Shadows? = null
    private val SL_MAX = 16
    private val slX = FloatArray(SL_MAX); private val slY = FloatArray(SL_MAX); private val slR = FloatArray(SL_MAX)
    private val slC = IntArray(SL_MAX); private val slA = FloatArray(SL_MAX)
    private val slPoly = Array<FloatArray?>(160) { null }
    private val slN = IntArray(160)
    private var slCount = 0
    /** Short-lived lights from events: muzzle flashes, explosions, deaths, respawns. */
    private val flashes = ArrayList<FloatArray>() // x, y, r, color(bits), life, maxLife
    private var lastLightTime = 0f

    fun flash(x: Float, y: Float, r: Float, color: Int, life: Float) { if (flashes.size < 24) flashes += floatArrayOf(x, y, r, Float.fromBits(color), life, life) }

    /** Dims the scene; every light reaches only what it can see, so rock casts real shadows. */
    private fun drawLighting(g: Gfx, sim: Sim, time: Float, th: Theme) {
        val lv = sim.level
        val sh = shadows.takeIf { it != null && it.level === lv } ?: Shadows(lv).also { shadows = it }
        val dtL = (time - lastLightTime).coerceIn(0f, 0.1f); lastLightTime = time
        var n = 0
        val l0 = viewL - 3f; val t0 = viewT - 3f; val l1 = l0 + viewW + 6f; val t1 = t0 + viewH + 6f
        fun inView(x: Float, y: Float, r: Float) = x > l0 - r && x < l1 + r && y > t0 - r && y < t1 + r
        fun light(x: Float, y: Float, r: Float) { if (n < 160 && x > l0 && x < l1 && y > t0 && y < t1) { lightBuf[n * 3] = x; lightBuf[n * 3 + 1] = y; lightBuf[n * 3 + 2] = r; slPoly[n] = null; n++ } }
        // shadow-casting lights first: their holes in the darkness are their visibility polygons
        slCount = 0
        fun shadowLight(x: Float, y: Float, r: Float, c: Int, a: Float) {
            if (slCount >= SL_MAX || n >= 160 || !inView(x, y, r)) return
            val i = slCount++
            slX[i] = x; slY[i] = y; slR[i] = r; slC[i] = c; slA[i] = a
            val poly = slPoly[n] ?: FloatArray(2 * 112)
            slN[n] = sh.polygon(x, y, r, poly, if (r > 4f) 112 else 72)
            slPoly[n] = poly
            lightBuf[n * 3] = x; lightBuf[n * 3 + 1] = y; lightBuf[n * 3 + 2] = r; n++
        }
        for (p in 0..1) {
            if (sim.phase == Sim.DEAD && sim.deadWho == p) continue
            val x = (vis[p].rx.takeIf { !it.isNaN() } ?: sim.px[p]) + Phys.PW / 2
            val y = (vis[p].ry.takeIf { !it.isNaN() } ?: sim.py[p]) + Phys.PH * 0.4f
            shadowLight(x, y, 5.6f + 0.2f * sin(time * 2f + p), if (p == ION) Pal.ION else Pal.SPORE, 0.15f)
        }
        val it = flashes.iterator()
        while (it.hasNext()) {
            val f = it.next(); f[4] -= dtL
            if (f[4] <= 0f) { it.remove(); continue }
            val k = f[4] / f[5]
            shadowLight(f[0], f[1], f[2] * (0.6f + 0.4f * k), f[3].toRawBits(), 0.55f * k * k)
        }
        val tt = dt(sim)
        for (o in lv.firebars) {
            // the fire moves, so its shadows sweep round the room
            val a = sim.spinAngle(o, tt); val m = o.range * 0.6f
            shadowLight(o.x + cos(a) * m, o.y + sin(a) * m, o.range + 2.6f, Col.rgb(0xFF8A30), 0.2f + 0.04f * sin(time * 23f))
        }
        lv.rockets.indices.forEach { if (sim.rkLife[it] > 0) shadowLight(sim.rkX[it] - cos(sim.rkA[it]) * 0.4f, sim.rkY[it] - sin(sim.rkA[it]) * 0.4f, 4.2f, Col.rgb(0xFF9A40), 0.3f + 0.08f * sin(time * 40f)) }
        for (e in lv.exits) shadowLight(e.x + 0.5f, e.y + 1f, 3.6f, if (e.element == ION) Pal.ION else Pal.SPORE, 0.16f)
        for (o in lv.spinLasers) shadowLight(o.x, o.y, 3f, Pal.LASER, 0.14f)
        // everything else: soft round light
        lv.gems.forEachIndexed { i, o -> if ((sim.gems shr i) and 1L == 0L) light(o.x + 0.5f, o.y + 0.5f, 1.4f) }
        lv.keys.forEachIndexed { i, o -> if (sim.keyState[i] == -1) light(o.x + 0.5f, o.y + 0.5f, 1.3f) }
        for (cy in vy0..vy1) for (cx in vx0..vx1) {
            val t = lv.tiles[cy * lv.cols + cx]
            if (T.isPool(t) && (cx % 2 == 0 || !T.isPool(lv.tile(cx + 1, cy)))) light(cx + 0.5f, cy + 0.2f, 2.1f)
            if (t == T.FIELD_ION || t == T.FIELD_SPORE) if ((cx + cy) % 2 == 0) light(cx + 0.5f, cy + 0.5f, 1.2f)
        }
        lv.lasers.forEachIndexed { i, o ->
            light(o.x + 0.5f, o.y + 0.5f, 1.1f)
            val len = sim.laserLen[i]
            if (len > 0f) {
                val ddx = when (o.dir) { 0 -> 1f; 2 -> -1f; else -> 0f }; val ddy = when (o.dir) { 1 -> 1f; 3 -> -1f; else -> 0f }
                var d = 1f
                while (d < len) { light(o.x + 0.5f + ddx * (0.5f + d), o.y + 0.5f + ddy * (0.5f + d), 1.4f); d += 2f }
            }
        }
        lv.mines.forEachIndexed { i, m -> if (sim.mineT[i] >= 0) light(m.x + 0.5f, m.y + 0.7f, if (sim.mineT[i] > 0) 2.2f else 0.9f) }
        if (sim.dronesActive) lv.drones.indices.forEach { light(sim.droneX(it, dt(sim)), sim.droneY(it, dt(sim)), 1.8f) }
        for (t in lv.teleports) if (t.kind != 3) light(t.x + 0.5f, t.y + 0.6f, 1.6f)
        lv.fans.forEachIndexed { i, f -> if (sim.active(f)) light(f.x + 0.5f, f.y + 0.5f, 1.4f) }
        lv.receivers.forEachIndexed { i, o -> if (sim.recvHit[i]) light(o.x + 0.5f, o.y + 0.5f, 2f) }
        for (s in sim.stX.indices) { val c = sim.charge(s, tt); if (c > 0.3f) light(sim.stX[s], sim.stY[s], 0.6f + c) }
        for (k in sim.sbLife.indices) if (sim.sbLife[k] > 0) light(sim.sbX[k], sim.sbY[k], 1.2f)
        val amb = when (lv.world) { 1 -> 104; 2 -> 100; else -> 112 }
        g.darkness(viewL, viewT, viewW, viewH, Col.argb(amb, 4, 5, 16), lightBuf, n, slPoly, slN)
        scatter(g, sim, time)
    }

    private val polyX = FloatArray(112); private val polyY = FloatArray(112)


    /** Coloured light that spills onto nearby rock: plasma glows blue, goo green, lasers red… */
    private fun scatter(g: Gfx, sim: Sim, time: Float) {
        val lv = sim.level
        g.setAdditive(true)
        fun glow(x: Float, y: Float, r: Float, c: Int, a: Float) = g.fillOval(x - r, y - r, r * 2, r * 2, Fill.radial(x, y, r, Col.alpha(c, a), Col.withA(c, 0)))
        for (cy in vy0..vy1) for (cx in vx0..vx1) {
            val t = lv.tiles[cy * lv.cols + cx]
            if (T.isPool(t) && cx % 2 == 0) {
                val c = when (t) { T.PLASMA -> Pal.PLASMA; T.GOO -> Pal.GOO; else -> Pal.VOID_TOP }
                glow(cx + 1f, cy + 0.3f, 2.4f, c, 0.16f + 0.03f * sin(time * 2f + cx))
            }
        }
        // coloured light that only falls where its source can see: walls catch it, rock throws shadows
        var pi = 0
        for (i in 0 until slCount) {
            while (pi < slPoly.size && (slPoly[pi] == null || lightBuf[pi * 3] != slX[i] || lightBuf[pi * 3 + 1] != slY[i])) pi++
            if (pi >= slPoly.size) break
            val poly = slPoly[pi]!!; val m = slN[pi]
            for (q in 0 until m) { polyX[q] = poly[q * 2]; polyY[q] = poly[q * 2 + 1] }
            val c = slC[i]
            g.fillPoly(polyX, polyY, m, Fill.radial(slX[i], slY[i], slR[i] * 0.95f, Col.alpha(c, slA[i]), Col.withA(c, 0)))
            pi++
        }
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
        val cx = x.toInt().coerceIn(0, lv.cols - 1)
        var cy = y.toInt().coerceAtLeast(0)
        while (cy < lv.rows) {
            val t = lv.tiles[cy * lv.cols + cx]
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
            val x = vx0 + particles.rnd() * (vx1 - vx0 + 1); val y = vy0 + particles.rnd() * (vy1 - vy0 + 1)
            if (!isSolidish(lv.tile(x.toInt(), y.toInt()))) when (lv.world) {
                0 -> particles.add(x, y, (particles.rnd() - 0.5f) * 0.3f, -0.25f, 3f, 0.05f, Col.alpha(Pal.ION_GLOW, 0.6f))
                1 -> particles.add(x, vy1.toFloat(), (particles.rnd() - 0.5f) * 0.8f, -1.5f - particles.rnd() * 2f, 3f, 0.05f, Col.rgb(0xFF9A40))
                2 -> particles.add(x, y, 0f, 0.8f + particles.rnd(), 1.2f, 0.035f, Col.alpha(Col.rgb(0x7FFFF0), 0.8f))
                3 -> particles.add(x, y, (particles.rnd() - 0.5f) * 0.8f, (particles.rnd() - 0.5f) * 0.8f, 2.5f, 0.06f, Col.rgb(0xE8FF7A))
                else -> particles.add(x, y, 0f, -0.15f, 3f, 0.05f, Col.alpha(Col.rgb(0xB89CFF), 0.6f))
            }
        }
        // pool bubbles
        if (particles.rnd() < 0.5f) {
            val c = (vy0 + (particles.rnd() * (vy1 - vy0 + 1)).toInt()).coerceAtMost(vy1) * lv.cols + (vx0 + (particles.rnd() * (vx1 - vx0 + 1)).toInt()).coerceAtMost(vx1)
            val t = lv.tiles[c]
            if (T.isPool(t)) {
                val col = when (t) { T.PLASMA -> Pal.PLASMA_TOP; T.GOO -> Pal.GOO_TOP; else -> Pal.VOID_TOP }
                particles.add(c % lv.cols + particles.rnd(), c / lv.cols + Phys.POOL_TOP + 0.1f, 0f, -0.6f - particles.rnd(), 0.8f, 0.05f, col)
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
        for (cy in vy0..vy1) for (cx in vx0..vx1) {
            val t = lv.tiles[cy * lv.cols + cx]
            val x = cx.toFloat(); val y = cy.toFloat()
            when (t) {
                T.TRAP -> {
                    val out = sim.trapOut(lv.trapIndex[cy * lv.cols + cx])
                    val armed = sim.trapT[lv.trapIndex[cy * lv.cols + cx]].let { it in 1..18 }
                    if (out > 0f) for (k in 0 until 4) {
                        val sx = x + 0.08f + k * 0.22f; val top = y + 1f - 0.82f * out
                        xs[0] = sx; ys[0] = y + 0.92f; xs[1] = sx + 0.09f; ys[1] = top; xs[2] = sx + 0.18f; ys[2] = y + 0.92f
                        g.fillPoly(xs, ys, 3, Fill.linear(sx, top, Col.rgb(0xF0F2F6), sx + 0.18f, y + 0.92f, Col.rgb(0x4A4E58)))
                    }
                    // the grate
                    g.fillRect(x + 0.02f, y + 0.88f, 0.96f, 0.12f, Fill.linear(x, y + 0.88f, Col.rgb(0x6A707A), x, y + 1f, Col.rgb(0x2A2E36)))
                    for (k in 0 until 5) g.fillRect(x + 0.08f + k * 0.19f, y + 0.9f, 0.1f, 0.05f, Fill.solid(Col.rgb(0x101216)))
                    if (armed) g.fillRect(x + 0.02f, y + 0.86f, 0.96f, 0.04f, Fill.solid(Col.argb(200, 255, 90, 60)))
                }
                T.SHOCK -> {
                    val on = sim.shockOn(cx); val warn = sim.shockWarn(cx)
                    g.fillRect(x + 0.02f, y + 0.84f, 0.96f, 0.16f, Fill.linear(x, y + 0.84f, Col.rgb(0x8A6A3A), x, y + 1f, Col.rgb(0x3A2A18)))
                    for (k in 0 until 4) g.line(x + 0.1f + k * 0.26f, y + 0.86f, x + 0.1f + k * 0.26f, y + 0.98f, 0.03f, Col.rgb(0xD8A050))
                    if (on || warn) {
                        g.setAdditive(true)
                        val a = if (on) 1f else 0.35f * (0.5f + 0.5f * sin(time * 50f))
                        g.fillRect(x, y + 0.4f, 1f, 0.6f, Fill.linear(x, y + 1f, Col.argb((120 * a).toInt(), 140, 200, 255), x, y + 0.4f, Col.argb(0, 140, 200, 255)))
                        if (on) for (k in 0 until 2) {
                            val seed = (time * 20f).toInt() + k * 7 + cx * 13
                            var lx = x + hash(seed, 1) ; var ly = y + 0.88f
                            for (q in 0 until 4) { val nx = lx + (hash(seed, q + 2) - 0.5f) * 0.3f; val ny = ly - 0.12f; g.line(lx, ly, nx, ny, 0.02f, Col.argb(230, 220, 240, 255)); lx = nx; ly = ny }
                        }
                        g.setAdditive(false)
                    }
                }
                T.FAKE -> {
                    // the faintest shimmer gives the illusion away — if you look closely
                    val a = 0.05f + 0.04f * sin(time * 2.3f + cx * 1.7f + cy)
                    g.fillRect(x, y, 1f, 1f, Fill.linear(x, y, Col.argb((255 * a).toInt(), 200, 210, 255), x + 1f, y + 1f, Col.argb(0, 200, 210, 255)))
                }
                T.ICE -> {
                    if (lv.tile(cx, cy - 1) != T.ICE && !isSolidish(lv.tile(cx, cy - 1))) {
                        topFace(g, x, y, 1f, Col.argb(240, 236, 250, 255), Col.argb(220, 120, 170, 210))
                        g.fillOval(x + 0.2f + 0.4f * hash(cx, cy, 620), y - 0.18f, 0.25f, 0.05f, Fill.solid(Col.argb(150, 255, 255, 255)))
                    }
                    g.fillRect(x, y, 1f, 1f, Fill.linear(x, y, Col.argb(235, 200, 236, 255), x, y + 1f, Col.argb(235, 90, 150, 200)))
                    g.fillRect(x, y, 1f, 0.12f, Fill.linear(x, y, Col.argb(255, 245, 252, 255), x, y + 0.12f, Col.argb(0, 245, 252, 255)))
                    for (k in 0 until 3) { val sx = x + hash(cx, cy, 600 + k); g.line(sx, y + 0.2f, sx + (hash(cx, cy, 610 + k) - 0.5f) * 0.4f, y + 0.8f, 0.012f, Col.argb(130, 255, 255, 255)) }
                    g.fillOval(x + 0.15f, y + 0.18f, 0.3f, 0.12f, Fill.solid(Col.argb(110, 255, 255, 255)))
                    g.strokeRoundRect(x, y, 1f, 1f, 0.05f, 0.02f, Col.argb(140, 60, 110, 160))
                }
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
                    val k = sim.crumbleT[lv.crumbleIndex[cy * lv.cols + cx]]
                    if (k < 0) {
                        if (k > -30) g.fillRoundRect(x + 0.05f, y + 0.05f, 0.9f, 0.9f, 0.1f, Fill.solid(Col.withA(0xB08860, (-k) * 4)))
                        g.strokeRoundRect(x + 0.08f, y + 0.08f, 0.84f, 0.84f, 0.1f, 0.025f, Col.alpha(Col.rgb(0xB08860), 0.25f))
                        continue
                    }
                    val sh = if (k > 0) (hash(cx, cy, sim.tick) - 0.5f) * 0.08f else 0f
                    if (lv.tile(cx, cy - 1) != T.CRUMBLE && !isSolidish(lv.tile(cx, cy - 1))) {
                        topFace(g, x + 0.03f + sh, y + 0.03f, 0.94f, Col.rgb(0xE4C08C), Col.rgb(0x7A5A36))
                        g.line(x + 0.3f + sh, y - 0.15f, x + 0.5f + sh, y - 0.02f, 0.02f, Col.argb(150, 90, 58, 26))
                    }
                    g.fillRoundRect(x + 0.03f + sh, y + 0.03f, 0.94f, 0.94f, 0.12f, Fill.linear(x, y, Col.rgb(0xD8B078), x, y + 1, Col.rgb(0x8A6238)))
                    g.line(x + 0.2f + sh, y + 0.15f, x + 0.45f + sh, y + 0.5f, 0.04f, Col.rgb(0x5A3A1A))
                    g.line(x + 0.45f + sh, y + 0.5f, x + 0.35f + sh, y + 0.85f, 0.04f, Col.rgb(0x5A3A1A))
                    g.line(x + 0.45f + sh, y + 0.5f, x + 0.8f + sh, y + 0.6f, 0.04f, Col.rgb(0x5A3A1A))
                    g.fillRect(x + 0.03f + sh, y + 0.03f, 0.94f, 0.08f, Fill.solid(Col.alpha(Col.WHITE, 0.25f)))
                }
                T.CONV_L, T.CONV_R -> {
                    if (!isSolidish(lv.tile(cx, cy - 1))) {
                        // the belt seen from above: rubber slats running towards the back
                        topFace(g, x, y, 1f, Col.rgb(0x4A4A56), Col.rgb(0x16161C))
                        val dirB = if (t == T.CONV_R) 1f else -1f
                        val offB = ((time * 3f * dirB) % 0.25f + 0.25f) % 0.25f
                        var sx2 = x + offB
                        while (sx2 < x + 1f) { g.line(sx2, y - TileBaker.FACE + 0.03f, sx2, y - 0.03f, 0.025f, Col.argb(120, 0, 0, 0)); sx2 += 0.25f }
                    }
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
                    val open = (sim.locksOpen shr lv.lockGroup[cy * lv.cols + cx]) and 1L != 0L
                    if (open) continue
                    if (lv.tile(cx, cy - 1) != T.LOCK && !isSolidish(lv.tile(cx, cy - 1))) topFace(g, x + 0.02f, y + 0.02f, 0.96f, Col.rgb(0xFFE89A), Col.rgb(0x8A5A10))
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
    private val ripples = RippleField()

    fun ripple(x: Float, row: Int, time: Float, strength: Float) {
        ripples.add(x, row, time, strength)
    }

    private fun wave(t: Int, x: Float, time: Float): Float = ripples.sample(x) + when (t) {
        T.GOO -> 0.03f * sin(x * 1.6f + time * 1.1f) + 0.014f * sin(x * 3.7f - time * 1.6f)
        T.PLASMA -> 0.028f * sin(x * 2.3f + time * 2.4f) + 0.016f * sin(x * 5.1f - time * 3.3f) + 0.008f * sin(x * 11f + time * 6f)
        else -> 0.02f * sin(x * 1.3f + time * 0.7f) + 0.01f * sin(x * 2.9f - time * 0.9f)
    }

    private fun drawPools(g: Gfx, sim: Sim, time: Float) {
        val lv = sim.level
        if (liquidLevel !== lv) { liquidBufs.clear(); liquidLevel = lv }
        for (cy in vy0..vy1) {
            var cx = vx0
            var prepared = false
            while (cx <= vx1) {
                val t = lv.tiles[cy * lv.cols + cx]
                if (!T.isPool(t)) { cx++; continue }
                if (!prepared) { ripples.prepare(cy, time); prepared = true }
                var ex = cx
                while (ex + 1 < lv.cols && lv.tiles[cy * lv.cols + ex + 1] == t) ex++
                drawLiquid(g, sim, t, cx.toFloat(), ex + 1f, cy, time)
                cx = ex + 1
            }
        }
    }

    // Gfx consumes each path synchronously. Share scratch space across every pool in view.
    private class PoolLines(tiles: Int) {
        val x = FloatArray(tiles * 24 + 1)
        val y = FloatArray(x.size)
        val glowX = FloatArray(tiles * 6 + 1)
        val glowY = Array(3) { FloatArray(glowX.size) }
    }
    private var poolLines = PoolLines(Level.W)

    private fun drawLiquid(g: Gfx, sim: Sim, t: Int, x0: Float, x1: Float, cy: Int, time: Float) {
        val top: Int; val mid: Int; val deep: Int
        when (t) {
            T.PLASMA -> { top = Pal.PLASMA_TOP; mid = Pal.PLASMA; deep = Pal.PLASMA_DEEP }
            T.GOO -> { top = Pal.GOO_TOP; mid = Pal.GOO; deep = Pal.GOO_DEEP }
            else -> { top = Pal.VOID_TOP; mid = Pal.VOID; deep = Pal.VOID_DEEP }
        }
        val base = cy + Phys.POOL_TOP - 0.03f
        val bottom = cy + 0.97f
        val w = x1 - x0
        // basin: dark stone walls with a wet rim
        g.fillRect(x0, cy + 0.25f, w, 0.75f, Fill.linear(x0, cy + 0.25f, Col.rgb(0x1A1A22), x0, cy + 1f, Col.rgb(0x0C0C12)))
        // the 2.5D liquid, shaded per pixel every frame
        val lb = liquidBuf(g, x0, cy, w)
        val imgTop = base - LiquidShader.SHEET - 0.1f
        for (k in 0 until lb.w) { val x = x0 + (k + 0.5f) / LPPT; lb.near[k] = base + wave(t, x, time) - (if (k == 0 || k == lb.w - 1) 0.03f else 0f) }
        LiquidShader.render(lb.px, lb.w, lb.h, LPPT, x0, imgTop, lb.near, bottom, t, time, top, mid, deep)
        g.updateImage(lb.img, lb.px)
        val n = (w * 24).toInt().coerceAtLeast(4)
        if (n >= poolLines.x.size) poolLines = PoolLines(ceil(w).toInt())
        val sx = poolLines.x; val sy = poolLines.y
        for (k in 0..n) { val x = x0 + w * k / n; sx[k] = x; sy[k] = base + wave(t, x, time) }
        // meniscus: liquid climbs a little at the walls
        sy[0] -= 0.035f; sy[n] -= 0.035f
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
            drawCharacter(g, p, fx, feet, 1f, 1f, sim.pface[p], 0f, 0f, time, p, pose = if (v.poseInit) v.pose else null)
            g.restore()
        }
        g.restore()
        // the shaded liquid over the reflection (which fades with depth)
        g.drawImage(lb.img, x0, imgTop, lb.w / LPPT.toFloat(), lb.h / LPPT.toFloat())
        g.setAdditive(true)
        val speed = if (t == T.GOO) 0.5f else 1f
        g.save(); g.clipRect(x0, base, w, bottom - base)
        // suspended specks drifting in slow currents
        for (k in 0 until (w * 7).toInt()) {
            val ph = (time * 0.05f * speed + hash(k, cy, 24)) % 1f
            val px = x0 + w * ((hash(k, cy, 25) + ph * 0.3f) % 1f) + 0.05f * sin(time * 0.7f + k)
            val py = base + 0.08f + (bottom - base - 0.12f) * ((hash(k, cy, 26) + 0.15f * sin(time * 0.3f * speed + k * 1.3f)) % 1f)
            val r = 0.006f + 0.01f * hash(k, cy, 27)
            g.fillOval(px - r, py - r, r * 2, r * 2, Fill.solid(Col.alpha(Col.lighten(top, 0.5f), 0.35f + 0.3f * sin(time + k))))
        }
        g.restore()
        when (t) {
            T.PLASMA -> {
                // electric arcs flickering inside
                // fine branching filaments of charge, each living a fraction of a second
                val seed = (time * 14f).toInt()
                for (a in 0 until (w * 0.8f).toInt().coerceAtLeast(1)) {
                    if (hash(a, seed, cy) < 0.7f) continue
                    val ax = x0 + 0.1f + hash(a, seed, 3) * (w - 0.2f)
                    val ay = base + 0.12f + hash(a, seed, 4) * (bottom - base - 0.25f)
                    val m = 9
                    val axs = xs; val ays = ys
                    var px2 = ax; var py2 = ay
                    val dirA = hash(a, seed, 6) * 6.28f
                    for (k in 0 until m) {
                        axs[k] = px2; ays[k] = py2
                        val jit = (hash(a * 13 + k, seed, 5) - 0.5f) * 1.6f
                        px2 += cos(dirA + jit) * 0.045f; py2 += sin(dirA + jit) * 0.03f
                    }
                    g.strokePoly(axs, ays, m, false, 0.05f, Col.argb(60, 120, 200, 255))
                    g.strokePoly(axs, ays, m, false, 0.012f, Col.argb(235, 225, 248, 255))
                    // a small fork
                    val fk = 3 + (hash(a, seed, 7) * 4).toInt()
                    g.line(axs[fk], ays[fk], axs[fk] + cos(dirA + 1.2f) * 0.08f, ays[fk] + sin(dirA + 1.2f) * 0.06f, 0.009f, Col.argb(200, 225, 248, 255))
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
        // light dancing on the rock above, reflected off the moving surface
        val m = (w * 6).toInt().coerceAtLeast(3)
        val cxs = poolLines.glowX; val cys = poolLines.glowY
        for (k in 0..m) {
            val x = x0 + w * k / m
            cxs[k] = x
            val shimmer = 0.03f * sin(x * 9f + time * speed * 2.3f)
            for (b in cys.indices) {
                cys[b][k] = base - 0.35f - b * 0.28f + 0.05f * sin(x * (4f + b) - time * speed * (1.6f + b * 0.5f)) + shimmer
            }
        }
        for (b in cys.indices) {
            g.strokePoly(cxs, cys[b], m + 1, false, 0.08f, Col.alpha(Col.lighten(top, 0.3f), 0.045f - b * 0.012f))
        }
        // the near lip of the surface catches the light
        g.strokePoly(sx, sy, n + 1, false, 0.07f, Col.alpha(top, 0.18f))
        g.strokePoly(sx, sy, n + 1, false, 0.018f, Col.alpha(Col.lighten(top, 0.5f), 0.7f))
        // crest glints: the top of each little wave catches the light
        for (k in 1 until n) {
            val d0 = sy[k] - sy[k - 1]; val d1 = sy[k + 1] - sy[k]
            if (d0 < 0f && d1 >= 0f) {
                val fl = 0.5f + 0.5f * sin(time * 7f + sx[k] * 13f)
                g.fillOval(sx[k] - 0.07f, sy[k] - 0.02f, 0.14f, 0.035f, Fill.radial(sx[k], sy[k], 0.07f, Col.argb((230 * fl).toInt(), 255, 255, 255), Col.argb(0, 255, 255, 255)))
            }
        }
        // meniscus: bright where the liquid climbs the basin walls
        for (side in 0..1) {
            val ex = if (side == 0) x0 + 0.03f else x1 - 0.03f
            g.fillOval(ex - 0.05f, base - 0.06f, 0.1f, 0.1f, Fill.radial(ex, base - 0.02f, 0.06f, Col.argb(200, 255, 255, 255), Col.argb(0, 255, 255, 255)))
        }
        for (k in 0 until (w * 1.5f).toInt().coerceAtLeast(1)) {
            val gx = x0 + ((time * (0.15f + 0.1f * hash(k, cy, 13)) + hash(k, cy, 14)) % 1f) * w
            val gy = base + wave(t, gx, time) + 0.02f
            g.line(gx - 0.12f, gy, gx + 0.12f, gy, 0.03f, Col.argb(180, 255, 255, 255))
        }
        // soft glow over the surface
        g.fillRect(x0, base - 0.6f, w, 0.65f, Fill.linear(x0, base - 0.6f, Col.withA(mid, 0), x0, base + 0.05f, Col.alpha(mid, 0.28f)))
        g.setAdditive(false)
        // vapour: glowing mist over plasma, green fumes over goo, dark smoke over the void
        for (k in 0 until (w * 1.6f).toInt().coerceAtLeast(1)) {
            val per = 3.2f + 1.5f * hash(k, cy, 31)
            val ph = ((time + hash(k, cy, 32) * per) % per) / per
            val vx = x0 + w * hash(k, cy, 33) + sin(time * 0.6f + k) * 0.15f + ph * 0.25f
            val vy = base - ph * 1.1f
            val r = 0.12f + ph * 0.35f
            val a = sin(ph * PI.toFloat()) * (if (t == T.VOID) 0.22f else 0.12f)
            val vc = when (t) { T.PLASMA -> Col.lighten(top, 0.4f); T.GOO -> Col.rgb(0xB8F070); else -> Col.rgb(0x1A0E26) }
            if (t != T.VOID) g.setAdditive(true)
            g.fillOval(vx - r, vy - r, r * 2, r * 2, Fill.radial(vx, vy, r, Col.alpha(vc, a), Col.withA(vc, 0)))
            if (t != T.VOID) g.setAdditive(false)
        }
    }

    /**
     * 2.5D: the visible top of a block seen from slightly above — a band [TileBaker.FACE] deep behind
     * its front edge at y, darker towards the back, its near lip catching the light.
     */
    private fun topFace(g: Gfx, x: Float, y: Float, w: Float, near: Int, far: Int, depth: Float = TileBaker.FACE) {
        val y0 = y - depth
        g.fillRect(x, y0, w, depth, Fill.linear(x, y0, far, x, y, near))
        g.fillRect(x, y0, w, depth * 0.25f, Fill.linear(x, y0, Col.argb(90, 0, 0, 0), x, y0 + depth * 0.25f, Col.argb(0, 0, 0, 0)))
        g.line(x + 0.02f, y - 0.012f, x + w - 0.02f, y - 0.012f, 0.022f, Col.argb(150, 255, 255, 255))
    }

    private val objImg = HashMap<String, GImage>()

    /** Per-pool buffers for the per-pixel liquid. */
    private class LiquidBuf(val img: GImage, val px: IntArray, val w: Int, val h: Int, val near: FloatArray)
    private val liquidBufs = HashMap<Long, LiquidBuf>()
    private var liquidLevel: Level? = null
    private val LPPT = 26
    private fun liquidBuf(g: Gfx, x0: Float, cy: Int, w: Float): LiquidBuf {
        val key = (x0.toLong() shl 32) or (cy.toLong() shl 8) or w.toLong()
        return liquidBufs.getOrPut(key) {
            val wp = (w * LPPT).toInt().coerceAtLeast(2); val hp = ((0.97f - Phys.POOL_TOP + LiquidShader.SHEET + 0.13f) * LPPT).toInt() + 2
            LiquidBuf(g.createImage(wp, hp), IntArray(wp * hp), wp, hp, FloatArray(wp))
        }
    }
    private var leverAng = FloatArray(0)
    private var lastObjTime = 0f
    private var lastCpFlags = 0L
    private var lastCpLevel: Level? = null
    private fun objTex(g: Gfx, name: String): GImage = objImg.getOrPut(name) { g.imageFromPixels(96, 96, TileBaker.objectPixels(name, 96)) }

    private fun chColor(ch: Int) = if (ch < 0) Col.WHITE else Pal.CHANNEL[ch % Pal.CHANNEL.size]

    private fun drawObjects(g: Gfx, sim: Sim, time: Float) {
        val lv = sim.level
        val tmp = FloatArray(4)
        // checkpoint banners: grey until reached, then lit with a lantern
        val dtO = (time - lastObjTime).coerceIn(0f, 0.1f); lastObjTime = time
        lv.checkpoints.forEachIndexed { i, c ->
            val on = (sim.cpFlags shr i) and 1L != 0L
            // a freshly reached flag is hoisted up the mast
            if (on && (lastCpFlags shr i) and 1L == 0L && lastCpLevel === lv) cpRaise[i] = 0f
            val rz = cpRaise[i]
            if (rz != null) { val nz = rz + dtO / 0.7f; if (nz >= 1f) cpRaise.remove(i) else cpRaise[i] = nz }
            val hoist = rz?.let { val e = 1f - (1f - it) * (1f - it) * (1f - it); (1f - e) * 1.4f } ?: 0f
            val bx0 = c.x + 0.3f; val base = c.y + 1f; val top = c.y - 0.95f + hoist
            g.fillOval(bx0 - 0.3f, base - 0.06f, 0.6f, 0.12f, Fill.radial(bx0, base, 0.3f, Col.argb(120, 0, 0, 0), Col.argb(0, 0, 0, 0)))
            // the calm around the flag: guns will not aim here
            g.setAdditive(true)
            val zr = Sim.SAFE_R; val zc = c.x + 0.5f
            g.fillOval(zc - zr, base - 0.75f, zr * 2, 0.9f, Fill.radial(zc, base - 0.1f, zr, Col.argb(if (on) 60 else 34, 120, 255, 170), Col.argb(0, 120, 255, 170)))
            g.setAdditive(false)
            g.strokeOval(zc - zr, base - 0.12f, zr * 2, 0.24f, 0.025f, Col.argb(if (on) 120 else 60, 140, 255, 190))
            PropArt.mast(g).draw(g, bx0, base)
            // the banner ripples in the draft
            val bc = if (on) Col.rgb(0x46D68A) else Col.rgb(0x6A6E78)
            val m = 8
            for (k in 0..m) {
                val t = k / m.toFloat()
                xs[k] = bx0 + 0.03f + t * 0.55f; ys[k] = top + 0.02f + sin(time * 4f - t * 5f + i) * 0.04f * t
            }
            for (k in 0..m) { xs[m + 1 + k] = xs[m - k]; ys[m + 1 + k] = ys[m - k] + 0.34f - (m - k) / m.toFloat() * 0.06f }
            g.fillPoly(xs, ys, 2 * m + 2, Fill.linear(bx0, top, Col.lighten(bc, 0.2f), bx0 + 0.6f, top + 0.3f, Col.darken(bc, 0.35f)))
            if (on) {
                g.setAdditive(true)
                val lx = bx0; val ly = c.y - 1.02f
                g.fillOval(lx - 0.5f, ly - 0.5f, 1f, 1f, Fill.radial(lx, ly, 0.5f, Col.argb(120, 160, 255, 190), Col.argb(0, 160, 255, 190)))
                g.setAdditive(false)
                g.fillOval(lx - 0.06f, ly - 0.06f, 0.12f, 0.12f, Fill.radial(lx, ly, 0.06f, Col.WHITE, Col.rgb(0x8AF0B0)))
            } else g.fillOval(bx0 - 0.04f, c.y - 1.06f, 0.08f, 0.08f, Fill.solid(Col.rgb(0x3A3E46)))
        }
        lastCpFlags = sim.cpFlags; lastCpLevel = lv
        // the calm at each exit: guns, blades and fire cannot take the finish from you
        for (e in lv.exits) {
            val zr = Sim.SAFE_R; val zc = e.x + 0.5f; val base = e.y + 2f
            g.setAdditive(true)
            g.fillOval(zc - zr, base - 0.75f, zr * 2, 0.9f, Fill.radial(zc, base - 0.1f, zr, Col.argb(40, 120, 255, 170), Col.argb(0, 120, 255, 170)))
            g.setAdditive(false)
            g.strokeOval(zc - zr, base - 0.12f, zr * 2, 0.24f, 0.025f, Col.argb(80, 140, 255, 190))
        }
        // doors: heavy riveted blast doors running in a recessed steel track
        if (doorPrev.size != lv.doors.size * 4) doorPrev = FloatArray(lv.doors.size * 4) { -1f }
        lv.doors.forEachIndexed { i, d ->
            val c = chColor(d.ch)
            val vertical = d.w <= d.h
            // the track: a dark recess with bolted edges, visible when the door is open
            g.fillRect(d.x, d.y, d.w, d.h, Fill.solid(Col.argb(110, 8, 10, 14)))
            if (vertical) { g.fillRect(d.x + d.w * 0.42f, d.y, d.w * 0.16f, d.h, Fill.solid(Col.argb(160, 4, 5, 8))) }
            else g.fillRect(d.x, d.y + d.h * 0.42f, d.w, d.h * 0.16f, Fill.solid(Col.argb(160, 4, 5, 8)))
            val open = !sim.doorRect(i, tmp)
            if (open) { doorPrev[i * 4] = -1f; return@forEachIndexed }
            val (x, y, w, h) = tmp
            // dust and sparks where the moving edge scrapes the track
            val pi = i * 4
            if (doorPrev[pi] >= 0f && (abs(doorPrev[pi + 2] - w) > 0.003f || abs(doorPrev[pi + 3] - h) > 0.003f)) {
                if (vertical) { particles.dust(x + w / 2, y + h, 1, 0.8f); if (particles.rnd() < 0.3f) particles.add(x + particles.rnd() * w, y + h, (particles.rnd() - 0.5f) * 3f, -1.5f - particles.rnd() * 2f, 0.35f, 0.025f, Col.rgb(0xFFC060), 12f) }
                else { particles.dust(x + w, y + h, 1, 0.6f); if (particles.rnd() < 0.3f) particles.add(x + w, y + particles.rnd() * h, 1.5f, -1f - particles.rnd() * 2f, 0.35f, 0.025f, Col.rgb(0xFFC060), 12f) }
            }
            doorPrev[pi] = x; doorPrev[pi + 1] = y; doorPrev[pi + 2] = w; doorPrev[pi + 3] = h
            g.save(); g.clipRect(x, y, w, h)
            // brushed steel body with grime collecting low down
            g.fillRect(x, y, w, h, Fill.linear(x, y, Col.rgb(0x6A7280), x + w, y, Col.rgb(0x3C424C)))
            var ty2 = d.y
            while (ty2 < d.y + d.h) { var tx3 = d.x; while (tx3 < d.x + d.w) { g.drawImage(objTex(g, "plate"), tx3, ty2, 1f, 1f, 0.55f); tx3 += 1f }; ty2 += 1f }
            g.fillRect(x, y + h * 0.6f, w, h * 0.4f, Fill.linear(x, y + h * 0.6f, Col.argb(0, 40, 30, 20), x, y + h, Col.argb(110, 40, 30, 20)))
            // reinforcing ribs and panel seams
            if (vertical) {
                for (rb in 0..1) {
                    val rx = d.x + d.w * (0.18f + rb * 0.64f) - 0.05f
                    g.fillRect(rx, d.y, 0.1f, d.h, Fill.linear(rx, d.y, Col.rgb(0x8A929E), rx + 0.1f, d.y, Col.rgb(0x30343C)))
                }
                var sy2 = d.y + 0.5f
                while (sy2 < d.y + d.h) { g.line(d.x, sy2, d.x + d.w, sy2, 0.025f, Col.argb(160, 16, 18, 22)); g.line(d.x, sy2 + 0.02f, d.x + d.w, sy2 + 0.02f, 0.012f, Col.argb(70, 255, 255, 255)); sy2 += 1f }
            } else {
                for (rb in 0..1) {
                    val ry = d.y + d.h * (0.18f + rb * 0.64f) - 0.05f
                    g.fillRect(d.x, ry, d.w, 0.1f, Fill.linear(d.x, ry, Col.rgb(0x8A929E), d.x, ry + 0.1f, Col.rgb(0x30343C)))
                }
                var sx2 = d.x + 0.5f
                while (sx2 < d.x + d.w) { g.line(sx2, d.y, sx2, d.y + d.h, 0.025f, Col.argb(160, 16, 18, 22)); sx2 += 1f }
            }
            // rivets along the edges
            val rv = 0.25f
            var q = 0f
            while (q < (if (vertical) d.h else d.w) - 0.05f) {
                for (e2 in 0..1) {
                    val (rx0, ry0) = if (vertical) (d.x + (if (e2 == 0) 0.08f else d.w - 0.08f)) to (d.y + 0.12f + q) else (d.x + 0.12f + q) to (d.y + (if (e2 == 0) 0.08f else d.h - 0.08f))
                    g.fillOval(rx0 - 0.03f, ry0 - 0.03f, 0.06f, 0.06f, Fill.radial(rx0 - 0.01f, ry0 - 0.01f, 0.035f, Col.rgb(0xD8DEE8), Col.rgb(0x3A3E46)))
                }
                q += rv
            }
            // worn hazard stripes on the leading edge
            val hz = 0.2f
            if (vertical) {
                val hy = d.y + d.h - hz
                var hx = d.x - 0.3f
                while (hx < d.x + d.w) {
                    xs[0] = hx; ys[0] = hy + hz; xs[1] = hx + 0.12f; ys[1] = hy + hz; xs[2] = hx + 0.12f + hz; ys[2] = hy; xs[3] = hx + hz; ys[3] = hy
                    g.fillPoly(xs, ys, 4, Fill.solid(Col.argb(200, 230, 170, 30))); hx += 0.24f
                }
                g.fillRect(d.x, hy, d.w, hz, Fill.solid(Col.argb(60, 20, 16, 10)))
            } else {
                val hx = d.x + d.w - hz
                var hy = d.y - 0.3f
                while (hy < d.y + d.h) {
                    xs[0] = hx; ys[0] = hy; xs[1] = hx + hz; ys[1] = hy + hz; xs[2] = hx + hz; ys[2] = hy + hz + 0.12f; xs[3] = hx; ys[3] = hy + 0.12f
                    g.fillPoly(xs, ys, 4, Fill.solid(Col.argb(200, 230, 170, 30))); hy += 0.24f
                }
            }
            // scratches
            for (sc in 0 until 6) {
                val s0x = d.x + hash(i, sc, 501) * d.w; val s0y = d.y + hash(i, sc, 502) * d.h
                g.line(s0x, s0y, s0x + 0.15f * hash(i, sc, 503), s0y + 0.05f, 0.008f, Col.argb(90, 230, 235, 245))
            }
            g.restore()
            // status light strip in the door's channel colour
            g.setAdditive(true)
            if (vertical) {
                val lx = x + w / 2
                g.fillRect(lx - 0.035f, y + 0.1f, 0.07f, h - 0.3f, Fill.solid(Col.alpha(c, 0.9f)))
                g.fillRect(lx - 0.2f, y + 0.1f, 0.4f, h - 0.3f, Fill.linear(lx - 0.2f, y, Col.withA(c, 0), lx, y, Col.alpha(c, 0.3f)))
                g.fillRect(lx, y + 0.1f, 0.2f, h - 0.3f, Fill.linear(lx, y, Col.alpha(c, 0.3f), lx + 0.2f, y, Col.withA(c, 0)))
            } else {
                val ly = y + h / 2
                g.fillRect(x + 0.1f, ly - 0.035f, w - 0.3f, 0.07f, Fill.solid(Col.alpha(c, 0.9f)))
            }
            g.setAdditive(false)
            // bevelled outline: light top-left, dark bottom-right
            g.line(x, y, x + w, y, 0.03f, Col.argb(120, 255, 255, 255)); g.line(x, y, x, y + h, 0.03f, Col.argb(90, 255, 255, 255))
            g.line(x, y + h, x + w, y + h, 0.04f, Col.argb(170, 0, 0, 0)); g.line(x + w, y, x + w, y + h, 0.04f, Col.argb(150, 0, 0, 0))
            if (d.need > 1) {
                g.fillRoundRect(x + w / 2 - 0.25f, y + 0.18f, 0.5f, 0.36f, 0.06f, Fill.solid(Col.rgb(0x1A1C22)))
                g.text("×${d.need}", x + w / 2, y + 0.45f, 0.3f, Col.lighten(c, 0.4f), 1, true)
            }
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
            // soft contact shadow below, then the girder itself
            g.fillRoundRect(x + 0.04f, y + 0.18f, p.w, p.h, 0.15f, Fill.linear(x, y + 0.18f, Col.argb(110, 0, 0, 0), x, y + 0.18f + p.h, Col.argb(0, 0, 0, 0)))
            PropArt.platform(g, p.w.toInt().coerceAtLeast(1)).draw(g, x, y)
            val active = sim.active(p)
            g.setAdditive(true)
            for (k in 0 until p.w.toInt()) {
                val lx = x + k + 0.5f; val ly = y + 0.27f
                val a = if (active) 0.9f + 0.1f * sin(time * 6f + k) else 0.25f
                g.fillRoundRect(lx - 0.1f, ly - 0.035f, 0.2f, 0.07f, 0.035f, Fill.solid(Col.alpha(c, a)))
                if (active) g.fillOval(lx - 0.35f, ly - 0.2f, 0.7f, 0.4f, Fill.radial(lx, ly, 0.35f, Col.alpha(c, 0.35f), Col.withA(c, 0)))
            }
            g.setAdditive(false)
        }
        // boxes
        lv.boxes.forEachIndexed { i, b ->
            val x = lerpSnap(sim.prevBx[i], sim.bx[i]); val y = lerpSnap(sim.prevBy[i], sim.by[i])
            g.fillOval(x - 0.08f, y + b.h - 0.08f, b.w + 0.16f, 0.2f, Fill.radial(x + b.w / 2, y + b.h, b.w * 0.62f, Col.argb(140, 0, 0, 0), Col.argb(0, 0, 0, 0)))
            if (b.heavy) PropArt.heavyCrate(g).draw(g, x, y) else PropArt.crate(g).draw(g, x, y)
        }
        // plates
        lv.plates.forEachIndexed { i, o ->
            val c = chColor(o.ch)
            val down = sim.plateDown[i]
            val wI = o.w.toInt().coerceAtLeast(1)
            PropArt.platePad(g, wI, c).draw(g, o.x, o.y + if (down) 0.06f else 0f)
            PropArt.plateBase(g, wI).draw(g, o.x, o.y)
            if (down) { g.setAdditive(true); g.fillOval(o.x - 0.2f, o.y + 0.5f, o.w + 0.4f, 0.8f, Fill.radial(o.x + o.w / 2, o.y + 0.9f, o.w * 0.7f, Col.alpha(c, 0.5f), Col.withA(c, 0))); g.setAdditive(false) }
        }
        // levers
        lv.levers.forEachIndexed { i, o ->
            val c = chColor(o.ch)
            val cx = o.x + 0.5f; val by = o.y + 1f
            val a = if (sim.leverOn[i]) 0.6f else -0.6f
            // the handle swings with a little overshoot when thrown
            val tgt = if (sim.leverOn[i]) 0.6f else -0.6f
            if (leverAng.size != lv.levers.size * 2) leverAng = FloatArray(lv.levers.size * 2) { if (it % 2 == 0) (if (lv.levers[it / 2].initial) 0.6f else -0.6f) else 0f }
            var av = leverAng[i * 2 + 1]; var aa = leverAng[i * 2]
            av += ((tgt - aa) * 420f - av * 22f) * (1f / 60f); aa += av * (1f / 60f)
            leverAng[i * 2] = aa; leverAng[i * 2 + 1] = av
            g.save(); g.translate(cx, by - 0.15f); g.rotate(aa); PropArt.leverHandle(g, c).draw(g, 0f, 0f); g.restore()
            PropArt.leverBase(g).draw(g, o.x, o.y)
            g.setAdditive(true)
            val lc = if (sim.leverOn[i]) c else Col.darken(c, 0.7f)
            g.fillOval(o.x + 0.72f, by - 0.13f, 0.08f, 0.08f, Fill.solid(lc))
            if (sim.leverOn[i]) g.fillOval(o.x + 0.56f, by - 0.29f, 0.4f, 0.4f, Fill.radial(o.x + 0.76f, by - 0.09f, 0.2f, Col.alpha(c, 0.5f), Col.withA(c, 0)))
            g.setAdditive(false)
        }
        // timed buttons
        lv.buttons.forEachIndexed { i, o ->
            val c = chColor(o.ch)
            val on = sim.buttonT[i] > 0
            val cx = o.x + 0.5f; val by = o.y + 1f
            PropArt.buttonCap(g, c).draw(g, o.x, o.y + if (on) 0.07f else 0f)
            PropArt.buttonBase(g).draw(g, o.x, o.y)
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
            PropArt.fanHousing(g).draw(g, f.x, f.y)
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
            val cx = o.x + 0.5f; val cy = o.y + 0.5f
            PropArt.receiver(g, c, hit).draw(g, o.x, o.y)
            if (hit) { g.setAdditive(true); g.fillOval(cx - 0.8f, cy - 0.8f, 1.6f, 1.6f, Fill.radial(cx, cy, 0.8f, Col.alpha(c, 0.6f), Col.withA(c, 0))); g.setAdditive(false) }
        }
        // laser emitters
        lv.lasers.forEach { o ->
            g.save(); g.translate(o.x + 0.5f, o.y + 0.5f); g.rotate(o.dir * 1.5707964f); PropArt.emitter(g).draw(g, -0.5f, -0.5f); g.restore()
            if (o.ch >= 0) { g.fillOval(o.x + 0.4f, o.y + 0.4f, 0.2f, 0.2f, Fill.radial(o.x + 0.47f, o.y + 0.47f, 0.12f, Col.lighten(chColor(o.ch), 0.4f), chColor(o.ch))) }
            if (o.blinkOn > 0f && sim.diff != Diff.NORMAL) {
                val w = sim.blinkWarn(o)
                g.strokeRoundRect(o.x + 0.08f, o.y + 0.08f, 0.84f, 0.84f, 0.12f, 0.06f, Col.alpha(Col.rgb(0xFFD23A), 0.35f + 0.65f * w * (0.5f + 0.5f * sin(time * 40f))))
            }
        }
        // teleports
        lv.teleports.forEach { o ->
            if (o.kind == 3) return@forEach
            if (o.kind == 1 || o.kind == 2) { drawFakeExit(g, o, time); return@forEach }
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

    /** A false exit: the same arch and vortex as the real one (only its spiral turns the other way). */
    private fun drawFakeExit(g: Gfx, o: ObjDef, time: Float) {
        val el = o.kind - 1
        val col = if (el == ION) Pal.ION else Pal.SPORE
        val ex = o.x; val ey = o.y - 1f
        drawArch(g, ex, ey, Pal.THEMES[0], 7 + el, 1)
        val cx = ex + 0.5f; val cy = ey + 1.15f; val rx = 0.46f; val ry = 0.82f
        g.setAdditive(true)
        g.fillOval(ex - 0.8f, ey - 0.4f, 2.6f, 3f, Fill.radial(cx, cy, 1.5f, Col.alpha(col, 0.18f), Col.withA(col, 0)))
        g.setAdditive(false)
        g.fillRoundRect(ex + 0.02f, ey + 0.05f, 0.96f, 1.95f, 0.48f, Fill.radial(cx, cy, 1f, Col.darken(col, 0.92f), Col.darken(col, 0.6f)))
        g.setAdditive(true)
        val dir = if (el == ION) -1f else 1f
        for (arm in 0 until 3) {
            val rot = time * 1.1f * dir + arm * 2.094f
            for (q in 0 until 8) { val t = q / 7f; val r = 0.08f + t * 0.92f; val a = rot + dir * t * 3.4f; armX[q] = cx + cos(a) * rx * r; armY[q] = cy + sin(a) * ry * r }
            g.strokePoly(armX, armY, 8, false, 0.05f, Col.alpha(Col.lighten(col, 0.4f), 0.32f))
        }
        g.strokeRoundRect(ex + 0.05f, ey + 0.08f, 0.9f, 1.89f, 0.45f, 0.025f, Col.alpha(Col.lighten(col, 0.6f), 0.6f))
        g.setAdditive(false)
        if (el == ION) bolt(g, cx, ey - 0.25f, 0.13f, Col.alpha(Col.lighten(col, 0.6f), 0.7f)) else leaf(g, cx, ey - 0.25f, 0.12f, Col.alpha(Col.lighten(col, 0.6f), 0.7f))
    }

    /** Stalactites, saws on rails and swinging blades. */
    private fun drawTraps(g: Gfx, sim: Sim, time: Float) {
        val lv = sim.level
        // stalactites: shake, drop, smash, then slowly grow back
        lv.fallers.forEachIndexed { i, f ->
            val st = sim.fallState[i]
            val shake = if (st > 0) sin(time * 90f) * 0.03f else 0f
            val grow = if (st < -1) ((st + 242) / 240f).coerceIn(0f, 1f).let { if (it > 0.75f) (it - 0.75f) / 0.25f else 0f } else 1f
            val y0 = if (st == -1) sim.fallY[i] else f.y
            if (grow <= 0f) return@forEachIndexed
            val cx = f.x + 0.5f + shake; val len = 0.95f * grow
            xs[0] = cx - 0.3f; ys[0] = y0; xs[1] = cx + 0.32f; ys[1] = y0; xs[2] = cx + 0.08f; ys[2] = y0 + len * 0.6f; xs[3] = cx; ys[3] = y0 + len; xs[4] = cx - 0.1f; ys[4] = y0 + len * 0.55f
            g.fillPoly(xs, ys, 5, Fill.linear(cx - 0.3f, y0, Col.rgb(0x8A8A98), cx + 0.3f, y0 + len, Col.rgb(0x2E2E3A)))
            g.line(cx - 0.18f, y0 + 0.05f, cx - 0.04f, y0 + len * 0.7f, 0.025f, Col.argb(110, 255, 255, 255))
            g.strokePoly(xs, ys, 5, true, 0.02f, Col.argb(150, 10, 10, 16))
            if (st > 0) for (k in 0 until 2) { val dx = (hash(k, (time * 30).toInt(), i) - 0.5f) * 0.4f; g.fillOval(cx + dx - 0.02f, y0 - 0.02f + k * 0.05f, 0.04f, 0.04f, Fill.solid(Col.rgb(0x9A968C))) }
        }
        // saws: a rail and a spinning toothed blade
        lv.saws.forEachIndexed { i, o ->
            g.line(o.x, o.y, o.x + o.dx, o.y + o.dy, 0.08f, Col.rgb(0x22242A))
            g.line(o.x, o.y, o.x + o.dx, o.y + o.dy, 0.025f, Col.rgb(0x6A707C))
            for (e in 0..1) g.fillOval(o.x + o.dx * e - 0.07f, o.y + o.dy * e - 0.07f, 0.14f, 0.14f, Fill.radial(o.x + o.dx * e, o.y + o.dy * e, 0.07f, Col.rgb(0xA0A6B0), Col.rgb(0x30343C)))
            val sx = sim.sawX(i); val sy = sim.sawY(i)
            g.save(); g.translate(sx, sy); g.rotate(time * 22f)
            val n = 14
            for (k in 0 until n) {
                val a0 = k * 6.2831855f / n; val a1 = a0 + 6.2831855f / n * 0.55f
                xs[0] = cos(a0) * 0.36f; ys[0] = sin(a0) * 0.36f; xs[1] = cos(a0 + 0.12f) * 0.46f; ys[1] = sin(a0 + 0.12f) * 0.46f; xs[2] = cos(a1) * 0.36f; ys[2] = sin(a1) * 0.36f
                g.fillPoly(xs, ys, 3, Fill.solid(Col.rgb(0xC8CED8)))
            }
            g.fillOval(-0.38f, -0.38f, 0.76f, 0.76f, Fill.radial(-0.1f, -0.12f, 0.45f, Col.rgb(0xE8ECF2), Col.rgb(0x5A606C)))
            for (k in 0 until 6) { val a = k * 1.047f; g.line(cos(a) * 0.1f, sin(a) * 0.1f, cos(a + 0.6f) * 0.3f, sin(a + 0.6f) * 0.3f, 0.02f, Col.argb(120, 40, 44, 52)) }
            g.fillOval(-0.08f, -0.08f, 0.16f, 0.16f, Fill.radial(0f, 0f, 0.08f, Col.rgb(0x8A909A), Col.rgb(0x2A2E36)))
            g.restore()
            g.strokeOval(sx - 0.44f, sy - 0.44f, 0.88f, 0.88f, 0.03f, Col.argb(70, 255, 255, 255))   // motion blur of the teeth
        }
        // pendulums: a chain from the anchor and a heavy crescent blade
        lv.pendulums.forEachIndexed { i, o ->
            val bx = sim.pendX(i); val by = sim.pendY(i); val a = sim.pendAngle(i)
            g.fillOval(o.x - 0.12f, o.y - 0.12f, 0.24f, 0.24f, Fill.radial(o.x, o.y, 0.12f, Col.rgb(0xA0A6B0), Col.rgb(0x2A2E36)))
            val links = (o.range / 0.16f).toInt()
            for (k in 0 until links) {
                val t0 = k / links.toFloat(); val t1 = (k + 1) / links.toFloat()
                val x0 = o.x + (bx - o.x) * t0; val y0 = o.y + (by - o.y) * t0; val x1 = o.x + (bx - o.x) * t1; val y1 = o.y + (by - o.y) * t1
                if (k % 2 == 0) g.line(x0, y0, x1, y1, 0.05f, Col.rgb(0x4A4E56)) else { g.strokeOval((x0 + x1) / 2 - 0.05f, (y0 + y1) / 2 - 0.05f, 0.1f, 0.1f, 0.022f, Col.rgb(0x8A909A)) }
            }
            g.save(); g.translate(bx, by); g.rotate(-a)
            for (q in 0..10) { val t = q / 10f; val an = 3.14159f * (0.15f + 0.7f * t); xs[q] = cos(an) * 0.48f; ys[q] = sin(an) * 0.36f - 0.06f }
            for (q in 0..10) { val t = 1f - q / 10f; val an = 3.14159f * (0.15f + 0.7f * t); xs[11 + q] = cos(an) * 0.3f; ys[11 + q] = sin(an) * 0.16f - 0.06f }
            g.fillPoly(xs, ys, 22, Fill.linear(-0.4f, 0f, Col.rgb(0xDDE2EA), 0.4f, 0.3f, Col.rgb(0x5A606A)))
            g.strokePoly(xs, ys, 22, true, 0.015f, Col.argb(160, 20, 22, 28))
            g.fillRect(-0.06f, -0.12f, 0.12f, 0.14f, Fill.solid(Col.rgb(0x3A3E46)))
            g.restore()
        }
    }

    // ------------------------------------------------------------------ guns and rotating hazards
    private val boltTmp = FloatArray(64)

    /** A toothed circular saw blade, spinning. */
    private fun blade(g: Gfx, x: Float, y: Float, rot: Float, r: Float) {
        g.save(); g.translate(x, y); g.rotate(rot)
        val n = 16
        for (k in 0 until n) {
            val a0 = k * 6.2831855f / n; val a1 = a0 + 6.2831855f / n * 0.55f
            xs[0] = cos(a0) * r * 0.8f; ys[0] = sin(a0) * r * 0.8f; xs[1] = cos(a0 + 0.12f) * r; ys[1] = sin(a0 + 0.12f) * r; xs[2] = cos(a1) * r * 0.8f; ys[2] = sin(a1) * r * 0.8f
            g.fillPoly(xs, ys, 3, Fill.solid(Col.rgb(0xC8CED8)))
        }
        val rr = r * 0.82f
        g.fillOval(-rr, -rr, rr * 2, rr * 2, Fill.radial(-rr * 0.3f, -rr * 0.3f, rr * 1.2f, Col.rgb(0xE8ECF2), Col.rgb(0x545A66)))
        for (k in 0 until 7) { val a = k * 0.8975979f; g.line(cos(a) * rr * 0.25f, sin(a) * rr * 0.25f, cos(a + 0.6f) * rr * 0.8f, sin(a + 0.6f) * rr * 0.8f, 0.02f, Col.argb(120, 40, 44, 52)) }
        g.strokeOval(-rr * 0.55f, -rr * 0.55f, rr * 1.1f, rr * 1.1f, 0.012f, Col.argb(70, 255, 255, 255))
        g.fillOval(-rr * 0.22f, -rr * 0.22f, rr * 0.44f, rr * 0.44f, Fill.radial(0f, 0f, rr * 0.22f, Col.rgb(0x8A909A), Col.rgb(0x2A2E36)))
        g.restore()
        g.strokeOval(x - r, y - r, r * 2, r * 2, 0.03f, Col.argb(60, 255, 255, 255))   // motion blur of the teeth
    }

    /** A riveted steel mounting plate. */
    private fun mountPlate(g: Gfx, cx: Float, cy: Float, r: Float) {
        g.fillRoundRect(cx - r + 0.04f, cy - r + 0.06f, r * 2, r * 2, 0.12f, Fill.solid(Col.argb(90, 0, 0, 0)))
        PropArt.gunMount(g).draw(g, cx, cy); return
    }
    private fun mountPlateOld(g: Gfx, cx: Float, cy: Float, r: Float) {
        g.fillRoundRect(cx - r + 0.04f, cy - r + 0.06f, r * 2, r * 2, 0.12f, Fill.solid(Col.argb(90, 0, 0, 0)))
        g.fillRoundRect(cx - r, cy - r, r * 2, r * 2, 0.12f, Fill.linear(cx - r, cy - r, Col.rgb(0x6E747E), cx + r, cy + r, Col.rgb(0x262A32)))
        g.strokeRoundRect(cx - r, cy - r, r * 2, r * 2, 0.12f, 0.02f, Col.argb(120, 220, 230, 240))
        for (k in 0 until 4) {
            val rx = cx + (if (k % 2 == 0) -1 else 1) * (r - 0.1f); val ry = cy + (if (k < 2) -1 else 1) * (r - 0.1f)
            g.fillOval(rx - 0.035f, ry - 0.035f, 0.07f, 0.07f, Fill.radial(rx - 0.01f, ry - 0.01f, 0.04f, Col.rgb(0xC8CCD4), Col.rgb(0x30343C)))
        }
    }

    /** A gun barrel along +x from the origin (already rotated). */
    private fun barrel(g: Gfx, len: Float, w: Float) { PropArt.barrel(g, len, w).draw(g, 0f, 0f) }
    private fun barrelOld(g: Gfx, len: Float, w: Float) {
        g.fillRoundRect(0f, -w / 2, len, w, w * 0.3f, Fill.linear(0f, -w / 2, Col.rgb(0x9AA0AA), 0f, w / 2, Col.rgb(0x1E2228)))
        g.line(0.05f, -w * 0.25f, len - 0.04f, -w * 0.25f, 0.012f, Col.argb(140, 255, 255, 255))
        g.fillRoundRect(len - 0.1f, -w * 0.62f, 0.1f, w * 1.24f, 0.03f, Fill.linear(len - 0.1f, -w * 0.6f, Col.rgb(0x7A808A), len - 0.1f, w * 0.6f, Col.rgb(0x22262C)))
        g.fillOval(len - 0.04f, -w * 0.28f, 0.06f, w * 0.56f, Fill.solid(Col.rgb(0x08080A)))
    }

    private fun drawGuns(g: Gfx, sim: Sim, time: Float) {
        val lv = sim.level
        val t = dt(sim)
        // wall guns and fan guns
        lv.turrets.forEachIndexed { gi, o ->
            val cx = o.x + 0.5f; val cy = o.y + 0.5f
            mountPlate(g, cx, cy, 0.42f)
            val base = dirAngle(o.dir)
            // recoil right after a shot
            var s0 = 0; while (s0 < sim.stGun.size && sim.stGun[s0] != gi) s0++
            val age = if (s0 < sim.stGun.size) ((t + sim.stPh[s0]) % sim.stPer[s0]) else 99f
            val kick = if (age < 8f) (1f - age / 8f) * 0.1f else 0f
            if (o.type == O.SPREAD) {
                val n = o.need.coerceAtLeast(1)
                for (k in 0 until n) {
                    val a = if (n == 1) base else base - o.range / 2 + o.range * k / (n - 1)
                    g.save(); g.translate(cx, cy); g.rotate(a); g.translate(-kick, 0f); barrel(g, 0.58f, 0.13f); g.restore()
                }
                g.fillOval(cx - 0.3f, cy - 0.3f, 0.6f, 0.6f, Fill.radial(cx - 0.1f, cy - 0.12f, 0.38f, Col.rgb(0xA8AEB8), Col.rgb(0x2A2E36)))
                g.strokeOval(cx - 0.3f, cy - 0.3f, 0.6f, 0.6f, 0.02f, Col.argb(160, 10, 10, 14))
            } else {
                g.save(); g.translate(cx, cy); g.rotate(base); g.translate(-kick, 0f)
                g.fillRoundRect(-0.28f, -0.22f, 0.4f, 0.44f, 0.08f, Fill.linear(0f, -0.22f, Col.rgb(0x8A909A), 0f, 0.22f, Col.rgb(0x2A2E36)))
                for (k in 0 until 3) g.line(-0.22f + k * 0.12f, -0.2f, -0.22f + k * 0.12f, 0.2f, 0.02f, Col.argb(140, 20, 22, 28))   // cooling fins
                barrel(g, 0.62f, 0.17f)
                g.restore()
            }
            // warning lamp
            val ch = if (s0 < sim.stGun.size) sim.charge(s0, t) else 0f
            g.fillOval(cx - 0.06f, cy - 0.06f, 0.12f, 0.12f, Fill.radial(cx, cy, 0.06f, Col.mix(Col.rgb(0x501010), Col.rgb(0xFF6040), ch), Col.rgb(0x200808)))
        }
        // aimed guns: a turning head on a plate
        lv.sentries.forEachIndexed { i, o ->
            val cx = o.x + 0.5f; val cy = o.y + 0.5f
            mountPlate(g, cx, cy, 0.42f)
            val per = o.time * 60f
            val kick = if (sim.sentT[i] < 8) (1f - sim.sentT[i] / 8f) * 0.12f else 0f
            g.save(); g.translate(cx, cy); g.rotate(sim.sentA[i]); g.translate(-kick, 0f)
            barrel(g, 0.72f, 0.12f)
            g.fillRoundRect(0.1f, -0.11f, 0.26f, 0.06f, 0.02f, Fill.solid(Col.rgb(0x30343C)))   // scope
            g.restore()
            g.save(); g.translate(cx, cy); g.rotate(sim.sentA[i]); PropArt.sentryHead(g).draw(g, 0f, 0f); g.restore()
            val eye = if (sim.sentSee[i]) 0.4f + 0.6f * (sim.sentT[i] / per).coerceIn(0f, 1f) else 0.15f
            val ex = cx + cos(sim.sentA[i]) * 0.12f; val ey = cy + sin(sim.sentA[i]) * 0.12f
            g.fillOval(ex - 0.09f, ey - 0.09f, 0.18f, 0.18f, Fill.radial(ex - 0.02f, ey - 0.02f, 0.1f, Col.mix(Col.rgb(0x401010), Col.rgb(0xFF3030), eye), Col.rgb(0x100404)))
            g.fillOval(ex - 0.04f, ey - 0.05f, 0.04f, 0.03f, Fill.solid(Col.argb(200, 255, 255, 255)))
        }
        // rocket launchers and rockets
        lv.rockets.forEachIndexed { i, o ->
            val cx = o.x + 0.5f; val cy = o.y + 0.5f
            mountPlate(g, cx, cy, 0.44f)
            g.save(); g.translate(cx, cy); g.rotate(dirAngle(o.dir))
            PropArt.rocketPod(g).draw(g, 0f, 0f)
            if (sim.rkLife[i] <= 0 && sim.rkCool[i] < 40) {
                // the next rocket sliding into the tube
                g.fillOval(0.48f, -0.1f, 0.14f, 0.2f, Fill.radial(0.55f, 0f, 0.1f, Col.rgb(0xE04030), Col.rgb(0x601010)))
            }
            g.restore()
            if (sim.rkLife[i] > 0) {
                val rx = sim.rkX[i]; val ry = sim.rkY[i]; val a = sim.rkA[i]
                g.save(); g.translate(rx, ry); g.rotate(a)
                g.fillRoundRect(-0.3f, -0.08f, 0.48f, 0.16f, 0.05f, Fill.linear(0f, -0.08f, Col.rgb(0xF2F2EE), 0f, 0.08f, Col.rgb(0x8A8A86)))
                xs[0] = 0.18f; ys[0] = -0.08f; xs[1] = 0.34f; ys[1] = 0f; xs[2] = 0.18f; ys[2] = 0.08f
                g.fillPoly(xs, ys, 3, Fill.linear(0.18f, -0.08f, Col.rgb(0xFF5040), 0.18f, 0.08f, Col.rgb(0x801818)))
                for (sgn in intArrayOf(-1, 1)) {
                    xs[0] = -0.3f; ys[0] = 0.08f * sgn; xs[1] = -0.36f; ys[1] = 0.18f * sgn; xs[2] = -0.18f; ys[2] = 0.08f * sgn
                    g.fillPoly(xs, ys, 3, Fill.solid(Col.rgb(0xB02020)))
                }
                g.fillRect(-0.05f, -0.08f, 0.05f, 0.16f, Fill.solid(Col.rgb(0x202020)))
                g.restore()
                // smoke left behind
                if (particles.rnd() < 0.8f) particles.add(rx - cos(a) * 0.35f, ry - sin(a) * 0.35f, (particles.rnd() - 0.5f) * 0.4f, -0.3f - particles.rnd() * 0.3f, 1.4f, 0.1f + particles.rnd() * 0.06f, Col.argb(110, 170, 170, 176), -0.2f, 1)
            }
        }
        // fire chains: the hub (the fire itself is drawn in the glow pass)
        for (o in lv.firebars) {
            g.fillOval(o.x - 0.32f, o.y - 0.32f, 0.64f, 0.64f, Fill.radial(o.x - 0.1f, o.y - 0.1f, 0.4f, Col.rgb(0x7A5A48), Col.rgb(0x20140E)))
            g.strokeOval(o.x - 0.32f, o.y - 0.32f, 0.64f, 0.64f, 0.025f, Col.argb(160, 255, 170, 90))
            g.fillOval(o.x - 0.1f, o.y - 0.1f, 0.2f, 0.2f, Fill.radial(o.x, o.y, 0.1f, Col.rgb(0xFFD080), Col.rgb(0x803010)))
        }
        // sweeping laser emitters
        for (o in lv.spinLasers) {
            val a0 = sim.spinAngle(o, t)
            g.fillOval(o.x - 0.4f, o.y - 0.4f, 0.8f, 0.8f, Fill.radial(o.x - 0.12f, o.y - 0.14f, 0.5f, Col.rgb(0x9098A4), Col.rgb(0x1A1E24)))
            for (b in 0 until o.need) {
                val a = a0 + b * 6.2831855f / o.need
                g.save(); g.translate(o.x, o.y); g.rotate(a)
                g.fillRoundRect(0.12f, -0.1f, 0.34f, 0.2f, 0.05f, Fill.linear(0f, -0.1f, Col.rgb(0xB8BEC8), 0f, 0.1f, Col.rgb(0x2A2E36)))
                g.fillOval(0.38f, -0.07f, 0.1f, 0.14f, Fill.radial(0.43f, 0f, 0.08f, Col.rgb(0xFFE0E0), Pal.LASER))
                g.restore()
            }
            g.fillOval(o.x - 0.16f, o.y - 0.16f, 0.32f, 0.32f, Fill.radial(o.x - 0.04f, o.y - 0.05f, 0.18f, Col.rgb(0xC8CED8), Col.rgb(0x30343C)))
        }
        // windmills of saws
        for (o in lv.sawArms) {
            val a0 = sim.spinAngle(o, t)
            for (arm in 0 until o.need) {
                val a = a0 + arm * 6.2831855f / o.need
                val bx = o.x + cos(a) * o.range; val by = o.y + sin(a) * o.range
                g.line(o.x, o.y + 0.05f, bx, by + 0.05f, 0.2f, Col.argb(80, 0, 0, 0))
                g.line(o.x, o.y, bx, by, 0.17f, Col.rgb(0x2A2E34))
                g.line(o.x, o.y, bx, by, 0.09f, Col.rgb(0x6A707A))
                g.line(o.x, o.y, bx, by, 0.025f, Col.argb(120, 220, 226, 236))
                blade(g, bx, by, time * 20f + arm, 0.56f)
            }
            g.fillOval(o.x - 0.3f, o.y - 0.3f, 0.6f, 0.6f, Fill.radial(o.x - 0.1f, o.y - 0.1f, 0.38f, Col.rgb(0xB0B6C0), Col.rgb(0x22262C)))
            for (k in 0 until 6) { val a = a0 + k * 1.0471976f; g.fillOval(o.x + cos(a) * 0.19f - 0.03f, o.y + sin(a) * 0.19f - 0.03f, 0.06f, 0.06f, Fill.solid(Col.rgb(0x1A1C20))) }
        }
    }

    /** Bolts, tracers, fire and sweeping beams: additive light over the lighting pass. */
    private fun drawGunGlow(g: Gfx, sim: Sim, time: Float) {
        val lv = sim.level
        val t = dt(sim)
        val l0 = viewL; val t0 = viewT; val l1 = viewL + viewW; val t1 = viewT + viewH
        g.setAdditive(true)
        for (s in sim.stX.indices) {
            val ax = sim.stAx[s]; val ay = sim.stAy[s]
            val n = sim.bolts(s, t, boltTmp)
            for (k in 0 until n) {
                val d = boltTmp[k]
                val x = sim.stX[s] + ax * d; val y = sim.stY[s] + ay * d
                if (x < l0 || x > l1 || y < t0 || y > t1) continue
                val tail = min(d, 0.7f)
                g.line(x, y, x - ax * tail, y - ay * tail, 0.2f, Col.argb(60, 255, 120, 40))
                g.line(x, y, x - ax * tail * 0.6f, y - ay * tail * 0.6f, 0.09f, Col.argb(200, 255, 200, 120))
                g.fillOval(x - 0.26f, y - 0.26f, 0.52f, 0.52f, Fill.radial(x, y, 0.26f, Col.argb(150, 255, 150, 60), Col.argb(0, 255, 80, 20)))
                g.fillOval(x - 0.09f, y - 0.09f, 0.18f, 0.18f, Fill.radial(x, y, 0.09f, Col.WHITE, Col.argb(0, 255, 220, 160)))
                // the bolt bursting on the rock
                if (d > sim.stRange[s] - sim.stSpd[s] * 2f && particles.rnd() < 0.7f)
                    particles.burst(x, y, 4, 3f, 0.25f, 0.035f, Col.rgb(0xFFC070), 6f)
            }
            // muzzle charging up
            val ch = sim.charge(s, t)
            if (ch > 0f) { val mx = sim.stX[s]; val my = sim.stY[s]; val r = 0.1f + 0.18f * ch; g.fillOval(mx - r, my - r, r * 2, r * 2, Fill.radial(mx, my, r, Col.argb((200 * ch).toInt(), 255, 170, 90), Col.argb(0, 255, 80, 20))) }
            val age = (t + sim.stPh[s]) % sim.stPer[s]
            if (age < 4f) { val mx = sim.stX[s] + ax * 0.15f; val my = sim.stY[s] + ay * 0.15f; val r = 0.5f * (1f - age / 4f); g.fillOval(mx - r, my - r, r * 2, r * 2, Fill.radial(mx, my, r, Col.argb(230, 255, 230, 180), Col.argb(0, 255, 120, 40))) }
        }
        // aimed guns: the laser sight hardens as the shot comes, then a tracer
        lv.sentries.forEachIndexed { i, o ->
            if (!sim.sentSee[i]) return@forEachIndexed
            val cx = o.x + 0.5f; val cy = o.y + 0.5f; val a = sim.sentA[i]
            val ax = cos(a); val ay = sin(a)
            val len = sim.rayLen(cx + ax * 0.7f, cy + ay * 0.7f, ax, ay, 25f)
            val k = (sim.sentT[i] / (o.time * 60f)).coerceIn(0f, 1f)
            val al = (0.15f + 0.6f * k * k) * (if (k > 0.85f) 0.6f + 0.4f * sin(time * 40f) else 1f)
            g.line(cx + ax * 0.7f, cy + ay * 0.7f, cx + ax * (0.7f + len), cy + ay * (0.7f + len), 0.03f, Col.alpha(Pal.LASER, al))
            val ex = cx + ax * (0.7f + len); val ey = cy + ay * (0.7f + len)
            g.fillOval(ex - 0.08f, ey - 0.08f, 0.16f, 0.16f, Fill.radial(ex, ey, 0.08f, Col.alpha(Col.WHITE, al), Col.withA(Pal.LASER, 0)))
        }
        for (k in sim.sbLife.indices) {
            if (sim.sbLife[k] <= 0) continue
            val x = sim.sbX[k] + sim.sbVX[k] * (alpha - 1f); val y = sim.sbY[k] + sim.sbVY[k] * (alpha - 1f)
            g.line(x, y, x - sim.sbVX[k] * 5f, y - sim.sbVY[k] * 5f, 0.07f, Col.argb(180, 255, 230, 170))
            g.fillOval(x - 0.12f, y - 0.12f, 0.24f, 0.24f, Fill.radial(x, y, 0.12f, Col.WHITE, Col.argb(0, 255, 200, 120)))
        }
        // rocket exhaust
        lv.rockets.indices.forEach { i ->
            if (sim.rkLife[i] <= 0) return@forEach
            val a = sim.rkA[i]; val x = sim.rkX[i] - cos(a) * 0.36f; val y = sim.rkY[i] - sin(a) * 0.36f
            val f = 0.8f + 0.2f * sin(time * 50f + i)
            val ex = x - cos(a) * 0.45f * f; val ey = y - sin(a) * 0.45f * f
            g.line(x, y, ex, ey, 0.2f * f, Col.argb(160, 255, 140, 50))
            g.line(x, y, (x + ex) / 2, (y + ey) / 2, 0.1f, Col.argb(230, 255, 240, 200))
            g.fillOval(x - 0.35f, y - 0.35f, 0.7f, 0.7f, Fill.radial(x, y, 0.35f, Col.argb(120, 255, 160, 60), Col.argb(0, 255, 80, 20)))
        }
        // fire chains
        for (o in lv.firebars) {
            if (o.x + o.range < l0 || o.x - o.range > l1 || o.y + o.range < t0 || o.y - o.range > t1) continue
            val a0 = sim.spinAngle(o, t)
            for (arm in 0 until o.need) {
                val a = a0 + arm * 6.2831855f / o.need; val ax = cos(a); val ay = sin(a)
                var r = 0.5f; var q = 0
                while (r <= o.range + 0.01f) {
                    val x = o.x + ax * r; val y = o.y + ay * r
                    val fl = 0.85f + 0.15f * sin(time * 31f + q * 2.3f + arm)
                    // the trailing smear of a fireball moving fast
                    val tx = -ay * sign(o.dx) * min(0.5f, abs(o.dx) * r * 0.1f); val ty = ax * sign(o.dx) * min(0.5f, abs(o.dx) * r * 0.1f)
                    g.line(x, y, x - tx, y - ty, 0.3f, Col.argb(70, 255, 110, 30))
                    g.fillOval(x - 0.4f * fl, y - 0.4f * fl, 0.8f * fl, 0.8f * fl, Fill.radial(x, y, 0.4f * fl, Col.argb(140, 255, 120, 30), Col.argb(0, 255, 60, 10)))
                    g.fillOval(x - 0.2f, y - 0.2f, 0.4f, 0.4f, Fill.radial(x - 0.04f, y - 0.05f, 0.2f, Col.argb(255, 255, 250, 210), Col.argb(60, 255, 150, 40)))
                    if (particles.rnd() < 0.05f) particles.add(x, y, (particles.rnd() - 0.5f) * 0.8f, -0.8f - particles.rnd(), 0.6f, 0.03f, Col.rgb(0xFFB040), -0.5f)
                    r += 0.5f; q++
                }
            }
        }
        // sweeping beams
        for (o in lv.spinLasers) {
            val a0 = sim.spinAngle(o, t)
            for (b in 0 until o.need) {
                val a = a0 + b * 6.2831855f / o.need; val ax = cos(a); val ay = sin(a)
                val len = sim.beamLen(o, a)
                val sx = o.x + ax * 0.46f; val sy = o.y + ay * 0.46f; val ex = o.x + ax * len; val ey = o.y + ay * len
                val w = 0.2f + 0.05f * sin(time * 30f + b)
                g.line(sx, sy, ex, ey, w, Col.alpha(Pal.LASER, 0.32f))
                g.line(sx, sy, ex, ey, w * 0.45f, Col.alpha(Pal.LASER, 0.8f))
                g.line(sx, sy, ex, ey, w * 0.15f, Col.WHITE)
                g.fillOval(ex - 0.28f, ey - 0.28f, 0.56f, 0.56f, Fill.radial(ex, ey, 0.28f, Col.alpha(Col.WHITE, 0.9f), Col.withA(Pal.LASER, 0)))
                if (particles.rnd() < 0.35f) particles.add(ex, ey, (particles.rnd() - 0.5f) * 3f, (particles.rnd() - 0.5f) * 3f, 0.3f, 0.05f, Pal.LASER)
            }
        }
        g.setAdditive(false)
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
                PropArt.mine(g).draw(g, m.x, m.y)
            }
            g.setAdditive(true)
            val lc = if (lamp) Col.rgb(0xFF3030) else Col.rgb(0x501010)
            g.fillOval(cx - 0.05f, by - 0.27f, 0.1f, 0.07f, Fill.solid(lc))
            if (lamp) g.fillOval(cx - 0.45f, by - 0.69f, 0.9f, 0.9f, Fill.radial(cx, by - 0.24f, 0.45f, Col.argb(150, 255, 40, 40), Col.argb(0, 255, 40, 40)))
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
            // hovering: a slight bob and tilt into the direction of travel, thruster flames
            val bob = sin(time * 3.1f + i) * 0.04f
            val tilt = sin(time * 0.9f + i * 2f) * 0.12f
            g.setAdditive(true)
            for (sd in floatArrayOf(-1f, 1f)) { val tx0 = cx + sd * 0.46f; val ty0 = cy + bob + 0.1f; g.fillOval(tx0 - 0.08f, ty0, 0.16f, 0.28f + 0.06f * sin(time * 40f + sd), Fill.radial(tx0, ty0 + 0.05f, 0.18f, Col.argb(200, 255, 170, 90), Col.argb(0, 255, 80, 30))) }
            g.setAdditive(false)
            g.save(); g.translate(cx, cy + bob); g.rotate(tilt); PropArt.drone(g).draw(g, 0f, 0f); g.restore()
            // eye tracks the nearest player
            var tx = sim.px[0] + Phys.PW / 2; var ty = sim.py[0] + Phys.PH / 2
            val ox = sim.px[1] + Phys.PW / 2; val oy = sim.py[1] + Phys.PH / 2
            if ((ox - cx) * (ox - cx) + (oy - cy) * (oy - cy) < (tx - cx) * (tx - cx) + (ty - cy) * (ty - cy)) { tx = ox; ty = oy }
            val dl = sqrt((tx - cx) * (tx - cx) + (ty - cy) * (ty - cy)).coerceAtLeast(0.01f)
            val ex = cx + (tx - cx) / dl * r * 0.22f; val ey = cy + (ty - cy) / dl * r * 0.18f + sin(time * 3.1f + i) * 0.04f
            g.setAdditive(true)
            g.fillOval(ex - 0.2f, ey - 0.2f, 0.4f, 0.4f, Fill.radial(ex, ey, 0.2f, Col.argb(220, 255, 70, 50), Col.argb(0, 255, 40, 30)))
            g.setAdditive(false)
            g.fillOval(ex - 0.075f, ey - 0.075f, 0.15f, 0.15f, Fill.radial(ex - 0.02f, ey - 0.02f, 0.09f, Col.rgb(0xFFE0C0), Col.rgb(0xE02010)))
            g.fillOval(ex - 0.03f, ey - 0.04f, 0.03f, 0.025f, Fill.solid(Col.argb(230, 255, 255, 255)))
        }
    }

    private var doorPrev = FloatArray(0)
    private val armX = FloatArray(8); private val armY = FloatArray(8)

    private fun drawExitsGlow(g: Gfx, sim: Sim, time: Float) {
        for (p in 0..1) {
            val e = sim.level.exits[p]
            val col = if (p == ION) Pal.ION else Pal.SPORE
            val inside = sim.inExit(p)
            val k = if (inside) 1f else 0.45f + 0.1f * sin(time * 2f + p)
            val cx = e.x + 0.5f; val cy = e.y + 1.15f
            val rx = 0.46f; val ry = 0.82f
            val dir = if (p == ION) 1f else -1f
            // light spilling onto the floor and the stones
            g.setAdditive(true)
            g.fillOval(e.x - 0.8f, e.y - 0.4f, 2.6f, 3f, Fill.radial(cx, cy, 1.5f, Col.alpha(col, 0.35f * k), Col.withA(col, 0)))
            g.fillOval(cx - 1f, e.y + 1.88f, 2f, 0.24f, Fill.radial(cx, e.y + 2f, 1f, Col.alpha(col, 0.5f * k), Col.withA(col, 0)))
            g.setAdditive(false)
            // the opening: a deep, dark well rimmed with light
            g.fillRoundRect(e.x + 0.02f, e.y + 0.05f, 0.96f, 1.95f, 0.48f, Fill.radial(cx, cy, 1f, Col.darken(col, 0.92f), Col.darken(col, 0.6f)))
            g.setAdditive(true)
            // three spiral arms turning in, at two speeds for depth
            for (layer in 0..1) for (arm in 0 until 3) {
                val rot = time * (if (layer == 0) 1.1f else 0.6f) * dir + arm * 2.094f + layer * 1f
                // each arm in three continuous strokes: bright and thick near the core, thin and faint outside
                for (part in 0 until 3) {
                    val n = 8
                    for (q in 0 until n) {
                        val t = (part + q / (n - 1f)) / 3f
                        val r = 0.08f + t * 0.92f
                        val a = rot + dir * t * 3.4f
                        armX[q] = cx + cos(a) * rx * r; armY[q] = cy + sin(a) * ry * r
                    }
                    val t = (part + 0.5f) / 3f
                    g.strokePoly(armX, armY, n, false, (0.07f - t * 0.045f) * (1f - layer * 0.4f),
                        Col.alpha(Col.lighten(col, 0.35f + 0.3f * (1f - t)), (0.34f * (1f - t * 0.7f)) * (0.5f + k) * (1f - layer * 0.45f)))
                }
            }
            // motes drawn into the vortex
            for (q in 0 until 14) {
                val ph = ((time * 0.4f + hash(q, p, 40)) % 1f)
                val r = 1f - ph
                val a = hash(q, p, 41) * 6.28f + dir * ph * 5f
                val mx = cx + cos(a) * rx * r * 1.05f; val my = cy + sin(a) * ry * r * 1.05f
                val ma = sin(ph * PI.toFloat()) * (0.6f + 0.4f * k)
                g.fillOval(mx - 0.025f, my - 0.025f, 0.05f, 0.05f, Fill.radial(mx, my, 0.025f, Col.argb((255 * ma).toInt(), 255, 255, 255), Col.withA(col, 0)))
            }
            // the bright core, breathing
            val core = 0.16f + 0.04f * sin(time * 3f + p)
            g.fillOval(cx - core * 2f, cy - core * 3f, core * 4f, core * 6f, Fill.radial(cx, cy, core * 3f, Col.alpha(Col.lighten(col, 0.7f), 0.55f * (0.4f + k)), Col.withA(col, 0)))
            // rim: where the portal meets the stone
            g.strokeRoundRect(e.x + 0.03f, e.y + 0.06f, 0.94f, 1.93f, 0.47f, 0.09f, Col.alpha(col, 0.35f * (0.5f + k)))
            g.strokeRoundRect(e.x + 0.05f, e.y + 0.08f, 0.9f, 1.89f, 0.45f, 0.025f, Col.alpha(Col.lighten(col, 0.6f), 0.7f * (0.5f + k)))
            // runes carved into the keystone and pillars glow in a slow wave
            for (rn in 0 until 5) {
                val (gx, gy) = when (rn) { 0 -> cx to e.y - 0.25f; 1 -> e.x - 0.15f to e.y + 0.85f; 2 -> e.x + 1.15f to e.y + 0.85f; 3 -> e.x - 0.15f to e.y + 1.35f; else -> e.x + 1.15f to e.y + 1.35f }
                val ga = (0.35f + 0.65f * (0.5f + 0.5f * sin(time * 2.2f - rn * 0.9f))) * (0.4f + 0.6f * k)
                val gc = Col.alpha(Col.lighten(col, 0.5f), ga)
                val sz = if (rn == 0) 0.11f else 0.07f
                when ((rn + p) % 3) {
                    0 -> { g.line(gx, gy - sz, gx, gy + sz, 0.025f, gc); g.line(gx - sz * 0.7f, gy - sz * 0.3f, gx + sz * 0.7f, gy + sz * 0.3f, 0.022f, gc) }
                    1 -> { g.line(gx - sz * 0.6f, gy + sz, gx, gy - sz, 0.022f, gc); g.line(gx, gy - sz, gx + sz * 0.6f, gy + sz, 0.022f, gc); g.line(gx - sz * 0.3f, gy + 0.1f * sz, gx + sz * 0.3f, gy + 0.1f * sz, 0.02f, gc) }
                    else -> { g.strokeOval(gx - sz * 0.6f, gy - sz * 0.6f, sz * 1.2f, sz * 1.2f, 0.022f, gc); g.line(gx, gy - sz, gx, gy + sz, 0.02f, gc) }
                }
                g.fillOval(gx - sz * 2f, gy - sz * 2f, sz * 4f, sz * 4f, Fill.radial(gx, gy, sz * 2f, Col.alpha(col, ga * 0.4f), Col.withA(col, 0)))
            }
            g.setAdditive(false)
            if (p == ION) bolt(g, cx, e.y - 0.25f, 0.13f, Col.alpha(Col.lighten(col, 0.6f), 0.5f + 0.5f * k))
            else leaf(g, cx, e.y - 0.25f, 0.12f, Col.alpha(Col.lighten(col, 0.6f), 0.5f + 0.5f * k))
            if (inside && sim.exitT > 0) {
                val f = (sim.exitT / 40f).coerceIn(0f, 1f)
                g.setAdditive(true)
                g.fillRoundRect(e.x + 0.06f, e.y + 1.95f - f * 1.85f, 0.88f, f * 1.85f, 0.42f, Fill.linear(cx, e.y + 2f, Col.alpha(col, 0.45f), cx, e.y + 1.95f - f * 1.85f, Col.alpha(Col.lighten(col, 0.6f), 0.15f)))
                g.setAdditive(false)
            }
        }
    }

    /** Gems already collected on an earlier run (shown as faint ghosts: they no longer pay). */
    var ghostGems = 0L

    private fun drawGems(g: Gfx, sim: Sim, time: Float) {
        sim.level.gems.forEachIndexed { i, o ->
            if ((sim.gems shr i) and 1L != 0L) return@forEachIndexed
            if ((ghostGems shr i) and 1L != 0L) {
                val c = if (o.element == ION) Col.rgb(0x3FA8FF) else Col.rgb(0x2FD26A)
                val cx = o.x + 0.5f; val cy = o.y + 0.5f + 0.06f * sin(time * 2.2f + i)
                val f = ((time * 0.55f + i * 0.37f ) * GemArt.FRAMES).toInt().mod(GemArt.FRAMES)
                g.drawImage(GemArt.frames(g, c)[f], cx - 0.33f, cy - 0.31f, 0.66f, 0.66f, 0.28f)
                return@forEachIndexed
            }
            val c = if (o.element == ION) Col.rgb(0x3FA8FF) else Col.rgb(0x2FD26A)
            val cx = o.x + 0.5f; val cy = o.y + 0.5f + 0.06f * sin(time * 2.2f + i)
            // light the stone throws around itself
            g.setAdditive(true)
            g.fillOval(cx - 0.7f, cy - 0.7f, 1.4f, 1.4f, Fill.radial(cx, cy, 0.7f, Col.alpha(c, 0.5f), Col.withA(c, 0)))
            g.setAdditive(false)
            // a faint coloured caustic on the floor below
            if (isSolidish(sim.level.tile(o.x.toInt(), o.y.toInt() + 1))) g.fillOval(cx - 0.3f, o.y + 0.9f, 0.6f, 0.12f, Fill.radial(cx, o.y + 0.96f, 0.3f, Col.alpha(c, 0.25f), Col.withA(c, 0)))
            val frames = GemArt.frames(g, c)
            val f = ((time * 0.55f + i * 0.37f ) * GemArt.FRAMES).toInt().mod(GemArt.FRAMES)
            val sz = 0.82f
            g.drawImage(frames[f], cx - sz / 2, cy - sz * 0.47f, sz, sz)
            // inner fire: the stone itself seems lit from within
            g.setAdditive(true)
            g.drawImage(frames[f], cx - sz / 2, cy - sz * 0.47f, sz, sz, 0.35f + 0.15f * sin(time * 3f + i))
            g.setAdditive(false)
            // star glints flaring on the facets now and then
            g.setAdditive(true)
            for (k in 0 until 2) {
                val bucket = (time * 1.7f + k * 0.5f + i).toInt()
                val ph = (time * 1.7f + k * 0.5f + i) % 1f
                if (hash(bucket, i, 70 + k) < 0.55f) continue
                val gx = cx + (hash(bucket, i, 71) - 0.5f) * 0.3f; val gy = cy - 0.1f + (hash(bucket, i, 72) - 0.5f) * 0.22f
                val a = sin(ph * PI.toFloat()).let { it * it }
                val r = 0.22f * a
                g.line(gx - r, gy, gx + r, gy, 0.018f, Col.argb((230 * a).toInt(), 255, 255, 255))
                g.line(gx, gy - r * 0.8f, gx, gy + r * 0.8f, 0.016f, Col.argb((230 * a).toInt(), 255, 255, 255))
                g.fillOval(gx - 0.05f, gy - 0.05f, 0.1f, 0.1f, Fill.radial(gx, gy, 0.05f, Col.argb((255 * a).toInt(), 255, 255, 255), Col.argb(0, 255, 255, 255)))
            }
            g.setAdditive(false)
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
            g.save(); g.translate(cx, cy); g.rotate(-0.25f + 0.12f * sin(time * 1.7f)); PropArt.key(g).draw(g, 0f, 0f); g.restore()
            if ((time * 0.7f + i) % 1f < 0.12f) { val sx = cx - 0.16f + ((time * 0.7f + i) % 1f) * 4f; g.setAdditive(true); g.fillOval(sx - 0.06f, cy - 0.06f, 0.12f, 0.12f, Fill.radial(sx, cy, 0.06f, Col.argb(220, 255, 250, 220), Col.argb(0, 255, 230, 160))); g.setAdditive(false) }
        }
    }

    /** A real steel chain hanging in a catenary between the two (bending over a rock edge if it has to), links alternating face-on and edge-on. */
    private fun drawChain(g: Gfx, sim: Sim, time: Float) {
        val ax = ipx(sim, 0) + Phys.PW / 2; val ay = ipy(sim, 0) + Phys.PH * 0.5f
        val bx = ipx(sim, 1) + Phys.PW / 2; val by = ipy(sim, 1) + Phys.PH * 0.5f
        val len = sim.chainLen
        val cx = sim.chainCorner[0]; val cy = sim.chainCorner[1]
        if (!cx.isNaN()) {
            val l1 = sqrt((cx - ax) * (cx - ax) + (cy - ay) * (cy - ay)); val l2 = sqrt((bx - cx) * (bx - cx) + (by - cy) * (by - cy))
            val slack = max(0f, len - l1 - l2)
            chainSeg(g, ax, ay, cx, cy, l1 + slack * l1 / (l1 + l2 + 1e-4f), time, 0)
            chainSeg(g, cx, cy, bx, by, l2 + slack * l2 / (l1 + l2 + 1e-4f), time, (l1 / 0.14f).toInt())
        } else chainSeg(g, ax, ay, bx, by, len, time, 0)
        // shackles on both characters
        for (p in 0..1) {
            val x = if (p == 0) ax else bx; val y = if (p == 0) ay else by
            g.fillOval(x - 0.05f, y - 0.05f, 0.1f, 0.1f, Fill.radial(x - 0.02f, y - 0.02f, 0.06f, Col.rgb(0xD8DEE8), Col.rgb(0x3A3E46)))
        }
    }

    private val linkImg = arrayOfNulls<GImage>(2)
    private val chainPx = FloatArray(84); private val chainPy = FloatArray(84)

    private fun chainSeg(g: Gfx, ax: Float, ay: Float, bx: Float, by: Float, len: Float, time: Float, first: Int) {
        val dx = bx - ax; val dy = by - ay
        val d = sqrt(dx * dx + dy * dy).coerceAtLeast(0.01f)
        val sag = sqrt(max(0f, len * len - d * d)) * 0.5f
        val n = (len / 0.2f).toInt().coerceIn(2, 80)
        for (i in 0..n) {
            val t = i / n.toFloat()
            // slack chain lies on the ground instead of sinking through it
            chainPx[i] = ax + dx * t
            chainPy[i] = min(ay + dy * t + sag * 4f * t * (1f - t) + sin(time * 2f + t * 6f) * 0.015f * (sag / len), max(ay, by) + Phys.PH * 0.47f)
        }
        // a soft shadow under the chain
        for (i in 0 until n) g.line(chainPx[i] + 0.03f, chainPy[i] + 0.05f, chainPx[i + 1] + 0.03f, chainPy[i + 1] + 0.05f, 0.06f, Col.argb(60, 0, 0, 0))
        // edge-on links first, the open rings over them: each ring threads its neighbours
        for (pass in 0..1) for (i in 1..n) {
            if (((i + first) % 2 == 0) != (pass == 1)) continue
            val x0 = chainPx[i - 1]; val y0 = chainPy[i - 1]; val x1 = chainPx[i]; val y1 = chainPy[i]
            val mx = (x0 + x1) / 2; val my = (y0 + y1) / 2
            val ang = kotlin.math.atan2(y1 - y0, x1 - x0)
            val seg = sqrt((x1 - x0) * (x1 - x0) + (y1 - y0) * (y1 - y0))
            val face = (i + first) % 2 == 0
            val k = if (face) 0 else 1
            val b = CharArt.chainLink(face)
            val img = linkImg[k] ?: g.imageFromPixels(b.w, b.h, b.px).also { linkImg[k] = it }
            // each link reaches a little into its neighbours, so they interlock
            val scl = (seg / 0.2f).coerceIn(0.7f, 1.3f)
            g.save(); g.translate(mx, my); g.rotate(ang); g.scale(scl, 1f)
            g.drawImage(img, b.left, b.top, b.w / b.ppt.toFloat(), b.h / b.ppt.toFloat())
            g.restore()
        }
    }

    private fun drawTether(g: Gfx, sim: Sim, time: Float) {
        if (sim.level.tether <= 0f) return
        if (sim.level.rope) { drawChain(g, sim, time); return }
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
        // Match the old 60 Hz damping (0.82, 0.8 per frame) at any display refresh rate.
        val landDecay = kotlin.math.exp(-11.90706f * dt)
        val launchDecay = kotlin.math.exp(-13.38861f * dt)
        val poseBlend = 1f - kotlin.math.exp(-22f * dt)
        for (p in 0..1) {
            val v = vis[p]
            val dead = sim.phase == Sim.DEAD && sim.deadWho == p
            if (dead) {
                // the body pops: flattens and spreads for a moment, then is gone in a puff of motes
                if (v.deadT < 0f) v.deadT = 0f
                v.deadT += dt
                if (v.deadT < 0.28f && !v.rx.isNaN()) {
                    val k = v.deadT / 0.28f
                    drawCharacter(g, p, v.rx + Phys.PW / 2, v.ry + Phys.PH, 1f + k * 0.9f, (1f - k).coerceAtLeast(0.05f) * (1f + 0.2f * (1f - k)), sim.pface[p], 0f, v.walk, time, p, pose = v.pose, faceF = v.faceAnim)
                    if (particles.rnd() < 0.8f) particles.add(v.rx + particles.rnd() * Phys.PW, v.ry + Phys.PH * (0.3f + 0.7f * particles.rnd()), (particles.rnd() - 0.5f) * 1.5f, -1.5f - particles.rnd() * 2f, 0.8f, 0.04f, if (p == ION) Pal.ION_GLOW else Pal.SPORE_GLOW, -1f)
                }
                continue
            }
            if (v.deadT >= 0f) { v.deadT = -1f; v.spawnT = 0f }
            // generated in-between frame: interpolate between simulation steps
            v.rx = ipx(sim, p); v.ry = ipy(sim, p)
            val grounded = sim.pground[p] != 0
            if (grounded && !v.lastGround) v.squash = 0.28f
            // take-off: a quick crouch-and-spring stretch on the first frames of a jump
            if (!grounded && v.lastGround && sim.pvy[p] < -5f) v.launch = 1f
            v.lastGround = grounded
            v.squash *= landDecay
            v.launch *= launchDecay
            // lean forward into a run, back when braking; a little sway in the air
            val acc = (sim.pvx[p] - v.lastVx) / dt.coerceAtLeast(1e-3f); v.lastVx = sim.pvx[p]
            val leanT = (sim.pvx[p] / Phys.RUN * 0.07f + (acc / 70f).coerceIn(-1f, 1f) * 0.06f).coerceIn(-0.14f, 0.14f) * (if (grounded) 1f else 0.5f)
            v.lean += (leanT - v.lean) * min(1f, dt * 10f)
            // idle fidgets: a happy little bounce now and then
            if (grounded && abs(sim.pvx[p]) < 0.2f) v.idle += dt else v.idle = 0f
            if (v.idle > 4f && (time + p * 1.7f) % 5f < dt * 1.01f) v.squash = 0.14f
            // (re)appearing: grow out of a burst of light with an overshoot
            v.spawnT += dt
            val sp = (v.spawnT / 0.45f).coerceIn(0f, 1f)
            val appear = if (sp >= 1f) 1f else 1f + 2.2f * (sp - 1f).let { it * it * it } + 1.2f * (sp - 1f).let { it * it }
            val stretch = (if (!grounded) (-sim.pvy[p] / 40f).coerceIn(-0.12f, 0.15f) else 0f) + v.launch * 0.16f
            // stride: about two tiles per running cycle
            if (grounded && abs(sim.pvx[p]) > 0.5f) v.walk += dt * abs(sim.pvx[p]) * 2.9f else v.walk *= launchDecay
            // skeletal pose, eased between states so limbs never snap
            val rig = CharArt.rig(p, skins[p].coerceIn(0, Skins.COUNT - 1))
            if (rig.creature) CharArt.creaturePose(tmpPose, sim.pvx[p], v.walk, grounded, sim.pvy[p], sim.ppush[p], time, p)
            else CharArt.pose(tmpPose, sim.pvx[p], v.walk, grounded, sim.pvy[p], sim.ppush[p], time, p, rig.style)
            val base = v.basePose
            if (!v.poseInit) { tmpPose.copyInto(base); v.poseInit = true }
            for (i in 0 until CharArt.POSE) base[i] += (tmpPose[i] - base[i]) * poseBlend
            val target = sim.pface[p].toFloat()
            // on a turn the skirt keeps swinging the old way for a moment
            if (!v.faceAnim.isNaN() && target * v.faceAnim < 0f && abs(v.faceAnim) > 0.9f) base[CharArt.P_SWAY] += 0.35f
            // Landing is a display offset. Feeding it back into the rig every frame
            // makes the knees buckle more deeply on high-refresh screens.
            val drawPose = base.copyInto(v.pose) // also used by reflections
            if (grounded && !rig.creature) {
                val q = v.squash
                drawPose[CharArt.P_KNN] += q * 2.2f; drawPose[CharArt.P_THN] -= q * 1.1f
                drawPose[CharArt.P_KNF] += q * 2.0f; drawPose[CharArt.P_THF] -= q * 0.9f
                drawPose[CharArt.P_TORSO] += q * 0.5f
                CharArt.plant(drawPose)
            }
            v.faceAnim = if (v.faceAnim.isNaN()) target else v.faceAnim + (target - v.faceAnim) * min(1f, dt * 20f)
            val sqx = (if (rig.creature) 1f + v.squash - stretch * 0.6f else 1f - stretch * 0.6f) * appear
            val sqy = (if (rig.creature) 1f - v.squash + stretch else 1f + stretch) * appear
            val fx = v.rx + Phys.PW / 2; val fy = v.ry + Phys.PH
            g.save(); g.translate(fx, fy); g.rotate(v.lean); g.translate(-fx, -fy)
            drawCharacter(g, p, fx, fy, sqx, sqy, sim.pface[p], sim.pvx[p], v.walk, time, p, pose = drawPose, faceF = v.faceAnim)
            g.restore()
            if (sp < 1f) {
                g.setAdditive(true)
                val r = 0.3f + sp * 0.9f; val cy = v.ry + Phys.PH * 0.5f
                g.fillOval(fx - r, cy - r, r * 2, r * 2, Fill.radial(fx, cy, r, Col.argb((220 * (1f - sp)).toInt(), 230, 250, 255), Col.argb(0, 150, 220, 255)))
                g.setAdditive(false)
            }
            // a raised shield: a shimmering bubble, its remaining time running round it, flickering at the end
            if (sim.shieldOn[p] > 0) {
                val cx = v.rx + Phys.PW / 2; val cy = v.ry + Phys.PH * 0.5f
                val left = sim.shieldOn[p] / Sim.SHIELD_TICKS.toFloat()
                val ending = sim.shieldOn[p] < 60 && (sim.shieldOn[p] / 6) % 2 == 0
                val k = (if (ending) 0.35f else 0.8f) + 0.15f * sin(time * 5f) + (if (sim.invuln[p] > 0) 0.5f else 0f)
                g.setAdditive(true)
                g.fillOval(cx - 0.66f, cy - 0.72f, 1.32f, 1.44f, Fill.radial(cx, cy, 0.72f, Col.argb(0, 150, 220, 255), Col.argb((110 * k).toInt().coerceAtMost(255), 150, 220, 255)))
                g.strokeOval(cx - 0.64f, cy - 0.7f, 1.28f, 1.4f, 0.03f, Col.argb((220 * k).toInt().coerceAtMost(255), 210, 245, 255))
                // hexagonal cells drifting over the bubble
                for (q in 0 until 6) { val a = time * 0.8f + q * 1.047f; val hx = cx + cos(a) * 0.42f; val hy = cy + sin(a) * 0.48f; g.strokeOval(hx - 0.09f, hy - 0.09f, 0.18f, 0.18f, 0.012f, Col.argb((90 * k).toInt().coerceAtMost(255), 200, 240, 255)) }
                g.setAdditive(false)
                val m = 24
                for (q in 0..m) { val a = -PI.toFloat() / 2 + 2 * PI.toFloat() * left * q / m; xs[q] = cx + cos(a) * 0.74f; ys[q] = cy + sin(a) * 0.8f }
                g.strokePoly(xs, ys, m + 1, false, 0.045f, Col.argb(230, 190, 235, 255))
            }
            if (sim.ppush[p]) {
                if (particles.rnd() < 0.3f) particles.add(v.rx + Phys.PW / 2 - sim.pface[p] * 0.3f, v.ry + Phys.PH, -sim.pface[p] * 0.5f, -0.4f, 0.4f, 0.05f, Col.alpha(Col.WHITE, 0.5f))
            }
        }
    }

    // ------------------------------------------------------------------ rhythm hints
    /** Show WAIT / GO / JUMP timers over the players. */
    var hintsOn = true
    private var rhythm: RhythmHints? = null
    private val hints = Array(2) { RhythmHints.Hint() }
    private val hintA = FloatArray(2)
    private val hintKind = IntArray(2)

    private fun drawHints(g: Gfx, sim: Sim, time: Float, local: Int) {
        if (!hintsOn || sim.phase != Sim.PLAY) return
        for (p in 0..1) {
            if (local >= 0 && p != local) continue
            val a = hintFor(sim, p)
            if (a <= 0f) continue
            val h = hints[p]
            val cx = ipx(sim, p) + Phys.PW / 2; val cy = ipy(sim, p) - 0.78f
            // the stretch of floor the hazard sweeps: red while it is dangerous, green while it is clear
            if (h.kind == 1 || h.kind == 2) {
                val zc = if (h.dangerNow) Col.rgb(0xFF5A4A) else Col.rgb(0x52F08A)
                g.setAdditive(true)
                g.fillRect(h.x0, h.y - 0.05f, h.x1 - h.x0, 0.1f, Fill.linear(h.x0, h.y - 0.05f, Col.alpha(zc, 0.5f * a), h.x0, h.y + 0.05f, Col.alpha(zc, 0.1f * a)))
                g.setAdditive(false)
            }
            hintBadge(g, sim, p, cx, cy, a, time)
        }
    }

    /**
     * The same timers in the 3D view: the badge floats over the hero's head (projected with the
     * 3D camera, drawn flat on the HUD); the swept floor goes to [strips] (x0, x1, floor y,
     * danger 0/1, alpha) for the 3D renderer to light up.
     */
    fun drawHints3d(g: Gfx, sim: Sim, time: Float, local: Int, cam: Cam3, strips: ArrayList<FloatArray>) {
        strips.clear()
        if (!hintsOn || sim.phase != Sim.PLAY) return
        for (p in 0..1) {
            if (local >= 0 && p != local) continue
            val a = hintFor(sim, p)
            if (a <= 0f) continue
            val h = hints[p]
            if (h.kind == 1 || h.kind == 2) strips += stripPool[p].also { it[0] = h.x0; it[1] = h.x1; it[2] = h.y; it[3] = if (h.dangerNow) 1f else 0f; it[4] = a }
            val wx = ipx(sim, p) + Phys.PW / 2; val wy = -(ipy(sim, p) - 0.9f)
            // over the hero's head wherever they walk across the band
            val wz = if (sim.depth) sim.prevPz[p] + (sim.pz[p] - sim.prevPz[p]) * alpha else 0f
            if (!cam.project(wx, wy, wz, pr3)) continue
            val u = (cam.unitAt(wx, wy, wz) * g.height).coerceIn(g.height * 0.05f, g.height * 0.09f)
            g.save()
            g.translate(pr3[0] * g.width, pr3[1] * g.height); g.scale(u, u)
            hintBadge(g, sim, p, 0f, 0f, a, time)
            g.restore()
        }
    }
    private val pr3 = FloatArray(2)
    private val stripPool = Array(2) { FloatArray(5) }

    /** Works out player [p]'s hint for this frame and fades it in or out; returns its opacity. */
    private fun hintFor(sim: Sim, p: Int): Float {
        val rh = rhythm.takeIf { it?.level === sim.level } ?: RhythmHints(sim.level).also { rhythm = it }
        val h = hints[p]
        rh.compute(sim, p, dt(sim), h)
        if (h.kind != 0) hintKind[p] = h.kind
        hintA[p] = if (h.kind != 0) min(1f, hintA[p] + 0.12f) else max(0f, hintA[p] - 0.08f)
        return hintA[p]
    }

    /** The timer: a dark disc, a ring that runs down and a word above it, centred at ([cx], [cy]) in tiles. */
    private fun hintBadge(g: Gfx, sim: Sim, p: Int, cx: Float, cy: Float, a: Float, time: Float) {
        val h = hints[p]
        val kind = hintKind[p]
        val col = when (kind) { 1 -> Col.rgb(0xFF5A4A); 2 -> Col.rgb(0x52F08A); else -> Col.rgb(0xFFD84A) }
        val pop = if (kind == 2 || (kind == 3 && h.secs < 0.3f)) 1f + 0.12f * sin(time * 14f) else 1f
        val r = 0.44f * pop
        g.fillOval(cx - r, cy - r, r * 2, r * 2, Fill.radial(cx, cy - r * 0.3f, r, Col.argb((190 * a).toInt(), 30, 34, 46), Col.argb((200 * a).toInt(), 8, 10, 16)))
        val ring = when (kind) { 1 -> (h.secs / 2f).coerceIn(0f, 1f); 2 -> h.frac; else -> (h.secs / 1.33f).coerceIn(0f, 1f) }
        val m = 28
        for (q in 0..m) { val an = -PI.toFloat() / 2 + 2 * PI.toFloat() * ring * q / m; xs[q] = cx + cos(an) * r * 0.86f; ys[q] = cy + sin(an) * r * 0.86f }
        g.strokePoly(xs, ys, m + 1, false, 0.07f, Col.alpha(col, a))
        val inner = when (kind) {
            1 -> "%.1f".format(h.secs.coerceAtMost(9.9f))
            2 -> if (sim.pface[p] >= 0) "→" else "←"
            else -> if (h.secs < 0.3f) "!" else "↑"
        }
        g.text(inner, cx, cy + 0.12f, if (kind == 1) 0.32f else 0.4f, Col.alpha(Col.WHITE, a), 1, true)
        val word = when (kind) { 1 -> "ЖДИ"; 2 -> "ИДИ!"; else -> if (h.secs < 0.3f) "ПРЫГАЙ!" else "ПРЫЖОК" }
        g.text(word, cx, cy - r - 0.1f, 0.3f, Col.alpha(col, a), 1, true)
    }

    /** Collected gems flying up and fading: x, y, colour(bits), age. */
    private val pickups = ArrayList<FloatArray>()
    /** Checkpoint banners being hoisted: index -> 0..1. */
    private val cpRaise = HashMap<Int, Float>()

    private fun drawPickups(g: Gfx, dt: Float) {
        val it = pickups.iterator()
        while (it.hasNext()) {
            val q = it.next(); q[3] += dt
            val t = q[3] / 0.7f
            if (t >= 1f) { it.remove(); continue }
            val e = 1f - (1f - t) * (1f - t)
            val sz = 0.7f * (1f + 0.6f * e)
            val fr = GemArt.frames(g, q[2].toRawBits())
            val img = fr[((t * 40f).toInt()) % fr.size]
            val x = q[0]; val y = q[1] - 1.4f * e
            g.drawImage(img, x - sz / 2, y - sz / 2, sz, sz, 1f - t * t)
            g.setAdditive(true)
            g.fillOval(x - sz, y - sz, sz * 2, sz * 2, Fill.radial(x, y, sz, Col.alpha(q[2].toRawBits(), 0.5f * (1f - t)), Col.withA(q[2].toRawBits(), 0)))
            g.setAdditive(false)
        }
    }

    /** The animated plants, drips and light shafts of the current level. */
    var flora: Flora? = null
        private set
    private val plantX = FloatArray(2); private val plantY = FloatArray(2)

    private val plankImgs = arrayOfNulls<GImage>(3)
    private val charImgs = arrayOfNulls<GImage>(512)
    private val charBaked = arrayOfNulls<Baked>(512)
    private val tmpPose = FloatArray(CharArt.POSE)

    private fun drawPart(g: Gfx, who: Int, skin: Int, part: Int, far: Boolean) {
        val k = ((who * 8 + skin) * 8 + part) * 2 + (if (far) 1 else 0)
        var img = charImgs[k]; var b = charBaked[k]
        if (img == null || b == null) {
            b = CharArt.part(who, skin, part, far)
            img = g.imageFromPixels(b.w, b.h, b.px)
            charImgs[k] = img; charBaked[k] = b
        }
        g.drawImage(img, b.left, b.top, b.w / b.ppt.toFloat(), b.h / b.ppt.toFloat())
    }

    private fun partGlows(g: Gfx, rig: Rig, part: Int, time: Float, seed: Int) {
        var any = false
        for (gl in rig.glows) {
            if (gl.part != part) continue
            if (!any) { g.setAdditive(true); any = true }
            var k = 0.75f + 0.25f * sin(time * gl.pulse + seed * 1.7f)
            when (gl.kind) {
                1 -> {
                    k = 0.55f + 0.45f * hash((time * 24f).toInt(), seed, 3)
                    if (hash((time * 12f).toInt(), seed, 5) > 0.82f) {
                        // an arc jumping off the capacitor coil
                        var px = gl.x; var py = gl.y - 0.05f
                        for (i in 1..4) {
                            val nx = gl.x - 0.03f - i * 0.018f + (hash(i, (time * 12f).toInt(), seed) - 0.5f) * 0.03f
                            val ny = gl.y - 0.05f + i * 0.03f
                            g.line(px, py, nx, ny, 0.008f, Col.argb(230, 200, 250, 255))
                            px = nx; py = ny
                        }
                    }
                }
                2 -> k = if (((time * gl.pulse / 6.28f) + seed * 0.37f) % 1f < 0.5f) 1f else 0.2f
                5 -> {
                    // soft tongues of plasma licking upwards from the crown of the body
                    for (q in 0 until 6) {
                        val bx0 = gl.x + (q - 2.5f) * gl.r * 0.38f
                        val hgt = gl.r * (0.7f + 0.5f * sin(time * gl.pulse + q * 1.9f + seed)) * (1f - abs(q - 2.5f) * 0.18f)
                        var px0 = bx0; var py0 = gl.y + 0.03f
                        for (sg in 1..4) {
                            val t = sg / 4f
                            val nx = bx0 + sin(time * 5f + q * 2.3f + t * 3f) * gl.r * 0.18f * t
                            val ny = gl.y + 0.03f - hgt * t
                            g.line(px0, py0, nx, ny, gl.r * 0.22f * (1f - t * 0.8f), Col.alpha(Col.lighten(gl.color, 0.3f * t), 0.28f * (1f - t * 0.7f)))
                            px0 = nx; py0 = ny
                        }
                    }
                    continue
                }
                7 -> {
                    // a small star circling the crystals
                    val an = time * 2.4f + seed
                    val ox = gl.x + cos(an) * gl.r; val oy = gl.y + sin(an) * gl.r * 0.35f
                    val tw = 0.7f + 0.3f * sin(time * 9f)
                    g.fillOval(ox - 0.1f, oy - 0.1f, 0.2f, 0.2f, Fill.radial(ox, oy, 0.1f, Col.alpha(gl.color, 0.6f * tw), Col.withA(gl.color, 0)))
                    g.line(ox - 0.07f * tw, oy, ox + 0.07f * tw, oy, 0.012f, Col.argb(230, 255, 255, 255))
                    g.line(ox, oy - 0.07f * tw, ox, oy + 0.07f * tw, 0.012f, Col.argb(230, 255, 255, 255))
                    continue
                }
                4 -> {
                    // eyelids close for a blink every few seconds (sometimes twice)
                    val ph = (time + seed * 1.37f) % 3.6f
                    if (ph < 0.13f || (seed % 2 == 0 && ph in 0.3f..0.4f)) {
                        g.setAdditive(false)
                        val rx = gl.r; val ry = gl.r * 1.3f
                        g.fillOval(gl.x - rx * 1.15f, gl.y - ry * 1.15f, rx * 2.3f, ry * 2.3f, Fill.linear(gl.x, gl.y - ry, Col.lighten(gl.color, 0.12f), gl.x, gl.y + ry, Col.darken(gl.color, 0.12f)))
                        g.line(gl.x - rx * 1.05f, gl.y + ry * 0.25f, gl.x + rx * 1.15f, gl.y + ry * 0.05f, rx * 0.2f, Col.rgb(0x2E1C18))
                        g.setAdditive(true)
                    }
                    continue
                }
                3 -> {
                    // bubbles drifting up through the gel
                    for (i in 0 until 5) {
                        val ph = ((time * (0.25f + 0.07f * i)) + i * 0.29f + seed * 0.1f) % 1f
                        val bx = -0.05f + 0.03f * i + sin(time * 2f + i) * 0.008f
                        val by = -0.04f - ph * 0.24f
                        val r = 0.006f + 0.004f * (i % 3)
                        g.strokeOval(bx - r, by - r, r * 2, r * 2, 0.003f, Col.argb((150 * (1f - ph)).toInt(), 230, 255, 220))
                    }
                    continue
                }
            }
            g.fillOval(gl.x - gl.r, gl.y - gl.r, gl.r * 2, gl.r * 2, Fill.radial(gl.x, gl.y, gl.r, Col.withA(gl.color, (120 * k).toInt()), Col.withA(gl.color, 0)))
        }
        if (any) g.setAdditive(false)
    }

    private fun drawLeg(g: Gfx, who: Int, skin: Int, rig: Rig, x: Float, y: Float, th: Float, kn: Float, far: Boolean, time: Float, seed: Int) {
        g.save(); g.translate(x, y); g.rotate(th)
        drawPart(g, who, skin, CharArt.THIGH, far); if (!far) partGlows(g, rig, CharArt.THIGH, time, seed)
        g.translate(0f, CharArt.THIGH_L); g.rotate(kn)
        drawPart(g, who, skin, CharArt.SHIN, far)
        g.restore()
    }

    private fun drawArm(g: Gfx, who: Int, skin: Int, rig: Rig, p: FloatArray, far: Boolean, time: Float, seed: Int) {
        val sh = if (far) CharArt.SH_FAR else CharArt.SH_NEAR
        g.save()
        g.translate(p[CharArt.P_HX], -p[CharArt.P_HY]); g.rotate(p[CharArt.P_TORSO])
        g.translate(sh[0], sh[1]); g.rotate(p[if (far) CharArt.P_SHF else CharArt.P_SHN])
        drawPart(g, who, skin, CharArt.UARM, far); if (!far) partGlows(g, rig, CharArt.UARM, time, seed)
        g.translate(0f, CharArt.ELBOW); g.rotate(p[if (far) CharArt.P_ELF else CharArt.P_ELN])
        drawPart(g, who, skin, CharArt.FARM, far); if (!far) partGlows(g, rig, CharArt.FARM, time, seed)
        g.restore()
    }

    /** One of the original creatures: feet, a body that bobs and leans, a lagging topper and little arms. */
    private fun drawCreature(g: Gfx, who: Int, skin: Int, rig: Rig, fx: Float, fy: Float, sx: Float, sy: Float, face: Int, vx: Float, walk: Float, time: Float, seed: Int, pose: FloatArray?, faceF: Float) {
        val p = pose ?: tmpPose.also { CharArt.creaturePose(it, vx, walk, true, 0f, false, time, seed) }
        val a = rig.anchors
        val glow = if (who == ION) Pal.ION_GLOW else Pal.SPORE_GLOW
        g.setAdditive(true)
        g.fillOval(fx - 0.85f, fy - 0.45f - 0.85f, 1.7f, 1.7f, Fill.radial(fx, fy - 0.45f, 0.85f, Col.alpha(glow, 0.18f), Col.withA(glow, 0)))
        g.setAdditive(false)
        // soft contact shadow under the feet
        g.fillOval(fx - 0.3f, fy - 0.04f, 0.6f, 0.08f, Fill.radial(fx, fy, 0.3f, Col.argb(110, 0, 0, 0), Col.argb(0, 0, 0, 0)))
        g.save()
        g.translate(fx, fy)
        val fs = if (faceF.isNaN()) face.toFloat() else face * (0.84f + 0.16f * abs(faceF))
        // squishy: squash and stretch read strongly on a soft body; jelly also wobbles on its own
        var kx = 1f + (sx - 1f) * 0.9f; var ky = 1f + (sy - 1f) * 0.9f
        if (rig.style == 2) { val wob = sin(time * 6.5f + seed) * 0.03f; kx += wob; ky -= wob }
        kx += p[CharArt.P_HEAD]; ky -= p[CharArt.P_HEAD]
        g.scale(fs * kx, ky)
        val lift = a[7]
        fun foot(x: Float, dx: Float, up: Float, far: Boolean) {
            g.save(); g.translate(x + dx, -0.08f - up); drawPart(g, who, skin, CharArt.SHIN, far); g.restore()
        }
        fun arm(x: Float, y: Float, rot: Float, far: Boolean) {
            g.save(); g.translate(x, y); g.rotate(rot); drawPart(g, who, skin, CharArt.UARM, far); if (!far) partGlows(g, rig, CharArt.UARM, time, seed); g.restore()
        }
        foot(a[6], p[CharArt.P_THF], p[CharArt.P_KNF], true)
        g.save()
        g.translate(0f, -lift - p[CharArt.P_HY])
        g.rotate(p[CharArt.P_TORSO])
        arm(a[4], a[3], p[CharArt.P_SHF] + 0.25f, true)
        drawPart(g, who, skin, CharArt.TORSO, false); partGlows(g, rig, CharArt.TORSO, time, seed)
        if (rig.parts[CharArt.HEAD].isNotEmpty() || rig.glows.any { it.part == CharArt.HEAD }) {
            g.save(); g.translate(a[0], a[1]); g.rotate(-p[CharArt.P_SWAY] * 0.6f)
            drawPart(g, who, skin, CharArt.HEAD, false); partGlows(g, rig, CharArt.HEAD, time, seed)
            g.restore()
        }
        g.restore()
        foot(a[5], p[CharArt.P_THN], p[CharArt.P_KNN], false)
        g.save(); g.translate(0f, -lift - p[CharArt.P_HY]); g.rotate(p[CharArt.P_TORSO])
        arm(a[2], a[3], p[CharArt.P_SHN] - 0.25f, false)
        g.restore()
        g.restore()
    }

    /** Draws a character with feet at (fx, fy). Public for menus. */
    fun drawCharacter(g: Gfx, who: Int, fx: Float, fy: Float, sx: Float, sy: Float, face: Int, vx: Float, walk: Float, time: Float, seed: Int, skinOverride: Int = -1, pose: FloatArray? = null, faceF: Float = Float.NaN) {
        val skin = (if (skinOverride >= 0) skinOverride else skins[who]).coerceIn(0, Skins.COUNT - 1)
        val rig = CharArt.rig(who, skin)
        if (rig.creature) { drawCreature(g, who, skin, rig, fx, fy, sx, sy, face, vx, walk, time, seed, pose, faceF); return }
        val p = pose ?: tmpPose.also { CharArt.pose(it, vx, walk, true, 0f, false, time, seed, rig.style) }
        val glow = if (who == ION) Pal.ION_GLOW else Pal.SPORE_GLOW
        // the soft light the character casts around itself
        g.setAdditive(true)
        g.fillOval(fx - 0.85f, fy - 0.5f - 0.85f, 1.7f, 1.7f, Fill.radial(fx, fy - 0.5f, 0.85f, Col.alpha(glow, 0.2f), Col.withA(glow, 0)))
        g.setAdditive(false)
        g.save()
        g.translate(fx, fy)
        // turning: flip to the new side straight away, with only a slight narrowing as the body swings round
        val fs = if (faceF.isNaN()) face.toFloat() else face * (0.84f + 0.16f * abs(faceF))
        g.scale(fs * 1.12f * (1f + (sx - 1f) * 0.35f), 1.12f * (1f + (sy - 1f) * 0.35f))
        val hx = p[CharArt.P_HX]; val hy = -p[CharArt.P_HY]
        // far limbs (in shadow) behind the body
        drawArm(g, who, skin, rig, p, true, time, seed)
        drawLeg(g, who, skin, rig, hx + CharArt.HIP_FAR[0], hy + CharArt.HIP_FAR[1], p[CharArt.P_THF], p[CharArt.P_KNF], true, time, seed)
        g.save(); g.translate(hx, hy); g.rotate(p[CharArt.P_TORSO])
        drawPart(g, who, skin, CharArt.TORSO, false); partGlows(g, rig, CharArt.TORSO, time, seed)
        g.restore()
        drawLeg(g, who, skin, rig, hx + CharArt.HIP_NEAR[0], hy + CharArt.HIP_NEAR[1], p[CharArt.P_THN], p[CharArt.P_KNN], false, time, seed)
        if (rig.parts[CharArt.OVER].isNotEmpty()) {
            g.save(); g.translate(hx, hy); g.rotate(p[CharArt.P_TORSO])
            // the skirt swings from the waist
            g.translate(0f, -0.09f); g.rotate(p[CharArt.P_SWAY]); g.translate(0f, 0.09f)
            drawPart(g, who, skin, CharArt.OVER, false); partGlows(g, rig, CharArt.OVER, time, seed)
            g.restore()
        }
        g.save(); g.translate(hx, hy); g.rotate(p[CharArt.P_TORSO])
        g.translate(CharArt.NECK[0], CharArt.NECK[1]); g.rotate(p[CharArt.P_HEAD])
        drawPart(g, who, skin, CharArt.HEAD, false); partGlows(g, rig, CharArt.HEAD, time, seed)
        g.restore()
        drawArm(g, who, skin, rig, p, false, time, seed)
        g.restore()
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
        g.darkness(viewL, viewT, viewW, viewH, Col.argb(242, 3, 2, 8), lights, n)
    }

    // ------------------------------------------------------------------ events → particles
    fun onEvent(type: Int, x: Float, y: Float, who: Int) {
        val c = when (who) { ION -> Pal.ION_GLOW; SPORE -> Pal.SPORE_GLOW; else -> Col.WHITE }
        // events light up their surroundings for a moment (with shadows)
        when (type) {
            Ev.BOOM -> flash(x, y, 7.5f, Col.rgb(0xFFA040), 0.55f)
            Ev.SHOOT -> flash(x, y, 2.8f, Col.rgb(0xFFC070), 0.09f)
            Ev.LAUNCH -> flash(x, y, 3.4f, Col.rgb(0xFFA050), 0.25f)
            Ev.HIT -> flash(x, y, 1.8f, Col.rgb(0xFFD090), 0.1f)
            Ev.DIE -> flash(x, y, 5f, if (who < 0) Pal.LASER else c, 0.5f)
            Ev.RESPAWN -> flash(x, y, 5f, Col.rgb(0xBFF8FF), 0.7f)
            Ev.SAVE -> flash(x, y, 3.5f, Col.rgb(0x9AF8C0), 0.7f)
            Ev.SHIELD -> flash(x, y, 3.5f, Col.rgb(0xBFE8FF), 0.35f)
            Ev.SHIELD_UP -> { flash(x, y, 4f, Col.rgb(0xBFE8FF), 0.45f); particles.burst(x, y, 30, 3f, 0.5f, 0.04f, Col.rgb(0xBFE8FF), 0f) }
            Ev.TELEPORT -> flash(x, y, 3.5f, c, 0.35f)
            Ev.GEM -> { flash(x, y, 2.4f, c, 0.35f); if (pickups.size < 8) pickups += floatArrayOf(x, y, Float.fromBits(if (who == SPORE) Col.rgb(0x2FD26A) else Col.rgb(0x3FA8FF)), 0f) }
            Ev.SHATTER, Ev.CRUMBLE -> flash(x, y, 2f, Col.rgb(0xC0B8A0), 0.12f)
        }
        when (type) {
            Ev.JUMP -> particles.dust(x, y, 7, 1.2f)
            Ev.LAND -> { particles.dust(x, y, 6, 1.8f, -1f); particles.dust(x, y, 6, 1.8f, 1f); if (who in 0..1) vis[who].squash = 0.3f }
            Ev.DIE -> { particles.burst(x, y, 70, 9f, 1.1f, 0.12f, if (who < 0) Pal.LASER else c, 6f); particles.burst(x, y, 30, 4f, 1.4f, 0.2f, Col.WHITE, 0f) }
            Ev.SHIELD -> { particles.burst(x, y, 40, 5f, 0.6f, 0.05f, Col.rgb(0xBFE8FF), 4f); particles.burst(x, y, 8, 0.4f, 0.35f, 0.4f, Col.alpha(Col.WHITE, 0.7f), 0f) }
            Ev.TRAP -> particles.burst(x, y, 6, 2f, 0.3f, 0.04f, Col.rgb(0xFFE0B0), 6f)
            Ev.SHOOT -> particles.burst(x, y, 5, 1.5f, 0.5f, 0.07f, Col.argb(120, 180, 180, 186), -0.5f)
            Ev.HIT -> { particles.burst(x, y, 10, 4f, 0.3f, 0.035f, Col.rgb(0xFFD090), 8f); particles.dust(x, y, 3, 0.6f) }
            Ev.LAUNCH -> particles.burst(x, y, 16, 2.5f, 0.9f, 0.1f, Col.argb(140, 190, 190, 196), -0.3f)
            Ev.CRACK -> particles.dust(x, y, 4, 0.3f)
            Ev.SHATTER -> { particles.burst(x, y, 24, 4f, 0.7f, 0.06f, Col.rgb(0x9A98A6), 14f); particles.dust(x, y, 10, 1.6f); shake = max(shake, 0.4f) }
            Ev.SAVE -> repeat(30) { val a = particles.rnd() * 6.28f; particles.add(x + cos(a) * 0.6f, y + sin(a) * 0.3f, cos(a) * 0.6f, -0.8f - particles.rnd(), 1.2f, 0.035f, Col.rgb(0x9AF8C0), -0.3f) }
            Ev.RESPAWN -> { particles.burst(x, y, 40, 4f, 0.8f, 0.06f, Col.rgb(0xBFF8FF), 0f); particles.burst(x, y, 6, 0.3f, 0.3f, 0.5f, Col.alpha(Col.WHITE, 0.7f), 0f) }
            Ev.GEM -> {
                // the stone bursts into light: a flash, glittering shards and sparkles drifting up
                particles.burst(x, y, 6, 0.3f, 0.25f, 0.45f, Col.alpha(Col.WHITE, 0.8f), 0f)
                particles.burst(x, y, 34, 5.5f, 0.8f, 0.05f, c, 6f)
                repeat(18) { particles.add(x + (particles.rnd() - 0.5f) * 0.6f, y + (particles.rnd() - 0.5f) * 0.4f, (particles.rnd() - 0.5f) * 0.6f, -0.6f - particles.rnd(), 1.2f + particles.rnd() * 0.6f, 0.03f, Col.lighten(c, 0.6f), -0.4f) }
            }
            Ev.SPRING -> particles.burst(x, y - 0.4f, 14, 4f, 0.4f, 0.06f, Col.rgb(0xFF8A5D), 0f)
            Ev.TELEPORT -> particles.burst(x, y, 30, 4f, 0.6f, 0.08f, c, -2f)
            Ev.KEY, Ev.UNLOCK -> particles.burst(x, y, 30, 5f, 0.7f, 0.08f, Pal.GOLD, 0f)
            Ev.CRUMBLE -> { particles.burst(x, y, 20, 3f, 0.8f, 0.09f, Col.rgb(0xC09868), 9f); particles.dust(x, y + 0.3f, 10, 1.2f) }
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
