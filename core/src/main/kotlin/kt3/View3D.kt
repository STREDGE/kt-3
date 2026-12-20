package kt3

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/** How one hero moves in 3D: eased facing, stride, squash, blinking, death and respawn. */
class Anim3 {
    var rx = Float.NaN; var ry = Float.NaN
    var face = Float.NaN
    var walk = 0f; var squash = 0f; var launch = 0f; var lean = 0f; var lastVx = 0f
    var lastGround = true
    var blinkT = 2f; var blink = 0f
    var deadT = -1f; var spawnT = 1f
    var idle = 0f
    var grounded = true
    var vx = 0f; var vy = 0f
    /** How far the hero is turned from the camera: shows its face when standing, its back when running. */
    var turn = 0.5f
}

/**
 * Everything the 3D view keeps between frames that is not on the GPU: the camera, particles,
 * animation of the heroes and machines, short-lived lights. Lives in the app (so input and
 * the HUD can use the camera) and is drawn by [Render3D].
 */
class View3D {
    val cam = Cam3()
    val particles = Particles3()
    val anim = arrayOf(Anim3(), Anim3())
    /** Short-lived lights: x, y (map), radius, colour, life, max life. */
    val flashes = ArrayList<FloatArray>()
    var shake = 0f
    var alpha = 1f
    var level: Level? = null
        private set
    /** Lever handle angle and speed per lever. */
    var leverAng = FloatArray(0)
    /** Time since each spring cell last threw someone (by cell index). */
    val springT = HashMap<Int, Float>()
    /** Checkpoint banners being hoisted: index -> 0..1. */
    val cpRaise = HashMap<Int, Float>()
    private var lastCp = 0L
    /** Gem pickups flying up: x, y, colour, age. */
    val pickups = ArrayList<FloatArray>()
    /** Marks the players tapped ("look here!"), in map coordinates. */
    val pings = ArrayList<Ping>()
    private var doorPrev = FloatArray(0)

    fun lerpSnap(a: Float, b: Float) = if (abs(b - a) > 2f) b else a + (b - a) * alpha
    fun ipx(sim: Sim, p: Int) = lerpSnap(sim.prevPx[p], sim.px[p])
    fun ipy(sim: Sim, p: Int) = lerpSnap(sim.prevPy[p], sim.py[p])
    fun t(sim: Sim) = sim.tick - 1 + alpha

    fun reset() {
        particles.clear(); flashes.clear(); springT.clear(); cpRaise.clear(); pickups.clear(); pings.clear(); shake = 0f
        for (a in anim) { a.rx = Float.NaN; a.face = Float.NaN; a.deadT = -1f; a.spawnT = 0f; a.walk = 0f }
        cam.reset(); level = null
    }

    /** Called every frame before drawing: camera, heroes, machine animation. [local] = -1 on a shared screen. */
    fun update(sim: Sim, dt: Float, time: Float, local: Int) {
        val lv = sim.level
        if (lv !== level) {
            reset(); level = lv
            leverAng = FloatArray(lv.levers.size * 2) { if (it % 2 == 0) (if (lv.levers[it / 2].initial) 0.6f else -0.6f) else 0f }
            lastCp = sim.cpFlags
            doorPrev = FloatArray(lv.doors.size * 4) { -1f }
        }
        for (p in 0..1) animate(sim, p, dt, time)
        // levers swing with a little overshoot
        for (i in lv.levers.indices) {
            val tgt = if (sim.leverOn[i]) 0.6f else -0.6f
            var av = leverAng[i * 2 + 1]; var aa = leverAng[i * 2]
            val steps = (dt * 60f).toInt().coerceIn(1, 6)
            repeat(steps) { av += ((tgt - aa) * 420f - av * 22f) * (1f / 60f); aa += av * (1f / 60f) }
            leverAng[i * 2] = aa; leverAng[i * 2 + 1] = av
        }
        // freshly reached flags are hoisted up the mast
        for (i in lv.checkpoints.indices) {
            val on = (sim.cpFlags shr i) and 1L != 0L
            if (on && (lastCp shr i) and 1L == 0L) cpRaise[i] = 0f
        }
        lastCp = sim.cpFlags
        val itc = cpRaise.entries.iterator()
        while (itc.hasNext()) { val e = itc.next(); val nz = e.value + dt / 0.7f; if (nz >= 1f) itc.remove() else e.setValue(nz) }
        val its = springT.entries.iterator()
        while (its.hasNext()) { val e = its.next(); val nz = e.value + dt; if (nz > 1f) its.remove() else e.setValue(nz) }
        // doors scrape their tracks
        val tmp = FloatArray(4)
        for (i in lv.doors.indices) {
            val d = lv.doors[i]
            if (!sim.doorRect(i, tmp)) { doorPrev[i * 4] = -1f; continue }
            val pi = i * 4
            if (doorPrev[pi] >= 0f && (abs(doorPrev[pi + 2] - tmp[2]) > 0.003f || abs(doorPrev[pi + 3] - tmp[3]) > 0.003f) && particles.rnd() < 0.5f) {
                val vertical = d.w <= d.h
                val sx = if (vertical) tmp[0] + particles.rnd() * tmp[2] else tmp[0] + tmp[2]
                val sy = if (vertical) tmp[1] + tmp[3] else tmp[1] + particles.rnd() * tmp[3]
                particles.add(sx, sy, (particles.rnd() - 0.5f) * 1.4f, (particles.rnd() - 0.5f) * 3f, -1.5f - particles.rnd() * 2f, (particles.rnd() - 0.5f) * 2f, 0.35f, 0.03f, 0xFFC060, 12f)
            }
            doorPrev[pi] = tmp[0]; doorPrev[pi + 1] = tmp[1]; doorPrev[pi + 2] = tmp[2]; doorPrev[pi + 3] = tmp[3]
        }
        // camera: follow the local hero, or the pair on a shared screen
        val shared = local < 0
        val fx: Float; val fy: Float; val vx: Float; val face: Int; val spread: Float
        if (shared) {
            val ax = ipx(sim, 0) + Phys.PW / 2; val bx = ipx(sim, 1) + Phys.PW / 2
            val ay = ipy(sim, 0) + Phys.PH / 2; val by = ipy(sim, 1) + Phys.PH / 2
            fx = (ax + bx) / 2; fy = -(ay + by) / 2 + 0.4f
            vx = (sim.pvx[0] + sim.pvx[1]) / 2; face = 1
            spread = kotlin.math.sqrt((ax - bx) * (ax - bx) + (ay - by) * (ay - by))
        } else {
            val p = local.coerceIn(0, 1)
            fx = ipx(sim, p) + Phys.PW / 2; fy = -(ipy(sim, p) + Phys.PH / 2) + 0.9f
            vx = sim.pvx[p]; face = sim.pface[p]; spread = 0f
        }
        // explosions and shattering rock shake the camera a little
        if (shake > 0f) { val k = shake * shake * 0.14f; cam.jx = sin(time * 53f) * k; cam.jy = cos(time * 41f) * k } else { cam.jx = 0f; cam.jy = 0f }
        cam.update(dt, fx, fy, vx, face, spread, shared)
        // particles and short lights
        particles.update(dt)
        val itf = flashes.iterator()
        while (itf.hasNext()) { val f = itf.next(); f[4] -= dt; if (f[4] <= 0f) itf.remove() }
        shake = (shake - dt * 1.6f).coerceAtLeast(0f)
        val itp = pickups.iterator()
        while (itp.hasNext()) { val q = itp.next(); q[3] += dt; if (q[3] > 0.7f) itp.remove() }
        val itg = pings.iterator()
        while (itg.hasNext()) { val g = itg.next(); g.t += dt; if (g.t > 2.5f) itg.remove() }
        // fire and smoke trailing from rockets
        for (i in lv.rockets.indices) if (sim.rkLife[i] > 0 && particles.rnd() < 0.85f) {
            val a = sim.rkA[i]
            particles.add(sim.rkX[i] - cos(a) * 0.38f, sim.rkY[i] - sin(a) * 0.38f, (particles.rnd() - 0.5f) * 0.1f,
                (particles.rnd() - 0.5f) * 0.4f, -0.3f - particles.rnd() * 0.3f, (particles.rnd() - 0.5f) * 0.3f, 1.3f, 0.11f + particles.rnd() * 0.06f, 0xAAAAB0, -0.2f, 1, 0.45f)
        }
    }

    private fun animate(sim: Sim, p: Int, dt: Float, time: Float) {
        val v = anim[p]
        val dead = sim.phase == Sim.DEAD && sim.deadWho == p
        if (dead) {
            if (v.deadT < 0f) v.deadT = 0f
            v.deadT += dt
            return
        }
        if (v.deadT >= 0f) { v.deadT = -1f; v.spawnT = 0f }
        val nx = ipx(sim, p); val ny = ipy(sim, p)
        v.rx = nx; v.ry = ny
        v.vx = sim.pvx[p]; v.vy = sim.pvy[p]
        val grounded = sim.pground[p] != 0
        v.grounded = grounded
        if (grounded && !v.lastGround) v.squash = 0.26f
        if (!grounded && v.lastGround && sim.pvy[p] < -5f) v.launch = 1f
        v.lastGround = grounded
        val decay = exp(-dt * 12f)
        v.squash *= decay; v.launch *= exp(-dt * 13f)
        val acc = (sim.pvx[p] - v.lastVx) / dt.coerceAtLeast(1e-3f); v.lastVx = sim.pvx[p]
        val leanT = (abs(sim.pvx[p]) / Phys.RUN * 0.12f + (acc * sim.pface[p] / 70f).coerceIn(-1f, 1f) * 0.08f).coerceIn(-0.15f, 0.2f) * (if (grounded) 1f else 0.5f)
        v.lean += (leanT - v.lean) * min(1f, dt * 10f)
        if (grounded && abs(sim.pvx[p]) < 0.2f) v.idle += dt else v.idle = 0f
        v.spawnT += dt
        if (grounded && abs(sim.pvx[p]) > 0.5f) v.walk += dt * abs(sim.pvx[p]) * 2.9f else v.walk *= exp(-dt * 12f)
        val turnK = if (abs(sim.pvx[p]) > 0.5f || !grounded) 1.3f else 0.45f
        v.turn += (turnK - v.turn) * min(1f, dt * 6f)
        val target = sim.pface[p].toFloat()
        v.face = if (v.face.isNaN()) target else v.face + (target - v.face) * min(1f, dt * 11f)
        v.blinkT -= dt
        if (v.blinkT <= 0f) { v.blink = 0.13f; v.blinkT = 2.2f + particles.rnd() * 3.5f }
        if (v.blink > 0f) v.blink -= dt
        if (sim.ppush[p] && particles.rnd() < 0.3f) particles.dust(nx + Phys.PW / 2 - sim.pface[p] * 0.3f, ny + Phys.PH, 1, 0.5f, -sim.pface[p].toFloat())
    }

    fun flash(x: Float, y: Float, r: Float, color: Int, life: Float) { if (flashes.size < 16) flashes += floatArrayOf(x, y, r, Float.fromBits(color and 0xFFFFFF), life, life) }

    /** Simulation events: light, sparks and dust (the same recipes as the 2D renderer, in depth). */
    fun onEvent(type: Int, x: Float, y: Float, who: Int) {
        val c = when (who) { ION -> 0x7FEBFF; SPORE -> 0xD8FF7A; else -> 0xFFFFFF }
        val pt = particles
        when (type) {
            Ev.BOOM -> flash(x, y, 8f, 0xFFA040, 0.6f)
            Ev.SHOOT -> flash(x, y, 3f, 0xFFC070, 0.1f)
            Ev.LAUNCH -> flash(x, y, 3.6f, 0xFFA050, 0.25f)
            Ev.HIT -> flash(x, y, 2f, 0xFFD090, 0.1f)
            Ev.DIE -> flash(x, y, 5.5f, if (who < 0) 0xFF3B5C else c, 0.5f)
            Ev.RESPAWN -> flash(x, y, 5f, 0xBFF8FF, 0.7f)
            Ev.SAVE -> flash(x, y, 4f, 0x9AF8C0, 0.8f)
            Ev.SHIELD -> flash(x, y, 4f, 0xBFE8FF, 0.35f)
            Ev.SHIELD_UP -> { flash(x, y, 4.5f, 0xBFE8FF, 0.45f); pt.burst(x, y, 30, 3f, 0.5f, 0.04f, 0xBFE8FF) }
            Ev.TELEPORT -> flash(x, y, 4f, c, 0.35f)
            Ev.GEM -> { flash(x, y, 3f, c, 0.35f); if (pickups.size < 8) pickups += floatArrayOf(x, y, Float.fromBits(if (who == SPORE) 0x2FD26A else 0x3FA8FF), 0f) }
            Ev.SHATTER, Ev.CRUMBLE -> flash(x, y, 2f, 0xC0B8A0, 0.12f)
        }
        when (type) {
            Ev.JUMP -> pt.dust(x, y, 8, 1.2f)
            Ev.LAND -> { pt.dust(x, y, 6, 1.8f, -1f); pt.dust(x, y, 6, 1.8f, 1f); if (who in 0..1) anim[who].squash = 0.3f }
            Ev.DIE -> { pt.burst(x, y, 70, 9f, 1.1f, 0.12f, if (who < 0) 0xFF3B5C else c, 6f); pt.burst(x, y, 30, 4f, 1.4f, 0.2f, 0xFFFFFF) }
            Ev.SHIELD -> { pt.burst(x, y, 40, 5f, 0.6f, 0.05f, 0xBFE8FF, 4f) }
            Ev.TRAP -> pt.burst(x, y, 8, 2f, 0.3f, 0.04f, 0xFFE0B0, 6f)
            Ev.SHOOT -> pt.burst(x, y, 6, 1.5f, 0.5f, 0.08f, 0xB4B4BA, -0.5f, 1)
            Ev.HIT -> { pt.burst(x, y, 12, 4f, 0.3f, 0.035f, 0xFFD090, 8f); pt.dust(x, y, 3, 0.6f) }
            Ev.LAUNCH -> pt.burst(x, y, 18, 2.5f, 0.9f, 0.12f, 0xBEBEC4, -0.3f, 1)
            Ev.CRACK -> pt.dust(x, y, 5, 0.3f)
            Ev.SHATTER -> { pt.burst(x, y, 26, 4f, 0.7f, 0.06f, 0x9A98A6, 14f, 2); pt.dust(x, y, 10, 1.6f); shake = max(shake, 0.4f) }
            Ev.SAVE -> repeat(36) { val a = pt.rnd() * 6.28f; pt.add(x + cos(a) * 0.6f, y, sin(a) * 0.6f, cos(a) * 0.6f, -0.8f - pt.rnd(), sin(a) * 0.6f, 1.3f, 0.04f, 0x9AF8C0, -0.3f) }
            Ev.RESPAWN -> pt.burst(x, y, 44, 4f, 0.8f, 0.06f, 0xBFF8FF)
            Ev.GEM -> {
                pt.burst(x, y, 36, 5.5f, 0.8f, 0.05f, c, 6f)
                repeat(18) { pt.add(x + (pt.rnd() - 0.5f) * 0.6f, y + (pt.rnd() - 0.5f) * 0.4f, (pt.rnd() - 0.5f) * 0.4f, (pt.rnd() - 0.5f) * 0.6f, -0.6f - pt.rnd(), (pt.rnd() - 0.5f) * 0.4f, 1.3f + pt.rnd() * 0.6f, 0.035f, 0xFFFFFF, -0.4f) }
            }
            Ev.SPRING -> {
                pt.burst(x, y - 0.4f, 14, 4f, 0.4f, 0.06f, 0xFF8A5D)
                val lv = level
                if (lv != null) {
                    val cx = x.toInt(); val cy = y.toInt()
                    for (dy in -1..1) for (dx in -1..1) if (lv.tile(cx + dx, cy + dy) == T.SPRING) springT[(cy + dy) * lv.cols + cx + dx] = 0f
                }
            }
            Ev.TELEPORT -> pt.burst(x, y, 34, 4f, 0.6f, 0.08f, c, -2f)
            Ev.KEY, Ev.UNLOCK -> pt.burst(x, y, 34, 5f, 0.7f, 0.08f, 0xFFC43D)
            Ev.CRUMBLE -> { pt.burst(x, y, 22, 3f, 0.8f, 0.09f, 0xC09868, 9f, 2); pt.dust(x, y + 0.3f, 10, 1.2f) }
            Ev.WIN -> { pt.burst(x, y, 90, 8f, 1.5f, 0.1f, 0x7FEBFF, 1f); pt.burst(x, y, 90, 8f, 1.5f, 0.1f, 0xD8FF7A, 1f) }
            Ev.LEVER, Ev.PLATE, Ev.BUTTON -> pt.burst(x, y, 10, 2f, 0.3f, 0.05f, 0xFFFFFF)
            Ev.BOOM -> {
                pt.burst(x, y, 100, 11f, 0.8f, 0.14f, 0xFFB040, 8f)
                pt.burst(x, y, 50, 6f, 0.6f, 0.22f, 0xFFF0A0)
                pt.burst(x, y - 0.3f, 40, 2.5f, 1.6f, 0.34f, 0x5A5050, -1.5f, 1)
                shake = 1f
            }
        }
    }
}
