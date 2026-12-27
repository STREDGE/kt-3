package kt3

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

object In {
    const val LEFT = 1
    const val RIGHT = 2
    const val JUMP = 4
    const val DOWN = 8
    /** Raise a shield (if you have one left). */
    const val SHIELD = 16
    /** 3D: the stick's exact direction rides in the upper bits — x in bits 8..15, z in 16..23 (signed, ±127). */
    const val ANALOG = 32

    fun ax(b: Int) = if (b and ANALOG != 0) (b shl 16) shr 24 else 0
    fun az(b: Int) = if (b and ANALOG != 0) (b shl 8) shr 24 else 0

    /** Nothing pressed and the stick at rest. */
    fun idle(b: Int) = b and ANALOG.inv() == 0

    /**
     * Adds a stick direction ([x] along the level, [z] across the band; length ≤ 1) to [base].
     * LEFT/RIGHT are set from x as well, so everything that only knows the buttons still works.
     */
    fun stick(base: Int, x: Float, z: Float): Int {
        val l = sqrt(x * x + z * z)
        val k = if (l > 1f) 1f / l else 1f
        val qx = Math.round(x * k * 127f).coerceIn(-127, 127)
        val qz = Math.round(z * k * 127f).coerceIn(-127, 127)
        var b = base and (LEFT or RIGHT or ANALOG or (0xFFFF shl 8)).inv()
        if (qx == 0 && qz == 0) return b
        b = b or ANALOG or ((qx and 0xFF) shl 8) or ((qz and 0xFF) shl 16)
        if (qx > 25) b = b or RIGHT
        if (qx < -25) b = b or LEFT
        return b
    }
}

/**
 * The 3D band: in 3D the level is a wide strip of ground, [HALF] each side of its middle line.
 * Heroes walk anywhere across it; rock, doors, hazards and moving things span all of it, so
 * every puzzle works exactly as in 2D. Small things — gems, keys, levers, buttons, doors out —
 * stand at one spot across the band and have to be walked up to.
 */
object Band {
    const val HALF = 4f
    /** How far across the band a hero's middle may go. */
    const val WALK = 3.35f
    /** Across-the-band overlap needed to stand on the partner's head. */
    const val STACK = 0.62f
    /** Across-the-band reach for gems, keys, levers and buttons. */
    const val REACH = 0.85f
    /** Across-the-band half-width of a door out. */
    const val EXIT = 0.8f

    private fun hash(a: Int, b: Int): Int {
        var h = a * 73856093 xor b * 19349663
        h = h xor (h ushr 13); h *= 0x5bd1e995; h = h xor (h ushr 15)
        return h
    }
    /** Where a gem floats across the band (the same on every device). */
    fun gemZ(x: Float, y: Float): Float = (((hash(x.toInt(), y.toInt()) ushr 3) and 1023) / 1023f * 2f - 1f) * 2.3f
    fun keyZ(x: Float, y: Float): Float = (((hash(y.toInt() + 17, x.toInt()) ushr 3) and 1023) / 1023f * 2f - 1f) * 1.2f
    /** The middle of the one gap in a row of mines across the band. */
    fun mineGap(x: Float, y: Float): Float = (((hash(x.toInt() * 3 + 5, y.toInt() + 41) ushr 3) and 1023) / 1023f * 2f - 1f) * 2f
}

object Phys {
    const val DT = 1f / 60f
    const val GRAV = 38f
    const val RUN = 6.2f
    const val ACC_GROUND = 70f
    const val ACC_AIR = 38f
    const val JUMP_V = 13.6f
    const val SPRING_V = 20f
    const val MAX_FALL = 18f
    const val COYOTE = 6
    const val BUFFER = 7
    const val PW = 0.72f
    const val PH = 0.96f
    const val POOL_TOP = 0.4f
    const val EPS = 0.001f
    const val STEP = 0.6f

    /** Pushing against the way you move brakes this many times harder than speeding up: turns are crisp. */
    const val TURN = 1.6f
    /** Rising, the head clips a ceiling corner by at most this much: slip round it and keep rising. */
    const val CORNER = 0.3f
    /**
     * In the air, pressing into a ledge whose top is at most this far above the feet: up and onto it,
     * so a jump that falls just short still lands. Small enough that no plain jump climbs a row it
     * could not before (a held jump rises 2.34: two rows, never three).
     */
    const val LEDGE = 0.3f
    /** The same help with the shop's springier legs (a jump of 2.84): kept below the third row. */
    const val LEDGE_PERK = 0.12f
    /** Falling back onto a board you jumped up through, feet at most this far below its top: you land on it. */
    const val BOARD = 0.12f
    /** On the chain: how hard a player standing still (braced) is to move; walking away 0.3, towards 1. */
    const val BRACED = 0.14f
    /** Stretch per tick below which a braced player holds a partner hanging under them without sliding. */
    const val HOLD_SLIP = 0.035f
    /** Holding the button over the top of your own jump, gravity eases off this much for a moment of hang. */
    const val APEX_V = 1.8f
    const val APEX_G = 0.65f

    /**
     * One tick of a speed [v] heading for [target], changing by at most [a]. Pushing against the way
     * you move brakes [turn] times harder until you stop, and the rest of that tick already starts
     * the other way; speeding up and letting go are unchanged. The bot predicts with this too.
     */
    fun approach(v: Float, target: Float, a: Float, turn: Float = TURN): Float {
        if (turn > 1f && (v > 0f && target < 0f || v < 0f && target > 0f)) {
            val brake = a * turn
            val s = kotlin.math.abs(v)
            if (s > brake) return if (v > 0f) v - brake else v + brake
            val left = (1f - s / brake) * a
            return if (target > 0f) min(target, left) else max(target, -left)
        }
        return if (v < target) min(target, v + a) else max(target, v - a)
    }
}

/** Simulation events, consumed by sound/particles. */
object Ev {
    const val JUMP = 1
    const val LAND = 2
    const val DIE = 3
    const val GEM = 4
    const val LEVER = 5
    const val PLATE = 6
    const val SPRING = 7
    const val TELEPORT = 8
    const val KEY = 9
    const val UNLOCK = 10
    const val CRUMBLE = 11
    const val WIN = 12
    const val BUTTON = 13
    const val DOOR = 14
    const val BEEP = 15
    const val BOOM = 16
    const val SAVE = 17      // checkpoint reached
    const val RESPAWN = 18   // back at the last checkpoint
    const val CHAIN = 19     // the chain snapped taut
    const val TRAP = 20      // spikes shot out of a floor grate
    const val CRACK = 21     // a stalactite broke loose
    const val SHATTER = 22   // ... and smashed into the floor
    const val SHIELD = 23    // a shield took a fatal blow
    const val SHIELD_UP = 27 // a shield was raised
    const val SHOOT = 24     // a gun fired (who = gun kind: 0 turret, 1 spread, 2 sentry)
    const val LAUNCH = 25    // a rocket left its launcher
    const val HIT = 26       // a bullet hit rock

    /** Events that only the authoritative simulation reports. */
    fun authoritative(t: Int) = t == DIE || t == GEM || t == WIN || t == KEY || t == UNLOCK || t == TELEPORT || t == SAVE || t == RESPAWN || t == SHIELD
}

object Cause {
    const val NONE = 0
    const val POOL = 1
    const val VOID = 2
    const val SPIKE = 3
    const val LASER = 4
    const val TETHER = 5
    const val DRONE = 6
    const val TIME = 7
    const val MINE = 8
    const val SHOT = 9
    const val FIRE = 10
    const val BLAST = 11
    const val BLADE = 12
}

object Diff {
    const val NORMAL = 0
    const val HARD = 1
    const val NIGHTMARE = 2
    val NAMES = arrayOf("Норма", "Сложно", "Кошмар")
    fun coyote(d: Int) = when (d) { NORMAL -> 6; HARD -> 3; else -> 2 }
    fun buffer(d: Int) = when (d) { NORMAL -> 7; HARD -> 5; else -> 3 }
    fun crumble(d: Int) = when (d) { NORMAL -> 32; HARD -> 22; else -> 16 }
    /** Mine fuse in ticks and blast radius in tiles. */
    fun mineFuse(d: Int) = when (d) { NORMAL -> 60; HARD -> 27; else -> 18 }
    fun mineRadius(d: Int) = when (d) { NORMAL -> 1.2f; HARD -> 1.5f; else -> 1.7f }
    fun droneSpeed(d: Int) = when (d) { NORMAL -> 0f; HARD -> 1.3f; else -> 1.7f }
    /** 3D: how fast a drone slides across the band after a hero (tiles/s; a running hero makes 6.2). */
    fun droneHunt(d: Int) = when (d) { NORMAL -> 0f; HARD -> 2.6f; else -> 3.4f }
    /** Seconds allowed per level, or 0 for no limit (currently always 0). */
    fun timeLimit(d: Int, par: Int) = 0 // no time limit on any difficulty
}

/** What each player bought in the shop for this level. */
class Perks {
    val shield = IntArray(2)          // hits absorbed
    val jump = BooleanArray(2)        // springier legs
    val run = BooleanArray(2)         // lighter step
    var chain = 0                     // extra chain links (tiles)
    fun write(o: java.io.DataOutput) { for (p in 0..1) { o.writeByte(shield[p]); o.writeBoolean(jump[p]); o.writeBoolean(run[p]) }; o.writeByte(chain) }
    fun read(i: java.io.DataInput) { for (p in 0..1) { shield[p] = i.readByte().toInt(); jump[p] = i.readBoolean(); run[p] = i.readBoolean() }; chain = i.readByte().toInt() }
    fun copyFrom(o: Perks) { o.shield.copyInto(shield); o.jump.copyInto(jump); o.run.copyInto(run); chain = o.chain }
    fun clear() { shield.fill(0); jump.fill(false); run.fill(false); chain = 0 }
    fun any() = shield.any { it > 0 } || jump.any { it } || run.any { it } || chain > 0
}

class Sim(val level: Level, val diff: Int = Diff.HARD, val perks: Perks = Perks()) {
    val timeLimitTicks = Diff.timeLimit(diff, level.par) * 60
    val dark get() = level.dark || diff == Diff.NIGHTMARE

    /** Drone centre at the current tick (deterministic: depends only on tick). */
    fun droneX(i: Int, t: Float = tick.toFloat()): Float = level.drones[i].let { it.x + it.dx * dronePos(i, t) }
    fun droneY(i: Int, t: Float = tick.toFloat()): Float = level.drones[i].let { it.y + it.dy * dronePos(i, t) }
    fun dronePos(i: Int, t: Float = tick.toFloat()): Float {
        val d = level.drones[i]
        val len = sqrt(d.dx * d.dx + d.dy * d.dy)
        if (len <= 0f) return 0f
        val sp = d.speed * Diff.droneSpeed(diff)
        if (sp <= 0f) return 0f
        val u = (t * sp / 60f / len + d.phase) % 2f
        return if (u < 1f) u else 2f - u
    }
    val dronesActive get() = diff != Diff.NORMAL

    /** Blinking lasers are off on Normal; otherwise they follow their on/off cycle. */
    fun blinkOn(o: ObjDef, at: Float = tick.toFloat()): Boolean {
        if (o.blinkOn <= 0f) return true
        if (diff == Diff.NORMAL) return false
        val period = o.blinkOn + o.blinkOff
        val t = (at / 60f + o.phase * period) % period
        return t < o.blinkOn
    }
    /** 0..1 warning before a blinking laser switches on. */
    fun blinkWarn(o: ObjDef): Float {
        if (o.blinkOn <= 0f || diff == Diff.NORMAL) return 0f
        val period = o.blinkOn + o.blinkOff
        val t = (tick / 60f + o.phase * period) % period
        val untilOn = period - t
        return if (t >= o.blinkOn && untilOn < 0.8f) 1f - untilOn / 0.8f else 0f
    }

    // ------------------------------------------------------------ state
    var tick = 0
    var phase = PLAY
    var phaseT = 0
    var deadWho = -1
    var cause = Cause.NONE
    var exitT = 0
    var gems = 0L

    // players
    val px = FloatArray(2); val py = FloatArray(2)
    val pvx = FloatArray(2); val pvy = FloatArray(2)
    val pground = IntArray(2)
    val pface = IntArray(2)
    val pcoyote = IntArray(2)
    val pbuf = IntArray(2)
    val pprevJump = BooleanArray(2)
    val pkey = IntArray(2)
    val ptpLock = IntArray(2)
    val pair = IntArray(2)
    val ppush = BooleanArray(2)
    val pin = IntArray(2)
    val pdrop = IntArray(2) // ticks left while dropping through one-way platforms
    /**
     * In the air on a jump the player made (not thrown by a spring, a shield or the chain): only
     * such a jump is cut short when the button is let go, and only it hangs a moment at the top.
     */
    val pjump = BooleanArray(2)
    /** 3D only: heroes also move across the band (z). In 2D this stays off and nothing changes. */
    var depth = false
    val pz = FloatArray(2); val pvz = FloatArray(2)

    // boxes
    private val nb = level.boxes.size
    val bx = FloatArray(nb); val by = FloatArray(nb)
    val bvx = FloatArray(nb); val bvy = FloatArray(nb)
    val bground = IntArray(nb)

    val platT = FloatArray(level.platforms.size)
    val platDir = IntArray(level.platforms.size)
    val doorOpen = FloatArray(level.doors.size)
    val leverOn = BooleanArray(level.levers.size)
    val buttonT = IntArray(level.buttons.size)
    val recvHit = BooleanArray(level.receivers.size)
    val laserLen = FloatArray(level.lasers.size)
    val keyState = IntArray(level.keys.size) // -1 lying, 0/1 carried by player, -2 used
    var locksOpen = 0L
    val crumbleT = IntArray(level.crumbles.size) // 0 intact, >0 shaking ticks, <0 broken ticks remaining
    val plateDown = BooleanArray(level.plates.size)

    // previous-step positions, used only by the renderer to interpolate
    // extra frames between 60 Hz simulation steps (frame generation)
    val prevPx = FloatArray(2); val prevPy = FloatArray(2)
    val prevBx = FloatArray(level.boxes.size); val prevBy = FloatArray(level.boxes.size)
    val prevPlatT = FloatArray(level.platforms.size)
    val prevPz = FloatArray(2)
    val prevDoorOpen = FloatArray(level.doors.size)
    val prevFallY = FloatArray(level.fallers.size)
    val prevRkX = FloatArray(level.rockets.size); val prevRkY = FloatArray(level.rockets.size); val prevRkA = FloatArray(level.rockets.size)
    val prevSentA = FloatArray(level.sentries.size)
    val prevDnZ = FloatArray(level.drones.size); val prevSentZ = FloatArray(level.sentries.size); val prevRkZ = FloatArray(level.rockets.size)
    fun capturePrev() {
        px.copyInto(prevPx); py.copyInto(prevPy); bx.copyInto(prevBx); by.copyInto(prevBy); platT.copyInto(prevPlatT); pz.copyInto(prevPz)
        doorOpen.copyInto(prevDoorOpen); fallY.copyInto(prevFallY); rkX.copyInto(prevRkX); rkY.copyInto(prevRkY); rkA.copyInto(prevRkA)
        sentA.copyInto(prevSentA); dnZ.copyInto(prevDnZ); sentZ.copyInto(prevSentZ); rkZ.copyInto(prevRkZ)
    }
    val mineT = IntArray(level.mines.size) // 0 idle, >0 fuse ticks left, -1 exploded
    /** Checkpoint flags touched so far (bit per flag). */
    var cpFlags = 0L
    /** Shields left and the brief grace after one breaks. */
    val shieldLeft = IntArray(2)
    val invuln = IntArray(2)
    /** Ticks left on a raised shield (it only comes up when its owner presses the button). */
    val shieldOn = IntArray(2)
    private val pShieldPrev = BooleanArray(2)
    /** The chain's length with any shop upgrade. */
    val chainLen get() = level.tether + perks.chain
    /** Pop-up traps: 0 waiting, >0 ticks since triggered. */
    val trapT = IntArray(level.traps.size)
    /** Stalactites: 0 hanging, >0 shaking, -1 falling, < -1 broken (counts up back to 0). */
    val fallState = IntArray(level.fallers.size)
    val fallY = FloatArray(level.fallers.size); val fallV = FloatArray(level.fallers.size)
    /** Aimed guns: barrel angle, ticks since the last shot, whether a target is in sight; three bullets each. */
    val sentA = FloatArray(level.sentries.size); val sentT = IntArray(level.sentries.size); val sentSee = BooleanArray(level.sentries.size)
    val sbX = FloatArray(level.sentries.size * SB); val sbY = FloatArray(level.sentries.size * SB)
    val sbVX = FloatArray(level.sentries.size * SB); val sbVY = FloatArray(level.sentries.size * SB); val sbLife = IntArray(level.sentries.size * SB)
    /** Homing rockets: one per launcher (life 0 = none in the air), cooldown before the next. */
    val rkX = FloatArray(level.rockets.size); val rkY = FloatArray(level.rockets.size); val rkA = FloatArray(level.rockets.size)
    val rkLife = IntArray(level.rockets.size); val rkCool = IntArray(level.rockets.size)
    /*
     * 3D only (all stay 0 in 2D): the machines that hunt work across the band too.
     * A drone slides after the nearest hero's z, slower than a hero can run; an aimed gun rides a
     * rail across the band and only fires once lined up, its bullets keep the z they left at;
     * a rocket leaves from the hatch nearest its target and steers across the band as well.
     */
    val dnZ = FloatArray(level.drones.size)
    val sentZ = FloatArray(level.sentries.size)
    val sbZ = FloatArray(level.sentries.size * SB)
    val rkZ = FloatArray(level.rockets.size)

    // ------------------------------------------------------------ checkpoints
    /** The flag the last checkpoint was taken at (-1: none). */
    var lastFlag = -1

    /** After a return to a checkpoint: nothing moves until a player does. */
    var hold = false

    /** The last autosaved state; a death returns both players here instead of restarting. */
    var checkpoint: ByteArray? = null
        private set
    private var cpWant = false
    private var chainTaut = false
    /** Derived from the current endpoints and locks, never part of a save or network snapshot. */
    val chainCorner = floatArrayOf(Float.NaN, Float.NaN)
    private var bendNeedsRefresh = false

    // ------------------------------------------------------------ derived/static
    val chCount = IntArray(16)
    /** When false (client prediction) deaths, pickups and level completion are not decided. */
    var authority = true
    val events = ArrayList<FloatArray>() // [type, x, y, who]

    init { reset() }

    fun reset() {
        tick = 0; phase = PLAY; phaseT = 0; deadWho = -1; cause = Cause.NONE; exitT = 0; gems = 0
        for (p in 0..1) {
            px[p] = level.spawn[p][0] - Phys.PW / 2; py[p] = level.spawn[p][1] - Phys.PH
            pvx[p] = 0f; pvy[p] = 0f; pground[p] = 0; pface[p] = 1; pcoyote[p] = 0; pbuf[p] = 0
            pprevJump[p] = false; pdrop[p] = 0; pkey[p] = -1; ptpLock[p] = -1; pair[p] = 0; ppush[p] = false; pin[p] = 0
            pz[p] = 0f; pvz[p] = 0f; pjump[p] = false
        }
        level.boxes.forEachIndexed { i, o -> bx[i] = o.x; by[i] = o.y; bvx[i] = 0f; bvy[i] = 0f; bground[i] = 0 }
        level.platforms.forEachIndexed { i, _ -> platT[i] = 0f; platDir[i] = 1 }
        level.doors.forEachIndexed { i, d -> doorOpen[i] = if (d.invert) 1f else 0f }
        level.levers.forEachIndexed { i, l -> leverOn[i] = l.initial }
        buttonT.fill(0); recvHit.fill(false); laserLen.fill(0f); keyState.fill(-1); locksOpen = 0; crumbleT.fill(0); plateDown.fill(false); mineT.fill(0)
        cpFlags = 0L; checkpoint = null; cpWant = false; chainTaut = false; hold = false; lastFlag = -1
        chainCorner.fill(Float.NaN); bendNeedsRefresh = false
        trapT.fill(0); fallState.fill(0); fallV.fill(0f); level.fallers.forEachIndexed { i, f -> fallY[i] = f.y }
        perks.shield.copyInto(shieldLeft); invuln.fill(0); shieldOn.fill(0); pShieldPrev.fill(false)
        level.sentries.forEachIndexed { i, o -> sentA[i] = dirAngle(o.dir); sentT[i] = -(o.phase * o.time * 60f).toInt(); sentSee[i] = false }
        sbLife.fill(0); rkLife.fill(0); rkCool.fill(60)
        dnZ.fill(0f); sentZ.fill(0f); sbZ.fill(0f); rkZ.fill(0f)
        events.clear()
    }

    // ------------------------------------------------------------ serialization
    fun save(): ByteArray {
        val bo = ByteArrayOutputStream(512)
        val o = DataOutputStream(bo)
        o.writeInt(tick); o.writeByte(phase); o.writeShort(phaseT); o.writeByte(deadWho); o.writeByte(cause); o.writeShort(exitT); o.writeLong(gems)
        for (p in 0..1) {
            o.writeFloat(px[p]); o.writeFloat(py[p]); o.writeFloat(pvx[p]); o.writeFloat(pvy[p])
            o.writeInt(pground[p]); o.writeByte(pface[p]); o.writeByte(pcoyote[p]); o.writeByte(pbuf[p]); o.writeBoolean(pprevJump[p])
            o.writeByte(pdrop[p]); o.writeByte(pkey[p]); o.writeByte(ptpLock[p]); o.writeShort(pair[p]); o.writeBoolean(ppush[p]); o.writeInt(pin[p])
            o.writeFloat(pz[p]); o.writeFloat(pvz[p]); o.writeBoolean(pjump[p])
        }
        for (i in 0 until nb) { o.writeFloat(bx[i]); o.writeFloat(by[i]); o.writeFloat(bvx[i]); o.writeFloat(bvy[i]); o.writeInt(bground[i]) }
        for (i in platT.indices) { o.writeFloat(platT[i]); o.writeByte(platDir[i]) }
        for (v in doorOpen) o.writeFloat(v)
        for (v in leverOn) o.writeBoolean(v)
        for (v in buttonT) o.writeShort(v)
        for (v in recvHit) o.writeBoolean(v)
        for (v in laserLen) o.writeFloat(v)
        for (v in keyState) o.writeByte(v)
        o.writeLong(locksOpen)
        for (v in crumbleT) o.writeShort(v)
        for (v in plateDown) o.writeBoolean(v)
        for (v in mineT) o.writeShort(v)
        o.writeLong(cpFlags); o.writeBoolean(hold); o.writeByte(lastFlag)
        for (p in 0..1) { o.writeByte(shieldLeft[p]); o.writeShort(invuln[p]); o.writeShort(shieldOn[p]); o.writeBoolean(pShieldPrev[p]) }
        for (v in trapT) o.writeShort(v)
        for (k in fallState.indices) { o.writeShort(fallState[k]); o.writeFloat(fallY[k]); o.writeFloat(fallV[k]) }
        for (k in sentA.indices) { o.writeFloat(sentA[k]); o.writeShort(sentT[k]); o.writeBoolean(sentSee[k]) }
        for (k in sbLife.indices) { o.writeFloat(sbX[k]); o.writeFloat(sbY[k]); o.writeFloat(sbVX[k]); o.writeFloat(sbVY[k]); o.writeShort(sbLife[k]) }
        for (k in rkLife.indices) { o.writeFloat(rkX[k]); o.writeFloat(rkY[k]); o.writeFloat(rkA[k]); o.writeShort(rkLife[k]); o.writeShort(rkCool[k]) }
        for (v in dnZ) o.writeFloat(v)
        for (v in sentZ) o.writeFloat(v)
        for (v in sbZ) o.writeFloat(v)
        for (v in rkZ) o.writeFloat(v)
        o.flush()
        return bo.toByteArray()
    }

    fun load(data: ByteArray) {
        val i = DataInputStream(ByteArrayInputStream(data))
        tick = i.readInt(); phase = i.readByte().toInt(); phaseT = i.readShort().toInt(); deadWho = i.readByte().toInt(); cause = i.readByte().toInt(); exitT = i.readShort().toInt(); gems = i.readLong()
        for (p in 0..1) {
            px[p] = i.readFloat(); py[p] = i.readFloat(); pvx[p] = i.readFloat(); pvy[p] = i.readFloat()
            pground[p] = i.readInt(); pface[p] = i.readByte().toInt(); pcoyote[p] = i.readByte().toInt(); pbuf[p] = i.readByte().toInt(); pprevJump[p] = i.readBoolean()
            pdrop[p] = i.readByte().toInt(); pkey[p] = i.readByte().toInt(); ptpLock[p] = i.readByte().toInt(); pair[p] = i.readShort().toInt(); ppush[p] = i.readBoolean(); pin[p] = i.readInt()
            pz[p] = i.readFloat(); pvz[p] = i.readFloat(); pjump[p] = i.readBoolean()
        }
        for (k in 0 until nb) { bx[k] = i.readFloat(); by[k] = i.readFloat(); bvx[k] = i.readFloat(); bvy[k] = i.readFloat(); bground[k] = i.readInt() }
        for (k in platT.indices) { platT[k] = i.readFloat(); platDir[k] = i.readByte().toInt() }
        for (k in doorOpen.indices) doorOpen[k] = i.readFloat()
        for (k in leverOn.indices) leverOn[k] = i.readBoolean()
        for (k in buttonT.indices) buttonT[k] = i.readShort().toInt()
        for (k in recvHit.indices) recvHit[k] = i.readBoolean()
        for (k in laserLen.indices) laserLen[k] = i.readFloat()
        for (k in keyState.indices) keyState[k] = i.readByte().toInt()
        locksOpen = i.readLong()
        for (k in crumbleT.indices) crumbleT[k] = i.readShort().toInt()
        for (k in plateDown.indices) plateDown[k] = i.readBoolean()
        for (k in mineT.indices) mineT[k] = i.readShort().toInt()
        cpFlags = i.readLong(); hold = i.readBoolean(); lastFlag = i.readByte().toInt()
        for (p in 0..1) { shieldLeft[p] = i.readByte().toInt(); invuln[p] = i.readShort().toInt(); shieldOn[p] = i.readShort().toInt(); pShieldPrev[p] = i.readBoolean() }
        for (k in trapT.indices) trapT[k] = i.readShort().toInt()
        for (k in fallState.indices) { fallState[k] = i.readShort().toInt(); fallY[k] = i.readFloat(); fallV[k] = i.readFloat() }
        for (k in sentA.indices) { sentA[k] = i.readFloat(); sentT[k] = i.readShort().toInt(); sentSee[k] = i.readBoolean() }
        for (k in sbLife.indices) { sbX[k] = i.readFloat(); sbY[k] = i.readFloat(); sbVX[k] = i.readFloat(); sbVY[k] = i.readFloat(); sbLife[k] = i.readShort().toInt() }
        for (k in rkLife.indices) { rkX[k] = i.readFloat(); rkY[k] = i.readFloat(); rkA[k] = i.readFloat(); rkLife[k] = i.readShort().toInt(); rkCool[k] = i.readShort().toInt() }
        for (k in dnZ.indices) dnZ[k] = i.readFloat()
        for (k in sentZ.indices) sentZ[k] = i.readFloat()
        for (k in sbZ.indices) sbZ[k] = i.readFloat()
        for (k in rkZ.indices) rkZ[k] = i.readFloat()
        if (level.rope && level.tether > 0f) refreshBend()
    }

    // ------------------------------------------------------------ geometry helpers
    fun platX(i: Int): Float { val p = level.platforms[i]; return p.x + p.dx * platT[i] }
    fun platY(i: Int): Float { val p = level.platforms[i]; return p.y + p.dy * platT[i] }

    /** Solid part of a door: returns false if fully open. Writes into tmp. */
    fun doorRect(i: Int, out: FloatArray): Boolean {
        val d = level.doors[i]
        val k = 1f - doorOpen[i]
        if (k <= 0.02f) return false
        if (d.w > d.h) { out[0] = d.x + d.w * (1f - k); out[1] = d.y; out[2] = d.w * k; out[3] = d.h }
        else { out[0] = d.x; out[1] = d.y; out[2] = d.w; out[3] = d.h * k }
        return true
    }

    fun active(o: ObjDef): Boolean {
        if (o.ch < 0) return !o.invert
        return (chCount[o.ch] >= o.need) != o.invert
    }

    // Body ids: 0..1 players, 10+i boxes. Ground refs: 0 none, TILE_REF+cell, PLAT 1000+i, BOX 2000+i, PLAYER 3000+p, DOOR 4000+i
    private fun tileGround(cell: Int) = TILE_REF + cell

    // Candidate solid rects, rebuilt per query.
    private val rx = FloatArray(256); private val ry = FloatArray(256); private val rw = FloatArray(256); private val rh = FloatArray(256)
    private val rref = IntArray(256); private val roneway = BooleanArray(256)
    private var rn = 0
    private val tmp = FloatArray(4)

    private fun add(x: Float, y: Float, w: Float, h: Float, ref: Int, oneWay: Boolean = false) {
        if (rn >= rx.size) return
        rx[rn] = x; ry[rn] = y; rw[rn] = w; rh[rn] = h; rref[rn] = ref; roneway[rn] = oneWay; rn++
    }

    /** el: element of the mover (ION/SPORE), or -1 for boxes. self: body id. */
    private fun collect(x0: Float, y0: Float, x1: Float, y1: Float, self: Int, el: Int, excludeRef: Int = -999) {
        rn = 0
        // Tile colliders never extend outside their cell. Keep a contact tolerance at tile seams.
        val cx0 = (x0 - Phys.EPS).toInt().coerceAtLeast(0); val cx1 = (x1 + Phys.EPS).toInt().coerceAtMost(level.cols - 1)
        val cy0 = (y0 - Phys.EPS).toInt().coerceAtLeast(0); val cy1 = (y1 + Phys.EPS).toInt().coerceAtMost(level.rows - 1)
        for (cy in cy0..cy1) for (cx in cx0..cx1) {
            val cell = cy * level.cols + cx
            val t = level.tiles[cell]
            val fx = cx.toFloat(); val fy = cy.toFloat()
            val ref = tileGround(cell)
            when (t) {
                T.SOLID, T.CONV_L, T.CONV_R, T.ICE -> add(fx, fy, 1f, 1f, ref)
                T.CRUMBLE -> if (crumbleT[level.crumbleIndex[cell]] >= 0) add(fx, fy, 1f, 1f, ref)
                T.LOCK -> if ((locksOpen shr level.lockGroup[cell]) and 1L == 0L) add(fx, fy, 1f, 1f, ref)
                T.PLASMA, T.GOO, T.VOID -> add(fx, fy + Phys.POOL_TOP, 1f, 1f - Phys.POOL_TOP, ref)
                T.SPRING -> add(fx, fy + 0.55f, 1f, 0.45f, ref)
                T.ONEWAY -> add(fx, fy, 1f, 0.3f, ref, oneWay = true)
                T.FIELD_ION -> if (el != ION) add(fx, fy, 1f, 1f, ref)
                T.FIELD_SPORE -> if (el != SPORE) add(fx, fy, 1f, 1f, ref)
            }
        }
        for (i in level.doors.indices) if (doorRect(i, tmp)) add(tmp[0], tmp[1], tmp[2], tmp[3], 4000 + i)
        for (i in level.platforms.indices) { val ref = 1000 + i; if (ref != excludeRef) add(platX(i), platY(i), level.platforms[i].w, level.platforms[i].h, ref) }
        for (i in 0 until nb) { val id = 10 + i; if (id != self && 2000 + i != excludeRef) add(bx[i], by[i], level.boxes[i].w, level.boxes[i].h, 2000 + i) }
        for (i in level.lasers.indices) { val o = level.lasers[i]; add(o.x, o.y, 1f, 1f, 5000) }
        for (i in level.receivers.indices) { val o = level.receivers[i]; add(o.x + 0.1f, o.y + 0.1f, 0.8f, 0.8f, 5001) }
        for (i in level.fans.indices) { val o = level.fans[i]; add(o.x, o.y + 0.6f, 1f, 0.4f, 5002) }
        // other players are one-way platforms (you can stand on a partner's head)
        if (self < 2) {
            val o = 1 - self
            // in 3D only when you are lined up with them across the band
            if (o != self && 3000 + o != excludeRef && (!depth || abs(pz[self] - pz[o]) < Band.STACK)) add(px[o], py[o], Phys.PW, Phys.PH, 3000 + o, oneWay = true)
        } else {
            for (p in 0..1) if (3000 + p != excludeRef) add(px[p], py[p], Phys.PW, Phys.PH, 3000 + p, oneWay = true)
        }
    }

    private var hitRef = 0

    /** Moves along X, returns actual displacement. */
    private fun sweepX(x: Float, y: Float, w: Float, h: Float, dx: Float, self: Int, el: Int, excludeRef: Int = -999): Float {
        if (dx == 0f) return 0f
        collect(min(x, x + dx), y, max(x + w, x + w + dx), y + h, self, el, excludeRef)
        var d = dx
        hitRef = 0
        for (k in 0 until rn) {
            if (roneway[k]) continue
            if (y + h <= ry[k] + Phys.EPS || y >= ry[k] + rh[k] - Phys.EPS) continue
            if (x + w <= rx[k] + Phys.EPS || x >= rx[k] + rw[k] - Phys.EPS) {
                if (d > 0 && x + w <= rx[k] + Phys.EPS) { val lim = rx[k] - (x + w); if (lim < d) { d = max(0f, lim); hitRef = rref[k] } }
                if (d < 0 && x >= rx[k] + rw[k] - Phys.EPS) { val lim = rx[k] + rw[k] - x; if (lim > d) { d = min(0f, lim); hitRef = rref[k] } }
            }
        }
        return d
    }

    private fun sweepY(x: Float, y: Float, w: Float, h: Float, dy: Float, self: Int, el: Int, excludeRef: Int = -999): Float {
        if (dy == 0f) return 0f
        collect(x, min(y, y + dy), x + w, max(y + h, y + h + dy), self, el, excludeRef)
        var d = dy
        hitRef = 0
        val dropping = self < 2 && pdrop[self] > 0
        for (k in 0 until rn) {
            if (x + w <= rx[k] + Phys.EPS || x >= rx[k] + rw[k] - Phys.EPS) continue
            if (roneway[k]) {
                if (dropping) continue
                if (d > 0 && y + h <= ry[k] + Phys.EPS) { val lim = ry[k] - (y + h); if (lim < d) { d = max(0f, lim); hitRef = rref[k] } }
                continue
            }
            if (y + h <= ry[k] + Phys.EPS || y >= ry[k] + rh[k] - Phys.EPS) {
                if (d > 0 && y + h <= ry[k] + Phys.EPS) { val lim = ry[k] - (y + h); if (lim < d) { d = max(0f, lim); hitRef = rref[k] } }
                if (d < 0 && y >= ry[k] + rh[k] - Phys.EPS) { val lim = ry[k] + rh[k] - y; if (lim > d) { d = min(0f, lim); hitRef = rref[k] } }
            }
        }
        return d
    }

    private fun overlapsAny(x: Float, y: Float, w: Float, h: Float, self: Int, el: Int, excludeRef: Int = -999): Boolean {
        collect(x, y, x + w, y + h, self, el, excludeRef)
        for (k in 0 until rn) {
            if (roneway[k]) continue
            if (x + w > rx[k] + Phys.EPS && x < rx[k] + rw[k] - Phys.EPS && y + h > ry[k] + Phys.EPS && y < ry[k] + rh[k] - Phys.EPS) return true
        }
        return false
    }

    // generic body accessors: id 0..1 players, 10+ boxes
    private fun bodyX(id: Int) = if (id < 2) px[id] else bx[id - 10]
    private fun bodyY(id: Int) = if (id < 2) py[id] else by[id - 10]
    private fun bodyW(id: Int) = if (id < 2) Phys.PW else level.boxes[id - 10].w
    private fun bodyH(id: Int) = if (id < 2) Phys.PH else level.boxes[id - 10].h
    private fun bodyEl(id: Int) = if (id < 2) id else -1
    private fun setX(id: Int, v: Float) { if (id < 2) px[id] = v else bx[id - 10] = v }
    private fun setY(id: Int, v: Float) { if (id < 2) py[id] = v else by[id - 10] = v }
    private fun ground(id: Int) = if (id < 2) pground[id] else bground[id - 10]
    private fun bodyRef(id: Int) = if (id < 2) 3000 + id else 2000 + (id - 10)
    private fun alive(id: Int) = id >= 2 || (phase != DEAD || deadWho != id)

    private val bodies = IntArray(2 + nb) { if (it < 2) it else 10 + (it - 2) }
    private val savedX = FloatArray(bodies.size)
    private val savedY = FloatArray(bodies.size)
    private val newRiders = IntArray(bodies.size)

    /** Riders can slide against walls or step off a descending lift. A ceiling blocks the whole stack. */
    private fun push(id: Int, dx: Float, dy: Float, excludeRef: Int, depth: Int = 0, requireFull: Boolean = false): Boolean {
        val x = bodyX(id); val y = bodyY(id); val w = bodyW(id); val h = bodyH(id); val el = bodyEl(id)
        val ax = sweepX(x, y, w, h, dx, id, el, excludeRef)
        setX(id, x + ax)
        val ay = sweepY(x + ax, y, w, h, dy, id, el, excludeRef)
        setY(id, y + ay)
        if (depth < 3 && (ax != 0f || ay != 0f) && !carryRiders(bodyRef(id), ax, ay, depth + 1)) return false
        if (requireFull) return abs(ax - dx) <= Phys.EPS && abs(ay - dy) <= Phys.EPS
        return dy >= 0f || ay - dy <= Phys.EPS
    }

    private fun carryRiders(ref: Int, dx: Float, dy: Float, depth: Int): Boolean {
        var clear = true
        for (id in bodies) {
            if (ground(id) != ref || bodyRef(id) == ref) continue
            if (!push(id, dx, dy, ref, depth)) clear = false
        }
        return clear
    }

    /** Limit a rise by the headroom of the partner we would carry, after any horizontal slide. */
    private fun riderRise(p: Int, dy: Float, dx: Float = 0f): Float {
        val rider = 1 - p
        val ref = 3000 + p
        if (pground[rider] != ref) return dy
        val x = px[rider]; val y = py[rider]
        val slide = sweepX(x, y, Phys.PW, Phys.PH, dx, rider, rider, ref)
        return sweepY(x + slide, y, Phys.PW, Phys.PH, dy, rider, rider, ref)
    }

    // ------------------------------------------------------------ step
    fun step(input0: Int, input1: Int) {
        events.clear()
        pin[0] = input0; pin[1] = input1
        // back at a checkpoint the world waits — every trap stands still — until someone moves
        if (hold && phase == PLAY) {
            if (In.idle(input0) && In.idle(input1)) return
            hold = false
            invuln[0] = max(invuln[0], 30); invuln[1] = max(invuln[1], 30)
        }
        tick++
        if (phase == DEAD) {
            phaseT++
            if (phaseT >= 75 && authority) {
                val cp = checkpoint
                if (cp != null) {
                    // back to the last checkpoint: the world as it was, both players together and still
                    load(cp); phase = PLAY; phaseT = 0; deadWho = -1; cause = Cause.NONE
                    for (p in 0..1) { pvx[p] = 0f; pvy[p] = 0f; pvz[p] = 0f; pjump[p] = false }
                    // both stand at the flag, side by side, inside its calm
                    if (lastFlag in level.checkpoints.indices) {
                        val c = level.checkpoints[lastFlag]
                        // side by side (not inside each other); if the ledge is too narrow, one stands on the other's shoulders
                        val y0 = c.y + 1f - Phys.PH - 0.02f
                        val lx = c.x + 0.5f - Phys.PW - 0.04f; val rx = c.x + 0.5f + 0.04f
                        val fits = !overlapsAny(lx, y0, Phys.PW, Phys.PH, 99, -1) && !overlapsAny(rx, y0, Phys.PW, Phys.PH, 99, -1)
                        for (p in 0..1) {
                            if (fits) { px[p] = if (p == 0) lx else rx; py[p] = y0 }
                            else { px[p] = c.x + 0.5f - Phys.PW / 2; py[p] = y0 - (if (p == 1) Phys.PH + 0.02f else 0f) }
                            pground[p] = 0; pdrop[p] = 0; ptpLock[p] = -1; pair[p] = 0
                            pz[p] = 0f
                        }
                    }
                    if (level.rope && level.tether > 0f) refreshBend()
                    hold = true
                    emit(Ev.RESPAWN, (px[0] + px[1]) / 2 + Phys.PW / 2, (py[0] + py[1]) / 2 + Phys.PH / 2)
                } else reset()
            }
            return
        }
        if (phase == WIN) { phaseT++; return }

        signals()
        updateDoors()
        updatePlatforms()
        updateCrumbles()
        for (p in 0..1) updatePlayer(p, pin[p])
        updateBoxes()
        if (level.rope && level.tether > 0f) chain()
        interactions()
        updateMines()
        updateLasers()
        updateTraps()
        updateGuns()
        updateDrones()
        hazards()
        if (bendNeedsRefresh) refreshBend()
        checkExit()
        checkpoints()
    }

    // ------------------------------------------------------------ chain
    private fun rockAt(x: Float, y: Float): Boolean {
        val t = level.tile(floor(x).toInt(), floor(y).toInt())
        return t == T.SOLID || t == T.CONV_L || t == T.CONV_R || t == T.LOCK && (locksOpen shr level.lockGroup[floor(y).toInt() * level.cols + floor(x).toInt()]) and 1L == 0L
    }

    private fun clearLine(x0: Float, y0: Float, x1: Float, y1: Float): Boolean {
        val dx = x1 - x0; val dy = y1 - y0
        val n = (sqrt(dx * dx + dy * dy) / 0.1f).toInt() + 1
        for (k in 1 until n) { val t = k / n.toFloat(); if (rockAt(x0 + dx * t, y0 + dy * t)) return false }
        return true
    }

    /** The rock corner the chain wraps around, if the straight line is blocked. */
    private fun findCorner(ax: Float, ay: Float, bx: Float, by: Float, out: FloatArray): Boolean {
        val dx = bx - ax; val dy = by - ay
        val n = (sqrt(dx * dx + dy * dy) / 0.1f).toInt() + 1
        var best = Float.MAX_VALUE
        var found = false
        for (k in 1 until n) {
            val t = k / n.toFloat(); val x = ax + dx * t; val y = ay + dy * t
            if (!rockAt(x, y)) continue
            val cx = floor(x); val cy = floor(y)
            for (oy in -1..2) for (ox in -1..2) {
                // corners of the blocking tile and its neighbours, nudged out into the air
                val px0 = cx + ox; val py0 = cy + oy
                for (side in 0..3) {
                    val qx = px0 + if (side and 1 == 0) -0.03f else 0.03f
                    val qy = py0 + if (side and 2 == 0) -0.03f else 0.03f
                    if (rockAt(qx, qy)) continue
                    if (!clearLine(ax, ay, qx, qy) || !clearLine(qx, qy, bx, by)) continue
                    val l = sqrt((qx - ax) * (qx - ax) + (qy - ay) * (qy - ay)) + sqrt((bx - qx) * (bx - qx) + (by - qy) * (by - qy))
                    if (l < best) { best = l; out[0] = qx; out[1] = qy; found = true }
                }
            }
            break
        }
        return found
    }

    /** Rebuild the visual path after a load or a late change to either endpoint, without a second pull. */
    private fun refreshBend(): Boolean {
        bendNeedsRefresh = false
        if (findCorner(px[0] + Phys.PW / 2, py[0] + Phys.PH / 2, px[1] + Phys.PW / 2, py[1] + Phys.PH / 2, chainCorner)) return true
        chainCorner.fill(Float.NaN)
        return false
    }

    /** A slack chain pulls only once it stretches past its limit. A braced player resists the pull. */
    private fun chain() {
        val ax = px[0] + Phys.PW / 2; val ay = py[0] + Phys.PH / 2
        val bx2 = px[1] + Phys.PW / 2; val by2 = py[1] + Phys.PH / 2
        val len = chainLen
        // the chain runs straight, or bends over one rock edge like a rope over a pulley
        val bent = refreshBend()
        val cx = chainCorner[0]; val cy = chainCorner[1]
        // direction each player is pulled in (towards the partner, or towards the corner)
        var nax = (if (bent) cx else bx2) - ax; var nay = (if (bent) cy else by2) - ay
        var nbx = (if (bent) cx else ax) - bx2; var nby = (if (bent) cy else ay) - by2
        val la = sqrt(nax * nax + nay * nay).coerceAtLeast(1e-4f); val lb = sqrt(nbx * nbx + nby * nby).coerceAtLeast(1e-4f)
        val dxy = if (bent) la + lb else la
        // in 3D the chain also spans the gap across the band: its length is the path along
        // the level unfolded against that gap; the pull splits the same way (2D: dz = 0, no change)
        val dz = if (depth) pz[1] - pz[0] else 0f
        val d = if (dz != 0f) sqrt(dxy * dxy + dz * dz) else dxy
        if (d <= len) { chainTaut = false; return }
        nax /= la; nay /= la; nbx /= lb; nby /= lb
        // across-the-band part of the pull on player 0 (player 1 gets the opposite)
        var uz = 0f
        if (dz != 0f) {
            val kxy = dxy / d
            nax *= kxy; nay *= kxy; nbx *= kxy; nby *= kxy
            uz = dz / d
        }
        // resistance: a braced player (on the ground, not walking towards the partner) anchors the chain
        fun weight(p: Int, towardsX: Float, towardsZ: Float): Float {
            if (pground[p] == 0) return 1f
            val analog = depth && pin[p] and In.ANALOG != 0
            val mx = if (analog) In.ax(pin[p]) / 127f else (if (pin[p] and In.RIGHT != 0) 1f else 0f) - (if (pin[p] and In.LEFT != 0) 1f else 0f)
            val mz = if (analog) In.az(pin[p]) / 127f else 0f
            return when {
                mx * towardsX + mz * towardsZ > 0.2f -> 1f     // walking towards the partner: gives way
                mx != 0f || mz != 0f -> 0.3f                   // walking away: drags the partner along
                else -> Phys.BRACED                            // standing braced
            }
        }
        var wa = weight(0, nax, uz); var wb = weight(1, nbx, -uz)
        val excess = d - len
        // a braced player really holds a partner who just hangs below: no slow slide towards the edge
        // (a sudden jerk on the chain still tugs them a little, as before)
        if (excess < Phys.HOLD_SLIP) {
            if (wa == Phys.BRACED && pground[1] == 0 && py[1] > py[0] + 0.3f) wa = 0f
            else if (wb == Phys.BRACED && pground[0] == 0 && py[0] > py[1] + 0.3f) wb = 0f
        }
        val ka = wa / (wa + wb); val kb = wb / (wa + wb)
        for (p in 0..1) {
            val k = if (p == 0) ka else kb
            val mx = (if (p == 0) nax else nbx) * excess * k; val my = (if (p == 0) nay else nby) * excess * k
            val sy = sweepY(px[p], py[p], Phys.PW, Phys.PH, my, p, p); py[p] += sy
            val sx = sweepX(px[p], py[p], Phys.PW, Phys.PH, mx, p, p); px[p] += sx
            if (sx != 0f || sy != 0f) bendNeedsRefresh = true
            if (sy < -0.001f) pground[p] = 0
            if (uz != 0f) pz[p] = (pz[p] + (if (p == 0) uz else -uz) * excess * k).coerceIn(-Band.WALK, Band.WALK)
        }
        // the chain does not stretch: cancel the speed with which each moves away along the chain
        val va = -(pvx[0] * nax + pvy[0] * nay + pvz[0] * uz); val vb = -(pvx[1] * nbx + pvy[1] * nby - pvz[1] * uz)
        val rel = va + vb
        if (rel > 0f) {
            pvx[0] += nax * rel * ka; pvy[0] += nay * rel * ka
            pvx[1] += nbx * rel * kb; pvy[1] += nby * rel * kb
            if (uz != 0f) { pvz[0] += uz * rel * ka; pvz[1] -= uz * rel * kb }
            if (!chainTaut && rel > 3f) emit(Ev.CHAIN, if (bent) cx else (ax + bx2) / 2, if (bent) cy else (ay + by2) / 2)
        }
        chainTaut = true
        // hauled up a wall: once the lip is within reach, the hanging player climbs over it
        for (p in 0..1) {
            val q = 1 - p
            val upPull = if (p == 0) nay else nby
            if (pground[p] != 0 || upPull > -0.3f || py[q] + Phys.PH > py[p] + Phys.PH - 0.5f) continue
            if (mantle(p)) bendNeedsRefresh = true
        }
    }

    /** Climb onto a ledge whose top is less than a tile above the feet (used when hauled up on the chain). */
    private fun mantle(p: Int): Boolean {
        val feet = py[p] + Phys.PH
        for (side in 1 downTo -1 step 2) {
            val wx = if (side > 0) floor(px[p] + Phys.PW + 0.06f).toInt() else floor(px[p] - 0.06f).toInt()
            var r = floor(feet - 0.05f).toInt()
            // the top of the wall beside us
            while (r > floor(feet - 1.1f).toInt() && solidTile(wx, r - 1)) r--
            if (!solidTile(wx, r)) continue
            val top = r.toFloat()
            if (top >= feet - 0.02f || top < feet - 1.1f) continue
            val nx = if (side > 0) wx + 0.05f else wx + 1f - Phys.PW - 0.05f
            val ny = top - Phys.PH - 0.01f
            if (overlapsAny(nx, ny, Phys.PW, Phys.PH, p, p)) continue
            px[p] = nx; py[p] = ny; pvy[p] = 0f; pvx[p] = 0f; pjump[p] = false
            emit(Ev.LAND, px[p] + Phys.PW / 2, top, p)
            return true
        }
        return false
    }
    private fun solidTile(cx: Int, cy: Int): Boolean { val t = level.tile(cx, cy); return t == T.SOLID || t == T.ICE || t == T.CONV_L || t == T.CONV_R || t == T.CRUMBLE || (t == T.LOCK && (locksOpen shr level.lockGroup[cy * level.cols + cx]) and 1L == 0L) }

    // ------------------------------------------------------------ checkpoints
    private fun checkpoints() {
        if (phase != PLAY || !authority) return
        level.checkpoints.forEachIndexed { i, c ->
            if (cpFlags shr i and 1L != 0L) return@forEachIndexed
            for (p in 0..1) if (overlap(px[p], py[p], Phys.PW, Phys.PH, c.x, c.y - 1f, 1f, 2f)) { cpFlags = cpFlags or (1L shl i); lastFlag = i; cpWant = true }
        }
        if (cpWant) {
            cpWant = false
            checkpoint = save()
            val c = level.checkpoints[lastFlag]
            emit(Ev.SAVE, c.x + 0.5f, c.y)
        }
    }

    /**
     * Would player [p], standing still where they are, be safe for the next [ticks]? Plays the
     * moving hazards forward (they are functions of time), and refuses spots in sight of a gun.
     */
    fun safeSpot(p: Int, ticks: Int = 150): Boolean = unsafeReason(p, ticks) == null

    /** Why [safeSpot] refuses (null when safe). */
    fun unsafeReason(p: Int, ticks: Int = 150): String? {
        val x0 = px[p] - 0.25f; val x1 = px[p] + Phys.PW + 0.25f; val y0 = py[p] - 0.3f; val y1 = py[p] + Phys.PH
        val cx = px[p] + Phys.PW / 2; val cy = py[p] + Phys.PH / 2
        fun near(x: Float, y: Float, r: Float) = abs(x - cx) < r && abs(y - cy) < r
        fun circ(x: Float, y: Float, r: Float): Boolean { val nx = x.coerceIn(x0, x1); val ny = y.coerceIn(y0, y1); return (x - nx) * (x - nx) + (y - ny) * (y - ny) < r * r }
        // standing on or next to something deadly
        for (yy in floor(py[p]).toInt()..floor(py[p] + Phys.PH + 0.5f).toInt()) for (xx in floor(px[p] + 0.05f).toInt()..floor(px[p] + Phys.PW - 0.05f).toInt()) {
            val t = level.tile(xx, yy)
            if (t == T.SPIKE || t == T.CEIL_SPIKE || t == T.TRAP || t == T.SHOCK || t == T.HSPIKE || t == T.VOID) return "tile $t"
            if ((t == T.PLASMA && p != ION) || (t == T.GOO && p != SPORE)) return "pool"
        }
        // nothing strikes inside the calm around a flag
        if (inSafeZone(p)) return null
        // guns that can see you, homing rockets, armed mines, bullets in the air
        val calm = false
        if (!calm) level.sentries.forEach { if (near(it.x + 0.5f, it.y + 0.5f, 20f) && clearShot(it.x + 0.5f, it.y + 0.5f, cx, cy)) return "sentry" }
        if (!calm) level.rockets.forEachIndexed { i, o -> if (rkLife[i] > 0 && near(rkX[i], rkY[i], 14f)) return "rocket"; if (near(o.x + 0.5f, o.y + 0.5f, 17f) && clearShot(o.x + 0.5f, o.y + 0.5f, cx, cy)) return "launcher" }
        level.mines.forEachIndexed { i, m -> if (mineT[i] >= 0 && near(m.x + 0.5f, m.y + 0.5f, 2.2f)) return "mine" }
        for (k in sbLife.indices) if (sbLife[k] > 0 && near(sbX[k], sbY[k], 10f)) return "bullet"
        // everything that moves by the clock, played forward
        val buf = FloatArray(64)
        var t = tick.toFloat()
        val end = tick + ticks.toFloat()
        while (t <= end) {
            for (i in level.saws.indices) if (circ(sawX(i, t), sawY(i, t), 0.5f)) return "saw"
            for (i in level.pendulums.indices) if (circ(pendX(i, t), pendY(i, t), 0.45f)) return "pendulum"
            if (dronesActive) for (i in level.drones.indices) if (circ(droneX(i, t), droneY(i, t), DRONE_R + 0.2f)) return "drone"
            for (o in level.firebars) if (near(o.x, o.y, o.range + 2f)) {
                val a0 = spinAngle(o, t)
                for (arm in 0 until o.need) { val a = a0 + arm * 6.2831855f / o.need; var r = 0.5f; while (r <= o.range + 0.01f) { if (circ(o.x + cos(a) * r, o.y + sin(a) * r, 0.3f)) return "firebar"; r += 0.5f } }
            }
            for (o in level.sawArms) if (near(o.x, o.y, o.range + 2f)) {
                val a0 = spinAngle(o, t)
                for (arm in 0 until o.need) { val a = a0 + arm * 6.2831855f / o.need; if (circ(o.x + cos(a) * o.range, o.y + sin(a) * o.range, 0.55f)) return "sawarm" }
            }
            for (o in level.spinLasers) if (near(o.x, o.y, 22f)) {
                val a0 = spinAngle(o, t)
                for (b in 0 until o.need) {
                    val a = a0 + b * 6.2831855f / o.need
                    // only if the beam could point at us at all: cheap angle test first
                    val ta = kotlin.math.atan2(cy - o.y, cx - o.x)
                    var d = a - ta; while (d > 3.1415927f) d -= 6.2831855f; while (d < -3.1415927f) d += 6.2831855f
                    if (abs(d) < 0.35f && beamLen(o, ta) >= kotlin.math.sqrt((cx - o.x) * (cx - o.x) + (cy - o.y) * (cy - o.y)) - 0.6f) return "spinlaser"
                }
            }
            for (s in stX.indices) {
                val ex = stX[s] + stAx[s] * stRange[s]; val ey = stY[s] + stAy[s] * stRange[s]
                if (max(stX[s], ex) < x0 - 0.5f || min(stX[s], ex) > x1 + 0.5f || max(stY[s], ey) < y0 - 0.5f || min(stY[s], ey) > y1 + 0.5f) continue
                val n = bolts(s, t, buf)
                for (k in 0 until n) if (circ(stX[s] + stAx[s] * buf[k], stY[s] + stAy[s] * buf[k], 0.25f)) return "bolt"
            }
            level.lasers.forEachIndexed { i, o -> if (o.blinkOn > 0f && blinkOn(o, t) && near(o.x + 0.5f, o.y + 0.5f, 18f)) {
                val ddx = when (o.dir) { 0 -> 1f; 2 -> -1f; else -> 0f }; val ddy = when (o.dir) { 1 -> 1f; 3 -> -1f; else -> 0f }
                val bx = o.x + 0.5f; val by = o.y + 0.5f
                var d = 0.5f; while (d < 18f) { val qx = bx + ddx * d; val qy = by + ddy * d; if (rockAt(qx, qy)) break; if (qx in x0..x1 && qy in y0..y1) return "laser"; d += 0.25f }
            } }
            t += 4f
        }
        return null
    }

    /** [z]: where across the band it happened (3D), NaN when it spans the band or belongs to a hero. */
    private fun emit(type: Int, x: Float, y: Float, who: Int = -1, z: Float = Float.NaN) {
        if (!authority && Ev.authoritative(type)) return
        events.add(floatArrayOf(type.toFloat(), x, y, who.toFloat(), z))
    }

    private fun signals() {
        chCount.fill(0)
        level.plates.forEachIndexed { i, o -> if (plateDown[i]) chCount[o.ch]++ }
        level.levers.forEachIndexed { i, o -> if (leverOn[i]) chCount[o.ch]++ }
        level.buttons.forEachIndexed { i, o -> if (buttonT[i] > 0) { chCount[o.ch]++; buttonT[i]-- } }
        level.receivers.forEachIndexed { i, o -> if (recvHit[i]) chCount[o.ch]++ }
    }

    private fun updateDoors() {
        for (i in level.doors.indices) {
            val d = level.doors[i]
            val target = if (active(d)) 1f else 0f
            val cur = doorOpen[i]
            if (cur == target) continue
            val speed = 1f / 18f
            if (target > cur) {
                doorOpen[i] = min(1f, cur + speed)
                if (cur == 0f) emit(Ev.DOOR, d.x + d.w / 2, d.y + d.h / 2)
            } else {
                val next = max(0f, cur - speed)
                doorOpen[i] = next
                // stop closing on anything underneath
                if (doorRect(i, tmp)) {
                    var blocked = false
                    for (id in bodies) {
                        if (!alive(id)) continue
                        val x = bodyX(id); val y = bodyY(id); val w = bodyW(id); val h = bodyH(id)
                        if (x + w > tmp[0] + 0.01f && x < tmp[0] + tmp[2] - 0.01f && y + h > tmp[1] + 0.01f && y < tmp[1] + tmp[3] - 0.01f) blocked = true
                    }
                    if (blocked) doorOpen[i] = cur
                }
                if (cur == 1f) emit(Ev.DOOR, d.x + d.w / 2, d.y + d.h / 2)
            }
        }
    }

    private fun updatePlatforms() {
        for (i in level.platforms.indices) {
            val p = level.platforms[i]
            val len = sqrt(p.dx * p.dx + p.dy * p.dy)
            if (len <= 0f) continue
            val step = p.speed / len * Phys.DT
            val t0 = platT[i]
            var t1: Float
            if (p.ch < 0) {
                t1 = t0 + step * platDir[i]
                if (t1 >= 1f) { t1 = 1f; platDir[i] = -1 }
                if (t1 <= 0f) { t1 = 0f; platDir[i] = 1 }
            } else {
                val target = if (active(p)) 1f else 0f
                t1 = if (t0 < target) min(target, t0 + step) else max(target, t0 - step)
            }
            if (t1 == t0) continue
            val ox = platX(i); val oy = platY(i)
            platT[i] = t1
            val dx = platX(i) - ox; val dy = platY(i) - oy
            val ref = 1000 + i
            // remember positions in case we need to revert
            bodies.forEachIndexed { k, id -> savedX[k] = bodyX(id); savedY[k] = bodyY(id) }
            var blocked = false
            var riderCount = 0
            // riders
            for (id in bodies) {
                if (ground(id) != ref || !alive(id)) continue
                if (!push(id, dx, dy, ref)) { blocked = true; break }
            }
            // bodies the platform bumps into
            if (!blocked) {
                val nx = platX(i); val ny = platY(i)
                for (id in bodies) {
                    if (ground(id) == ref || !alive(id)) continue
                    val x = bodyX(id); val y = bodyY(id); val w = bodyW(id); val h = bodyH(id)
                    if (x + w > nx + Phys.EPS && x < nx + p.w - Phys.EPS && y + h > ny + Phys.EPS && y < ny + p.h - Phys.EPS) {
                        var mx = 0f; var my = 0f
                        if (dx > 0) mx = nx + p.w - x else if (dx < 0) mx = nx - (x + w)
                        if (dy > 0) my = ny + p.h - y else if (dy < 0) my = ny - (y + h)
                        if (dy < 0 && my < 0) { mx = 0f } else if (dx != 0f) my = 0f
                        if (!push(id, mx, my, ref, requireFull = true)) { blocked = true; break }
                        if (dy < 0) newRiders[riderCount++] = id
                    }
                }
            }
            if (blocked) {
                platT[i] = t0
                bodies.forEachIndexed { k, id -> setX(id, savedX[k]); setY(id, savedY[k]) }
                if (p.ch < 0) platDir[i] = if (t1 > t0) -1 else 1
            } else {
                // Commit contacts only when every stack can move. A failed lift preserves fall speeds.
                for (k in 0 until riderCount) {
                    val id = newRiders[k]
                    if (id < 2) { pground[id] = ref; pvy[id] = 0f }
                    else { bground[id - 10] = ref; bvy[id - 10] = 0f }
                }
            }
        }
    }

    private fun updateCrumbles() {
        for (k in crumbleT.indices) {
            val t = crumbleT[k]
            if (t > 0) {
                crumbleT[k] = t + 1
                if (t + 1 >= Diff.crumble(diff)) {
                    crumbleT[k] = -240
                    val c = level.crumbles[k]
                    emit(Ev.CRUMBLE, (c % level.cols) + 0.5f, (c / level.cols) + 0.5f)
                }
            } else if (t < 0) {
                val c = level.crumbles[k]
                val cx = (c % level.cols).toFloat(); val cy = (c / level.cols).toFloat()
                if (t + 1 >= 0) {
                    // only restore if nothing is inside
                    var occupied = false
                    for (id in bodies) {
                        val x = bodyX(id); val y = bodyY(id)
                        if (x + bodyW(id) > cx && x < cx + 1 && y + bodyH(id) > cy && y < cy + 1) occupied = true
                    }
                    crumbleT[k] = if (occupied) -1 else 0
                } else crumbleT[k] = t + 1
            }
        }
    }

    private fun groundTile(ref: Int): Int = if (ref >= TILE_REF) level.tiles[ref - TILE_REF] else -1

    private fun updatePlayer(p: Int, inp: Int) {
        if (phase == DEAD && deadWho == p) return
        val dir = (if (inp and In.RIGHT != 0) 1 else 0) - (if (inp and In.LEFT != 0) 1 else 0)
        val jump = inp and In.JUMP != 0
        if (pdrop[p] > 0) pdrop[p]--
        // "down" on a one-way board (or on the partner's head) drops through it
        if (inp and In.DOWN != 0 && pground[p] != 0 && (groundTile(pground[p]) == T.ONEWAY || pground[p] in 3000 until 3002)) {
            pdrop[p] = 12; pground[p] = 0; pcoyote[p] = 0
        }
        val grounded = pground[p] != 0
        if (dir != 0) pface[p] = dir

        // the shield: raised on a press of its button, for a few seconds
        val shieldKey = inp and In.SHIELD != 0
        if (shieldKey && !pShieldPrev[p] && shieldOn[p] == 0 && shieldLeft[p] > 0) {
            shieldLeft[p]--; shieldOn[p] = SHIELD_TICKS
            emit(Ev.SHIELD_UP, px[p] + Phys.PW / 2, py[p] + Phys.PH / 2, p)
        }
        pShieldPrev[p] = shieldKey
        if (shieldOn[p] > 0) shieldOn[p]--

        // horizontal
        if (invuln[p] > 0) invuln[p]--
        // 3D: the stick gives an exact direction — part along the level, part across the band
        val analog = depth && inp and In.ANALOG != 0
        val runK = Phys.RUN * (if (perks.run[p]) 1.12f else 1f)
        val target = if (analog) In.ax(inp) / 127f * runK else dir * runK
        val onIce = grounded && groundTile(pground[p]) == T.ICE
        val acc = (if (onIce) Phys.ACC_GROUND * 0.09f else if (grounded) Phys.ACC_GROUND else Phys.ACC_AIR) * Phys.DT
        // (turning round is crisp — except on ice, which stays as slippery as ever)
        val turn = if (onIce) 1f else Phys.TURN
        pvx[p] = Phys.approach(pvx[p], target, acc, turn)
        if (depth) moveAcross(p, if (analog) In.az(inp) / 127f else 0f, runK, acc, turn)

        // Check the final tick of either grace period before expiring it.
        val pressed = jump && !pprevJump[p]
        if (grounded) pcoyote[p] = Diff.coyote(diff)
        if (pressed) pbuf[p] = Diff.buffer(diff)
        val takeoff = pbuf[p] > 0 && pcoyote[p] > 0
        if (takeoff) {
            pvy[p] = -Phys.JUMP_V * (if (perks.jump[p]) 1.1f else 1f)
            pbuf[p] = 0; pcoyote[p] = 0
            pground[p] = 0; pjump[p] = true
            emit(Ev.JUMP, px[p] + Phys.PW / 2, py[p] + Phys.PH, p)
        } else {
            if (!grounded && pcoyote[p] > 0) pcoyote[p]--
            if (!pressed && pbuf[p] > 0) pbuf[p]--
        }
        // letting go early makes a lower jump (exactly as before) — but a spring's throw is never cut short
        if (!takeoff && !jump && pprevJump[p] && pjump[p] && pvy[p] < -3f) pvy[p] *= 0.5f
        // A released buffered tap still gets one full tick of lift, just like a tap on the ground.
        pprevJump[p] = jump || takeoff

        // gravity + wind; over the top of a jump still held it eases off for a moment, to steer the landing
        // (not in a fan's wind: hovering there stays exactly as it was)
        val hang = pjump[p] && jump && abs(pvy[p]) < Phys.APEX_V && !inWind(p)
        pvy[p] = min(Phys.MAX_FALL, pvy[p] + Phys.GRAV * (if (hang) Phys.APEX_G else 1f) * Phys.DT)
        level.fans.forEachIndexed { i, f ->
            if (!active(f)) return@forEachIndexed
            if (inStream(p, i)) {
                val depth = ((f.y + 0.6f) - (py[p] + Phys.PH)) / level.fanReach[i]
                val strength = 95f * (1f - 0.55f * depth.coerceIn(0f, 1f))
                pvy[p] = max(-7.5f, pvy[p] - strength * Phys.DT)
            }
        }

        // conveyor
        var extra = 0f
        val gt = groundTile(pground[p])
        if (gt == T.CONV_L) extra = -3f else if (gt == T.CONV_R) extra = 3f

        // move X (with box pushing)
        val dx = (pvx[p] + extra) * Phys.DT
        ppush[p] = false
        var ax = sweepX(px[p], py[p], Phys.PW, Phys.PH, dx, p, p)
        if (ax != dx && hitRef in 2000 until 3000 && dir != 0 && grounded) {
            val b = hitRef - 2000
            val canMove = !level.boxes[b].heavy || heavyPushers(b, dir) >= 2
            if (canMove) {
                val want = (dx - ax) * (if (level.boxes[b].heavy) 0.3f else 0.55f)
                push(10 + b, want, 0f, -999)
                ax = sweepX(px[p], py[p], Phys.PW, Phys.PH, dx * 0.55f, p, p)
            }
            ppush[p] = true
        }
        var lifted = 0f
        // step up small ledges (pool edges, springs, fan bases) without jumping
        if (ax != dx && !ppush[p] && grounded && dir != 0 && hitRef !in 2000 until 4000) {
            val up = sweepY(px[p], py[p], Phys.PW, Phys.PH, -Phys.STEP, p, p)
            if (up < -0.01f) {
                val ax2 = sweepX(px[p], py[p] + up, Phys.PW, Phys.PH, dx, p, p)
                if (abs(ax2) > abs(ax) + 0.005f) {
                    val down = sweepY(px[p] + ax2, py[p] + up, Phys.PW, Phys.PH, -up, p, p)
                    val rise = up + down
                    if (rise < -Phys.EPS && riderRise(p, rise, ax2) <= rise + Phys.EPS) {
                        lifted = rise; py[p] += lifted; ax = ax2
                    }
                }
            }
        }
        // in the air, pressing into a ledge whose top is just above the feet: up and onto it — a jump
        // that falls a hair short still lands (never onto spikes, a deadly pool or a live floor)
        // (only when the jump would really fall short — one that clears the ledge by itself is left alone —
        // and it puts the hero down on the top, never higher: no extra height; a fan's wind lifts by itself)
        if (ax != dx && !ppush[p] && !grounded && dir != 0 && (dx > 0f) == (dir > 0) && hitRef !in 3000 until 4000 && !inWind(p)) {
            val up = sweepY(px[p], py[p], Phys.PW, Phys.PH, -ledgeReach(p), p, p)
            if (up < -0.005f) {
                val ax2 = sweepX(px[p], py[p] + up, Phys.PW, Phys.PH, dx, p, p)
                if (abs(ax2) > abs(ax) + 0.005f) {
                    val down = sweepY(px[p] + ax2, py[p] + up, Phys.PW, Phys.PH, -up, p, p)
                    val need = -(up + down)
                    val riseLeft = if (pvy[p] < 0f) pvy[p] * pvy[p] / (2f * Phys.GRAV) else 0f
                    if (down < -up - 0.001f && need > riseLeft) {
                        val ax3 = sweepX(px[p], py[p] - need, Phys.PW, Phys.PH, dx, p, p)
                        // (safe where it lands and half a step on, where it is heading)
                        if (abs(ax3) > abs(ax) + 0.005f && safeSpot(p, px[p] + ax3, py[p] - need) &&
                            safeSpot(p, px[p] + ax3 + dir * 0.5f, py[p] - need) && riderRise(p, -need, ax3) <= -need + Phys.EPS) {
                            lifted = -need; py[p] -= need; ax = ax3
                            if (pvy[p] < 0f) pvy[p] = 0f
                        }
                    }
                }
            }
        }
        if (ax != dx && !ppush[p]) pvx[p] = 0f
        px[p] += ax
        if (ax != 0f || lifted != 0f) carryRiders(3000 + p, ax, lifted, 1)

        // Include the existing floor probe in the downward sweep. Only travel the extra
        // distance on contact, so a landing cannot leave the feet hovering with fall velocity.
        val dy = pvy[p] * Phys.DT
        val wasGround = pground[p] != 0
        if (dy >= 0f) {
            val reach = dy + FLOOR_PROBE
            val ay = sweepY(px[p], py[p], Phys.PW, Phys.PH, reach, p, p)
            if (ay < reach) {
                val ref = hitRef
                py[p] += ay
                if (!wasGround && pvy[p] > 4f) emit(Ev.LAND, px[p] + Phys.PW / 2, py[p] + Phys.PH, p)
                pground[p] = ref
                pvy[p] = 0f
                pair[p] = 0
                onLand(p, ref)
            } else {
                py[p] += dy
                pground[p] = 0
                if (dy > 0f && boardCatch(p)) onLand(p, pground[p])
                if (pground[p] == 0) pair[p]++
            }
        } else {
            val ownRise = sweepY(px[p], py[p], Phys.PW, Phys.PH, dy, p, p)
            val ay = riderRise(p, ownRise)
            py[p] += ay
            if (ay < 0f) carryRiders(3000 + p, 0f, ay, 1)
            pground[p] = 0
            if (ay == dy) pair[p]++
            else if (ay != ownRise || !cornerSlip(p, dy - ay)) {
                pvy[p] = 0f; pjump[p] = false
            }
        }
        if (pground[p] != 0) pjump[p] = false
    }

    /** How far above the feet a ledge may be for the help onto it (less with the springier legs: no new rows). */
    private fun ledgeReach(p: Int) = if (perks.jump[p]) Phys.LEDGE_PERK else Phys.LEDGE

    /** Whether hero [p] is in fan [i]'s wind. */
    private fun inStream(p: Int, i: Int): Boolean {
        val f = level.fans[i]
        val top = f.y + 0.6f - level.fanReach[i]
        return px[p] + Phys.PW > f.x + 0.15f && px[p] < f.x + 0.85f && py[p] + Phys.PH > top && py[p] < f.y + 0.6f
    }
    private fun inWind(p: Int): Boolean {
        for (i in level.fans.indices) if (active(level.fans[i]) && inStream(p, i)) return true
        return false
    }

    /**
     * Nothing at (x, y) — or in the [up] above it — that kills or springs a trap on whoever is there:
     * where the ledge and corner help may put a hero (otherwise they get no help, as before).
     */
    private fun safeSpot(p: Int, x: Float, y: Float, up: Float = 0f): Boolean {
        for (cy in floor(y - up).toInt()..floor(y + Phys.PH + 0.05f).toInt()) for (cx in floor(x + 0.05f).toInt()..floor(x + Phys.PW - 0.05f).toInt()) {
            val t = level.tile(cx, cy)
            if (t == T.SPIKE || t == T.CEIL_SPIKE || t == T.HSPIKE || t == T.TRAP || t == T.SHOCK || t == T.VOID) return false
            if ((t == T.PLASMA && p != ION) || (t == T.GOO && p != SPORE)) return false
        }
        return true
    }

    /**
     * Rising, the head bumped a ceiling it overlaps by only a little at a corner: slip sideways round
     * it (at most [Phys.CORNER], never against a brisk run) and go on rising the [rem] still to go.
     * Only into room the hero fits — this never lets anyone through rock, it just spares the bump.
     */
    private fun cornerSlip(p: Int, rem: Float): Boolean {
        if (rem > -0.001f) return false
        val x = px[p]; val y = py[p]
        collect(x - Phys.CORNER, y + rem, x + Phys.PW + Phys.CORNER, y, p, p)
        var needR = 0f; var needL = 0f; var any = false
        for (k in 0 until rn) {
            if (roneway[k]) continue
            if (x + Phys.PW <= rx[k] + Phys.EPS || x >= rx[k] + rw[k] - Phys.EPS) continue
            val bottom = ry[k] + rh[k]
            if (bottom > y + Phys.EPS || bottom <= y + rem) continue
            any = true
            needR = max(needR, rx[k] + rw[k] - x)
            needL = max(needL, x + Phys.PW - rx[k])
        }
        if (!any) return false
        val first = if (needR <= needL) 1 else -1
        for (attempt in 0..1) {
            val side = if (attempt == 0) first else -first
            if (side > 0 && pvx[p] < -1.5f || side < 0 && pvx[p] > 1.5f) continue
            val need = (if (side > 0) needR else needL) + 0.002f
            if (need > Phys.CORNER) continue
            val sx = sweepX(x, y, Phys.PW, Phys.PH, side * need, p, p)
            if (abs(sx - side * need) > 1e-4f) continue
            val sy = sweepY(x + sx, y, Phys.PW, Phys.PH, rem, p, p)
            if (sy > rem + 1e-4f) continue
            if (riderRise(p, sy, sx) > sy + Phys.EPS) continue
            // not up into ceiling spikes the bump would have kept the hero from
            if (!safeSpot(p, x + sx, y + sy, pvy[p] * pvy[p] / (2f * Phys.GRAV))) continue
            px[p] = x + sx; py[p] = y + sy
            carryRiders(3000 + p, sx, sy, 1)
            return true
        }
        return false
    }

    /**
     * Falling back down onto a board just jumped up through, the feet a hair below its top: land on
     * it rather than drop through (not when dropping through it on purpose).
     */
    private fun boardCatch(p: Int): Boolean {
        if (pdrop[p] > 0 || pvy[p] <= 0f) return false
        val feet = py[p] + Phys.PH
        val r = floor(feet).toInt()
        if (feet - r <= 0f || feet - r > min(Phys.BOARD, ledgeReach(p))) return false
        for (cx in floor(px[p] + 2f * Phys.EPS).toInt()..floor(px[p] + Phys.PW - 2f * Phys.EPS).toInt()) {
            if (level.tile(cx, r) != T.ONEWAY) continue
            val ny = r - Phys.PH
            if (overlapsAny(px[p], ny, Phys.PW, Phys.PH, p, p) || !safeSpot(p, px[p], ny)) return false
            val dyUp = ny - py[p]
            if (riderRise(p, dyUp) > dyUp + Phys.EPS) return false
            py[p] = ny
            carryRiders(3000 + p, 0f, dyUp, 1)
            pground[p] = TILE_REF + r * level.cols + cx
            pvy[p] = 0f; pair[p] = 0
            return true
        }
        return false
    }

    /** 3D: steps a hero across the band, carrying a partner who stands on their head. */
    private fun moveAcross(p: Int, mz: Float, runK: Float, acc: Float, turn: Float) {
        val o = 1 - p
        val tz = mz * runK
        pvz[p] = Phys.approach(pvz[p], tz, acc, turn)
        // dropping onto the partner's head: a gentle pull to line up (unless steering away)
        if (pground[p] == 0 && pvy[p] > 0f && abs(mz) < 0.35f && playerAlive(o)) {
            val gap = pz[o] - pz[p]
            val above = py[p] + Phys.PH <= py[o] + 0.25f && py[o] - (py[p] + Phys.PH) < 2.2f
            if (above && abs(px[p] - px[o]) < Phys.PW * 0.9f && abs(gap) < 1.25f) pz[p] += gap.coerceIn(-0.045f, 0.045f)
        }
        var nz = pz[p] + pvz[p] * Phys.DT
        if (nz > Band.WALK) { nz = Band.WALK; if (pvz[p] > 0f) pvz[p] = 0f }
        if (nz < -Band.WALK) { nz = -Band.WALK; if (pvz[p] < 0f) pvz[p] = 0f }
        val dz = nz - pz[p]
        pz[p] = nz
        if (dz != 0f && pground[o] == 3000 + p) pz[o] = (pz[o] + dz).coerceIn(-Band.WALK, Band.WALK)
    }

    private fun onLand(id: Int, ref: Int) {
        val t = groundTile(ref)
        if (t == T.SPRING) {
            if (id < 2) { pvy[id] = -Phys.SPRING_V; pground[id] = 0; pcoyote[id] = 0; pjump[id] = false }
            else { bvy[id - 10] = -Phys.SPRING_V * 0.8f; bground[id - 10] = 0 }
            emit(Ev.SPRING, (ref - TILE_REF) % level.cols + 0.5f, (ref - TILE_REF) / level.cols + 0.5f, id)
        } else if (t == T.CRUMBLE) {
            val k = level.crumbleIndex[ref - TILE_REF]
            if (k >= 0 && crumbleT[k] == 0) crumbleT[k] = 1
        }
    }

    private fun heavyPushers(b: Int, dir: Int): Int {
        var n = 0
        val x = bx[b]; val y = by[b]; val w = level.boxes[b].w; val h = level.boxes[b].h
        for (p in 0..1) {
            if (phase == DEAD && deadWho == p) continue
            val pdir = (if (pin[p] and In.RIGHT != 0) 1 else 0) - (if (pin[p] and In.LEFT != 0) 1 else 0)
            if (pdir != dir || pground[p] == 0) continue
            val vOverlap = py[p] + Phys.PH > y + 0.05f && py[p] < y + h - 0.05f
            if (!vOverlap) continue
            if (dir > 0 && abs(px[p] + Phys.PW - x) < 0.06f) n++
            if (dir < 0 && abs(px[p] - (x + w)) < 0.06f) n++
            // a player pushing the partner who pushes the box also counts
            val o = 1 - p
            if (depth && abs(pz[p] - pz[o]) >= Band.STACK) continue
            if (dir > 0 && abs(px[p] + Phys.PW - px[o]) < 0.06f && abs(px[o] + Phys.PW - x) < 0.06f && abs(py[p] - py[o]) < 0.2f) n++
            if (dir < 0 && abs(px[p] - (px[o] + Phys.PW)) < 0.06f && abs(px[o] - (x + w)) < 0.06f && abs(py[p] - py[o]) < 0.2f) n++
        }
        return n
    }

    private fun updateBoxes() {
        for (b in 0 until nb) {
            val o = level.boxes[b]
            bvy[b] = min(Phys.MAX_FALL, bvy[b] + Phys.GRAV * Phys.DT)
            var ex = 0f
            val gt = groundTile(bground[b])
            if (gt == T.CONV_L) ex = -3f else if (gt == T.CONV_R) ex = 3f
            if (ex != 0f) {
                val ax = sweepX(bx[b], by[b], o.w, o.h, ex * Phys.DT, 10 + b, -1)
                bx[b] += ax
                if (ax != 0f) carryRiders(2000 + b, ax, 0f, 1)
            }
            val dy = bvy[b] * Phys.DT
            val reach = if (dy >= 0f) dy + FLOOR_PROBE else dy
            val ay = sweepY(bx[b], by[b], o.w, o.h, reach, 10 + b, -1)
            if (ay != reach) {
                by[b] += ay
                if (dy >= 0f) {
                    if (bground[b] == 0 && bvy[b] > 5f) emit(Ev.LAND, bx[b] + o.w / 2, by[b] + o.h, -1)
                    bground[b] = hitRef; bvy[b] = 0f; onLand(10 + b, hitRef)
                } else bvy[b] = 0f
            } else {
                by[b] += dy
                bground[b] = 0
            }
        }
    }

    private fun overlap(ax: Float, ay: Float, aw: Float, ah: Float, bx: Float, by: Float, bw: Float, bh: Float) =
        ax < bx + bw && ax + aw > bx && ay < by + bh && ay + ah > by

    private fun playerAlive(p: Int) = !(phase == DEAD && deadWho == p)

    private fun interactions() {
        // plates
        level.plates.forEachIndexed { i, o ->
            var down = false
            for (id in bodies) {
                if (id < 2 && !playerAlive(id)) continue
                if (overlap(bodyX(id), bodyY(id), bodyW(id), bodyH(id), o.x + 0.12f, o.y + 0.8f, o.w - 0.24f, 0.2f)) down = true
            }
            if (down && !plateDown[i]) emit(Ev.PLATE, o.x + o.w / 2, o.y + 0.9f)
            plateDown[i] = down
        }
        for (p in 0..1) {
            if (!playerAlive(p)) continue
            val x = px[p]; val y = py[p]
            // 3D: small things stand at one spot across the band (levers, buttons and keys in the middle)
            val mid = !depth || abs(pz[p]) < Band.REACH
            // levers: flip in the direction you walk through them
            level.levers.forEachIndexed { i, o ->
                if (mid && overlap(x, y, Phys.PW, Phys.PH, o.x + 0.3f, o.y + 0.4f, 0.4f, 0.6f)) {
                    if (pvx[p] > 1f && !leverOn[i]) { leverOn[i] = true; emit(Ev.LEVER, o.x + 0.5f, o.y + 0.7f, p) }
                    if (pvx[p] < -1f && leverOn[i]) { leverOn[i] = false; emit(Ev.LEVER, o.x + 0.5f, o.y + 0.7f, p) }
                }
            }
            level.buttons.forEachIndexed { i, o ->
                if (mid && overlap(x, y, Phys.PW, Phys.PH, o.x + 0.15f, o.y + 0.75f, 0.7f, 0.25f)) {
                    if (buttonT[i] <= 0) emit(Ev.BUTTON, o.x + 0.5f, o.y + 0.9f, p)
                    buttonT[i] = (o.time * 60).toInt()
                }
            }
            if (!authority) continue
            // gems
            level.gems.forEachIndexed { i, o ->
                if (o.element == p && (gems shr i) and 1L == 0L && overlap(x, y, Phys.PW, Phys.PH, o.x + 0.2f, o.y + 0.2f, 0.6f, 0.6f) &&
                    (!depth || abs(pz[p] - Band.gemZ(o.x, o.y)) < Band.REACH)) {
                    gems = gems or (1L shl i); emit(Ev.GEM, o.x + 0.5f, o.y + 0.5f, p)
                }
            }
            // keys
            level.keys.forEachIndexed { i, o ->
                if (keyState[i] == -1 && pkey[p] < 0 && overlap(x, y, Phys.PW, Phys.PH, o.x + 0.2f, o.y + 0.2f, 0.6f, 0.6f) &&
                    (!depth || abs(pz[p] - Band.keyZ(o.x, o.y)) < Band.REACH)) {
                    keyState[i] = p; pkey[p] = i; emit(Ev.KEY, o.x + 0.5f, o.y + 0.5f, p)
                }
            }
            if (pkey[p] >= 0) {
                val cx0 = (x - 1).toInt().coerceAtLeast(0); val cx1 = (x + 2).toInt().coerceAtMost(level.cols - 1)
                val cy0 = (y - 1).toInt().coerceAtLeast(0); val cy1 = (y + 2).toInt().coerceAtMost(level.rows - 1)
                loop@ for (cy in cy0..cy1) for (cx in cx0..cx1) {
                    val cell = cy * level.cols + cx
                    if (level.tiles[cell] != T.LOCK) continue
                    val g = level.lockGroup[cell]
                    if ((locksOpen shr g) and 1L != 0L) continue
                    if (overlap(x - 0.08f, y - 0.08f, Phys.PW + 0.16f, Phys.PH + 0.16f, cx.toFloat(), cy.toFloat(), 1f, 1f)) {
                        locksOpen = locksOpen or (1L shl g)
                        if (level.rope) bendNeedsRefresh = true
                        keyState[pkey[p]] = -2; pkey[p] = -1
                        emit(Ev.UNLOCK, cx + 0.5f, cy + 0.5f, p)
                        break@loop
                    }
                }
            }
            // teleports
            val cxp = x + Phys.PW / 2
            var onPad = -1
            level.teleports.forEachIndexed { i, o ->
                if (abs(cxp - (o.x + 0.5f)) < 0.4f && y + Phys.PH > o.y + 0.5f && y + Phys.PH <= o.y + 1.02f) onPad = i
            }
            if (onPad < 0) ptpLock[p] = -1
            else if (ptpLock[p] != onPad) {
                val src = level.teleports[onPad]
                val dstI = level.teleports.indices.firstOrNull { it != onPad && level.teleports[it].pair == src.pair }
                if (dstI != null) {
                    val dst = level.teleports[dstI]
                    val nx = dst.x + 0.5f - Phys.PW / 2; val ny = dst.y + 1f - Phys.PH
                    if (!overlapsAny(nx, ny, Phys.PW, Phys.PH, p, p)) {
                        emit(Ev.TELEPORT, cxp, y + Phys.PH / 2, p)
                        px[p] = nx; py[p] = ny; pvx[p] = 0f; pvy[p] = 0f; pjump[p] = false
                        ptpLock[p] = dstI
                        if (level.rope) bendNeedsRefresh = true
                        emit(Ev.TELEPORT, nx + Phys.PW / 2, ny + Phys.PH / 2, p)
                    }
                }
            }
        }
    }

    private fun updateMines() {
        level.mines.forEachIndexed { i, m ->
            val t = mineT[i]
            if (t == 0) {
                var hit = false
                for (p in 0..1) if (playerAlive(p) && overlap(px[p], py[p], Phys.PW, Phys.PH, m.x + 0.2f, m.y + 0.72f, 0.6f, 0.28f) && onMineRow(i, pz[p])) hit = true
                for (b in 0 until nb) if (overlap(bx[b], by[b], level.boxes[b].w, level.boxes[b].h, m.x + 0.2f, m.y + 0.72f, 0.6f, 0.28f)) hit = true
                if (hit) { mineT[i] = Diff.mineFuse(diff); emit(Ev.BEEP, m.x + 0.5f, m.y + 0.85f) }
            } else if (t > 0) {
                mineT[i] = t - 1
                if (t - 1 > 0 && (t - 1) % 9 == 0) emit(Ev.BEEP, m.x + 0.5f, m.y + 0.85f)
                if (t - 1 == 0) {
                    mineT[i] = -1
                    val cx = m.x + 0.5f; val cy = m.y + 0.85f
                    emit(Ev.BOOM, cx, cy)
                    val r = Diff.mineRadius(diff)
                    for (p in 0..1) {
                        if (!playerAlive(p)) continue
                        val nx = cx.coerceIn(px[p] + 0.06f, px[p] + Phys.PW - 0.06f); val ny = cy.coerceIn(py[p] + 0.06f, py[p] + Phys.PH)
                        if ((cx - nx) * (cx - nx) + (cy - ny) * (cy - ny) < r * r) { kill(p, Cause.MINE); break }
                    }
                }
            }
        }
    }

    private fun updateLasers() {
        recvHit.fill(false)
        level.lasers.forEachIndexed { i, o ->
            if (!active(o) || !blinkOn(o)) { laserLen[i] = 0f; return@forEachIndexed }
            val ddx = when (o.dir) { 0 -> 1f; 2 -> -1f; else -> 0f }
            val ddy = when (o.dir) { 1 -> 1f; 3 -> -1f; else -> 0f }
            val sx = o.x + 0.5f + ddx * 0.5f; val sy = o.y + 0.5f + ddy * 0.5f
            var len = 0f
            val stepL = 0.05f
            while (len < 40f) {
                val x = sx + ddx * len; val y = sy + ddy * len
                if (x < 0 || y < 0 || x >= level.cols || y >= level.rows) break
                if (beamBlocked(x, y, i)) break
                len += stepL
            }
            laserLen[i] = len
        }
    }

    private fun beamBlocked(x: Float, y: Float, laser: Int): Boolean {
        val cx = x.toInt(); val cy = y.toInt()
        val cell = cy * level.cols + cx
        when (level.tiles[cell]) {
            T.SOLID, T.CONV_L, T.CONV_R -> return true
            T.CRUMBLE -> if (crumbleT[level.crumbleIndex[cell]] >= 0) return true
            T.LOCK -> if ((locksOpen shr level.lockGroup[cell]) and 1L == 0L) return true
            T.PLASMA, T.GOO, T.VOID -> if (y - cy >= Phys.POOL_TOP) return true
            T.SPRING -> if (y - cy >= 0.55f) return true
        }
        for (i in level.doors.indices) if (doorRect(i, tmp) && x >= tmp[0] && x < tmp[0] + tmp[2] && y >= tmp[1] && y < tmp[1] + tmp[3]) return true
        for (i in level.platforms.indices) { val p = level.platforms[i]; val ox = platX(i); val oy = platY(i); if (x >= ox && x < ox + p.w && y >= oy && y < oy + p.h) return true }
        for (b in 0 until nb) if (x >= bx[b] && x < bx[b] + level.boxes[b].w && y >= by[b] && y < by[b] + level.boxes[b].h) return true
        level.receivers.forEachIndexed { i, o -> if (x >= o.x + 0.1f && x < o.x + 0.9f && y >= o.y + 0.1f && y < o.y + 0.9f) { recvHit[i] = true; return true } }
        level.lasers.forEachIndexed { i, o -> if (i != laser && x >= o.x && x < o.x + 1 && y >= o.y && y < o.y + 1) return true }
        for (p in 0..1) {
            if (!playerAlive(p)) continue
            if (x >= px[p] + 0.08f && x < px[p] + Phys.PW - 0.08f && y >= py[p] + 0.08f && y < py[p] + Phys.PH) {
                kill(p, Cause.LASER)
                return true
            }
        }
        return false
    }

    private fun kill(p: Int, c: Int) {
        if (!authority || phase != PLAY) return
        if (p in 0..1) {
            if (invuln[p] > 0) return
            if (c != Cause.POOL && c != Cause.VOID && c != Cause.TETHER && inSafeZone(p)) return
            if (shieldOn[p] > 0) {
                // the raised shield takes the blow: a bounce, a moment of grace, and out of the danger
                invuln[p] = 24
                emit(Ev.SHIELD, px[p] + Phys.PW / 2, py[p] + Phys.PH / 2, p)
                when {
                    py[p] > level.rows - 0.5f -> { px[p] = px[1 - p]; py[p] = py[1 - p] - Phys.PH - 0.05f; pz[p] = pz[1 - p] }
                    c == Cause.POOL || c == Cause.VOID -> { py[p] -= 0.7f; pvy[p] = -12f }
                    else -> { pvy[p] = -9f; pvx[p] = -pvx[p] * 0.6f }
                }
                pground[p] = 0; pjump[p] = false
                if (level.rope) bendNeedsRefresh = true
                return
            }
        }
        phase = DEAD; phaseT = 0; deadWho = p; cause = c
        if (p >= 0) emit(Ev.DIE, px[p] + Phys.PW / 2, py[p] + Phys.PH / 2, p)
        else emit(Ev.DIE, (px[0] + px[1]) / 2 + Phys.PW / 2, (py[0] + py[1]) / 2, -1)
    }

    private fun hazards() {
        for (p in 0..1) {
            if (phase != PLAY) return
            val x = px[p]; val y = py[p]
            val cy0 = y.toInt().coerceAtLeast(0); val cy1 = (y + Phys.PH + 0.05f).toInt().coerceAtMost(level.rows - 1)
            val cx0 = x.toInt().coerceAtLeast(0); val cx1 = (x + Phys.PW).toInt().coerceAtMost(level.cols - 1)
            for (cy in cy0..cy1) for (cx in cx0..cx1) {
                val t = level.tiles[cy * level.cols + cx]
                val fx = cx.toFloat(); val fy = cy.toFloat()
                when (t) {
                    T.PLASMA, T.GOO, T.VOID -> {
                        val ov = min(x + Phys.PW, fx + 1f) - max(x, fx)
                        if (ov > 0.22f && y + Phys.PH >= fy + Phys.POOL_TOP - 0.02f && y < fy + 1f) {
                            val safe = (t == T.PLASMA && p == ION) || (t == T.GOO && p == SPORE)
                            if (!safe) kill(p, if (t == T.VOID) Cause.VOID else Cause.POOL)
                        }
                    }
                    T.SPIKE -> if (overlap(x + 0.05f, y, Phys.PW - 0.1f, Phys.PH, fx + 0.12f, fy + 0.6f, 0.76f, 0.4f)) kill(p, Cause.SPIKE)
                    T.CEIL_SPIKE -> if (overlap(x + 0.05f, y, Phys.PW - 0.1f, Phys.PH, fx + 0.12f, fy, 0.76f, 0.4f)) kill(p, Cause.SPIKE)
                    T.HSPIKE -> if (diff != Diff.NORMAL && overlap(x + 0.05f, y, Phys.PW - 0.1f, Phys.PH, fx + 0.12f, fy + 0.6f, 0.76f, 0.4f)) kill(p, Cause.SPIKE)
                }
            }
            if (py[p] > level.rows + 1) kill(p, Cause.VOID)
            if (dronesActive) for (i in level.drones.indices) if (sphereHits(p, droneX(i), droneY(i), dnZ[i], DRONE_R)) kill(p, Cause.DRONE)
        }
        if (phase == PLAY && timeLimitTicks > 0 && tick > timeLimitTicks) kill(-1, Cause.TIME)
        if (phase == PLAY) trapHazards()
        if (phase == PLAY && level.tether > 0f && !level.rope) {
            val dx = (px[0] - px[1]); val dy = (py[0] - py[1])
            val dz = if (depth) pz[0] - pz[1] else 0f
            if (dx * dx + dy * dy + dz * dz > level.tether * level.tether) kill(if (pin[0] != 0) 0 else 1, Cause.TETHER)
        }
    }

    // ------------------------------------------------------------ traps, stalactites, saws, pendulums

    /** Whether the shock plate in column [cx] is live now (a pulse travels along the plates). */
    fun shockOn(cx: Int, t: Int = tick): Boolean = ((t + cx * 9) % 150) < 55
    fun shockWarn(cx: Int, t: Int = tick): Boolean = ((t + cx * 9) % 150) >= 132
    /** Spike height of a trap 0..1. */
    fun trapOut(i: Int): Float { val t = trapT[i]; return when { t <= 18 -> 0f; t <= 24 -> (t - 18) / 6f; t <= 90 -> 1f; t <= 110 -> 1f - (t - 90) / 20f; else -> 0f } }

    fun sawX(i: Int, t: Float = tick.toFloat()): Float = level.saws[i].let { it.x + it.dx * railPos(it, t) }
    fun sawY(i: Int, t: Float = tick.toFloat()): Float = level.saws[i].let { it.y + it.dy * railPos(it, t) }
    private fun railPos(d: ObjDef, t: Float): Float {
        val len = sqrt(d.dx * d.dx + d.dy * d.dy)
        if (len <= 0f || d.speed <= 0f) return 0f
        val u = (t * d.speed * calm / 60f / len + d.phase) % 2f
        // ease at the rail ends like a real slider
        val s = if (u < 1f) u else 2f - u
        return s * s * (3f - 2f * s)
    }
    fun pendAngle(i: Int, t: Float = tick.toFloat()): Float = level.pendulums[i].let { it.time * sin((t * calm / 60f / it.speed + it.phase) * 6.2831855f) }

    /** On Normal every moving trap runs a little slower and every gun a little less often. */
    val calm = if (diff == Diff.NORMAL) 0.78f else 1f
    fun pendX(i: Int, t: Float = tick.toFloat()): Float = level.pendulums[i].let { it.x + sin(pendAngle(i, t)) * it.range }
    fun pendY(i: Int, t: Float = tick.toFloat()): Float = level.pendulums[i].let { it.y + cos(pendAngle(i, t)) * it.range }

    private fun circleHits(p: Int, cx: Float, cy: Float, r: Float): Boolean {
        val x = px[p]; val y = py[p]
        val nx = cx.coerceIn(x + 0.06f, x + Phys.PW - 0.06f); val ny = cy.coerceIn(y + 0.06f, y + Phys.PH - 0.02f)
        return (cx - nx) * (cx - nx) + (cy - ny) * (cy - ny) < r * r
    }

    /** [circleHits] for a ball at [cz] across the band (3D); in 2D the band is a single line and z is ignored. */
    private fun sphereHits(p: Int, cx: Float, cy: Float, cz: Float, r: Float): Boolean {
        if (!depth) return circleHits(p, cx, cy, r)
        val dz = abs(pz[p] - cz) - BODY_Z
        if (dz <= 0f) return circleHits(p, cx, cy, r)
        if (dz >= r) return false
        return circleHits(p, cx, cy, sqrt(r * r - dz * dz))
    }

    /** 3D: every drone slides across the band after the nearest hero, slower than a hero can run. */
    private fun updateDrones() {
        if (!depth || !dronesActive) return
        val sp = Diff.droneHunt(diff) / 60f
        for (i in level.drones.indices) {
            val cx = droneX(i); val cy = droneY(i)
            var best = -1; var bd = HUNT_R * HUNT_R
            for (p in 0..1) {
                if (!playerAlive(p)) continue
                val dx = px[p] + Phys.PW / 2 - cx; val dy = py[p] + Phys.PH / 2 - cy; val dz = pz[p] - dnZ[i]
                val d2 = dx * dx + dy * dy + dz * dz
                if (d2 < bd) { bd = d2; best = p }
            }
            // nobody near: back to the middle of its beat, unhurried
            val tz = if (best >= 0) pz[best] else 0f
            val k = if (best >= 0) sp else sp * 0.4f
            dnZ[i] += (tz - dnZ[i]).coerceIn(-k, k)
        }
    }

    /** 3D: a mine is a row of them across the band with one gap to slip through; the gap's middle (the same on every device). */
    fun mineGapZ(i: Int): Float = level.mines[i].let { Band.mineGap(it.x, it.y) }
    /** 3D: where the mines of row [i] lie across the band (written to [out]); returns the count. */
    fun mineZs(i: Int, out: FloatArray): Int {
        val g = mineGapZ(i); var n = 0
        for (s in 0..1) {
            val dir = if (s == 0) -1f else 1f
            var d = MINE_GAP
            while (n < out.size) { val z = g + dir * d; if (abs(z) > Band.HALF - 0.35f) break; out[n++] = z; d += MINE_STEP }
        }
        return n
    }
    /** Whether a hero at [z] steps on row [i] (anywhere but the gap; in 2D always). */
    private fun onMineRow(i: Int, z: Float): Boolean = !depth || abs(z - mineGapZ(i)) > MINE_GAP - MINE_TRIG
    /** 3D: the hatch of a launcher a rocket leaves from, nearest to [z]. */
    fun hatchZ(z: Float): Float = (kotlin.math.round(z / HATCH) * HATCH).coerceIn(-2f * HATCH, 2f * HATCH)

    private fun updateTraps() {
        // floor grates: triggered by anyone stepping in, then spikes shoot up
        level.traps.forEachIndexed { i, cell ->
            val cx = cell % level.cols; val cy = cell / level.cols
            if (trapT[i] > 0) { trapT[i]++; if (trapT[i] == 19) emit(Ev.TRAP, cx + 0.5f, cy + 0.8f); if (trapT[i] > 130) trapT[i] = 0 }
            else for (p in 0..1) if (playerAlive(p) && overlap(px[p], py[p], Phys.PW, Phys.PH, cx + 0.1f, cy + 0.5f, 0.8f, 0.5f)) { trapT[i] = 1; break }
        }
        // stalactites
        level.fallers.forEachIndexed { i, f ->
            val st = fallState[i]
            when {
                st == 0 -> for (p in 0..1) {
                    if (!playerAlive(p)) continue
                    val dx = abs(px[p] + Phys.PW / 2 - (f.x + 0.5f))
                    if (dx < 0.9f && py[p] > f.y && py[p] - f.y < 17f) { fallState[i] = 1; emit(Ev.CRACK, f.x + 0.5f, f.y + 0.3f); break }
                }
                st > 0 -> { fallState[i]++; if (fallState[i] > 16) { fallState[i] = -1; fallV[i] = 0f } }
                st == -1 -> {
                    fallV[i] = min(Phys.MAX_FALL * 1.2f, fallV[i] + Phys.GRAV * Phys.DT)
                    fallY[i] += fallV[i] * Phys.DT
                    val tx = (f.x + 0.5f).toInt(); val ty = (fallY[i] + 0.95f).toInt()
                    val t = level.tile(tx, ty)
                    val hit = t == T.SOLID || t == T.ICE || t == T.CONV_L || t == T.CONV_R || t == T.ONEWAY || t == T.CRUMBLE || T.isPool(t) || ty >= level.rows
                    if (hit) { fallState[i] = -2 - 240; emit(Ev.SHATTER, f.x + 0.5f, fallY[i] + 0.9f) }
                }
                else -> { fallState[i]++; if (fallState[i] >= -1) { fallState[i] = 0; fallY[i] = f.y } }
            }
        }
    }

    private fun trapHazards() {
        for (p in 0..1) {
            if (phase != PLAY || !playerAlive(p)) continue
            level.traps.forEachIndexed { i, cell ->
                if (trapOut(i) > 0.4f && overlap(px[p] + 0.05f, py[p], Phys.PW - 0.1f, Phys.PH, cell % level.cols + 0.1f, cell / level.cols + 1f - 0.75f * trapOut(i), 0.8f, 0.75f)) kill(p, Cause.SPIKE)
            }
            // shock plates: live feet are fatal
            val cy = (py[p] + Phys.PH - 0.05f).toInt()
            for (cx in px[p].toInt()..(px[p] + Phys.PW).toInt()) {
                if (level.tile(cx, cy) == T.SHOCK && shockOn(cx)) {
                    val ov = min(px[p] + Phys.PW, cx + 1f) - max(px[p], cx.toFloat())
                    if (ov > 0.2f) kill(p, Cause.LASER)
                }
            }
            level.fallers.forEachIndexed { i, f ->
                if (fallState[i] == -1 && overlap(px[p] + 0.05f, py[p], Phys.PW - 0.1f, Phys.PH, f.x + 0.25f, fallY[i], 0.5f, 0.9f)) kill(p, Cause.SPIKE)
            }
            for (i in level.saws.indices) if (circleHits(p, sawX(i), sawY(i), 0.42f)) kill(p, Cause.DRONE)
            for (i in level.pendulums.indices) if (circleHits(p, pendX(i), pendY(i), 0.36f)) kill(p, Cause.DRONE)
            gunHazards(p)
        }
    }

    // ------------------------------------------------------------ guns and rotating hazards
    /** Rock that stops bullets and beams (doors, crumbles and illusions do not). */
    fun bulletStop(x: Float, y: Float): Boolean {
        val t = level.tile(floor(x).toInt(), floor(y).toInt())
        return t == T.SOLID || t == T.ICE || t == T.CONV_L || t == T.CONV_R || t == T.LOCK || t == T.SPRING
    }

    /** How far a ray flies from (x, y) along (ax, ay) before it meets rock. */
    fun rayLen(x: Float, y: Float, ax: Float, ay: Float, max: Float): Float {
        var d = 0f
        while (d < max) { if (bulletStop(x + ax * d, y + ay * d)) return d; d += 0.05f }
        return max
    }

    private fun clearShot(x0: Float, y0: Float, x1: Float, y1: Float): Boolean {
        val dx = x1 - x0; val dy = y1 - y0
        val n = (sqrt(dx * dx + dy * dy) / 0.1f).toInt() + 1
        for (k in 1 until n) { val t = k / n.toFloat(); if (bulletStop(x0 + dx * t, y0 + dy * t)) return false }
        return true
    }

    // Straight and spread guns are stateless: every bolt is a function of the tick,
    // so they replay exactly after a checkpoint and cost nothing to sync.
    val stX: FloatArray; val stY: FloatArray; val stAx: FloatArray; val stAy: FloatArray; val stRange: FloatArray
    val stPer: IntArray; val stPh: IntArray; val stSpd: FloatArray; val stGun: IntArray
    init {
        val l = ArrayList<FloatArray>()
        level.turrets.forEachIndexed { gi, o ->
            val n = if (o.type == O.SPREAD) o.need.coerceAtLeast(1) else 1
            val base = dirAngle(o.dir)
            val per = (o.time * 60f / calm).toInt().coerceAtLeast(10)
            for (k in 0 until n) {
                val a = if (n == 1) base else base - o.range / 2 + o.range * k / (n - 1)
                val ax = cos(a); val ay = sin(a)
                // the muzzle sits just outside the gun's rock cell, whatever the angle
                val off = 0.5f / max(abs(ax), abs(ay)) + 0.06f
                val mx = o.x + 0.5f + ax * off; val my = o.y + 0.5f + ay * off
                l += floatArrayOf(mx, my, ax, ay, rayLen(mx, my, ax, ay, 60f), per.toFloat(), (o.phase * per).toInt().toFloat(), o.speed * (0.5f + 0.5f * calm) / 60f, gi.toFloat())
            }
        }
        stX = FloatArray(l.size) { l[it][0] }; stY = FloatArray(l.size) { l[it][1] }
        stAx = FloatArray(l.size) { l[it][2] }; stAy = FloatArray(l.size) { l[it][3] }; stRange = FloatArray(l.size) { l[it][4] }
        stPer = IntArray(l.size) { l[it][5].toInt() }; stPh = IntArray(l.size) { l[it][6].toInt() }
        stSpd = FloatArray(l.size) { l[it][7] }; stGun = IntArray(l.size) { l[it][8].toInt() }
    }

    /** Distances from the muzzle of every bolt of stream [s] in flight at time [t] (ticks). Returns the count written to [out]. */
    fun bolts(s: Int, t: Float, out: FloatArray): Int {
        val per = stPer[s]; val tt = t + stPh[s]
        val n = floor(tt / per)
        var j = 0; var c = 0
        while (c < out.size) {
            val d = (tt - (n - j) * per) * stSpd[s]
            if (d > stRange[s]) break
            out[c++] = d; j++
        }
        return c
    }
    /** 0..1: how charged gun stream [s] is (1 = about to fire), for the muzzle glow. */
    fun charge(s: Int, t: Float): Float { val per = stPer[s]; val ph = ((t + stPh[s]) % per) / per; return ((ph - 0.6f) / 0.4f).coerceIn(0f, 1f) }

    /** Angle of a rotating hazard at time [t] (ticks). */
    fun spinAngle(o: ObjDef, t: Float = tick.toFloat()): Float = o.phase * 6.2831855f + o.dx * calm * t / 60f
    /** Length of a sweeping laser beam. */
    fun beamLen(o: ObjDef, a: Float): Float = 0.45f + rayLen(o.x + cos(a) * 0.45f, o.y + sin(a) * 0.45f, cos(a), sin(a), 40f)

    private fun nearestPlayer(x: Float, y: Float, range: Float, sight: Boolean): Int {
        var best = -1; var bd = range * range
        for (p in 0..1) {
            if (!playerAlive(p) || inSafeZone(p)) continue
            val dx = px[p] + Phys.PW / 2 - x; val dy = py[p] + Phys.PH / 2 - y
            val d2 = dx * dx + dy * dy
            if (d2 < bd && (!sight || clearShot(x, y, x + dx, y + dy))) { bd = d2; best = p }
        }
        return best
    }
    /** Guns do not aim at anyone standing by a checkpoint flag. */
    fun inSafeZone(p: Int): Boolean {
        val cx = px[p] + Phys.PW / 2; val feet = py[p] + Phys.PH
        for (c in level.checkpoints) if (abs(cx - (c.x + 0.5f)) < SAFE_R && abs(feet - (c.y + 1f)) < 0.7f) return true
        // the exits are a calm too: once you are at the door nothing may take it from you
        for (e in level.exits) if (abs(cx - (e.x + 0.5f)) < SAFE_R && abs(feet - (e.y + 2f)) < 0.8f) return true
        return false
    }
    private fun wrapAngle(a: Float): Float { var v = a; while (v > 3.1415927f) v -= 6.2831855f; while (v < -3.1415927f) v += 6.2831855f; return v }

    private fun updateGuns() {
        // straight guns: just the sound of each shot
        for (s in stX.indices) if ((tick + stPh[s]) % stPer[s] == 0 && (s == 0 || stGun[s - 1] != stGun[s])) {
            val o = level.turrets[stGun[s]]
            emit(Ev.SHOOT, o.x + 0.5f, o.y + 0.5f, if (o.type == O.SPREAD) 1 else 0)
        }
        // aimed guns turn after the nearest visible player and fire once lined up
        level.sentries.forEachIndexed { i, o ->
            val cx = o.x + 0.5f; val cy = o.y + 0.5f
            val per = (o.time * 60f / calm).toInt()
            sentT[i] = min(sentT[i] + 1, 30000)
            val p = nearestPlayer(cx, cy, 20f, true)
            sentSee[i] = p >= 0
            if (p >= 0) {
                val ta = atan2(py[p] + Phys.PH / 2 - cy, px[p] + Phys.PW / 2 - cx)
                val diff = wrapAngle(ta - sentA[i]); val stp = 2.2f * calm / 60f
                sentA[i] = wrapAngle(sentA[i] + diff.coerceIn(-stp, stp))
                // 3D: the gun rides its rail across the band after the target and holds fire until lined up
                var lined = true
                if (depth) {
                    val zr = RAIL_V * calm / 60f
                    sentZ[i] += (pz[p] - sentZ[i]).coerceIn(-zr, zr)
                    lined = abs(pz[p] - sentZ[i]) < 0.4f
                }
                if (sentT[i] >= per && abs(diff) < 0.1f && lined) {
                    for (k in i * SB until i * SB + SB) if (sbLife[k] <= 0) {
                        val ax = cos(sentA[i]); val ay = sin(sentA[i])
                        sbX[k] = cx + ax * 0.6f; sbY[k] = cy + ay * 0.6f; sbVX[k] = ax * o.speed * (0.5f + 0.5f * calm) / 60f; sbVY[k] = ay * o.speed * (0.5f + 0.5f * calm) / 60f; sbLife[k] = 240
                        sbZ[k] = sentZ[i]
                        sentT[i] = 0
                        emit(Ev.SHOOT, sbX[k], sbY[k], 2, if (depth) sbZ[k] else Float.NaN)
                        break
                    }
                }
            }
        }
        for (k in sbLife.indices) {
            if (sbLife[k] <= 0) continue
            sbX[k] += sbVX[k]; sbY[k] += sbVY[k]; sbLife[k]--
            if (bulletStop(sbX[k], sbY[k])) { sbLife[k] = 0; emit(Ev.HIT, sbX[k] - sbVX[k], sbY[k] - sbVY[k], -1, if (depth) sbZ[k] else Float.NaN) }
        }
        // homing rockets: slow, stubborn, and they turn wide — lead them into the rock
        level.rockets.forEachIndexed { i, o ->
            val spd = o.speed * (0.5f + 0.5f * calm) / 60f
            if (rkLife[i] > 0) {
                rkLife[i]--
                val p = nearestPlayer(rkX[i], rkY[i], 60f, false)
                if (p >= 0) {
                    val ta = atan2(py[p] + Phys.PH / 2 - rkY[i], px[p] + Phys.PW / 2 - rkX[i])
                    val stp = 1.7f * calm / 60f
                    rkA[i] = wrapAngle(rkA[i] + wrapAngle(ta - rkA[i]).coerceIn(-stp, stp))
                    // 3D: it steers across the band too, but a quick side-step at the last moment beats it
                    if (depth) { val zr = ROCKET_ZV * calm / 60f; rkZ[i] += (pz[p] - rkZ[i]).coerceIn(-zr, zr) }
                }
                rkX[i] += cos(rkA[i]) * spd; rkY[i] += sin(rkA[i]) * spd
                var boom = rkLife[i] == 0 || bulletStop(rkX[i], rkY[i])
                for (q in 0..1) if (playerAlive(q) && sphereHits(q, rkX[i], rkY[i], rkZ[i], 0.3f)) boom = true
                if (boom) {
                    emit(Ev.BOOM, rkX[i], rkY[i], -1, if (depth) rkZ[i] else Float.NaN)
                    for (q in 0..1) if (playerAlive(q) && sphereHits(q, rkX[i], rkY[i], rkZ[i], 1.05f)) kill(q, Cause.BLAST)
                    rkLife[i] = 0; rkCool[i] = (o.time * 60f / calm).toInt()
                }
            } else if (rkCool[i] > 0) rkCool[i]--
            else {
                val cx = o.x + 0.5f; val cy = o.y + 0.5f
                val tp = nearestPlayer(cx, cy, 17f, true)
                if (tp >= 0) {
                    val a = dirAngle(o.dir)
                    rkA[i] = a; rkX[i] = cx + cos(a) * 0.6f; rkY[i] = cy + sin(a) * 0.6f; rkLife[i] = 6 * 60
                    // 3D: out of the hatch nearest the target
                    rkZ[i] = if (depth) hatchZ(pz[tp]) else 0f
                    emit(Ev.LAUNCH, cx, cy, -1, if (depth) rkZ[i] else Float.NaN)
                }
            }
        }
    }

    private val boltBuf = FloatArray(64)

    private fun gunHazards(p: Int) {
        if (phase != PLAY || !playerAlive(p)) return
        val x0 = px[p] - 1f; val x1 = px[p] + Phys.PW + 1f; val y0 = py[p] - 1f; val y1 = py[p] + Phys.PH + 1f
        for (s in stX.indices) {
            // quick reject: the stream's segment misses the player's box
            val ex = stX[s] + stAx[s] * stRange[s]; val ey = stY[s] + stAy[s] * stRange[s]
            if (max(stX[s], ex) < x0 || min(stX[s], ex) > x1 || max(stY[s], ey) < y0 || min(stY[s], ey) > y1) continue
            val n = bolts(s, tick.toFloat(), boltBuf)
            for (k in 0 until n) if (circleHits(p, stX[s] + stAx[s] * boltBuf[k], stY[s] + stAy[s] * boltBuf[k], 0.16f)) { kill(p, Cause.SHOT); return }
        }
        for (k in sbLife.indices) if (sbLife[k] > 0 && sphereHits(p, sbX[k], sbY[k], sbZ[k], 0.15f)) { sbLife[k] = 0; kill(p, Cause.SHOT); return }
        for (o in level.firebars) {
            if (abs(o.x - px[p]) > o.range + 2f || abs(o.y - py[p]) > o.range + 2f) continue
            val a0 = spinAngle(o)
            for (arm in 0 until o.need) {
                val a = a0 + arm * 6.2831855f / o.need; val ax = cos(a); val ay = sin(a)
                var r = 0.5f
                while (r <= o.range + 0.01f) { if (circleHits(p, o.x + ax * r, o.y + ay * r, 0.21f)) { kill(p, Cause.FIRE); return }; r += 0.5f }
            }
        }
        for (o in level.spinLasers) {
            val a0 = spinAngle(o)
            for (b in 0 until o.need) {
                val a = a0 + b * 6.2831855f / o.need; val ax = cos(a); val ay = sin(a)
                val len = beamLen(o, a)
                var d = 0.4f
                while (d < len) {
                    val bx = o.x + ax * d; val by = o.y + ay * d
                    if (bx > px[p] + 0.1f && bx < px[p] + Phys.PW - 0.1f && by > py[p] + 0.08f && by < py[p] + Phys.PH) { kill(p, Cause.LASER); return }
                    d += 0.12f
                }
            }
        }
        for (o in level.sawArms) {
            val a0 = spinAngle(o)
            for (arm in 0 until o.need) {
                val a = a0 + arm * 6.2831855f / o.need
                if (circleHits(p, o.x + cos(a) * o.range, o.y + sin(a) * o.range, 0.46f)) { kill(p, Cause.BLADE); return }
            }
        }
    }

    fun inExit(p: Int): Boolean {
        val e = level.exits[p]
        val cx = px[p] + Phys.PW / 2
        return abs(cx - (e.x + 0.5f)) < 0.42f && py[p] + Phys.PH > e.y + 1f && py[p] + Phys.PH <= e.y + 2.05f && pground[p] != 0 &&
            (!depth || abs(pz[p]) < Band.EXIT)
    }

    private fun checkExit() {
        if (phase != PLAY) return
        if (inExit(0) && inExit(1)) {
            exitT++
            if (exitT >= 20 && authority) {
                phase = WIN; phaseT = 0
                emit(Ev.WIN, (px[0] + px[1]) / 2, (py[0] + py[1]) / 2)
            }
        } else exitT = 0
    }

    fun tetherTension(): Float {
        if (level.tether <= 0f) return 0f
        val cx = chainCorner[0]; val cy = chainCorner[1]
        val pathSquared = if (cx.isFinite()) {
            val ax = px[0] + Phys.PW / 2 - cx; val ay = py[0] + Phys.PH / 2 - cy
            val bx = px[1] + Phys.PW / 2 - cx; val by = py[1] + Phys.PH / 2 - cy
            val path = sqrt(ax * ax + ay * ay) + sqrt(bx * bx + by * by)
            path * path
        } else {
            val dx = px[0] - px[1]; val dy = py[0] - py[1]
            dx * dx + dy * dy
        }
        val dz = if (depth) pz[0] - pz[1] else 0f
        return (sqrt(pathSquared + dz * dz) / chainLen).coerceIn(0f, 1f)
    }

    fun gemCount(): Int = java.lang.Long.bitCount(gems)

    companion object {
        const val PLAY = 0
        const val DEAD = 1
        const val WIN = 2
        const val TILE_REF = 100000
        private const val FLOOR_PROBE = 0.02f
        /** Bullets in flight per aimed gun. */
        const val SB = 3
        /** How long a raised shield lasts. */
        const val SHIELD_TICKS = 4 * 60
        /** Half-width of the calm around a checkpoint flag. */
        const val SAFE_R = 1.3f
        const val DRONE_R = 0.36f
        /** 3D: across-the-band half-depth of a hero's body, for what flies or hovers at a given z. */
        const val BODY_Z = 0.26f
        /** 3D: how far a drone looks for someone to hunt. */
        const val HUNT_R = 9f
        /** 3D: an aimed gun's speed along its rail and a rocket's speed across the band (tiles/s). */
        const val RAIL_V = 3.2f
        const val ROCKET_ZV = 2.2f
        /** 3D: a launcher's hatches across the band. */
        const val HATCH = 1.6f
        /** 3D mine rows: from the gap's middle to the first mine, between mines, and how near (in z) sets one off. */
        const val MINE_GAP = 1f
        const val MINE_STEP = 0.75f
        const val MINE_TRIG = 0.55f
    }
}
