package kt3

/** Tile kinds. */
object T {
    const val EMPTY = 0
    const val SOLID = 1
    const val PLASMA = 2      // blue pool: safe for Ion, deadly for Spore
    const val GOO = 3         // green pool: safe for Spore, deadly for Ion
    const val VOID = 4        // violet pool: deadly for both
    const val SPIKE = 5       // floor spikes: deadly
    const val FIELD_ION = 6   // barrier only Ion passes
    const val FIELD_SPORE = 7 // barrier only Spore passes
    const val ONEWAY = 8      // thin platform, jump through from below
    const val CRUMBLE = 9     // breaks shortly after being stood on
    const val CONV_L = 10
    const val CONV_R = 11
    const val SPRING = 12
    const val LOCK = 13
    const val CEIL_SPIKE = 14
    const val HSPIKE = 15     // floor spikes that exist only on Hard and Nightmare
    const val ICE = 16        // solid, but slippery
    const val FAKE = 17       // looks exactly like rock — and is not there
    const val TRAP = 18       // a grate in the floor: spikes shoot up a moment after you step on it
    const val SHOCK = 19      // an electrified floor plate, live in pulses

    fun isPool(t: Int) = t == PLASMA || t == GOO || t == VOID
}

/** Object kinds. */
object O {
    const val PLATE = 1
    const val LEVER = 2
    const val BUTTON = 3
    const val DOOR = 4
    const val PLATFORM = 5
    const val BOX = 6
    const val FAN = 7
    const val LASER = 8
    const val RECEIVER = 9
    const val TELEPORT = 10
    const val KEY = 11
    const val GEM = 12
    const val EXIT = 13
    const val DRONE = 14
    const val MINE = 15
    const val CHECKPOINT = 16
    const val FALLER = 17      // a stalactite that drops when someone walks below
    const val SAW = 18         // a spinning blade running on a rail
    const val PENDULUM = 19    // a blade swinging on a chain
}

const val ION = 0
const val SPORE = 1

class ObjDef(
    val type: Int,
    val x: Float, val y: Float, val w: Float, val h: Float,
    val ch: Int = -1,
    val need: Int = 1,
    val invert: Boolean = false,
    val dx: Float = 0f, val dy: Float = 0f,
    val speed: Float = 2f,
    val dir: Int = 0,
    val time: Float = 0f,
    val element: Int = -1,
    val heavy: Boolean = false,
    val initial: Boolean = false,
    var pair: Int = -1,
    val range: Float = 0f,
    val blinkOn: Float = 0f,
    val blinkOff: Float = 0f,
    val phase: Float = 0f,
    /** Teleport look: 0 pad, 1/2 a fake Ion/Spore exit, 3 hidden. */
    var kind: Int = 0,
)

/** A legend entry: how to build an object at a grid cell. */
fun interface Spec { fun build(cx: Int, cy: Int): ObjDef }

class Level(
    val index: Int,
    val name: String,
    val hint: String,
    val world: Int,
    val par: Int,
    val tether: Float,
    val dark: Boolean,
    val tiles: IntArray,
    val spawn: Array<FloatArray>,
    val objs: List<ObjDef>,
    /** Chained by a physical chain: stretching it drags the partner instead of breaking. */
    val rope: Boolean = false,
    val chapter: Int = 0,
) {
    val w = W
    val h = H
    fun tile(cx: Int, cy: Int): Int = if (cx < 0 || cy < 0 || cx >= W || cy >= H) T.SOLID else tiles[cy * W + cx]

    val plates = objs.filter { it.type == O.PLATE }
    val levers = objs.filter { it.type == O.LEVER }
    val buttons = objs.filter { it.type == O.BUTTON }
    val doors = objs.filter { it.type == O.DOOR }
    val platforms = objs.filter { it.type == O.PLATFORM }
    val boxes = objs.filter { it.type == O.BOX }
    val fans = objs.filter { it.type == O.FAN }
    val lasers = objs.filter { it.type == O.LASER }
    val receivers = objs.filter { it.type == O.RECEIVER }
    val teleports = objs.filter { it.type == O.TELEPORT }
    val keys = objs.filter { it.type == O.KEY }
    val gems = objs.filter { it.type == O.GEM }
    val drones = objs.filter { it.type == O.DRONE }
    val mines = objs.filter { it.type == O.MINE }
    val checkpoints = objs.filter { it.type == O.CHECKPOINT }
    val fallers = objs.filter { it.type == O.FALLER }
    val saws = objs.filter { it.type == O.SAW }
    val pendulums = objs.filter { it.type == O.PENDULUM }
    /** Pop-up spike traps and shock plates in grid order. */
    val traps: IntArray = tiles.indices.filter { tiles[it] == T.TRAP }.toIntArray()
    val trapIndex = IntArray(W * H) { -1 }.also { arr -> traps.forEachIndexed { i, c -> arr[c] = i } }
    val exits = Array(2) { e -> objs.first { it.type == O.EXIT && it.element == e } }

    /** Crumble cells in grid order. */
    val crumbles: IntArray = tiles.indices.filter { tiles[it] == T.CRUMBLE }.toIntArray()
    val crumbleIndex = IntArray(W * H) { -1 }.also { arr -> crumbles.forEachIndexed { i, c -> arr[c] = i } }

    /** Lock groups: connected LOCK cells share a group id. */
    val lockGroup = IntArray(W * H) { -1 }
    val lockGroups: Int

    /** Fan wind reach (tiles) above each fan. */
    val fanReach: FloatArray

    init {
        var g = 0
        for (i in tiles.indices) {
            if (tiles[i] != T.LOCK || lockGroup[i] >= 0) continue
            val stack = ArrayDeque<Int>()
            stack.add(i); lockGroup[i] = g
            while (stack.isNotEmpty()) {
                val c = stack.removeLast()
                val cx = c % W; val cy = c / W
                for ((nx, ny) in listOf(cx + 1 to cy, cx - 1 to cy, cx to cy + 1, cx to cy - 1)) {
                    if (nx in 0 until W && ny in 0 until H) {
                        val n = ny * W + nx
                        if (tiles[n] == T.LOCK && lockGroup[n] < 0) { lockGroup[n] = g; stack.add(n) }
                    }
                }
            }
            g++
        }
        lockGroups = g
        fanReach = FloatArray(fans.size) { i ->
            val f = fans[i]
            val cx = f.x.toInt(); var cy = f.y.toInt() - 1
            var reach = 0.5f
            while (cy >= 0 && reach < f.range) {
                val t = tile(cx, cy)
                if (t == T.SOLID || t == T.LOCK || t == T.CRUMBLE || t == T.CONV_L || t == T.CONV_R) break
                reach += 1f; cy--
            }
            reach.coerceAtMost(f.range)
        }
    }

    companion object {
        const val W = 32
        const val H = 18
    }
}

// ---------------------------------------------------------------- legend DSL

fun plate(ch: Int, w: Int = 1) = Spec { x, y -> ObjDef(O.PLATE, x.toFloat(), y.toFloat(), w.toFloat(), 1f, ch = ch) }
fun lever(ch: Int, on: Boolean = false) = Spec { x, y -> ObjDef(O.LEVER, x.toFloat(), y.toFloat(), 1f, 1f, ch = ch, initial = on) }
fun button(ch: Int, time: Float) = Spec { x, y -> ObjDef(O.BUTTON, x.toFloat(), y.toFloat(), 1f, 1f, ch = ch, time = time) }

/** Door anchored at its top-left cell. Vertical doors retract up, wide doors retract right. */
fun door(ch: Int, h: Int = 3, w: Int = 1, need: Int = 1, invert: Boolean = false) =
    Spec { x, y -> ObjDef(O.DOOR, x.toFloat(), y.toFloat(), w.toFloat(), h.toFloat(), ch = ch, need = need, invert = invert) }

/** Moving platform anchored at its top-left cell. ch = -1 moves back and forth forever. */
fun platform(w: Int, dx: Float = 0f, dy: Float = 0f, ch: Int = -1, speed: Float = 2f, need: Int = 1, invert: Boolean = false) =
    Spec { x, y -> ObjDef(O.PLATFORM, x.toFloat(), y.toFloat(), w.toFloat(), 0.5f, ch = ch, dx = dx, dy = dy, speed = speed, need = need, invert = invert) }

fun fan(ch: Int = -1, range: Float = 7f, invert: Boolean = false) =
    Spec { x, y -> ObjDef(O.FAN, x.toFloat(), y.toFloat(), 1f, 1f, ch = ch, range = range, invert = invert) }

/** dir: 0 right, 1 down, 2 left, 3 up. */
fun laser(dir: Int, ch: Int = -1, invert: Boolean = false, on: Float = 0f, off: Float = 0f, phase: Float = 0f) =
    Spec { x, y -> ObjDef(O.LASER, x.toFloat(), y.toFloat(), 1f, 1f, ch = ch, dir = dir, invert = invert, blinkOn = on, blinkOff = off, phase = phase) }

/** A floor mine: stepping on it starts a short fuse, then it explodes. */
fun mine() = Spec { x, y -> ObjDef(O.MINE, x.toFloat(), y.toFloat(), 1f, 1f) }

/** A patrolling guard that kills on touch (Hard and Nightmare). Moves back and forth by (dx, dy) tiles. */
fun drone(dx: Float = 0f, dy: Float = 0f, speed: Float = 2f, phase: Float = 0f) =
    Spec { x, y -> ObjDef(O.DRONE, x + 0.5f, y + 0.5f, 0f, 0f, dx = dx, dy = dy, speed = speed, phase = phase) }

fun receiver(ch: Int) = Spec { x, y -> ObjDef(O.RECEIVER, x.toFloat(), y.toFloat(), 1f, 1f, ch = ch) }
fun teleport() = Spec { x, y -> ObjDef(O.TELEPORT, x.toFloat(), y.toFloat(), 1f, 1f) }

/** A portal that looks exactly like the real exit of [element] — and throws you to its partner (same char, appearing later in the map, hidden). */
fun fakeExit(element: Int) = Spec { x, y -> ObjDef(O.TELEPORT, x.toFloat(), y.toFloat(), 1f, 1f, kind = 1 + element) }

/** Like [fakeExit], but the visible arch is the one appearing later in the map and the earlier one is hidden. */
fun fakeExitLow(element: Int) = Spec { x, y -> ObjDef(O.TELEPORT, x.toFloat(), y.toFloat(), 1f, 1f, kind = 5 + element) }

/** A blade on a rail: runs back and forth by (dx, dy). Always active, on every difficulty. */
fun saw(dx: Float = 0f, dy: Float = 0f, speed: Float = 3f, phase: Float = 0f) =
    Spec { x, y -> ObjDef(O.SAW, x + 0.5f, y + 0.5f, 0f, 0f, dx = dx, dy = dy, speed = speed, phase = phase) }

/** A blade on a chain hanging from this cell: swings by [amp] radians either side, [period] seconds a full swing. */
fun pendulum(len: Float = 3f, amp: Float = 1f, period: Float = 2.4f, phase: Float = 0f) =
    Spec { x, y -> ObjDef(O.PENDULUM, x + 0.5f, y + 0.5f, 0f, 0f, range = len, time = amp, speed = period, phase = phase) }

class LevelBuilder(val index: Int) {
    var name = ""
    var hint = ""
    var world = 0
    var par = 90
    var tether = 0f
    var rope = false
    var chapter = 0
    var dark = false
    var map = ""
    val legend = HashMap<Char, Spec>()
    infix fun Char.to(s: Spec) { legend[this] = s }

    fun build(): Level {
        val rows = map.trimIndent().lines().filter { it.isNotBlank() }
        require(rows.size == Level.H) { "Level ${index + 1} '$name': ${rows.size} rows, need ${Level.H}" }
        rows.forEachIndexed { i, r -> require(r.length == Level.W) { "Level ${index + 1} '$name' row $i: length ${r.length}, need ${Level.W}: '$r'" } }
        val tiles = IntArray(Level.W * Level.H)
        val objs = ArrayList<ObjDef>()
        val spawn = Array(2) { FloatArray(2) }
        val found = BooleanArray(4)
        val pairs = HashMap<Char, Int>()
        val firstOf = HashMap<Char, ObjDef>()
        var pairId = 0
        for (cy in 0 until Level.H) for (cx in 0 until Level.W) {
            val c = rows[cy][cx]
            val t = when (c) {
                '#' -> T.SOLID
                'I' -> T.PLASMA
                'G' -> T.GOO
                'X' -> T.VOID
                '^' -> T.SPIKE
                'v' -> T.CEIL_SPIKE
                'i' -> T.FIELD_ION
                's' -> T.FIELD_SPORE
                '=' -> T.ONEWAY
                'C' -> T.CRUMBLE
                '<' -> T.CONV_L
                '>' -> T.CONV_R
                'J' -> T.SPRING
                'L' -> T.LOCK
                '!' -> T.HSPIKE
                'Z' -> T.ICE
                '?' -> T.FAKE
                '%' -> T.TRAP
                'W' -> T.SHOCK
                else -> T.EMPTY
            }
            tiles[cy * Level.W + cx] = t
            val fx = cx.toFloat(); val fy = cy.toFloat()
            when (c) {
                '.', ' ', '#', 'I', 'G', 'X', '^', 'v', 'i', 's', '=', 'C', '<', '>', 'J', 'L', '!', 'Z', '?', '%', 'W' -> {}
                'Y' -> objs += ObjDef(O.FALLER, fx, fy, 1f, 1f)
                'P' -> { spawn[ION][0] = fx + 0.5f; spawn[ION][1] = fy + 1f; found[0] = true }
                'Q' -> { spawn[SPORE][0] = fx + 0.5f; spawn[SPORE][1] = fy + 1f; found[1] = true }
                'A' -> { objs += ObjDef(O.EXIT, fx, fy - 1f, 1f, 2f, element = ION); found[2] = true }
                'B' -> { objs += ObjDef(O.EXIT, fx, fy - 1f, 1f, 2f, element = SPORE); found[3] = true }
                'a' -> objs += ObjDef(O.GEM, fx, fy, 1f, 1f, element = ION)
                'b' -> objs += ObjDef(O.GEM, fx, fy, 1f, 1f, element = SPORE)
                'K' -> objs += ObjDef(O.BOX, fx + 0.02f, fy + 0.04f, 0.96f, 0.96f)
                'H' -> objs += ObjDef(O.BOX, fx + 0.02f, fy + 0.04f, 0.96f, 0.96f, heavy = true)
                'k' -> objs += ObjDef(O.KEY, fx, fy, 1f, 1f)
                'c' -> objs += ObjDef(O.CHECKPOINT, fx, fy, 1f, 1f)
                else -> {
                    val spec = legend[c] ?: error("Level ${index + 1} '$name': unknown char '$c' at $cx,$cy")
                    val o = spec.build(cx, cy)
                    if (o.type == O.TELEPORT) {
                        val p = pairs[c]
                        if (p == null) { pairs[c] = pairId; o.pair = pairId; pairId++; firstOf[c] = o; if (o.kind in 5..6) o.kind = 3 }
                        else { o.pair = p; if (o.kind in 1..2) o.kind = 3 else if (o.kind in 5..6) o.kind -= 4 }
                    }
                    objs += o
                }
            }
        }
        require(found.all { it }) { "Level ${index + 1} '$name': missing spawn or exit" }
        return Level(index, name, hint, world, par, tether, dark, tiles, spawn, objs, rope, chapter)
    }
}

fun level(index: Int, block: LevelBuilder.() -> Unit): Level = LevelBuilder(index).apply(block).build()
