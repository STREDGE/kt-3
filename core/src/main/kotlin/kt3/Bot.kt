package kt3

import kotlin.math.abs
import kotlin.math.sqrt
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/**
 * The partner in a solo game: it plays the hero the player does not.
 *
 * It sees the level as a grid of places to stand and finds its way over it — walking, jumping
 * up to two rows or across four, dropping through boards, bouncing on springs, riding fans,
 * platforms and teleports. It follows the player, goes wherever the player taps, holds plates and
 * buttons, flips levers, fetches keys, helps push heavy crates and heads for its own exit when
 * the player stands at theirs.
 *
 * The world is deterministic, so before every jump — and before every dash past a moving trap —
 * it plays the next second forward on a scratch copy of the world and only goes when it lands
 * alive: it waits out the saw and never jumps short.
 */
class Bot(val level: Level) {
    companion object {
        const val FOLLOW = 0
        const val STAY = 1
        const val GOTO = 2

        internal const val E_WALK = 0
        internal const val E_DROP = 1
        internal const val E_JUMP = 2

        private const val PH_WALK = 0
        private const val PH_DROP = 1
        private const val PH_TAKEOFF = 2
        private const val PH_AIR = 3
        private const val PH_HOLD = 4
        /** Run at full tilt and leap on passing [Step.jumpAt] (dashes over crumbling rock). */
        private const val PH_RUN = 5
        /** Walk back to [Step.backX] for a run-up, then [PH_RUN] for the leap. */
        private const val PH_BACK = 6
        /** Run-ups tried for a long leap: how far back (tiles), how far short of the edge to leap, how long to hold the button. */
        private val RUNUP_D = floatArrayOf(1.3f, 2.6f, 3.8f)
        private val RUNUP_O = floatArrayOf(0.08f, 0.4f)
        private val RUNUP_H = intArrayOf(30, 14)
        private val DASH_O = floatArrayOf(0.3f, 0.05f, 0.6f, 0.9f, 1.25f)
        private val DASH_HOLD = intArrayOf(30, 14)

        private const val JOB_NONE = 0
        private const val JOB_PLATE = 1
        private const val JOB_BUTTON = 2
        private const val JOB_LEVER = 3
        private const val JOB_KEY = 4
        private const val JOB_LOCK = 5
        private const val JOB_EXIT = 6
        private const val JOB_GEM = 7
        private const val JOB_SPOT = 8
        private const val JOB_RIDE = 9

        private const val MAXP = 1024
        private const val INF = Int.MAX_VALUE / 2
    }

    /** The hero the partner drives. */
    var hero = SPORE
        set(v) { if (field != v) { field = v; nav = null; dropPlan() } }
    var mode = FOLLOW
        private set
    /** What the partner says over its head, and for how many more seconds. */
    var say = ""
        private set
    var sayT = 0f
        private set
    /** Simulated steps spent thinking (a budget check for tests). */
    var thinkSteps = 0L
        private set
    internal fun dbgState(): String = "m$mode ph${st.phase} k${st.kind} i$pathI/$pathN run=${st.runEnd} br=${st.brake} aim=${st.aim} ev=$evade dodge=${dodgeUntil - t} back=${backUntil - t} try=$tryT"
    /** Prints what it plans and tries (tests). */
    internal var debug = false
    private fun dbg(m: () -> String) { if (debug) println("BOTDBG t=$t " + m()) }

    private var nav: BotNav? = null
    private var navSim: Sim? = null
    private var scratch: Sim? = null
    private var me = ION
    private var t = 0
    private var humanIn = 0

    // the job: where to go and what to do there
    private var job = JOB_NONE
    private var jobIdx = -1
    private var goal = -1
    private val wp = IntArray(2); private var wpN = 0; private var wpI = 0
    private var holdX = Float.NaN
    private var holdZ = Float.NaN
    /** Staying on this moving platform (riding it), -1: none. */
    private var rideI = -1
    private var jobZ = Float.NaN
    private var resting = false
    private var restX = 0f
    private var side = 1f
    private var humanCellLast = -1
    private var exitCall = false
    private var hopT = 0

    // the path
    private val path = IntArray(MAXP); private val pKind = IntArray(MAXP); private val pUp = IntArray(MAXP); private val pAim = IntArray(MAXP)
    /** The path cell stood on a moving platform when planned. */
    private val pPlat = BooleanArray(MAXP)
    private var pathN = 0; private var pathI = 0; private var planGoal = -2; private var planT = -999; private var planFound = false
    private var pathIndex = IntArray(0)
    private var progressT = 0; private var lastCell = -1; private var wasMoving = false
    private var backoffs = 0; private var stuckSaid = -999; private var backUntil = 0
    private val bans = IntArray(48)

    // Dijkstra
    private var dist = IntArray(0); private var par = IntArray(0); private var parK = IntArray(0); private var parU = IntArray(0); private var parA = IntArray(0)
    private var heap = IntArray(8192); private var heapN = 0
    private var shift = 12
    private val edges = BotNav.Edges()

    /** The move being made, a scratch copy for trial runs, and the copy a trial started from. */
    private val st = Step(); private val tr = Step(); private val tr0 = Step(); private val hs = Step()
    private var snap: ByteArray? = null; private var snapT = -1
    private var tryT = 0
    private var varT = 0
    /** A dash over crumbling rock in progress: moves up to path index [dashEnd] run through, leaping [dashO] short of each edge. */
    private var dashEnd = -1; private var dashO = 0.3f; private var dashHold = 30; private var dashK = -1
    private var dashTryT = -999; private var dashFails = 0; private var dashCombo = 0
    private var chainReach = -1
    /** A run-up for a long leap that a trial run landed: started at this tick (-1: none); played out as tried, untouched. */
    private var runUpT = -1
    /** The tick [move] last ran. */
    private var moveT = -9
    /** Trial leaps for this move from the takeoff spot that failed, and how many of them because of a trap. */
    private var leapFails = 0; private var leapDeaths = 0
    /** Ticks the last trial run lived through, and whether it died on something that never moves (spikes, pools, the void). */
    private var lived = 0
    private var staticDeath = false
    // a decision about moving traps, kept for a few ticks: 0 go on, 1 wait here, 2 step to [evadeX]
    private var evade = 0; private var evadeX = 0f; private var evadeT = -99; private var evadeHold = 0f
    private var dodgeX = 0f; private var dodgeUntil = 0; private var dodgeT = -99

    /** Execution state of one move; copied onto the scratch world for a trial run. */
    private class Step {
        var phase = PH_HOLD
        var kind = E_WALK
        var to = -1; var aim = -1; var up = 0
        var runEnd = 0f; var brake = true
        var hold = 0; var holdMax = 30; var steerDelay = 0
        var holdX = 0f
        var zt = 0f
        var jumpAt = 0f; var runDir = 0
        var backX = 0f
        /** In the air: fly at full speed till the body is past this x (what stands between takeoff and landing); NaN: nothing. */
        var clearX = Float.NaN
        fun copyFrom(o: Step) {
            phase = o.phase; kind = o.kind; to = o.to; aim = o.aim; up = o.up; runEnd = o.runEnd; brake = o.brake
            hold = o.hold; holdMax = o.holdMax; steerDelay = o.steerDelay; holdX = o.holdX; zt = o.zt
            jumpAt = o.jumpAt; runDir = o.runDir; backX = o.backX; clearX = o.clearX
        }
    }

    // ================================================================== commands

    /** Follow the player. */
    fun follow() {
        mode = FOLLOW; job = JOB_NONE; goal = -1; exitCall = false; wpN = 0; rideI = -1; dropPlan()
        talk("Иду за тобой")
    }

    /** Stay where it stands. */
    fun stay(s: Sim) {
        mode = STAY; job = JOB_NONE; goal = -1; wpN = 0; dropPlan()
        rideI = level.platforms.indices.firstOrNull { s.pground[hero] == 1000 + it } ?: -1
        holdX = s.px[hero] + Phys.PW / 2; holdZ = s.pz[hero]
        talk("Жду здесь")
    }

    /** The player switched heroes: the one they left waits where it is. */
    fun takeOver(s: Sim, newHero: Int) {
        hero = newHero
        mode = STAY; job = JOB_NONE; goal = -1; wpN = 0; dropPlan()
        rideI = level.platforms.indices.firstOrNull { s.pground[hero] == 1000 + it } ?: -1
        holdX = s.px[hero] + Phys.PW / 2; holdZ = s.pz[hero]
        say = ""; sayT = 0f
    }

    /** A fresh start of the level. */
    fun reset() {
        mode = FOLLOW; job = JOB_NONE; goal = -1; wpN = 0; exitCall = false; rideI = -1; dropPlan(); say = ""; sayT = 0f
        java.util.Arrays.fill(bans, 0)
    }

    /**
     * The player tapped the world at ([wx], [wy]) (and [wz] across the band in 3D): go there, and
     * do what the thing there is for — stand on a plate or button, flip a lever, fetch a key or a
     * crystal, open a lock, wait at the exit. Returns the cell it heads for, or -1.
     */
    fun command(s: Sim, wx: Float, wy: Float, wz: Float = 0f): Int {
        if (!wx.isFinite() || !wy.isFinite() || (s.depth && !wz.isFinite())) return -1
        val n = navOf(s)
        n.refresh(s)
        val l = level
        val e = l.exits[hero]
        val lockCell = if (s.pkey[hero] >= 0) lockNear(s, n, wx, wy) else -1
        var kind = JOB_SPOT
        var index = -1
        var best = Float.POSITIVE_INFINITY
        // Distance to the footprint lets a tap on the end of a wide plate beat a nearby item.
        // Equal distances keep the previous object priority and map order.
        fun consider(type: Int, i: Int, o: ObjDef, r: Float) {
            val x = if (type == JOB_RIDE) s.platX(i) else o.x
            val y = if (type == JOB_RIDE) s.platY(i) else o.y
            val dx = max(0f, abs(wx - x - o.w / 2) - o.w / 2)
            val dy = max(0f, abs(wy - y - o.h / 2) - o.h / 2)
            if (dx >= r || dy >= (if (type != JOB_RIDE) r else if (wy < y) 1.8f else 0.3f)) return
            val d = dx * dx + dy * dy
            if (d < best) { best = d; kind = type; index = i }
        }
        when {
            abs(e.x + 0.5f - wx) < 1.3f && wy > e.y - 0.8f && wy < e.y + 2.8f -> kind = JOB_EXIT
            lockCell >= 0 -> kind = JOB_LOCK
            else -> {
                if (s.pkey[hero] < 0) for (i in l.keys.indices) if (s.keyState[i] == -1) consider(JOB_KEY, i, l.keys[i], 0.9f)
                for (i in l.gems.indices) if (l.gems[i].element == hero && (s.gems shr i) and 1L == 0L) consider(JOB_GEM, i, l.gems[i], 0.8f)
                for (i in l.levers.indices) consider(JOB_LEVER, i, l.levers[i], 0.9f)
                for (i in l.buttons.indices) consider(JOB_BUTTON, i, l.buttons[i], 0.9f)
                for (i in l.plates.indices) consider(JOB_PLATE, i, l.plates[i], 0.8f)
                for (i in l.platforms.indices) consider(JOB_RIDE, i, l.platforms[i], 0.6f)
            }
        }

        // Resolve both waypoints before changing the current job. An invalid tap leaves it intact.
        val cell: Int
        var end = -1
        var z = 0f
        val reply = when (kind) {
            JOB_EXIT -> { cell = n.idx(e.x.toInt(), e.y.toInt() + 1); "Иду к выходу" }
            JOB_LOCK -> { cell = lockCell; "Открою замок" }
            JOB_KEY -> { val k = l.keys[index]; cell = n.standNear(k.x.toInt(), k.y.toInt(), true); z = Band.keyZ(k.x, k.y); "Беру ключ" }
            JOB_GEM -> { val g = l.gems[index]; cell = n.standNear(g.x.toInt(), g.y.toInt(), true); z = Band.gemZ(g.x, g.y); "Беру кристалл" }
            JOB_LEVER -> {
                val o = l.levers[index]; val cx = o.x.toInt(); val cy = o.y.toInt()
                val dir = if (s.leverOn[index]) -1 else 1
                cell = if (n.stand(cx - dir, cy) && n.stand(cx + dir, cy)) n.idx(cx - dir, cy) else -1
                end = n.idx(cx + dir, cy)
                "Переключу рычаг"
            }
            JOB_BUTTON -> { val o = l.buttons[index]; cell = n.standNear(o.x.toInt(), o.y.toInt()); "Держу кнопку" }
            JOB_PLATE -> { val o = l.plates[index]; cell = n.standNear((o.x + o.w / 2).toInt(), o.y.toInt()); z = Float.NaN; "Встану на плиту" }
            JOB_RIDE -> { cell = platCell(s, n, index); "Запрыгну на платформу" }
            else -> {
                val tx = floor(wx).toInt(); val ty = floor(wy).toInt()
                // a teleport pad: nobody stays on one — go through it to where it leads
                val pad = intArrayOf(n.idx(tx, ty), n.idx(tx, ty + 1)).firstOrNull { it >= 0 && n.tele[it] >= 0 && !n.blocked[it] }
                cell = if (pad != null) n.tele[pad] else n.standNear(tx, ty)
                if (s.depth) z = wz.coerceIn(-Band.WALK + 0.2f, Band.WALK - 0.2f)
                if (pad != null) "Иду в портал" else "Иду!"
            }
        }
        if (cell < 0) { talk(if (kind == JOB_SPOT) "Туда не встать" else "Туда не дойти"); return -1 }
        job = kind; jobIdx = index; jobZ = z; rideI = -1
        wpI = 0; wpN = if (end >= 0) 2 else 0
        wp[0] = cell; wp[1] = end
        goal = if (end >= 0) end else cell
        talk(reply)
        mode = GOTO; exitCall = false; dropPlan()
        return cell
    }

    /** A free cell beside a closed lock near ([wx], [wy]) to touch it from. */
    private fun lockNear(s: Sim, n: BotNav, wx: Float, wy: Float): Int {
        val l = level
        var best = -1; var bd = 9f
        for (cy in (wy - 2).toInt()..(wy + 2).toInt()) for (cx in (wx - 2).toInt()..(wx + 2).toInt()) {
            if (l.tile(cx, cy) != T.LOCK) continue
            val c = cy * l.cols + cx
            if ((s.locksOpen shr l.lockGroup[c]) and 1L != 0L) continue
            for (q in 0 until 6) {
                val dx = intArrayOf(-1, 1, 0, 0, -1, 1)[q]; val dy = intArrayOf(0, 0, -1, 1, 1, 1)[q]
                if (!n.stand(cx + dx, cy + dy)) continue
                val d = abs(cx + 0.5f - wx) + abs(cy + 0.5f - wy)
                if (d < bd) { bd = d; best = n.idx(cx + dx, cy + dy) }
            }
        }
        return best
    }

    private fun talk(text: String) { say = text; sayT = 2.2f }

    // ================================================================== the tick

    /** The partner's input for this tick. [human] is what the player presses now. */
    fun input(s: Sim, human: Int): Int {
        me = 1 - hero
        if (sayT > 0f) sayT -= Phys.DT
        if (s.phase != Sim.PLAY || s.hold) { st.phase = PH_HOLD; pathN = 0; lastCell = -1; resting = false; return 0 }
        t++
        val n = navOf(s)
        if (t % 4 == 0) n.refresh(s)
        humanIn = human and (In.SHIELD or In.JUMP).inv()
        val p = hero
        val grounded = s.pground[p] != 0
        val c = if (grounded) cellOf(s, p, n) else -1
        if (c >= 0 && c != lastCell) { progressT = t; lastCell = c }
        checkJob(s)
        st.zt = lane(s)

        // the player stands on our head: be a good step
        if (s.pground[me] == 3000 + p && mode == FOLLOW) { wasMoving = false; return hold(s, n, s.px[p] + Phys.PW / 2) }
        // helping with a heavy crate the player pushes
        val push = pushDir(s)
        if (push != 0 && mode == FOLLOW && grounded && abs(s.py[p] - s.py[me]) < 0.25f) {
            val hx = s.px[me] + Phys.PW / 2; val bx = s.px[p] + Phys.PW / 2
            if (abs(hx - bx) < 2.5f && (bx - hx) * push < 0.3f) {
                st.phase = PH_WALK; st.runEnd = hx + push * 3f; st.brake = false; st.kind = E_WALK; st.aim = -1
                wasMoving = true
                return policy(s, st)
            }
        }

        val g = goalCell(s, n, c)
        if (g < 0) {
            // resting by the player, or staying put
            wasMoving = false
            val x = if (mode == STAY && !holdX.isNaN()) holdX else restX
            return still(s, n, c, x)
        }
        if (!wasMoving) { wasMoving = true; progressT = t }
        // a run-up that a trial run landed: carry it out exactly as tried
        if (!grounded) {
            if (runUpT >= 0 && (st.phase == PH_BACK || st.phase == PH_RUN) && t - runUpT < 200) { progressT = t; return policy(s, st) }
            runUpT = -1; return air(s, n)
        }
        if (runUpT >= 0) {
            if ((st.phase == PH_BACK || st.phase == PH_RUN) && t - runUpT < 200) { progressT = t; return policy(s, st) }
            runUpT = -1
        }

        // landed: where are we on the path?
        if (st.phase == PH_AIR || st.phase == PH_DROP) st.phase = PH_WALK
        val onPath = c < pathIndex.size && pathIndex[c] >= 0
        if (g != planGoal || pathN == 0 || !onPath || (t - planT > 45 && !nearTakeoff() && pathI >= dashEnd)) {
            if (g != planGoal) progressT = t
            plan(s, n, c, g)
        } else if (pathIndex[c] != pathI) { if (pathIndex[c] > pathI) { backoffs = 0; tryT = 0 }; pathI = pathIndex[c] }
        if (pathI >= pathN - 1) {
            // at the end of the path: the goal itself, or as near as we can get
            arrived(s, n, c, g)
            if (mode == GOTO && (job == JOB_KEY || job == JOB_GEM) && c == g) return hop(s, n)
            val x = if (mode == STAY && !holdX.isNaN()) holdX else n.cx(c) + 0.5f
            return still(s, n, c, x)
        }
        // stuck on one move for too long: ban it for a while and look for another way (waiting at
        // the edge of a jump for a gap in the traps is not being stuck: [jump] keeps its own count;
        // waiting for a trap to pass on the way gets longer)
        if (!(st.kind == E_JUMP && tryT > 0) && t - progressT > (if (evade != 0) 360 else 170)) {
            ban(path[pathI], path[pathI + 1], 420)
            progressT = t; planT = -999
            if (t - stuckSaid > 360) { stuckSaid = t; talk("Застрял — ищу другой путь") }
        }
        return move(s, n, c)
    }

    private fun nearTakeoff() = st.kind == E_JUMP && tryT > 0 && pathI < pathN - 1

    /** Standing still at [x0] — out of the way of anything that sweeps through. */
    private fun still(s: Sim, n: BotNav, c: Int, x0: Float): Int {
        var x = x0
        if (t < dodgeUntil) x = dodgeX
        else if (t - dodgeT >= (if (c >= 0 && (n.danger[c] || n.unrest[c])) 6 else 12)) {
            dodgeT = t
            hs.copyFrom(st); hs.phase = PH_HOLD; hs.holdX = x
            val holdT = survive(s, n, hs, 50)
            if (holdT < 50) {
                // standing here gets us killed: of stepping aside, hopping (over a sweeping beam or
                // blade) or staying, take what keeps us alive longest — and think again shortly
                var best = holdT; var act = 0; var bestX = x; var bestH = 30
                for (d in floatArrayOf(-1.6f, 1.6f, -3f, 3f, -5f, 5f)) {
                    hs.copyFrom(st); hs.phase = PH_WALK; hs.brake = true; hs.aim = -1; hs.runEnd = s.px[hero] + Phys.PW / 2 + d
                    val tt = survive(s, n, hs, 50)
                    if (tt > best) { best = tt; act = 1; bestX = hs.runEnd }
                    if (best >= 50) break
                }
                if (best < 50 && s.pground[hero] != 0 && !s.pprevJump[hero]) for (h in intArrayOf(30, 12)) {
                    hs.copyFrom(st); hs.phase = PH_TAKEOFF; hs.aim = -1; hs.holdMax = h; hs.steerDelay = 0
                    val tt = survive(s, n, hs, 50)
                    if (tt > best) { best = tt; act = 2; bestH = h }
                }
                dbg { "still: hold lives $holdT, best $best by ${when (act) { 1 -> "stepping to $bestX"; 2 -> "a hop"; else -> "staying" }}" }
                when (act) {
                    1 -> { dodgeX = bestX; dodgeUntil = t + (if (best >= 50) 50 else 10); x = dodgeX }
                    2 -> { st.phase = PH_TAKEOFF; st.aim = -1; st.holdMax = bestH; st.steerDelay = 0; dodgeT = t - 4; return policy(s, st) }
                    else -> { dodgeT = t - 4; return hold(s, n, x) or (if (best < 20) shieldIfDoomed(s) else 0) }
                }
                if (best < 50) dodgeT = t - 4
            }
        }
        return hold(s, n, x)
    }

    /** How many of the next [ticks] ticks we live through doing [step]. */
    private fun survive(s: Sim, n: BotNav, step: Step, ticks: Int): Int {
        trial(s, n, step, ticks, -1)
        return lived
    }

    /** At a key or crystal floating overhead: jump for it now and then. */
    private fun hop(s: Sim, n: BotNav): Int {
        hopT++
        if (hopT % 40 == 1 && s.pground[hero] != 0 && !s.pprevJump[hero]) {
            st.phase = PH_TAKEOFF; st.aim = -1; st.holdMax = 30; st.steerDelay = 0
            return policy(s, st)
        }
        if (s.pground[hero] == 0) return policy(s, st)
        return hold(s, n, s.px[hero] + Phys.PW / 2)
    }

    // ------------------------------------------------------------------ goals

    private fun goalCell(s: Sim, n: BotNav, c: Int): Int {
        // (the platform we are to hop on moves: aim for the part of it nearest to us now)
        if (mode == GOTO && job == JOB_RIDE) { val pc = platCell(s, n, jobIdx); if (pc >= 0) goal = pc }
        when (mode) {
            GOTO -> return if (wpN > 0) wp[wpI] else goal
            STAY -> return -1
        }
        // following: once the player is at their exit, we go to ours
        if (s.inExit(me)) exitCall = true
        else if (exitCall && abs(s.px[me] - s.px[hero]) > 4f) exitCall = false
        if (exitCall) { val e = level.exits[hero]; return n.idx(e.x.toInt(), e.y.toInt() + 1) }
        val hx = s.px[me] + Phys.PW / 2; val bx = s.px[hero] + Phys.PW / 2
        val hf = s.py[me] + Phys.PH; val bf = s.py[hero] + Phys.PH
        val near = abs(hx - bx) < (if (resting) 2.9f else 1.8f) && abs(hf - bf) < (if (resting) 1.3f else 0.55f)
        val okHere = c >= 0 && !n.danger[c] && !n.unrest[c]
        if (near && (okHere || (resting && c < 0)) && (s.pground[hero] != 0 || resting)) {
            if (!resting) { resting = true; restX = bx }
            return -1
        }
        resting = false
        // the player's place: where they stand, or the floor under them
        val hc = if (s.pground[me] != 0) cellOf(s, me, n) else n.land(n.col(hx), n.row(hf - 0.45f))
        if (hc >= 0) humanCellLast = hc
        return humanCellLast
    }

    /** Reached the end of the path: on to the next waypoint, or settle there (or say we cannot get closer). */
    private fun arrived(s: Sim, n: BotNav, c: Int, g: Int) {
        if (c != g) {
            if (!planFound && planGoal == g && mode != FOLLOW && t - stuckSaid > 300) {
                stuckSaid = t
                // the bond to the player is what holds us back: say so, they can come closer
                talk(when {
                    job == JOB_RIDE && platInReach(s, jobIdx) -> "Жду платформу"
                    job != JOB_RIDE && !beyondLeash(s, n, g) -> "Не могу туда дойти"
                    level.rope -> "Цепь не пускает — подойди ближе"
                    else -> "Связь не дотянется — подойди ближе"
                })
            }
            if (!planFound && planGoal == g && mode == FOLLOW && t - stuckSaid > 600) { stuckSaid = t; talk("Мне не пройти — помоги") }
            return
        }
        if (mode != GOTO) return
        if (wpN > 0 && wpI < wpN - 1) {
            // a lever: line up across the band first, then walk through it
            if (s.depth && abs(s.pz[hero] - 0f) > 0.3f) return
            wpI++; dropPlan(); return
        }
        when (job) {
            JOB_KEY, JOB_GEM, JOB_RIDE -> {} // done once picked up / aboard (checkJob)
            JOB_LEVER -> { mode = STAY; holdX = n.cx(c) + 0.5f; holdZ = 0f; job = JOB_NONE; talk("Готово") }
            else -> { mode = STAY; holdX = n.cx(c) + 0.5f; holdZ = if (jobZ.isNaN()) s.pz[hero] else jobZ }
        }
    }

    private fun checkJob(s: Sim) {
        when (job) {
            JOB_KEY -> if (s.pkey[hero] >= 0 || (jobIdx >= 0 && s.keyState[jobIdx] != -1)) {
                if (s.pkey[hero] >= 0) talk("Ключ у меня")
                job = JOB_NONE; mode = FOLLOW; dropPlan()
            }
            JOB_GEM -> if (jobIdx >= 0 && (s.gems shr jobIdx) and 1L != 0L) { job = JOB_NONE; mode = FOLLOW; dropPlan() }
            JOB_LOCK -> if (s.pkey[hero] < 0) { job = JOB_NONE; talk("Открыто!"); mode = FOLLOW; dropPlan() }
            JOB_RIDE -> if (s.pground[hero] == 1000 + jobIdx) {
                job = JOB_NONE; mode = STAY; rideI = jobIdx; goal = -1; dropPlan()
                holdX = s.platX(rideI) + level.platforms[rideI].w / 2; holdZ = s.pz[hero]
                talk("Еду!")
            }
        }
        // riding a platform: keep to its middle as it goes; off it (a jump, a fall), stay where we land
        if (mode == STAY && rideI >= 0 && s.pground[hero] != 0) {
            if (s.pground[hero] == 1000 + rideI) holdX = s.platX(rideI) + level.platforms[rideI].w / 2
            else { rideI = -1; holdX = s.px[hero] + Phys.PW / 2 }
        }
    }

    /** The cell over moving platform [i] nearest to us (standing on it there), -1 if none is free. */
    private fun platCell(s: Sim, n: BotNav, i: Int): Int {
        val hx = s.px[hero] + Phys.PW / 2
        var best = -1; var bd = Float.MAX_VALUE
        val r = floor(s.platY(i) - 0.45f).toInt()
        for (c in floor(s.platX(i) + 0.2f).toInt()..floor(s.platX(i) + level.platforms[i].w - 0.2f).toInt()) {
            val q = n.idx(c, r)
            if (q < 0 || n.blocked[q] || n.deadly[q]) continue
            val d = abs(c + 0.5f - hx)
            if (d < bd) { bd = d; best = q }
        }
        return best
    }

    /** Where across the band (3D) to walk. */
    private fun lane(s: Sim): Float {
        if (!s.depth) return 0f
        if (mode == FOLLOW && job == JOB_NONE) {
            if (exitCall) return 0f
            val hz = s.pz[me]
            if (hz > 1.2f) side = -1f else if (hz < -1.2f) side = 1f
            return (hz + side * 1.25f).coerceIn(-Band.WALK + 0.15f, Band.WALK - 0.15f)
        }
        if (mode == STAY && !holdZ.isNaN()) return holdZ
        if (!jobZ.isNaN()) return jobZ
        return s.pz[hero]
    }

    /** +1 / -1 while the player pushes a heavy crate that way. */
    private fun pushDir(s: Sim): Int {
        if (!s.ppush[me]) return 0
        val dir = (if (humanIn and In.RIGHT != 0) 1 else 0) - (if (humanIn and In.LEFT != 0) 1 else 0)
        if (dir == 0) return 0
        val l = level
        for (b in l.boxes.indices) {
            if (!l.boxes[b].heavy) continue
            val x = s.bx[b]; val y = s.by[b]
            if (s.py[me] + Phys.PH <= y + 0.05f || s.py[me] >= y + l.boxes[b].h - 0.05f) continue
            if (dir > 0 && abs(s.px[me] + Phys.PW - x) < 0.1f) return 1
            if (dir < 0 && abs(s.px[me] - (x + l.boxes[b].w)) < 0.1f) return -1
        }
        return 0
    }

    // ------------------------------------------------------------------ moving along the path

    private fun move(s: Sim, n: BotNav, c: Int): Int {
        val k = pathI + 1
        // dashing over crumbling rock: no stopping, every leap where the trial run had it
        if (k <= dashEnd) {
            if (dashK != k || st.phase == PH_HOLD) { dashStep(n, st, k, dashO, dashHold); dashK = k }
            return policy(s, st)
        }
        // about to set foot on crumbling rock from firm ground: only once a run over it to firm
        // ground again plays out alive; till then wait at the edge
        if (!n.unrest[c] && n.unrest[path[k]] && s.pground[hero] != 0) {
            if (t - dashTryT >= 20 || dashCombo % (DASH_O.size * DASH_HOLD.size) != 0) {
                dashTryT = t
                for (attempt in 0 until 4) {
                    val combo = dashCombo++ % (DASH_O.size * DASH_HOLD.size)
                    val o = DASH_O[combo % DASH_O.size]; val h = DASH_HOLD[combo / DASH_O.size]
                    val reach = dashTrial(s, n, k, o, h)
                    dbg { "dash try o=$o h=$h from ${n.cx(c)},${n.cy(c)} -> $reach" }
                    if (reach >= 0) {
                        dashEnd = reach; dashO = o; dashHold = h; dashFails = 0; dashCombo = 0
                        dashStep(n, st, k, o, h); dashK = k
                        return policy(s, st)
                    }
                    if (dashCombo % (DASH_O.size * DASH_HOLD.size) == 0) break
                }
                if (dashCombo % (DASH_O.size * DASH_HOLD.size) == 0 && ++dashFails > 6) {
                    dashFails = 0; ban(c, path[k], 600); planT = -999
                    if (t - stuckSaid > 360) { stuckSaid = t; talk("Тут обвалится — не пройду") }
                }
            }
            val dir = if (n.cx(path[k]) > n.cx(c)) 1 else if (n.cx(path[k]) < n.cx(c)) -1 else 0
            return still(s, n, c, if (dir != 0) edgeX(n, n.cx(c), n.cy(c), dir) else n.cx(c) + 0.5f)
        }
        val kind = pKind[k]; val to = path[k]; val aim = pAim[k]
        // (a new move, or back to one after a pause, starts its tries afresh; standing still to let
        // a trap pass while waiting for a jump keeps them — or it would never back off for a run-up)
        if (st.kind != kind || st.to != to || t - moveT > 2) {
            st.kind = kind; st.to = to; st.up = pUp[k]; st.phase = PH_WALK; st.clearX = Float.NaN; backoffs = 0; tryT = 0; evade = 0
            leapFails = 0; leapDeaths = 0
        }
        else if (st.phase == PH_HOLD || st.phase == PH_BACK || st.phase == PH_RUN) st.phase = PH_WALK
        moveT = t
        st.aim = aim
        when (kind) {
            E_DROP -> { st.phase = PH_DROP; return policy(s, st) }
            E_WALK -> {
                // run on along a straight stretch, and do not brake into a jump that follows
                val dir = if (n.cx(aim) > n.cx(c)) 1 else if (n.cx(aim) < n.cx(c)) -1 else 0
                var end = k
                while (end + 1 < pathN && pKind[end + 1] == E_WALK && n.cy(path[end + 1]) == n.cy(c) && n.cy(path[end]) == n.cy(c) &&
                    n.cx(pAim[end + 1]) - n.cx(path[end]) == dir && !n.danger[path[end + 1]]) end++
                val endX = n.cx(pAim[end]) + 0.5f
                val next = end + 1
                st.phase = PH_WALK
                st.runEnd = if (n.cy(path[end]) > n.cy(c)) endX + dir * 0.25f else endX
                st.brake = !(next < pathN && dir != 0 && pKind[next] != E_DROP && n.cy(path[end]) == n.cy(c) && (n.cx(pAim[next]) - n.cx(path[end])) * dir > 0)
                if (n.danger[c] || n.danger[aim] || n.danger[path[end]]) return safely(s, n)
                return policy(s, st)
            }
            else -> return jump(s, n, c, k)
        }
    }

    /** A jump: walk up to the edge, and leap the moment a trial run lands it alive. */
    private fun jump(s: Sim, n: BotNav, c: Int, k: Int): Int {
        val p = hero
        val cx = s.px[p] + Phys.PW / 2
        val aim = pAim[k]
        val ax = n.cx(aim); val cxCell = n.cx(c); val row = n.cy(c)
        val dir = if (ax > cxCell) 1 else if (ax < cxCell) -1 else 0
        val shaky = n.unrest[c]
        val lim = jumpLim(n, c, aim, pathI)
        val limX = edgeX(n, lim, row, dir)
        // where to back off to for a run-up: a cell or two behind, never off the safe floor
        // (off crumbling rock altogether if it can be done)
        var bl = lim; var q = 0
        while (dir != 0 && (q < 2 || (shaky && n.unrest[n.idx(bl, row)] && q < 6)) && n.stand(bl - dir, row) && !n.danger[n.idx(bl - dir, row)]) { bl -= dir; q++ }
        val backX = when {
            shaky && dir != 0 -> bl + 0.5f
            dir > 0 -> max(edgeX(n, bl, row, -1), limX - 1.4f)
            dir < 0 -> min(edgeX(n, bl, row, 1), limX + 1.4f)
            else -> limX
        }
        tryT++
        // how far back along this floor a run-up for a long leap may start (in a danger zone one
        // already stands in, its other cells are no worse: the trial runs see the traps)
        var ru = lim; var rq = 0
        while (dir != 0 && rq < 4 && n.stand(ru - dir, row) && (n.danger[c] || !n.danger[n.idx(ru - dir, row)]) &&
            (shaky || !n.unrest[n.idx(ru - dir, row)])) { ru -= dir; rq++ }
        val farX = if (dir != 0) edgeX(n, ru, row, -dir) else limX
        val reachX = reachOf(n, lim, row, dir, limX)
        // trial runs: jump now — holding the button long or short, steering at once or a little
        // later — or back off for a run-up first and leap at full speed
        val close = dir == 0 || abs(ax - cxCell) <= 1 || abs(limX - cx) < 2.6f
        // (running past the good takeoff spots there is little time: try a few ways each tick)
        val tries = if (abs(s.pvx[p]) > 1f) 3 else 1
        if (close && t >= backUntil && s.pground[p] != 0 && !s.pprevJump[p]) {
            // (onto a spring one may also just walk: it throws you up the moment you touch it)
            val springTo = n.spring[path[k]]
            val base = if (springTo) 8 else 7
            val ruN = if (dir != 0 && abs(limX - farX) > 0.6f) RUNUP_D.size * RUNUP_O.size * RUNUP_H.size else 0
            var done = 0; var guard = 0
            val clr = clearOf(n, c, aim)
            while (done < tries && guard++ < 24) {
                val v = varT++ % (base + ruN)
                tr0.copyFrom(st); tr0.kind = E_JUMP; tr0.aim = aim; tr0.hold = 0; tr0.clearX = clr
                var ticks = 110
                if (v < base) {
                    tr0.phase = PH_TAKEOFF
                    tr0.holdMax = when (v) { 1 -> 7; 2 -> 14; 4 -> 3; else -> 30 }
                    tr0.steerDelay = when (v) { 3 -> 9; 5 -> 5; 6 -> 14; else -> 0 }
                    if (v == 7) { tr0.phase = PH_WALK; tr0.brake = true; tr0.runEnd = n.cx(aim) + 0.5f }
                } else {
                    val r = v - base; val nd = RUNUP_D.size
                    val d = RUNUP_D[r % nd]
                    var bx = limX - dir * d
                    if ((bx - farX) * dir < 0f) {
                        // (a shorter run-up already reached as far back as the floor goes)
                        if (r % nd > 0 && (limX - dir * RUNUP_D[r % nd - 1] - farX) * dir <= 0f) continue
                        bx = farX
                    }
                    if (abs(limX - bx) < 0.6f) continue
                    tr0.phase = PH_BACK; tr0.backX = bx; tr0.runDir = dir
                    tr0.jumpAt = reachX - dir * RUNUP_O[(r / nd) % RUNUP_O.size]
                    tr0.holdMax = RUNUP_H[r / (nd * RUNUP_O.size)]; tr0.steerDelay = 0
                    ticks = 210
                }
                done++
                tr.copyFrom(tr0)
                val ok = trial(s, n, tr, ticks, k)
                dbg { "jump try v=$v at x=$cx vx=${s.pvx[p]} lim=$limX far=$farX -> $ok (to ${n.cx(path[k])},${n.cy(path[k])}) end x=${scratch!!.px[p]} y=${scratch!!.py[p]} ph=${scratch!!.phase}" }
                if (ok) {
                    st.copyFrom(tr0)
                    if (tr0.phase == PH_BACK) runUpT = t
                    if (chainReach >= 0) { dashEnd = chainReach; dashO = DASH_O[0]; dashHold = DASH_HOLD[0]; dashK = k }
                    leapFails = 0; leapDeaths = 0
                    return policy(s, st)
                }
                // from the takeoff spot, every way of leaping tried once — each landed safe but
                // somewhere else (no trap in it): this leap cannot be made; go round another way
                // (onto a moving platform it is all timing: no leap is ruled out for good)
                if (abs(cx - reachX) < 0.4f && abs(s.pvx[p]) < 1.5f && !pPlat[k] && n.plat[path[k]] < 0) {
                    // (falling short onto spikes or into a pool is the leap's fault, not a trap's timing)
                    leapFails++; if (lived < ticks && !staticDeath) leapDeaths++
                    if (leapFails >= base + ruN && leapDeaths == 0) {
                        dbg { "leap ${n.cx(c)},${n.cy(c)} -> ${n.cx(path[k])},${n.cy(path[k])} cannot be made: banned" }
                        ban(path[pathI], path[k], 900); planT = -999; leapFails = 0; tryT = 0; backoffs = 0
                        return hold(s, n, cx)
                    }
                    if (leapFails >= 3 * (base + ruN)) { leapFails = 0; leapDeaths = 0 }
                }
            }
        }
        // no good jump yet: walk to the edge and wait there for a gap in the traps (the run-ups are
        // among the trial runs; off crumbling rock, though, step back onto firm ground to wait)
        val atEdge = abs(cx - reachX) < 0.15f && abs(s.pvx[p]) < 0.6f
        if (atEdge && shaky && tryT > 1 && t >= backUntil && dir != 0 && abs(backX - limX) > 0.2f) { st.runEnd = backX; backUntil = t + 26; tryT = 0 }
        // (say why it stands there)
        if (tryT == 100 && hazardNear(n, c, aim) && t - stuckSaid > 360) { stuckSaid = t; talk("Жду удобный момент") }
        // waited long with no way across at all: look for another way for a while
        if (tryT > 600) {
            ban(path[pathI], path[k], 900); planT = -999; tryT = 0; leapFails = 0; leapDeaths = 0
            if (t - stuckSaid > 360) { stuckSaid = t; talk("Тут не перепрыгнуть — ищу обход") }
        }
        st.phase = PH_WALK; st.brake = true
        if (t >= backUntil) st.runEnd = reachX
        // waiting where something sweeps by: step back while it passes
        if (n.danger[c]) return still(s, n, c, st.runEnd).let { if (t < dodgeUntil) it else policy(s, st) }
        return policy(s, st)
    }

    /** Walking where moving traps sweep: go only if the next second plays out alive. */
    private fun safely(s: Sim, n: BotNav): Int {
        val p = hero
        if (t - evadeT >= 3) {
            evadeT = t
            tr.copyFrom(st)
            evade = if (trial(s, n, tr, 45, -1)) 0 else {
                hs.copyFrom(st); hs.phase = PH_HOLD; hs.holdX = s.px[p] + Phys.PW / 2
                if (trial(s, n, hs, 45, -1)) { evadeHold = hs.holdX; 1 } else {
                    // standing is no good either: back off the way we came, or run for it
                    val back = if (pathI > 0) n.cx(path[pathI - 1]) + 0.5f else s.px[p] + Phys.PW / 2 + (if (st.runEnd > s.px[p]) -1.5f else 1.5f)
                    hs.copyFrom(st); hs.phase = PH_WALK; hs.brake = true; hs.aim = -1; hs.runEnd = back
                    if (trial(s, n, hs, 45, -1)) { evadeX = back; 2 } else 3
                }
            }
        }
        return when (evade) {
            1 -> { hs.copyFrom(st); hs.phase = PH_HOLD; hs.holdX = evadeHold; policy(s, hs) }
            2 -> { hs.copyFrom(st); hs.phase = PH_WALK; hs.brake = true; hs.aim = -1; hs.runEnd = evadeX; policy(s, hs) }
            3 -> policy(s, st) or shieldIfDoomed(s)
            else -> policy(s, st)
        }
    }

    private fun shieldIfDoomed(s: Sim): Int = if (s.shieldLeft[hero] > 0 && s.shieldOn[hero] == 0) In.SHIELD else 0

    /** In the air: steer for the landing (and catch springs and fan winds on the way). */
    private fun air(s: Sim, n: BotNav): Int {
        val p = hero
        if (st.phase == PH_HOLD) { st.aim = n.idx(n.col(st.holdX), n.row(s.py[p] + Phys.PH - 0.45f)); st.hold = 0; st.clearX = Float.NaN }
        if (st.phase != PH_AIR) { st.phase = PH_AIR; st.steerDelay = 0; if (st.phase != PH_TAKEOFF) st.hold = 0 }
        // bounced off a spring or lifted by a fan onto the next node: steer for the move after it
        if (pathI + 2 < pathN && s.pvy[p] < 0f) {
            val nx = path[pathI + 1]
            val bodyC = n.col(s.px[p] + Phys.PW / 2); val bodyR = n.row(s.py[p] + Phys.PH - 0.45f)
            val lift = n.spring[nx] || n.fanCell(nx)
            if (lift && bodyC == n.cx(nx) && bodyR <= n.cy(nx)) {
                pathI++
                st.kind = pKind[pathI + 1]; st.to = path[pathI + 1]; st.aim = pAim[pathI + 1]; st.hold = 0; st.steerDelay = 0; st.clearX = Float.NaN
            }
        }
        return policy(s, st)
    }

    /** Stand at [x] (and keep standing there on conveyors and ice). */
    private fun hold(s: Sim, n: BotNav, x: Float): Int {
        if (s.pground[hero] == 0 && st.phase == PH_AIR) return policy(s, st)
        st.phase = PH_HOLD; st.holdX = x; st.aim = -1; st.clearX = Float.NaN
        return policy(s, st)
    }

    // ------------------------------------------------------------------ the controller

    /** Input for one tick of [st] on world [s] (the real one, or the scratch copy in a trial). */
    private fun policy(s: Sim, st: Step): Int {
        val p = hero
        val cx = s.px[p] + Phys.PW / 2
        val vx = s.pvx[p]
        val gr = s.pground[p] != 0
        var mx = 0f; var jump = false; var down = false
        val n = nav!!
        val aimX = if (st.aim >= 0) n.cx(st.aim) + 0.5f else Float.NaN
        val aimY = if (st.aim >= 0) n.cy(st.aim) + 1f else Float.NaN
        when (st.phase) {
            PH_WALK -> mx = if (gr || aimX.isNaN()) groundSteer(s, cx, st.runEnd, st.brake || !gr) else airSteer(s, cx, vx, aimX, aimY)
            PH_DROP -> { if (gr) { down = true; mx = groundSteer(s, cx, if (aimX.isNaN()) cx else aimX, true) } else if (!aimX.isNaN()) mx = airSteer(s, cx, vx, aimX, aimY) }
            PH_TAKEOFF -> {
                jump = true
                if (!aimX.isNaN() && abs(aimX - cx) > 0.25f && st.steerDelay == 0) mx = if (aimX > cx) 1f else -1f
                st.phase = PH_AIR; st.hold = st.holdMax
            }
            PH_AIR -> {
                if (st.steerDelay > 0) st.steerDelay-- else if (!aimX.isNaN()) {
                    mx = airSteer(s, cx, vx, aimX, aimY)
                    // over a block, a beam's emitter or a pool on the way: clear it at full speed first
                    if (!st.clearX.isNaN()) { val dd = if (aimX > cx) 1f else -1f; if ((st.clearX - cx) * dd > 0f) mx = dd }
                }
                if (st.hold > 0 && s.pvy[p] < 0f) { jump = true; st.hold-- } else st.hold = 0
            }
            PH_HOLD -> mx = if (gr) groundSteer(s, cx, st.holdX, true) else airSteer(s, cx, vx, st.holdX, Float.NaN)
            PH_RUN -> {
                if (!gr) { if (!aimX.isNaN()) mx = airSteer(s, cx, vx, aimX, aimY) }
                else if (st.runDir == 0 || (cx - st.jumpAt) * st.runDir >= 0f) {
                    if (!s.pprevJump[p]) { jump = true; st.phase = PH_AIR; st.hold = st.holdMax }
                    mx = st.runDir.toFloat()
                } else mx = st.runDir.toFloat()
            }
            PH_BACK -> {
                // far enough back (or past it): turn and run for the leap (a step down into a pool
                // on the way back is no leap: keep going)
                if (gr && (abs(cx - st.backX) < 0.12f || (st.backX - cx) * st.runDir > 0f)) { st.phase = PH_RUN; mx = st.runDir.toFloat() }
                else mx = groundSteer(s, cx, st.backX, true)
            }
        }
        var mz = 0f
        if (s.depth) {
            val dz = st.zt - s.pz[p]
            if (abs(dz) > 0.07f) mz = (dz * 2.4f).coerceIn(-1f, 1f)
            // jumps keep their full speed along the level
            if (st.phase == PH_AIR || jump) mz *= 0.35f
        }
        var bits = if (jump) In.JUMP else 0
        if (down) bits = bits or In.DOWN
        return if (s.depth) {
            if (mx == 0f && mz == 0f) bits else In.stick(bits, mx, mz)
        } else {
            if (mx > 0.3f) bits or In.RIGHT else if (mx < -0.3f) bits or In.LEFT else bits
        }
    }

    private fun groundSteer(s: Sim, cx: Float, target: Float, brake: Boolean): Float {
        val d = target - cx
        if (abs(d) < 0.07f) return 0f
        val p = hero
        val dir = if (d > 0f) 1f else -1f
        if (!brake) return dir
        val v = s.pvx[p] * dir // speed towards the target
        val ice = s.level.tile(floor(cx).toInt(), floor(s.py[p] + Phys.PH + 0.05f).toInt()) == T.ICE
        val a = (if (ice) Phys.ACC_GROUND * 0.09f else Phys.ACC_GROUND) * Phys.DT
        val runK = Phys.RUN * (if (s.perks.run[p]) 1.12f else 1f)
        // press on only if we could still stop in time after this tick's step (ticks are coarse:
        // count them as the world does — speed first, then the move)
        val vp = Phys.approach(v, runK, a, if (ice) 1f else Phys.TURN)
        if (vp * Phys.DT + stopDist(vp, a) <= abs(d) + 0.02f) return dir
        if (s.depth && v < 0.5f && abs(d) < 0.3f) return dir * 0.5f
        return 0f
    }

    /** How far one slides on letting go at speed [v], slowing by [a] a tick. */
    private fun stopDist(v: Float, a: Float): Float {
        if (v <= 0f) return 0f
        val n = floor(v / a)
        return (n * v - a * n * (n + 1f) / 2f) * Phys.DT
    }

    /**
     * Steering in the air: the speed that arrives over [target] just as the feet come down to
     * [landY] (the floor of the landing cell). With the analog stick (3D) that speed is asked for
     * exactly; with left/right only (2D) the press whose next speed comes closest to it is chosen
     * (letting go is no neutral: the air slows the hero down).
     */
    private fun airSteer(s: Sim, cx: Float, vx: Float, target: Float, landY: Float): Float {
        val d = target - cx
        val p = hero
        val runK = Phys.RUN * (if (s.perks.run[p]) 1.12f else 1f)
        var tl = 0.25f
        if (!landY.isNaN()) {
            val feet = s.py[p] + Phys.PH
            val vy = s.pvy[p]
            val disc = vy * vy + 2f * Phys.GRAV * (landY - feet)
            // the time until the feet are back down at the landing floor (y grows downwards)
            tl = if (disc > 0f) (-vy + sqrt(disc)) / Phys.GRAV else -vy / Phys.GRAV
            tl = tl.coerceAtLeast(0.05f)
        }
        val want = (d / tl).coerceIn(-runK, runK)
        if (s.depth) return want / runK
        val a = Phys.ACC_AIR * Phys.DT
        var best = 0f; var bestErr = Float.MAX_VALUE
        for (m in intArrayOf(if (d >= 0f) 1 else -1, 0, if (d >= 0f) -1 else 1)) {
            val tv = m * runK
            val nv = Phys.approach(vx, tv, a)
            val err = abs(nv - want)
            if (err < bestErr - 1e-4f) { bestErr = err; best = m.toFloat() }
        }
        return best
    }

    // ------------------------------------------------------------------ trial runs

    /**
     * Plays [step] forward on the scratch world for up to [ticks] ticks, with the player holding
     * what they hold now (and unable to die there). For a jump ([k] >= 0: the move into path node
     * [k]) it succeeds on landing alive on that node or further along the path; otherwise it
     * succeeds if the partner is still alive at the end.
     */
    private fun trial(s: Sim, n: BotNav, step: Step, ticks: Int, k: Int): Boolean {
        val sc = prepScratch(s)
        val p = hero
        var airborne = false; var settle = -1
        chainReach = -1; lived = ticks
        val springTo = k >= 0 && n.spring[path[k]]
        var thrown = -1
        for (i in 0 until ticks) {
            val b = policy(sc, step)
            if (p == 0) sc.step(b, humanIn) else sc.step(humanIn, b)
            thinkSteps++
            // (dead, or a mine set off — its blast would come after this run ends — or the bond snapping)
            if (badTick(sc, p)) {
                lived = i
                staticDeath = sc.phase == Sim.DEAD && (sc.cause == Cause.SPIKE || sc.cause == Cause.POOL || sc.cause == Cause.VOID)
                return false
            }
            if (sc.phase == Sim.WIN) return true
            if (k < 0) continue
            // onto a spring: thrown up from it is what we wanted — steer for the move after it a
            // while to see that the throw itself does not kill
            if (springTo && thrown < 0 && sc.pvy[p] < -0.8f * Phys.SPRING_V && n.col(sc.px[p] + Phys.PW / 2) == n.cx(path[k])) {
                thrown = 0
                step.phase = PH_AIR; step.hold = 0; step.steerDelay = 0
                if (k + 1 < pathN) step.aim = pAim[k + 1]
            }
            if (thrown >= 0) { if (++thrown > 24) return true; continue }
            // (off the ground during a run-up — a step down into a pool — is not the leap yet)
            if (sc.pground[p] == 0) { if (step.phase != PH_BACK && step.phase != PH_RUN) airborne = true; continue }
            if (!airborne || i < 3) continue
            if (settle < 0) {
                // landed: where?
                val c = cellOf(sc, p, n)
                val ok = c == path[k] || (c in pathIndex.indices && pathIndex[c] >= k) ||
                    (n.plat[path[k]] >= 0 && sc.pground[p] == 1000 + n.plat[path[k]]) || sameFloor(n, c, path[k])
                if (!ok) return false
                // landed on crumbling rock: it will not wait — run on along the path to firm ground
                if (n.unrest[c]) {
                    val pi = if (c in pathIndex.indices && pathIndex[c] >= 0) pathIndex[c] else k
                    if (pi + 1 >= pathN) return false
                    hs.copyFrom(step); dashStep(n, hs, pi + 1, DASH_O[0], DASH_HOLD[0])
                    val r = chain(sc, n, hs, pi + 1, DASH_O[0], DASH_HOLD[0], 220)
                    if (r < 0) return false
                    chainReach = r
                    return true
                }
                // (and stay a while longer where a lit mine is about to blow)
                settle = 8
                for (m in level.mines.indices) if (sc.mineT[m] > 0) {
                    val o = level.mines[m]
                    if (abs(o.x + 0.5f - sc.px[p] - Phys.PW / 2) < 4f && abs(o.y - sc.py[p]) < 4f) settle = max(settle, sc.mineT[m] + 3)
                }
                step.phase = PH_HOLD; step.holdX = if (c == path[k]) n.cx(c) + 0.5f else sc.px[p] + Phys.PW / 2
            } else if (--settle <= 0) return true
        }
        return k < 0
    }

    /**
     * The furthest cell on [c]'s row one may walk to before leaping for [aim] (not under a ceiling
     * when the leap goes up, not onto crumbling rock from firm ground, not back over cells the path
     * already left — [at] is [c]'s place on the path).
     */
    private fun jumpLim(n: BotNav, c: Int, aim: Int, at: Int): Int {
        val ax = n.cx(aim); val cxCell = n.cx(c); val row = n.cy(c)
        val dir = if (ax > cxCell) 1 else if (ax < cxCell) -1 else 0
        var lim = cxCell
        val upJump = n.cy(aim) < row
        val shaky = n.unrest[c]
        // (inside a danger zone already, the cells ahead in it are no worse: the trial runs see the traps)
        val inDanger = n.danger[c]
        if (dir != 0) while (lim + dir != ax && abs(lim + dir - cxCell) < 6 && n.stand(lim + dir, row) && (inDanger || !n.danger[n.idx(lim + dir, row)]) &&
            (shaky || !n.unrest[n.idx(lim + dir, row)]) &&
            (!upJump || n.air(lim + dir, row - 1)) && pathIndex[n.idx(lim + dir, row)].let { it < 0 || it >= at }) lim += dir
        return lim
    }

    /** Sets [step] up for path move [k] in a dash: run straight through, leap [o] short of the edge holding the button [hold] ticks. */
    private fun dashStep(n: BotNav, step: Step, k: Int, o: Float, hold: Int) {
        val from = path[k - 1]; val aim = pAim[k]; val kind = pKind[k]
        val dir = if (n.cx(aim) > n.cx(from)) 1 else if (n.cx(aim) < n.cx(from)) -1 else 0
        step.kind = kind; step.to = path[k]; step.aim = aim; step.up = pUp[k]; step.steerDelay = 0; step.holdMax = hold; step.hold = 0
        step.clearX = Float.NaN
        when (kind) {
            E_WALK -> {
                step.phase = PH_WALK
                step.runEnd = n.cx(aim) + 0.5f + (if (n.cy(aim) > n.cy(from)) dir * 0.25f else 0f)
                step.brake = k + 1 >= pathN
            }
            E_DROP -> step.phase = PH_DROP
            else -> {
                val lim = jumpLim(n, from, aim, k - 1)
                step.phase = PH_RUN; step.runDir = dir
                step.jumpAt = reachOf(n, lim, n.cy(from), dir, edgeX(n, lim, n.cy(from), dir)) - dir * o
                step.clearX = clearOf(n, from, aim)
            }
        }
    }

    /**
     * The furthest the body's middle really gets in cell [lim] towards [dir]: pressed against a block
     * ahead (a platform, a crate, a beam's emitter) it stops short of the edge [edge] assumes.
     */
    private fun reachOf(n: BotNav, lim: Int, row: Int, dir: Int, edge: Float): Float = when {
        dir > 0 && n.inside(lim + 1, row) && n.blocked[n.idx(lim + 1, row)] -> min(edge, lim + 1f - Phys.PW / 2 - 0.02f)
        dir < 0 && n.inside(lim - 1, row) && n.blocked[n.idx(lim - 1, row)] -> max(edge, lim + Phys.PW / 2 + 0.02f)
        else -> edge
    }

    /**
     * For a leap from [from] to [aim]: the x the body must be past before steering for the landing —
     * beyond the last thing standing (or burning) at the takeoff floor's height on the way; NaN if
     * the way is clear.
     */
    private fun clearOf(n: BotNav, from: Int, aim: Int): Float {
        val x0 = n.cx(from); val x1 = n.cx(aim); val row = n.cy(from)
        if (x0 == x1) return Float.NaN
        val dir = if (x1 > x0) 1 else -1
        var far = Int.MIN_VALUE
        var x = x0 + dir
        while (x != x1) { if (!n.air(x, row)) far = x; x += dir }
        if (far == Int.MIN_VALUE) return Float.NaN
        return if (dir > 0) far + 1f + Phys.PW / 2 + 0.04f else far - Phys.PW / 2 - 0.04f
    }

    /**
     * A run along the path from where we stand over crumbling rock, executing moves [k], [k]+1, …
     * dash-wise; the path index of the firm cell it reaches alive, or -1.
     */
    private fun dashTrial(s: Sim, n: BotNav, k: Int, o: Float, hold: Int): Int {
        val sc = prepScratch(s)
        hs.copyFrom(st); dashStep(n, hs, k, o, hold)
        return chain(sc, n, hs, k, o, hold, 260)
    }

    /** Continues the scratch world [sc] with [step] doing move [k0] and the dash moves after it; see [dashTrial]. */
    private fun chain(sc: Sim, n: BotNav, step: Step, k0: Int, o: Float, hold: Int, ticks: Int): Int {
        val p = hero
        var k = k0; var settle = -1; var reached = -1
        for (i in 0 until ticks) {
            val b = policy(sc, step)
            if (p == 0) sc.step(b, humanIn) else sc.step(humanIn, b)
            thinkSteps++
            if (badTick(sc, p)) return -1
            if (sc.phase == Sim.WIN) return max(k, reached)
            if (settle >= 0) { if (--settle <= 0) return reached; continue }
            if (sc.pground[p] == 0) continue
            val c = cellOf(sc, p, n)
            var pi = if (c in pathIndex.indices) pathIndex[c] else -1
            if (pi < 0 && sameFloor(n, c, path[k])) pi = k
            if (pi < k) {
                // landed off the path (or slid back): no good unless it is firm ground on the way
                if (step.phase != PH_WALK && step.phase != PH_RUN) return -1
                continue
            }
            if (!n.unrest[c] && pi > k0 - 1) {
                // firm ground again: stand a moment to be sure
                reached = pi; settle = 8
                step.phase = PH_HOLD; step.holdX = n.cx(c) + 0.5f
                continue
            }
            if (pi + 1 >= pathN) return -1
            if (pi + 1 != k || step.phase == PH_HOLD) { k = pi + 1; dashStep(n, step, k, o, hold) }
        }
        return -1
    }

    /** The scratch world loaded with this tick's state of [s]. */
    private fun prepScratch(s: Sim): Sim {
        val sc = scratch ?: Sim(level, s.diff, Perks().also { it.copyFrom(s.perks) }).also { scratch = it }
        if (snapT != t || snap == null) { snap = s.save(); snapT = t }
        sc.load(snap!!)
        sc.depth = s.depth
        sc.invuln[me] = 100000
        return sc
    }

    /** This tick of a trial went wrong: dead, a mine set off, the bond to the player stretched to snapping. */
    private fun badTick(sc: Sim, p: Int): Boolean {
        if (sc.phase == Sim.DEAD) return true
        val fuse = Diff.mineFuse(sc.diff)
        for (m in level.mines.indices) if (sc.mineT[m] == fuse && mineTouch(sc, p, m)) return true
        if (level.tether > 0f && !level.rope) {
            val tl = level.tether - 0.25f
            val dx = sc.px[0] - sc.px[1]; val dy = sc.py[0] - sc.py[1]; val dz = if (sc.depth) sc.pz[0] - sc.pz[1] else 0f
            if (dx * dx + dy * dy + dz * dz > tl * tl) return true
        }
        return false
    }

    /** How far into [cell] one may walk towards [dir]: well short of a neighbour that hurts (spikes reach in from its side). */
    private fun edgeX(n: BotNav, cell: Int, row: Int, dir: Int): Float {
        if (dir == 0) return cell + 0.5f
        val hurts = n.inside(cell + dir, row) && n.idx(cell + dir, row).let { n.deadly[it] || n.danger[it] }
        // a spring next to us throws us up as soon as the body touches it
        val spring = n.l.tile(cell + dir, row) == T.SPRING ||
            (n.inside(cell + dir, row) && n.inside(cell, row) && n.unrest[n.idx(cell + dir, row)] && !n.unrest[n.idx(cell, row)])
        val e = if (spring) 0.58f else if (hurts) 0.7f else 0.84f
        return if (dir > 0) cell + e else cell + 1f - e
    }

    /** Moving traps around the way from [a] to [b]. */
    private fun hazardNear(n: BotNav, a: Int, b: Int): Boolean {
        val x0 = min(n.cx(a), n.cx(b)) - 1; val x1 = max(n.cx(a), n.cx(b)) + 1
        val y0 = min(n.cy(a), n.cy(b)) - 2; val y1 = max(n.cy(a), n.cy(b)) + 1
        for (y in y0..y1) for (x in x0..x1) if (n.inside(x, y) && n.danger[n.idx(x, y)]) return true
        return false
    }

    /** The hero's body is on mine [m]'s trigger plate. */
    private fun mineTouch(s: Sim, p: Int, m: Int): Boolean {
        val o = level.mines[m]
        val x = s.px[p]; val y = s.py[p]
        return x < o.x + 0.8f && x + Phys.PW > o.x + 0.2f && y < o.y + 1f && y + Phys.PH > o.y + 0.72f
    }

    /** How far from the player the bond lets us plan to go (centre to centre); 0: no bond. */
    private fun leash(s: Sim): Float = when {
        level.tether <= 0f -> 0f
        level.rope -> s.chainLen - 0.7f
        else -> level.tether - 1f
    }

    /** Moving platform [i] passes, somewhere along its way, where the bond to the player lets us go. */
    private fun platInReach(s: Sim, i: Int): Boolean {
        val lr = leash(s)
        if (lr <= 0f) return true
        val o = level.platforms[i]
        val hx = s.px[me] + Phys.PW / 2; val hy = s.py[me] + Phys.PH / 2
        val x0 = min(o.x, o.x + o.dx); val x1 = max(o.x, o.x + o.dx) + o.w
        val y0 = min(o.y, o.y + o.dy) - Phys.PH / 2; val y1 = max(o.y, o.y + o.dy) - Phys.PH / 2
        val dx = hx.coerceIn(x0, x1) - hx; val dy = hy.coerceIn(y0, y1) - hy
        return dx * dx + dy * dy <= lr * lr
    }

    /** Cell [g] lies farther from the player than the bond lets us go. */
    private fun beyondLeash(s: Sim, n: BotNav, g: Int): Boolean {
        val lr = leash(s)
        if (lr <= 0f || g !in 0 until n.N) return false
        val dx = n.cx(g) + 0.5f - (s.px[me] + Phys.PW / 2); val dy = n.cy(g) + 1f - Phys.PH / 2 - (s.py[me] + Phys.PH / 2)
        return dx * dx + dy * dy > lr * lr
    }

    /** [a] and [b] lie on one stretch of safe floor, a few steps apart. */
    private fun sameFloor(n: BotNav, a: Int, b: Int): Boolean {
        if (a !in 0 until n.N || b !in 0 until n.N || n.cy(a) != n.cy(b)) return false
        val r = n.cy(a); val x0 = min(n.cx(a), n.cx(b)); val x1 = max(n.cx(a), n.cx(b))
        if (x1 - x0 > 4) return false
        for (x in x0..x1) { val i = n.idx(x, r); if (!n.stand(x, r) || n.danger[i] || n.unrest[i]) return false }
        return true
    }

    // ------------------------------------------------------------------ planning

    private fun dropPlan() {
        for (q in 0 until pathN) if (path[q] in pathIndex.indices) pathIndex[path[q]] = -1
        pathN = 0; pathI = 0; planGoal = -2; planT = -999; st.phase = PH_HOLD; backoffs = 0; tryT = 0; evade = 0; dashEnd = -1; dashK = -1
        runUpT = -1
    }

    private fun ban(from: Int, to: Int, ticks: Int) {
        var slot = 0; var oldest = Int.MAX_VALUE
        for (q in 0 until bans.size / 3) { val u = bans[q * 3 + 2]; if (u < oldest) { oldest = u; slot = q } }
        bans[slot * 3] = from; bans[slot * 3 + 1] = to; bans[slot * 3 + 2] = t + ticks
    }
    private fun banned(from: Int, to: Int): Boolean {
        for (q in 0 until bans.size / 3) if (bans[q * 3 + 2] > t && bans[q * 3] == from && bans[q * 3 + 1] == to) return true
        return false
    }

    private fun plan(s: Sim, n: BotNav, start: Int, goal: Int) {
        n.refresh(s)
        val N = n.N
        if (dist.size != N) {
            dist = IntArray(N); par = IntArray(N); parK = IntArray(N); parU = IntArray(N); parA = IntArray(N); pathIndex = IntArray(N) { -1 }
            shift = 32 - Integer.numberOfLeadingZeros(N)
            pathN = 0
        }
        for (q in 0 until pathN) if (path[q] in 0 until N) pathIndex[path[q]] = -1
        java.util.Arrays.fill(dist, INF)
        planGoal = goal; planT = t; pathI = 0; pathN = 0; planFound = false; dashEnd = -1; dashK = -1
        if (start !in 0 until N) return
        dist[start] = 0; par[start] = -1
        heapN = 0; push(start)
        var best = start; var bestScore = score(n, start, goal) + (if (start != goal && (n.unrest[start] || n.danger[start])) 1_000_000 else 0)
        var found = false; var expanded = 0
        // tied to the player: plan only where the bond reaches from where they stand
        val lr = leash(s)
        val hx = s.px[me] + Phys.PW / 2; val hy = s.py[me] + Phys.PH / 2
        val mask = (1 shl shift) - 1
        val cap = 1 shl (31 - shift)
        while (heapN > 0) {
            val top = pop(); val d = top ushr shift; val i = top and mask
            if (d > dist[i]) continue
            if (i == goal) { found = true; break }
            // (never somewhere traps sweep or rock crumbles: one waits there a long while; nor on a
            // spring or in a fan's wind, which never let one stand still)
            val sc = score(n, i, goal) + (if (i != goal && (n.unrest[i] || n.danger[i])) 1_000_000 else 0)
            if ((sc < bestScore || (sc == bestScore && d < dist[best])) && (i == start || n.restable(n.cx(i), n.cy(i)))) { bestScore = sc; best = i }
            if (++expanded > 3000) break
            n.next(i, edges)
            for (e in 0 until edges.n) {
                val j = edges.to[e]
                if (banned(i, j)) continue
                if (lr > 0f) {
                    val dx = n.cx(j) + 0.5f - hx; val dy = n.cy(j) + 1f - Phys.PH / 2 - hy
                    if (dx * dx + dy * dy > lr * lr) continue
                }
                val nd = d + edges.cost[e]
                if (nd < dist[j] && nd < cap) {
                    dist[j] = nd; par[j] = i; parK[j] = edges.kind[e]; parU[j] = edges.up[e]; parA[j] = edges.aim[e]
                    push((nd shl shift) or j)
                }
            }
        }
        val end = if (found) goal else best
        planFound = found
        var len = 1; var q = end
        while (q != start && len < MAXP) { q = par[q]; if (q < 0) break; len++ }
        if (q != start) { path[0] = start; pathN = 1; pathIndex[start] = 0; return }
        pathN = len
        q = end
        for (idx in len - 1 downTo 0) {
            path[idx] = q; pKind[idx] = parK[q]; pUp[idx] = parU[q]; pAim[idx] = parA[q]; pPlat[idx] = n.plat[q] >= 0
            if (idx > 0) q = par[q]
        }
        for (idx in 0 until pathN) pathIndex[path[idx]] = idx
        dbg { "plan $start->$goal found=$found: " + (0 until pathN).joinToString(" ") { "(${n.cx(path[it])},${n.cy(path[it])})k${pKind[it]}" + (if (pPlat[it]) "P" else "") } }
    }

    private fun score(n: BotNav, i: Int, goal: Int): Int {
        if (goal < 0) return 0
        val dx = n.cx(i) - n.cx(goal); val dy = n.cy(i) - n.cy(goal)
        return dx * dx + dy * dy * 2
    }

    private fun push(v: Int) {
        if (heapN == heap.size) heap = heap.copyOf(heap.size * 2)
        var i = heapN++; heap[i] = v
        while (i > 0) { val pi = (i - 1) shr 1; if (heap[pi] <= heap[i]) break; val tmp = heap[pi]; heap[pi] = heap[i]; heap[i] = tmp; i = pi }
    }
    private fun pop(): Int {
        val top = heap[0]; heapN--
        if (heapN > 0) {
            heap[0] = heap[heapN]; var i = 0
            while (true) {
                val l = i * 2 + 1; val r = l + 1; var m = i
                if (l < heapN && heap[l] < heap[m]) m = l
                if (r < heapN && heap[r] < heap[m]) m = r
                if (m == i) break
                val tmp = heap[m]; heap[m] = heap[i]; heap[i] = tmp; i = m
            }
        }
        return top
    }

    // ------------------------------------------------------------------ helpers

    private fun navOf(s: Sim): BotNav {
        val n = nav
        if (n != null && n.el == hero && navSim === s) return n
        val nn = BotNav(level, hero, s)
        nav = nn; navSim = s; scratch = null
        dist = IntArray(0)
        dropPlan()
        return nn
    }

    /** The cell a hero stands in (feet on its floor). */
    internal fun cellOf(s: Sim, p: Int, n: BotNav): Int {
        val row = n.row(s.py[p] + Phys.PH - 0.45f)
        val c = n.col(s.px[p] + Phys.PW / 2)
        if (n.stand(c, row)) return n.idx(c, row)
        // hanging over an edge: the column under the foot that still stands on something
        val l = n.col(s.px[p] + 0.12f); val r = n.col(s.px[p] + Phys.PW - 0.12f)
        if (n.stand(l, row)) return n.idx(l, row)
        if (n.stand(r, row)) return n.idx(r, row)
        // (landed on the very lip of a ledge, the body almost all over the drop: that ledge)
        if (s.pground[p] != 0) {
            val l2 = n.col(s.px[p] + 0.01f); val r2 = n.col(s.px[p] + Phys.PW - 0.01f)
            if (n.stand(l2, row)) return n.idx(l2, row)
            if (n.stand(r2, row)) return n.idx(r2, row)
        }
        return n.idx(c, row)
    }

    /**
     * Where the partner was sent, for a marker: world x, the floor's y and (if [out] has room) the
     * depth across the band in 3D (NaN when any will do). False when it is not going anywhere.
     */
    fun target(out: FloatArray): Boolean {
        val n = nav ?: return false
        if (mode != GOTO || goal < 0) return false
        out[0] = n.cx(goal) + 0.5f; out[1] = n.cy(goal) + 1f
        if (out.size > 2) out[2] = jobZ
        return true
    }
}


/**
 * The level as the partner sees it: which cells it can stand in, pass through or must never
 * touch, rebuilt from the live world (doors, locks, crates, crumbling rock, platforms, beams).
 */
internal class BotNav(val l: Level, val el: Int, s: Sim) {
    class Edges { val to = IntArray(192); val kind = IntArray(192); val up = IntArray(192); val aim = IntArray(192); val cost = IntArray(192); var n = 0 }

    val W = l.cols; val H = l.rows; val N = W * H
    private val sBlocked = BooleanArray(N); private val sDeadly = BooleanArray(N)
    val blocked = BooleanArray(N); val support = BooleanArray(N); val deadly = BooleanArray(N)
    /** Moving traps can reach here: check before stepping in, and do not linger. */
    val danger = BooleanArray(N)
    /** Not a place to stand still: crumbling rock, trap grates, shock plates. */
    val unrest = BooleanArray(N)
    val spring = BooleanArray(N)
    /** Teleport pad cell -> the cell you come out at (-1: not a pad). */
    val tele = IntArray(N) { -1 }
    /** Cells standing on a moving platform right now -> its index. */
    val plat = IntArray(N) { -1 }
    private val fanOn = BooleanArray(l.fans.size)
    private val landMemo = IntArray(N)
    private val lockCells = (0 until N).filter { l.tiles[it] == T.LOCK }.toIntArray()
    private val tmp = FloatArray(4)

    init {
        val hard = s.diff != Diff.NORMAL
        for (i in 0 until N) {
            val t = l.tiles[i]
            sBlocked[i] = when (t) {
                T.SOLID, T.CONV_L, T.CONV_R, T.SPRING, T.PLASMA, T.GOO, T.VOID, T.ICE, T.CRUMBLE, T.LOCK -> true
                T.FIELD_ION -> el != ION
                T.FIELD_SPORE -> el != SPORE
                else -> false
            }
            sDeadly[i] = t == T.SPIKE || t == T.CEIL_SPIKE || (t == T.HSPIKE && hard)
            unrest[i] = t == T.TRAP || t == T.SHOCK
        }
        for (o in l.lasers) sBlocked[idx(o.x.toInt(), o.y.toInt())] = true
        for (o in l.receivers) sBlocked[idx(o.x.toInt(), o.y.toInt())] = true
        for (i in 0 until N - W) {
            val b = l.tiles[i + W]
            if (!sBlocked[i] && (b == T.PLASMA && el != ION || b == T.GOO && el != SPORE || b == T.VOID)) sDeadly[i] = true
            spring[i] = b == T.SPRING
            if (b == T.CRUMBLE) unrest[i] = true
        }
        buildDanger(s)
        refresh(s)
    }

    fun idx(cx: Int, cy: Int): Int = if (cx in 0 until W && cy in 0 until H) cy * W + cx else -1
    fun cx(i: Int) = i % W
    fun cy(i: Int) = i / W
    fun col(x: Float) = floor(x).toInt().coerceIn(0, W - 1)
    fun row(y: Float) = floor(y).toInt().coerceIn(0, H - 1)
    fun inside(cx: Int, cy: Int) = cx in 0 until W && cy in 0 until H
    /** Free to move through (and not deadly). */
    fun air(cx: Int, cy: Int): Boolean { if (!inside(cx, cy)) return false; val i = cy * W + cx; return !blocked[i] && !deadly[i] }
    fun stand(cx: Int, cy: Int): Boolean { if (!inside(cx, cy)) return false; val i = cy * W + cx; return !blocked[i] && !deadly[i] && support[i] }
    fun fanCell(i: Int): Boolean { val x = cx(i); val y = cy(i); for ((fi, f) in l.fans.withIndex()) if (fanOn[fi] && f.x.toInt() == x && y <= f.y.toInt()) return true; return false }

    /** A cell one can stay in: standable, and not on a spring, in a fan's wind or on a teleport pad (all carry you off). */
    fun restable(x: Int, y: Int): Boolean = stand(x, y) && !spring[y * W + x] && !fanCell(y * W + x) && tele[y * W + x] == -1

    /**
     * A cell to stay in at or below ([x], [y]), else the nearest one around it; -1 if none. With
     * [ride] a spring or a fan's wind counts too (a key hung above one is fetched by riding it).
     */
    fun standNear(x: Int, y: Int, ride: Boolean = false): Int {
        fun ok(cx: Int, cy: Int) = if (ride) stand(cx, cy) else restable(cx, cy)
        for (dy in -1..8) if (ok(x, y + dy)) return idx(x, y + dy)
        for (r in 1..3) for (dy in -r..r + 4) for (dx in intArrayOf(-r, r)) if (ok(x + dx, y + dy)) return idx(x + dx, y + dy)
        return -1
    }

    /** Rebuilds the moving parts of the map from the world. */
    fun refresh(s: Sim) {
        System.arraycopy(sBlocked, 0, blocked, 0, N)
        System.arraycopy(sDeadly, 0, deadly, 0, N)
        for (k in l.crumbles.indices) blocked[l.crumbles[k]] = s.crumbleT[k] >= 0
        for (c in lockCells) blocked[c] = (s.locksOpen shr l.lockGroup[c]) and 1L == 0L
        for (i in l.doors.indices) if (s.doorRect(i, tmp)) mark(tmp[0], tmp[1], tmp[2], tmp[3], blocked)
        for (b in l.boxes.indices) mark(s.bx[b], s.by[b], l.boxes[b].w, l.boxes[b].h, blocked)
        for (i in l.platforms.indices) mark(s.platX(i), s.platY(i), l.platforms[i].w, l.platforms[i].h, blocked)
        // beams that burn now (steady ones; blinking ones are timed by the trial runs)
        l.lasers.forEachIndexed { i, o ->
            if (s.laserLen[i] <= 0f || o.blinkOn > 0f) return@forEachIndexed
            val ddx = when (o.dir) { 0 -> 1f; 2 -> -1f; else -> 0f }; val ddy = when (o.dir) { 1 -> 1f; 3 -> -1f; else -> 0f }
            var d = 0.5f
            while (d < s.laserLen[i] + 0.5f) { val c = idx(floor(o.x + 0.5f + ddx * d).toInt(), floor(o.y + 0.5f + ddy * d).toInt()); if (c >= 0 && !blocked[c]) deadly[c] = true; d += 0.5f }
        }
        // never step on a mine; keep clear of one that is lit
        l.mines.forEachIndexed { i, m ->
            if (s.mineT[i] >= 0) { val c = idx(m.x.toInt(), m.y.toInt()); if (c >= 0) deadly[c] = true }
            if (s.mineT[i] > 0) {
                val r = Diff.mineRadius(s.diff) + 0.4f
                for (cy in floor(m.y + 0.85f - r).toInt()..floor(m.y + 0.85f + r).toInt()) for (cx in floor(m.x + 0.5f - r).toInt()..floor(m.x + 0.5f + r).toInt()) {
                    val c = idx(cx, cy); if (c >= 0 && !blocked[c]) deadly[c] = true
                }
            }
        }
        for (i in 0 until N) {
            if (blocked[i]) { support[i] = false; continue }
            if (i / W + 1 >= H) { support[i] = false; continue }
            val bi = i + W
            support[i] = when (l.tiles[bi]) {
                T.SOLID, T.CONV_L, T.CONV_R, T.ICE, T.ONEWAY, T.SPRING -> true
                T.PLASMA -> el == ION
                T.GOO -> el == SPORE
                T.FIELD_ION -> el != ION
                T.FIELD_SPORE -> el != SPORE
                else -> blocked[bi]
            }
        }
        for ((fi, f) in l.fans.withIndex()) { fanOn[fi] = s.active(f); val c = idx(f.x.toInt(), f.y.toInt()); if (c >= 0) support[c] = true }
        java.util.Arrays.fill(plat, -1)
        for (i in l.platforms.indices) {
            val x0 = s.platX(i); val y0 = s.platY(i); val w = l.platforms[i].w
            val r = floor(y0 - 0.45f).toInt()
            // (the same columns [mark] made solid, so every cell it holds up counts as on it)
            for (c in floor(x0 + 0.15f).toInt()..floor(x0 + w - 0.15f).toInt()) {
                val q = idx(c, r)
                if (q >= 0 && !blocked[q]) { support[q] = true; plat[q] = i }
            }
        }
        java.util.Arrays.fill(landMemo, -2)
        // teleports: stepping onto a pad puts you down by its partner
        java.util.Arrays.fill(tele, -1)
        for (t in l.teleports) {
            val o = l.teleports.firstOrNull { it !== t && it.pair == t.pair } ?: continue
            val c = idx(t.x.toInt(), t.y.toInt()); if (c < 0) continue
            tele[c] = land(o.x.toInt(), o.y.toInt()).let { if (it < 0) -2 else it }
        }
    }

    private fun mark(x: Float, y: Float, w: Float, h: Float, out: BooleanArray) {
        val x0 = floor(x + 0.15f).toInt(); val x1 = floor(x + w - 0.15f).toInt()
        val y0 = floor(y + 0.15f).toInt(); val y1 = floor(y + h - 0.15f).toInt()
        for (cy in y0..y1) for (cx in x0..x1) { val c = idx(cx, cy); if (c >= 0) out[c] = true }
    }

    /** Where you end up falling from ([x], [y]): a cell to stand in, or -1 (death, nowhere). */
    fun land(x: Int, y: Int): Int {
        if (!inside(x, y)) return -1
        val start = y * W + x
        val m = landMemo[start]
        if (m != -2) return m
        var cy = y
        var res = -1
        while (cy < H) {
            val i = cy * W + x
            if (blocked[i] || deadly[i]) { res = -1; break }
            if (support[i]) { res = i; break }
            cy++
        }
        landMemo[start] = res
        return res
    }

    /** Falling from ([x0], [y0]) steering towards [dir]: a column sideways every two rows, at most [cols]. */
    fun drift(x0: Int, y0: Int, dir: Int, cols: Int): Int {
        var x = x0; var y = y0; var moved = 0; var rows = 0
        while (true) {
            if (!air(x, y)) return -1
            if (support[y * W + x]) return y * W + x
            y++; rows++
            if (y >= H) return -1
            if (rows % 2 == 0 && moved < cols && air(x + dir, y - 1) && air(x + dir, y)) { x += dir; moved++ }
        }
    }

    private fun add(e: Edges, from: Int, j0: Int, kind: Int, up: Int, cost0: Int) {
        if (j0 < 0 || j0 == from || e.n >= e.to.size) return
        var j = j0; var cost = cost0
        val tp = tele[j0]
        if (tp == -2) return
        if (tp >= 0) { j = tp; cost += 20 }
        if (j == from) return
        // landing lower costs a little per row, and dangerous or shaky places a little more
        val drop = cy(j) - cy(from)
        if (drop > 0) cost += drop * 2
        if (danger[j]) cost += 14
        if (unrest[j]) cost += 5
        e.to[e.n] = j; e.kind[e.n] = kind; e.up[e.n] = up; e.aim[e.n] = j0; e.cost[e.n] = cost; e.n++
    }

    /** Free cells straight above ([x], [y]), up to three. */
    fun head(x: Int, y: Int): Int { var h = 0; while (h < 3 && air(x, y - 1 - h)) h++; return h }
    /** Columns a leap along a floor carries with [h] free cells overhead. */
    private fun reachFor(h: Int) = when (h) { 0 -> 0; 1 -> 2; 2 -> 3; else -> 4 }

    /** Every place reachable from cell [i] in one move. */
    fun next(i: Int, e: Edges) {
        e.n = 0
        val x = i % W; val y = i / W
        for (d in intArrayOf(-1, 1)) if (air(x + d, y)) add(e, i, land(x + d, y), Bot.E_WALK, 0, 10)
        if (l.tile(x, y + 1) == T.ONEWAY && air(x, y + 2)) add(e, i, land(x, y + 2), Bot.E_DROP, 0, 12)
        var rise = 2
        if (spring[i]) rise = 5
        for ((fi, f) in l.fans.withIndex()) if (fanOn[fi] && f.x.toInt() == x && y <= f.y.toInt()) rise = max(rise, y - (f.y + 0.6f - l.fanReach[fi]).toInt() + 1)
        // (how far a leap carries depends on the headroom: under a low ceiling the head bumps and
        // the leap is short — a two-high corridor allows two columns, not four)
        val lift = rise > 2
        for (up in 1..rise) {
            val peak = y - up
            if (!air(x, peak)) break
            val reach = if (up <= 1) 4 else 3
            add(e, i, land(x, peak), Bot.E_JUMP, up, 20 + 5 * up)
            for (d in intArrayOf(-1, 1)) {
                var hmin = head(x, y)
                for (k in 1..reach) {
                    val tx = x + d * k
                    if (!air(tx, peak)) break
                    if (!lift) {
                        hmin = min(hmin, head(tx, y))
                        if (k > (if (up >= 2) (if (hmin >= 3) 3 else 1) else reachFor(hmin))) break
                    }
                    add(e, i, land(tx, peak), Bot.E_JUMP, up, 22 + 10 * k + 5 * up)
                }
            }
        }
        for (d in intArrayOf(-1, 1)) {
            var hmin = head(x, y)
            for (k in 1..4) {
                val tx = x + d * k
                if (!air(tx, y) && !air(tx, y - 1)) break
                hmin = min(hmin, head(tx, y))
                if (k > reachFor(hmin)) break
                add(e, i, land(tx, y), Bot.E_JUMP, 1, 22 + 10 * k)
            }
        }
        for (d in intArrayOf(-1, 1)) {
            if (air(x + d, y)) for (k in 1..4) add(e, i, drift(x + d, y, d, k), Bot.E_WALK, 0, 10 + 7 * k)
            for (up in 1..2) {
                val peak = y - up
                if (!air(x, peak) || !air(x + d, peak)) break
                for (k in 1..4) add(e, i, drift(x + d, peak, d, k), Bot.E_JUMP, up, 24 + 8 * k + 5 * up)
            }
        }
    }

    /** Where moving traps, guns and beams can reach (worked out once per level). */
    private fun buildDanger(s: Sim) {
        fun box(x0: Float, y0: Float, x1: Float, y1: Float) {
            for (cy in floor(min(y0, y1)).toInt()..floor(max(y0, y1)).toInt()) for (cx in floor(min(x0, x1)).toInt()..floor(max(x0, x1)).toInt()) { val c = idx(cx, cy); if (c >= 0) danger[c] = true }
        }
        fun seg(ax: Float, ay: Float, bx: Float, by: Float, r: Float) {
            val len = max(abs(bx - ax), abs(by - ay)); val n = (len / 0.4f).toInt() + 1
            for (k in 0..n) { val q = k / n.toFloat(); val x = ax + (bx - ax) * q; val y = ay + (by - ay) * q; box(x - r, y - r, x + r, y + r) }
        }
        for (o in l.saws) seg(o.x, o.y, o.x + o.dx, o.y + o.dy, 1.3f)
        for (o in l.pendulums) box(o.x - o.range - 1.2f, o.y, o.x + o.range + 1.2f, o.y + o.range + 1.2f)
        if (s.dronesActive) for (o in l.drones) seg(o.x, o.y, o.x + o.dx, o.y + o.dy, 1.3f)
        for (o in l.firebars) box(o.x - o.range - 1.2f, o.y - o.range - 1.2f, o.x + o.range + 1.2f, o.y + o.range + 1.2f)
        for (o in l.sawArms) box(o.x - o.range - 1.4f, o.y - o.range - 1.4f, o.x + o.range + 1.4f, o.y + o.range + 1.4f)
        for (o in l.spinLasers) {
            for (a in 0 until 72) {
                val an = a * 6.2831855f / 72f
                val len = s.beamLen(o, an)
                seg(o.x, o.y, o.x + kotlin.math.cos(an) * len, o.y + kotlin.math.sin(an) * len, 0.9f)
            }
        }
        for (k in s.stX.indices) seg(s.stX[k], s.stY[k], s.stX[k] + s.stAx[k] * s.stRange[k], s.stY[k] + s.stAy[k] * s.stRange[k], 1.1f)
        for (o in l.lasers) if (o.blinkOn > 0f || o.ch >= 0) {
            val ddx = when (o.dir) { 0 -> 1f; 2 -> -1f; else -> 0f }; val ddy = when (o.dir) { 1 -> 1f; 3 -> -1f; else -> 0f }
            val len = s.rayLen(o.x + 0.5f + ddx * 0.6f, o.y + 0.5f + ddy * 0.6f, ddx, ddy, 40f)
            seg(o.x + 0.5f, o.y + 0.5f, o.x + 0.5f + ddx * (len + 0.6f), o.y + 0.5f + ddy * (len + 0.6f), 0.8f)
        }
        // in sight of an aimed gun or a launcher
        for (o in l.sentries + l.rockets) {
            val gx = o.x + 0.5f; val gy = o.y + 0.5f
            val r = if (o.type == O.SENTRY) 16 else 14
            for (cy in (gy - r).toInt()..(gy + r).toInt()) for (cx in (gx - r).toInt()..(gx + r).toInt()) {
                val c = idx(cx, cy); if (c < 0 || danger[c]) continue
                val tx = cx + 0.5f; val ty = cy + 0.5f
                val dx = tx - gx; val dy = ty - gy
                if (dx * dx + dy * dy > r * r) continue
                // a coarse line of sight (worked out once, for a few hundred cells)
                val steps = (kotlin.math.sqrt(dx * dx + dy * dy) / 0.3f).toInt() + 1
                var clear = true
                for (q in 1 until steps) { val f = q / steps.toFloat(); if (s.bulletStop(gx + dx * f, gy + dy * f)) { clear = false; break } }
                if (clear) danger[c] = true
            }
        }
        for (f in l.fallers) {
            var y = f.y.toInt() + 1
            while (y < H && !sBlocked[y * W + f.x.toInt()]) { val c = idx(f.x.toInt(), y); if (c >= 0) { danger[c] = true; if (f.x.toInt() > 0) danger[c - 1] = true; if (f.x.toInt() < W - 1) danger[c + 1] = true }; y++ }
        }
        for (i in 0 until N) if (l.tiles[i] == T.TRAP || l.tiles[i] == T.SHOCK) danger[i] = true
    }
}
