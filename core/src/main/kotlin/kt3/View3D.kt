package kt3

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/** How one hero moves in 3D: eased facing, stride, squash, blinking, death and respawn. */
class Anim3 {
    var rx = Float.NaN; var ry = Float.NaN; var rz = 0f
    var face = Float.NaN
    /** Which way the body faces (radians about the vertical, 0 = towards +z). */
    var yaw = Float.NaN
    var walk = 0f; var squash = 0f; var launch = 0f; var lean = 0f; var lastVx = 0f
    var lastGround = true
    var blinkT = 2f; var blink = 0f
    var deadT = -1f; var spawnT = 1f
    var idle = 0f
    var grounded = true
    var vx = 0f; var vy = 0f; var vz = 0f
    var lastSp = 0f

    // jelly: springy secondary motion of the body — only the look, it never touches the game
    /** The squash spring: + squashed (wide and low), − stretched (thin and tall); and its speed. */
    var jelly = 0f; var jellyV = 0f
    /** The sway spring: how far the top of the body lags behind, along world x and z (radians); its speed. */
    var swayX = 0f; var swayZ = 0f; var swayVX = 0f; var swayVZ = 0f
    /** The sway in the body's own frame, for the renderer: tipped forwards, tipped sideways. */
    var pitch = 0f; var roll = 0f
    /** The fastest fall since leaving the ground (how hard the landing squashes); speeds a frame ago. */
    var fallV = 0f; var lastVy = 0f; var lastVz = 0f
    /** A landing the simulation reported and the body has not felt yet; time since the last one. */
    var landed = false; var kickT = 1f

    /** Puts the jelly at rest (somewhere new: a respawn, a teleport, a new level). */
    fun calm() {
        jelly = 0f; jellyV = 0f; swayX = 0f; swayZ = 0f; swayVX = 0f; swayVZ = 0f; pitch = 0f; roll = 0f
        lastVx = vx; lastVy = vy; lastVz = vz; fallV = 0f; landed = false; kickT = 1f; squash = 0f
    }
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
    /** Short-lived lights: x, y (map), radius, colour, life, max life, z. */
    val flashes = ArrayList<FloatArray>()
    var shake = 0f
    var alpha = 1f
    var level: Level? = null
        private set
    /** Lever handle angle and speed per lever. */
    var leverAng = FloatArray(0)
    /** Which way each drone looks (about the vertical, 0 = towards +x; NaN until it has seen someone). */
    var droneYaw = FloatArray(0)
    /** Time since each spring cell last threw someone (by cell index). */
    val springT = HashMap<Int, Float>()
    /** Checkpoint banners being hoisted: index -> 0..1. */
    val cpRaise = HashMap<Int, Float>()
    private var lastCp = 0L
    /** Gem pickups flying up: x, y, colour, age, z. */
    val pickups = ArrayList<FloatArray>()
    /** Marks the players tapped ("look here!"), in map coordinates. */
    val pings = ArrayList<Ping>()
    private var doorPrev = FloatArray(0)

    fun lerpSnap(a: Float, b: Float) = if (abs(b - a) > 2f) b else a + (b - a) * alpha
    fun ipx(sim: Sim, p: Int) = lerpSnap(sim.prevPx[p], sim.px[p])
    fun ipy(sim: Sim, p: Int) = lerpSnap(sim.prevPy[p], sim.py[p])
    fun ipz(sim: Sim, p: Int) = lerpSnap(sim.prevPz[p], sim.pz[p])
    fun t(sim: Sim) = sim.tick - 1 + alpha

    fun reset() {
        particles.clear(); flashes.clear(); springT.clear(); cpRaise.clear(); pickups.clear(); pings.clear(); shake = 0f
        for (a in anim) { a.rx = Float.NaN; a.face = Float.NaN; a.yaw = Float.NaN; a.deadT = -1f; a.spawnT = 0f; a.walk = 0f; a.calm() }
        cam.reset(); level = null; particles.level = null
    }

    /** Called every frame before drawing: camera, heroes, machine animation. [local] = -1 on a shared screen. */
    fun update(sim: Sim, dt: Float, time: Float, local: Int) {
        val lv = sim.level
        if (lv !== level) {
            reset(); level = lv; particles.level = lv
            leverAng = FloatArray(lv.levers.size * 2) { if (it % 2 == 0) (if (lv.levers[it / 2].initial) 0.6f else -0.6f) else 0f }
            lastCp = sim.cpFlags
            doorPrev = FloatArray(lv.doors.size * 4) { -1f }
            droneYaw = FloatArray(lv.drones.size) { Float.NaN }
            cam.level = lv
        }
        for (p in 0..1) animate(sim, p, dt, time)
        // drones turn their eye on the nearest hero (eased: a hero passing underneath does not make them spin)
        if (sim.dronesActive) for (i in lv.drones.indices) {
            val tt = t(sim)
            val cx = sim.droneX(i, tt); val cy = sim.droneY(i, tt); val cz = lerpSnap(sim.prevDnZ[i], sim.dnZ[i])
            var best = -1; var bd = Float.MAX_VALUE
            for (p in 0..1) {
                if (sim.phase == Sim.DEAD && sim.deadWho == p) continue
                val dx = ipx(sim, p) + Phys.PW / 2 - cx; val dy = ipy(sim, p) + Phys.PH / 2 - cy; val dz = ipz(sim, p) - cz
                val d = dx * dx + dy * dy + dz * dz
                if (d < bd) { bd = d; best = p }
            }
            if (best < 0) continue
            val dx = ipx(sim, best) + Phys.PW / 2 - cx; val dz = ipz(sim, best) - cz
            if (dx * dx + dz * dz < 0.04f) continue
            val target = atan2(-dz, dx)
            val cur = droneYaw[i]
            droneYaw[i] = if (cur.isNaN()) target else cur + wrap(target - cur) * min(1f, dt * 5f)
        }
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
        val tmp = doorTmp
        for (i in lv.doors.indices) {
            val d = lv.doors[i]
            if (!sim.doorRect(i, tmp)) { doorPrev[i * 4] = -1f; continue }
            val pi = i * 4
            if (doorPrev[pi] >= 0f && (abs(doorPrev[pi + 2] - tmp[2]) > 0.003f || abs(doorPrev[pi + 3] - tmp[3]) > 0.003f) && particles.rnd() < 0.5f) {
                val vertical = d.w <= d.h
                val sx = if (vertical) tmp[0] + particles.rnd() * tmp[2] else tmp[0] + tmp[2]
                val sy = if (vertical) tmp[1] + tmp[3] else tmp[1] + particles.rnd() * tmp[3]
                particles.add(sx, sy, (particles.rnd() - 0.5f) * 7.6f, (particles.rnd() - 0.5f) * 3f, -1.5f - particles.rnd() * 2f, (particles.rnd() - 0.5f) * 2f, 0.35f, 0.03f, 0xFFC060, 12f)
            }
            doorPrev[pi] = tmp[0]; doorPrev[pi + 1] = tmp[1]; doorPrev[pi + 2] = tmp[2]; doorPrev[pi + 3] = tmp[3]
        }
        // camera: follow the local hero, or the pair on a shared screen
        val shared = local < 0
        val fx: Float; val fy: Float; val fz: Float; val vx: Float; val face: Int; val spread: Float
        if (shared) {
            val ax = ipx(sim, 0) + Phys.PW / 2; val bx = ipx(sim, 1) + Phys.PW / 2
            val ay = ipy(sim, 0) + Phys.PH / 2; val by = ipy(sim, 1) + Phys.PH / 2
            fx = (ax + bx) / 2; fy = -(ay + by) / 2 + 0.4f
            fz = (ipz(sim, 0) + ipz(sim, 1)) / 2
            vx = (sim.pvx[0] + sim.pvx[1]) / 2; face = 1
            spread = sqrt((ax - bx) * (ax - bx) + (ay - by) * (ay - by))
        } else {
            val p = local.coerceIn(0, 1)
            fx = ipx(sim, p) + Phys.PW / 2; fy = -(ipy(sim, p) + Phys.PH / 2) + 0.75f
            fz = ipz(sim, p)
            vx = sim.pvx[p]; face = sim.pface[p]; spread = 0f
        }
        // explosions and shattering rock shake the camera a little
        if (shake > 0f) { val k = shake * shake * 0.14f; cam.jx = sin(time * 53f) * k; cam.jy = cos(time * 41f) * k } else { cam.jx = 0f; cam.jy = 0f }
        cam.update(dt, fx, fy, fz, vx, face, spread, shared)
        // particles and short lights
        particles.update(dt)
        val itf = flashes.iterator()
        while (itf.hasNext()) { val f = itf.next(); f[4] -= dt; if (f[4] <= 0f) itf.remove() }
        shake = (shake - dt * 1.6f).coerceAtLeast(0f)
        val itp = pickups.iterator()
        while (itp.hasNext()) { val q = itp.next(); q[3] += dt; if (q[3] > 0.7f) itp.remove() }
        val itg = pings.iterator()
        while (itg.hasNext()) { val g = itg.next(); g.t += dt; if (g.t > 2.5f) itg.remove() }
        // smoke trailing from rockets, where each one flies
        for (i in lv.rockets.indices) if (sim.rkLife[i] > 0) repeat(2) {
            val a = sim.rkA[i]
            val z = sim.rkZ[i] - (sim.rkZ[i] - sim.prevRkZ[i]) * 4f
            particles.add(sim.rkX[i] - cos(a) * 0.4f, sim.rkY[i] - sin(a) * 0.4f, z + (particles.rnd() - 0.5f) * 0.08f,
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
        val respawned = v.deadT >= 0f
        if (respawned) { v.deadT = -1f; v.spawnT = 0f }
        val nx = ipx(sim, p); val ny = ipy(sim, p); val nz = ipz(sim, p)
        // put down somewhere new (respawn, teleport, a new level): the jelly starts at rest there
        val moved = v.rx.isNaN() || abs(nx - v.rx) > 1.5f || abs(ny - v.ry) > 1.5f || abs(nz - v.rz) > 1.5f
        v.rx = nx; v.ry = ny; v.rz = nz
        v.vx = sim.pvx[p]; v.vy = sim.pvy[p]; v.vz = sim.pvz[p]
        if (respawned || moved) v.calm()
        val sp = sqrt(v.vx * v.vx + v.vz * v.vz)
        val grounded = sim.pground[p] != 0
        v.grounded = grounded
        jiggle(v, p, grounded, dt)
        v.lastGround = grounded
        v.launch *= exp(-dt * 13f)
        val acc = (sp - v.lastSp) / dt.coerceAtLeast(1e-3f); v.lastSp = sp
        val leanT = (sp / Phys.RUN * 0.12f + (acc / 70f).coerceIn(-1f, 1f) * 0.08f).coerceIn(-0.15f, 0.2f) * (if (grounded) 1f else 0.5f)
        v.lean += (leanT - v.lean) * min(1f, dt * 10f)
        if (grounded && sp < 0.2f) v.idle += dt else v.idle = 0f
        v.spawnT += dt
        if (grounded && sp > 0.5f) v.walk += dt * sp * 2.9f else v.walk *= exp(-dt * 12f)
        // the body turns to where it walks; standing a while, it looks round at the camera
        val target = when {
            sp > 0.6f -> atan2(v.vx, v.vz)
            v.yaw.isNaN() -> atan2(sim.pface[p].toFloat(), 0f)
            v.idle > 1.6f -> { val toCam = atan2(cam.ex - (nx + Phys.PW / 2), cam.ez - nz); v.yaw + wrap(toCam - v.yaw) * 0.55f }
            else -> v.yaw
        }
        v.yaw = if (v.yaw.isNaN()) target else v.yaw + wrap(target - v.yaw) * min(1f, dt * (if (sp > 0.6f) 13f else 3f))
        // the sway seen from the body: tipped forwards along where it faces, and sideways
        val fs = sin(v.yaw); val fc = cos(v.yaw)
        v.pitch = v.swayX * fs + v.swayZ * fc
        v.roll = -v.swayX * fc + v.swayZ * fs
        v.face = sim.pface[p].toFloat()
        v.blinkT -= dt
        if (v.blinkT <= 0f) { v.blink = 0.13f; v.blinkT = 2.2f + particles.rnd() * 3.5f }
        if (v.blink > 0f) v.blink -= dt
        if (sim.ppush[p] && particles.rnd() < 0.3f) particles.dust(nx + Phys.PW / 2 - sim.pface[p] * 0.3f, ny + Phys.PH, 1, 0.5f, -sim.pface[p].toFloat(), nz)
    }

    /**
     * The body's jelly. Two damped springs: one squashes and stretches it (a landing squashes it as
     * hard as the fall was fast, a jump or a spring stretches it, a bumped head squashes it), the
     * other tips it (its top lags behind every change of speed — a start, a stop, a sharp turn, a
     * wall — and wobbles back upright). Ion, a blob of light, wobbles more than Spore.
     */
    private fun jiggle(v: Anim3, p: Int, grounded: Boolean, dt: Float) {
        val blob = p == ION
        // the springs: stiffness (rad/s) and damping ratio
        val wj = if (blob) 17f else 22f; val zj = if (blob) 0.2f else 0.32f
        val ws = if (blob) 13f else 16f; val zs = if (blob) 0.25f else 0.38f
        // takeoff: a stretch that springs back (the rest of it is the renderer's, from the speed)
        if (!grounded && v.lastGround && v.vy < -5f) {
            v.launch = 0.65f
            v.jellyV -= (if (blob) 1.8f else 2.2f) * min(1f, -v.vy / Phys.JUMP_V)
        }
        if (!grounded) v.fallV = max(v.fallV, v.vy)
        // landing: squash as hard as the fall was fast (at most once in a moment)
        v.kickT += dt
        if ((grounded && !v.lastGround) || v.landed) {
            if (v.kickT > 0.12f && v.fallV > 1f) { v.jellyV += min(if (blob) 9f else 11f, v.fallV * (if (blob) 0.5f else 0.66f)); v.kickT = 0f }
            v.fallV = 0f; v.landed = false
        }
        // a head bumped on a ceiling: rising fast, stopped dead
        if (!grounded && v.lastVy < -3f && v.vy > -0.1f && v.vy < 1.5f) v.jellyV += min(4f, -v.lastVy * 0.3f)
        v.lastVy = v.vy
        // every change of speed leaves the top of the body behind for a moment
        val g = (if (grounded) 1f else 0.6f) * (if (blob) 0.3f else 0.24f)
        v.swayVX -= (v.vx - v.lastVx) * g; v.swayVZ -= (v.vz - v.lastVz) * g
        v.lastVx = v.vx; v.lastVz = v.vz
        // short steps keep the springs steady whatever the frame rate
        val t = min(dt, 0.1f)
        val n = (t * 120f).toInt() + 1
        val h = t / n
        repeat(n) {
            v.jellyV += (-wj * wj * v.jelly - 2f * zj * wj * v.jellyV) * h
            v.jelly += v.jellyV * h
            v.swayVX += (-ws * ws * v.swayX - 2f * zs * ws * v.swayVX) * h
            v.swayVZ += (-ws * ws * v.swayZ - 2f * zs * ws * v.swayVZ) * h
            v.swayX += v.swayVX * h; v.swayZ += v.swayVZ * h
        }
        // never so far that the body looks broken
        if (v.jelly > 0.36f) { v.jelly = 0.36f; v.jellyV = min(v.jellyV, 0f) }
        if (v.jelly < -0.2f) { v.jelly = -0.2f; v.jellyV = max(v.jellyV, 0f) }
        if (abs(v.swayX) > 0.35f) { v.swayX = v.swayX.coerceIn(-0.35f, 0.35f); v.swayVX = 0f }
        if (abs(v.swayZ) > 0.35f) { v.swayZ = v.swayZ.coerceIn(-0.35f, 0.35f); v.swayVZ = 0f }
        v.squash = v.jelly
    }

    private fun wrap(a: Float): Float {
        var x = a
        while (x > PI_F) x -= 2f * PI_F
        while (x < -PI_F) x += 2f * PI_F
        return x
    }
    private val PI_F = Math.PI.toFloat()
    private val doorTmp = FloatArray(4)

    fun flash(x: Float, y: Float, r: Float, color: Int, life: Float, z: Float = 0f) { if (flashes.size < 16) flashes += floatArrayOf(x, y, r, Float.fromBits(color and 0xFFFFFF), life, life, z) }

    /**
     * Simulation events: light, sparks and dust (the same recipes as the 2D renderer, in depth).
     * What happens to a hero happens where the hero stands across the band; a shot, a hit or a
     * blast happens at the [ez] the simulation gives; anything else spans the band.
     */
    fun onEvent(type: Int, x: Float, y: Float, who: Int, ez: Float = Float.NaN) {
        val c = when (who) { ION -> 0x7FEBFF; SPORE -> 0xD8FF7A; else -> 0xFFFFFF }
        val pt = particles
        // for guns [who] is the kind of shot, not a hero
        val machine = type == Ev.SHOOT || type == Ev.HIT || type == Ev.LAUNCH || type == Ev.BOOM || type == Ev.BEEP
        val hz = when {
            !ez.isNaN() -> ez
            !machine && who in 0..1 && !anim[who].rx.isNaN() -> anim[who].rz
            else -> Float.NaN
        }
        val wide = hz.isNaN()
        val z = if (wide) 0f else hz
        fun burst(px: Float, py: Float, n: Int, speed: Float, l: Float, s: Float, col: Int, g: Float = 0f, k: Int = 0) {
            if (!wide) { pt.burst(px, py, n, speed, l, s, col, g, k, z); return }
            for (zz in Z3.ROW3) pt.burst(px, py, (n + 2) / 3, speed, l, s, col, g, k, zz)
        }
        fun dust(px: Float, py: Float, n: Int, spread: Float, dir: Float = 0f) {
            if (!wide) { pt.dust(px, py, n, spread, dir, z); return }
            for (zz in Z3.ROW3) pt.dust(px, py, (n + 2) / 3, spread, dir, zz)
        }
        when (type) {
            Ev.BOOM -> flash(x, y, 8f, 0xFFA040, 0.6f, z)
            Ev.SHOOT -> flash(x, y, 3f, 0xFFC070, 0.1f, z)
            Ev.LAUNCH -> flash(x, y, 3.6f, 0xFFA050, 0.25f, z)
            Ev.HIT -> flash(x, y, 2f, 0xFFD090, 0.1f, z)
            Ev.DIE -> flash(x, y, 5.5f, if (who < 0) 0xFF3B5C else c, 0.5f, z)
            Ev.RESPAWN -> flash(x, y, 5f, 0xBFF8FF, 0.7f, z)
            Ev.SAVE -> flash(x, y, 4f, 0x9AF8C0, 0.8f, z)
            Ev.SHIELD -> flash(x, y, 4f, 0xBFE8FF, 0.35f, z)
            Ev.SHIELD_UP -> { flash(x, y, 4.5f, 0xBFE8FF, 0.45f, z); burst(x, y, 30, 3f, 0.5f, 0.04f, 0xBFE8FF) }
            Ev.TELEPORT -> flash(x, y, 4f, c, 0.35f, z)
            Ev.GEM -> { flash(x, y, 3f, c, 0.35f, z); if (pickups.size < 8) pickups += floatArrayOf(x, y, Float.fromBits(if (who == SPORE) 0x2FD26A else 0x3FA8FF), 0f, z) }
            Ev.SHATTER, Ev.CRUMBLE -> flash(x, y, 2f, 0xC0B8A0, 0.12f, z)
        }
        when (type) {
            Ev.JUMP -> dust(x, y, 8, 1.2f)
            Ev.LAND -> { dust(x, y, 6, 1.8f, -1f); dust(x, y, 6, 1.8f, 1f); if (who in 0..1) anim[who].landed = true }
            Ev.DIE -> { burst(x, y, 70, 9f, 1.1f, 0.12f, if (who < 0) 0xFF3B5C else c, 6f); burst(x, y, 30, 4f, 1.4f, 0.2f, 0xFFFFFF) }
            Ev.SHIELD -> { burst(x, y, 40, 5f, 0.6f, 0.05f, 0xBFE8FF, 4f) }
            Ev.TRAP -> burst(x, y, 12, 2f, 0.3f, 0.04f, 0xFFE0B0, 6f)
            Ev.SHOOT -> burst(x, y, 9, 1.5f, 0.5f, 0.08f, 0xB4B4BA, -0.5f, 1)
            Ev.HIT -> { burst(x, y, 12, 4f, 0.3f, 0.035f, 0xFFD090, 8f); dust(x, y, 3, 0.6f) }
            Ev.LAUNCH -> burst(x, y, 18, 2.5f, 0.9f, 0.12f, 0xBEBEC4, -0.3f, 1)
            Ev.CRACK -> dust(x, y, 6, 0.3f)
            Ev.SHATTER -> { burst(x, y, 30, 4f, 0.7f, 0.06f, 0x9A98A6, 14f, 2); dust(x, y, 12, 1.6f); shake = max(shake, 0.4f) }
            Ev.SAVE -> repeat(36) { val a = pt.rnd() * 6.28f; pt.add(x + cos(a) * 0.6f, y, z + sin(a) * 0.6f, cos(a) * 0.6f, -0.8f - pt.rnd(), sin(a) * 0.6f, 1.3f, 0.04f, 0x9AF8C0, -0.3f) }
            Ev.RESPAWN -> burst(x, y, 44, 4f, 0.8f, 0.06f, 0xBFF8FF)
            Ev.GEM -> {
                burst(x, y, 36, 5.5f, 0.8f, 0.05f, c, 6f)
                repeat(18) { pt.add(x + (pt.rnd() - 0.5f) * 0.6f, y + (pt.rnd() - 0.5f) * 0.4f, z + (pt.rnd() - 0.5f) * 0.4f, (pt.rnd() - 0.5f) * 0.6f, -0.6f - pt.rnd(), (pt.rnd() - 0.5f) * 0.4f, 1.3f + pt.rnd() * 0.6f, 0.035f, 0xFFFFFF, -0.4f) }
            }
            Ev.SPRING -> {
                burst(x, y - 0.4f, 14, 4f, 0.4f, 0.06f, 0xFF8A5D)
                // the hero it throws: no landing squash, a long springy stretch instead
                if (who in 0..1) { val a = anim[who]; a.landed = false; a.fallV = 0f; a.launch = 0.65f; a.jellyV -= if (who == ION) 3f else 3.6f }
                val lv = level
                if (lv != null) {
                    val cx = x.toInt(); val cy = y.toInt()
                    for (dy in -1..1) for (dx in -1..1) if (lv.tile(cx + dx, cy + dy) == T.SPRING) springT[(cy + dy) * lv.cols + cx + dx] = 0f
                }
            }
            Ev.TELEPORT -> burst(x, y, 34, 4f, 0.6f, 0.08f, c, -2f)
            Ev.KEY, Ev.UNLOCK -> burst(x, y, 34, 5f, 0.7f, 0.08f, 0xFFC43D)
            Ev.CRUMBLE -> { burst(x, y, 30, 3f, 0.8f, 0.09f, 0xC09868, 9f, 2); dust(x, y + 0.3f, 12, 1.2f) }
            Ev.WIN -> { burst(x, y, 90, 8f, 1.5f, 0.1f, 0x7FEBFF, 1f); burst(x, y, 90, 8f, 1.5f, 0.1f, 0xD8FF7A, 1f) }
            Ev.LEVER, Ev.PLATE, Ev.BUTTON -> burst(x, y, 10, 2f, 0.3f, 0.05f, 0xFFFFFF)
            Ev.BOOM -> {
                burst(x, y, 100, 11f, 0.8f, 0.14f, 0xFFB040, 8f)
                burst(x, y, 50, 6f, 0.6f, 0.22f, 0xFFF0A0)
                burst(x, y - 0.3f, 40, 2.5f, 1.6f, 0.34f, 0x5A5050, -1.5f, 1)
                shake = 1f
            }
        }
    }
}
