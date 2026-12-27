package kt3

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

object Key {
    const val LEFT = 1
    const val RIGHT = 2
    const val JUMP = 3
    const val LEFT2 = 4
    const val RIGHT2 = 5
    const val JUMP2 = 6
    const val BACK = 7
    const val OK = 8
    const val DOWN = 9
    const val DOWN2 = 10
}

private class Pointer(var x: Float, var y: Float, val sx: Float, val sy: Float, val t: Long) {
    var moved = false
    var pinched = false
    var pendingButton = 0
}

private class Hit(val x: Float, val y: Float, val w: Float, val h: Float, val action: () -> Unit)

/** The whole game UI: menus, network screens, lobby, level select and gameplay. */
class App(val platform: Platform) {
    enum class Screen { MAIN, NETWORK, HOSTING, CONNECTING, LOBBY, LEVELS, GAME, SETTINGS, CHARS, CONTROLS, SHOP }

    var screen = Screen.MAIN
    private var time = 0f
    private var acc = 0f
    private val renderer = Renderer()
    private val menuRenderer = Renderer()

    // input
    private val pointers = HashMap<Int, Pointer>()
    private val taps = ArrayList<FloatArray>()
    private val keys = HashSet<Int>()
    private val keyPresses = ArrayList<Int>()
    // A render frame can be shorter than a simulation tick. Consume these only in gameInput.
    private var queuedTouchBits = 0
    private var queuedKeyBits = 0
    private var hits = ArrayList<Hit>()
    private var nextHits = ArrayList<Hit>()
    private var scroll = 0f

    // settings / progress
    var playerName = platform.prefGet("name") ?: platform.deviceName().take(16)
    var soundOn = platform.prefGet("sound") != "0"
    var musicOn = platform.prefGet("music") != "0"
    var vibrateOn = platform.prefGet("vibrate") != "0"
    /** WAIT / GO / JUMP timers over the players for moving hazards. */
    var hintsOn = platform.prefGet("hints") != "0"
    var controlScale = (platform.prefGet("ctrl") ?: "1.0").toFloatOrNull() ?: 1f
    var gfxQuality = (platform.prefGet("gfx") ?: "0").toIntOrNull()?.coerceIn(0, 1) ?: 0
    var showFps = platform.prefGet("fps") == "1"
    /** Post-processing intensity: 0 = off, 1 = soft, 2 = normal. */
    var glowLevel = (platform.prefGet("glow") ?: "2").toIntOrNull()?.coerceIn(0, 2) ?: 2
    private var frameSeconds = 1f / 60f
    /** Accent colour of the current world, used by the GPU colour grade. */
    var tint = Pal.THEMES[0].top
        private set
    var difficulty = (platform.prefGet("diff") ?: "1").toIntOrNull()?.coerceIn(0, 2) ?: Diff.HARD
    /** Preferred look for each team on this device. */
    val mySkin = IntArray(2) { (platform.prefGet("skin$it") ?: "0").toIntOrNull()?.coerceIn(0, Skins.COUNT - 1) ?: 0 }
    val nightmare = BooleanArray(60) { platform.prefGet("nm$it") == "1" }
    var unlocked = (platform.prefGet("unlocked") ?: "0").toIntOrNull() ?: 0
    /** Chapter 2 progress, as a global level index (30..59); its first level is always open. */
    var unlocked2 = ((platform.prefGet("unlocked2") ?: "30").toIntOrNull() ?: 30).coerceIn(30, 59)
    val stars = IntArray(60) { (platform.prefGet("stars$it") ?: "0").toIntOrNull() ?: 0 }
    val bestTime = IntArray(60) { (platform.prefGet("time$it") ?: "0").toIntOrNull() ?: 0 }
    // ------------------------------------------------------------------ gems as currency
    /** Each character's own purse: Ion keeps the blue gems, Spore the green ones. */
    val wallet = IntArray(2) { (platform.prefGet("wallet$it") ?: "0").toIntOrNull() ?: 0 }
    private fun gemOwned(level: Int, i: Int) = platform.prefGet("gem${level}_$i") == "1"
    private var lastGems = 0L
    private val earned = IntArray(2)
    private fun addToWallet(who: Int, n: Int) { wallet[who] = (wallet[who] + n).coerceAtLeast(0); platform.prefPut("wallet$who", "${wallet[who]}") }

    /** The shop before the next level. */
    private var shopNext = -1
    private val shopPerks = Perks()
    private val shopReady = BooleanArray(2)

    /** Level select page: 0 = chapter 1, 1 = chapter 2. */
    private var chapter = 0

    private fun isOpen(i: Int) = if (i < 30) i <= maxUnlocked() else i <= unlocked2
    private fun unlockAfter(i: Int) {
        if (i < 29 && i + 1 > unlocked) { unlocked = i + 1; platform.prefPut("unlocked", "$unlocked") }
        if (i == 29 && unlocked < 29) { unlocked = 29; platform.prefPut("unlocked", "29") }
        if (i in 30 until 59 && i + 1 > unlocked2) { unlocked2 = i + 1; platform.prefPut("unlocked2", "$unlocked2") }
    }

    // networking state
    private var netTab = 0
    private var selectedIface = platform.prefGet("iface") ?: ""
    private val discovery = LanDiscovery()
    private var listener: HostListener? = null
    private var beacon: Beacon? = null
    private var hostViaTailscale = false
    private var connectError = ""
    private var connectThread: Thread? = null
    @Volatile private var pendingConn: Connection? = null
    @Volatile private var pendingConnError: String? = null
    private var tsStatus = TsStatus()
    private var tsPollT = 0f
    private var tsStarted = false
    private var netsCache: List<NetIface> = emptyList()
    private var netsT = 99f
    private var wifiName: String? = null

    // session
    private var session: Session? = null
    private var lobbyLevel = 0
    private var hintT = 0f
    private var paused = false
        set(value) {
            if (value != field) clearQueuedActions()
            field = value
        }
    private var winShownFor = -1
    private var lastPhase = Sim.PLAY
    private var deathFlash = 0f
    private var message = ""
    private var messageT = 0f

    // ------------------------------------------------------------------ 3D mode
    /** Solo: play in 3D (switched in the main menu). Online the host's choice holds for the whole session. */
    var mode3d = platform.prefGet("mode3d") == "1"
    /** 3D graphics: 0 auto, 1 low, 2 medium, 3 high. */
    var quality3d = (platform.prefGet("q3d") ?: "0").toIntOrNull()?.coerceIn(0, 3) ?: 0
    /** 3D camera: 0 free (you turn it, like in big shooters), 1 from the side, 2 behind the hero (turns round by itself). */
    var cam3dStyle = (platform.prefGet("cam3d") ?: "0").toIntOrNull()?.coerceIn(0, 2) ?: 0
    /** How fast a drag turns the free camera: 0 slow, 1 normal, 2 fast. */
    var camSens = (platform.prefGet("cam_sens") ?: "1").toIntOrNull()?.coerceIn(0, 2) ?: 1
    /** Solo: the hero you play (the partner AI takes the other). */
    var soloHero = (platform.prefGet("solo_me") ?: "0").toIntOrNull()?.coerceIn(0, 1) ?: 0
    /** 3D frame generation: 0 auto (when the phone cannot hold the screen's rate), 1 on, 2 off. */
    var frameGen3d = (platform.prefGet("fg3d") ?: "0").toIntOrNull()?.coerceIn(0, 2) ?: 0
    /** Frame rate: false — as fast as the screen refreshes (90/120/144 Hz), true — at most 60. */
    var cap60 = platform.prefGet("fps60") == "1"
    /** The screen's refresh rate (set by the platform); the 3D renderer paces its resolution to it. */
    @Volatile var displayHz = 60f
    /** The same budget for the render loop, 2D effects and the 3D quality controller. */
    val renderHz: Float get() = FrameCadence.targetHz(displayHz, cap60, active3d && halfRate3d)
    /** Camera, particles and animation of the 3D view (drawn by [frame3d]). */
    val view3 = View3D()
    private var r3: Render3D? = null
    /** The 3D renderer failed on this device: the game falls back to 2D. */
    private var broken3d = false
    private val pick3 = FloatArray(3)
    private var warned3d = false
    /** Danger stretches of floor for the rhythm hints, drawn in the 3D world. */
    private val hintStrips = ArrayList<FloatArray>()
    /** Fingers that look around (3D): id -> last x, y. */
    private val lookers = HashMap<Int, FloatArray>()
    private var pinchD = 0f

    /** This device can show the 3D mode at all. */
    val can3d get() = platform.supports3d && !broken3d
    /** The current session is shown in 3D on this device. */
    private val draw3d get() = session?.view3d == true && can3d
    /** True while the 3D world is drawn under the interface (by [frame3d]). */
    val active3d get() = screen == Screen.GAME && draw3d && session?.sim != null

    init {
        renderer.asyncBake = true
        platform.music(musicOn)
        platform.setGraphics(gfxQuality)
        platform.setGlow(glowLevel)
        // synthesise material textures in the background so levels open without a hitch
        Thread {
            // the chosen characters first (they appear on the main menu), then the rest
            for (who in 0..1) { val sk = (platform.prefGet("skin$who")?.toIntOrNull() ?: 0).coerceIn(0, Skins.COUNT - 1); bakeChar(who, sk) }
            for (who in 0..1) for (sk in 0 until Skins.COUNT) bakeChar(who, sk)
            for (w in 0..4) { Materials.get("rock$w", TileBaker.TEX); Materials.get("wall$w", TileBaker.TEX) }
            for (n in listOf("wood", "steel", "plate")) TileBaker.objectPixels(n, 96)
        }.apply { isDaemon = true; priority = Thread.MIN_PRIORITY; start() }
        lobbyLevel = unlocked.coerceIn(0, 29)
        chapter = (platform.prefGet("chapter") ?: "0").toIntOrNull()?.coerceIn(0, 1) ?: 0
        // the 3D materials are synthesised once; do it early so the first 3D level opens sooner
        if (platform.supports3d) Thread { MatTex.get() }.apply { isDaemon = true; priority = Thread.MIN_PRIORITY; start() }
    }

    private fun bakeChar(who: Int, skin: Int) {
        for (part in 0 until CharArt.PARTS) for (far in listOf(false, true)) CharArt.part(who, skin, part, far)
    }

    // ================================================================== input API
    fun touchDown(id: Int, x: Float, y: Float) {
        val p = Pointer(x, y, x, y, System.currentTimeMillis())
        pointers[id] = p
        if (screen == Screen.CONTROLS && y > editorTop) {
            val b = overBtn(x, y) ?: overStick(x, y)
            if (b != null) { dragId = id; dragKey = b.key; selectedKey = b.key; dragDx = b.x - x; dragDy = b.y - y; editorDirty = true }
        }
        val btn = if (screen == Screen.GAME) overBtn(x, y) else null
        if (btn != null && !paused) {
            p.pendingButton = btn.bit
            // Jump, drop and shield stay held by the finger that pressed them, wherever it slides.
            if (btn.kind >= 2) holders[id] = btn.key
        }
        if (screen == Screen.GAME && stickOn && btn == null) {
            val who = stickZone(x, y)
            if (who >= 0) stickOrigin[id] = if (dpadOn) dpad().let { floatArrayOf(it.x, it.y, who.toFloat()) } else floatArrayOf(x, y, who.toFloat())
        }
        // 3D: a finger on the free part of the screen looks around, two fingers zoom
        if (active3d && !paused && y > lastH * 0.09f && stickOrigin[id] == null && btn == null) {
            lookers[id] = floatArrayOf(x, y)
            if (lookers.size == 2) pinchD = lookerDist()
            // A stationary finger anchors the pinch and must not send a command on release.
            if (lookers.size >= 2) for (finger in lookers.keys) pointers[finger]?.pinched = true
        }
    }
    private fun lookerDist(): Float {
        val v = lookers.values.toList(); if (v.size < 2) return 0f
        val dx = v[0][0] - v[1][0]; val dy = v[0][1] - v[1][1]
        return kotlin.math.sqrt(dx * dx + dy * dy)
    }
    fun touchMove(id: Int, x: Float, y: Float) {
        val p = pointers[id] ?: return
        if (id == dragId && screen == Screen.CONTROLS) {
            val k = dragKey ?: return
            val o = ctlOverride[k] ?: floatArrayOf(0f, 0f, 1f)
            o[0] = ((x + dragDx) / lastW).coerceIn(0.03f, 0.97f); o[1] = ((y + dragDy) / lastH).coerceIn(0.1f, 0.97f)
            ctlOverride[k] = o
            p.moved = true; p.x = x; p.y = y
            return
        }
        if (abs(x - p.sx) + abs(y - p.sy) > 24f) p.moved = true
        if (screen == Screen.LEVELS || screen == Screen.NETWORK) { scroll += (y - p.y) }
        val lk = lookers[id]
        if (lk != null && active3d) {
            if (lookers.size >= 2) {
                lk[0] = x; lk[1] = y
                val d = lookerDist()
                if (pinchD > 1f && d > 1f) view3.cam.pinch(d / pinchD)
                pinchD = d
            } else if (p.moved) {
                view3.cam.drag((x - lk[0]) / lastW.coerceAtLeast(1f), (y - lk[1]) / lastH.coerceAtLeast(1f))
                lk[0] = x; lk[1] = y
            }
        } else if (active3d && p.moved && holders.containsKey(id)) {
            // a thumb sliding off a held button turns the camera: jump and look round at once
            view3.cam.drag((x - p.x) / lastW.coerceAtLeast(1f), (y - p.y) / lastH.coerceAtLeast(1f))
        }
        p.x = x; p.y = y
    }
    fun touchUp(id: Int, x: Float, y: Float) {
        stickOrigin.remove(id)?.let { latch[it[2].toInt()][4] = 0f }
        val held = holders.remove(id)
        if (lookers.remove(id) != null && lookers.size < 2) pinchD = 0f
        if (id == dragId) { dragId = -1; dragKey = null; saveControls() }
        val p = pointers.remove(id) ?: return
        // Only a release before the first sample creates a pulse. A cancel never does.
        if (held != null || !p.moved) queuedTouchBits = queuedTouchBits or p.pendingButton
        if (!p.moved && !p.pinched && System.currentTimeMillis() - p.t < 600) taps.add(floatArrayOf(p.sx, p.sy))
    }
    fun touchCancel(id: Int) { pointers.remove(id); stickOrigin.remove(id)?.let { latch[it[2].toInt()][4] = 0f }; lookers.remove(id); holders.remove(id); if (id == dragId) { dragId = -1; dragKey = null } }
    fun keyDown(k: Int) {
        if (!keys.add(k)) return
        if (k == Key.BACK) keyPresses.add(k)
        if (screen == Screen.GAME && !paused) {
            for ((code, bit) in keyMap) if (code == k) queuedKeyBits = queuedKeyBits or bit
        }
    }
    fun keyUp(k: Int) { keys.remove(k) }
    fun back() = keyPresses.add(Key.BACK)

    fun onPause() {
        if (screen != Screen.GAME) return
        if (session?.mode == Session.LOCAL) paused = true else clearQueuedActions()
    }

    // ================================================================== update
    /** True while the game world is on screen (only then GPU post-processing is worth it). */
    val showsWorld get() = screen == Screen.GAME

    /** Draws one frame. The world goes to [g]; menus, HUD and text go to [ui] (crisp, unprocessed). */
    fun frame(g: Gfx, dt: Float, ui: Gfx = g) {
        val d = dt.coerceIn(0f, 0.1f)
        // Frame durations average correctly when 60 fps spans alternating ticks on a 90 Hz display.
        if (dt > 0f) frameSeconds += (dt.coerceAtLeast(0.001f) - frameSeconds) * 0.05f
        time += d
        acc += d
        var steps = 0
        while (acc >= Phys.DT && steps < 5) { fixedTick(g); acc -= Phys.DT; steps++ }
        if (steps == 5) acc = 0f
        renderer.alpha = if (paused && session?.mode == Session.LOCAL) 1f else (acc / Phys.DT).coerceIn(0f, 1f)
        if (active3d) {
            val s = session!!; val sim = s.sim!!
            view3.alpha = renderer.alpha
            view3.cam.style = cam3dStyle
            view3.cam.sens = when (camSens) { 0 -> 0.65f; 2 -> 1.5f; else -> 1f }
            view3.cam.aspect = g.width / g.height.coerceAtLeast(1f)
            view3.update(sim, if (paused && s.mode == Session.LOCAL) 0f else d, time, s.localIdx)
        }
        handleTaps()
        render(g, ui, d)
        dripSounds()
        updateLoops(d)
    }

    private fun sfx(id: Int, vol: Float = 1f, pitch: Float = 1f, pan: Float = 0f) { if (soundOn && id >= 0) platform.playSound(id, vol, pitch, pan) }

    // ------------------------------------------------------------------ positional / looping sound

    /** Who we listen from: our own character online, the middle of the pair on one screen. */
    private fun listener(sim: Sim, out: FloatArray) {
        val me = session?.localIdx ?: -1
        if (me in 0..1) { out[0] = sim.px[me] + Phys.PW / 2; out[1] = sim.py[me] + Phys.PH / 2 }
        else { out[0] = (sim.px[0] + sim.px[1]) / 2 + Phys.PW / 2; out[1] = (sim.py[0] + sim.py[1]) / 2 + Phys.PH / 2 }
    }
    private val lis = FloatArray(2)

    /** Stereo position of a world point: left/right of the listener, softened. */
    private fun panAt(x: Float) = ((x - lis[0]) / 10f).coerceIn(-0.75f, 0.75f)

    /** Distance attenuation: full within ~1.5 tiles, fading out by [range]. */
    private fun near(d: Float, range: Float) = (1f - ((d - 1.5f) / range).coerceIn(0f, 1f)).let { it * it }

    private val loopIds = intArrayOf(Sfx.LASER_HUM, Sfx.FAN, Sfx.DRONE)
    private val loopHandle = intArrayOf(-1, -1, -1)
    private val loopTarget = FloatArray(3); private val loopPanT = FloatArray(3)
    private val loopVol = FloatArray(3); private val loopPan = FloatArray(3)
    private var laserWas = BooleanArray(0)

    private fun segDist(px: Float, py: Float, ax: Float, ay: Float, bx: Float, by: Float, out: FloatArray): Float {
        val dx = bx - ax; val dy = by - ay; val l2 = dx * dx + dy * dy
        val t = if (l2 < 1e-6f) 0f else (((px - ax) * dx + (py - ay) * dy) / l2).coerceIn(0f, 1f)
        out[0] = ax + dx * t; out[1] = ay + dy * t
        val ex = px - out[0]; val ey = py - out[1]
        return kotlin.math.sqrt(ex * ex + ey * ey)
    }
    private val segTmp = FloatArray(2)

    /** Sets the target loudness of the ambient loops from what is around the listener. */
    private fun environmentSounds(sim: Sim) {
        listener(sim, lis)
        for (k in 0..2) { loopTarget[k] = 0f; loopPanT[k] = 0f }
        // lasers: an electric hum near the beams, a zap when a beam switches on
        if (laserWas.size != sim.level.lasers.size) laserWas = BooleanArray(sim.level.lasers.size)
        var best = 0f
        sim.level.lasers.forEachIndexed { i, o ->
            val len = sim.laserLen[i]
            val on = len > 0f
            val ddx = when (o.dir) { 0 -> 1f; 2 -> -1f; else -> 0f }; val ddy = when (o.dir) { 1 -> 1f; 3 -> -1f; else -> 0f }
            val ax = o.x + 0.5f + ddx * 0.5f; val ay = o.y + 0.5f + ddy * 0.5f
            val d = segDist(lis[0], lis[1], ax, ay, ax + ddx * len, ay + ddy * len, segTmp)
            if (on) {
                val v = near(d, 9f) * 0.55f + near(abs(lis[0] - o.x) + abs(lis[1] - o.y), 12f) * 0.15f
                if (v > best) { best = v; loopPanT[0] = panAt(segTmp[0]) }
                if (!laserWas[i]) sfx(Sfx.LASER_ON, 0.15f + 0.7f * near(d, 10f), 0.95f + 0.1f * sndRnd.nextFloat(), panAt(segTmp[0]))
            }
            laserWas[i] = on
        }
        for (o in sim.level.spinLasers) {
            val dx = o.x - lis[0]; val dy = o.y - lis[1]
            val v = near(kotlin.math.sqrt(dx * dx + dy * dy), 11f) * 0.5f
            if (v > best) { best = v; loopPanT[0] = panAt(o.x) }
        }
        loopTarget[0] = best
        // fans: rushing air
        best = 0f
        sim.level.fans.forEachIndexed { i, f ->
            if (!sim.active(f)) return@forEachIndexed
            val top = f.y + 0.6f - sim.level.fanReach[i]
            val d = segDist(lis[0], lis[1], f.x + 0.5f, f.y + 0.6f, f.x + 0.5f, top, segTmp)
            val v = near(d, 8f) * 0.6f
            if (v > best) { best = v; loopPanT[1] = panAt(segTmp[0]) }
        }
        loopTarget[1] = best
        // drones: hovering rotors
        best = 0f
        if (sim.dronesActive) for (i in sim.level.drones.indices) {
            val dx = sim.droneX(i) + 0.5f - lis[0]; val dy = sim.droneY(i) + 0.5f - lis[1]
            val v = near(kotlin.math.sqrt(dx * dx + dy * dy), 9f) * 0.5f
            if (v > best) { best = v; loopPanT[2] = panAt(sim.droneX(i) + 0.5f) }
        }
        // spinning blades, roaring fire chains and rockets in flight share the whirr
        fun whirr(x: Float, y: Float, r: Float, k: Float) {
            val dx = x - lis[0]; val dy = y - lis[1]
            val v = near(kotlin.math.sqrt(dx * dx + dy * dy), r) * k
            if (v > best) { best = v; loopPanT[2] = panAt(x) }
        }
        for (o in sim.level.sawArms) whirr(o.x, o.y, 9f + o.range, 0.55f)
        for (o in sim.level.firebars) whirr(o.x, o.y, 7f + o.range, 0.4f)
        sim.level.rockets.indices.forEach { if (sim.rkLife[it] > 0) whirr(sim.rkX[it], sim.rkY[it], 12f, 0.6f) }
        loopTarget[2] = best
    }

    /** Newly picked gems pay into their owner's purse — but only the first time ever. */
    private fun payForGems(s: Session, sim: Sim) {
        val fresh = sim.gems and lastGems.inv()
        lastGems = sim.gems
        if (fresh == 0L) return
        sim.level.gems.forEachIndexed { i, o ->
            if ((fresh shr i) and 1L == 0L) return@forEachIndexed
            if (gemOwned(sim.level.index, i)) return@forEachIndexed
            platform.prefPut("gem${sim.level.index}_$i", "1")
            val who = o.element.coerceIn(0, 1)
            if (s.mode == Session.LOCAL || who == s.localIdx) {
                addToWallet(who, 1); earned[who]++
                sfx(Sfx.COIN, 0.7f)
            }
        }
    }

    private fun dripSounds() {
        if (draw3d) return
        val sim = session?.sim ?: return
        val fl = renderer.flora ?: return
        if (screen != Screen.GAME || fl.level !== sim.level || fl.landed.isEmpty()) return
        listener(sim, lis)
        for (d in fl.landed) {
            val dist = kotlin.math.sqrt((d[0] - lis[0]) * (d[0] - lis[0]) + (d[1] - lis[1]) * (d[1] - lis[1]))
            val v = 0.08f + 0.35f * near(dist, 14f)
            sfx(Sfx.DRIP, v, 0.85f + 0.3f * sndRnd.nextFloat(), panAt(d[0]))
        }
    }

    private fun updateLoops(dt: Float) {
        val inGame = soundOn && screen == Screen.GAME && !(paused && session?.mode == Session.LOCAL) && session?.sim != null
        for (k in 0..2) {
            if (!inGame) loopTarget[k] = 0f
            loopVol[k] += (loopTarget[k] - loopVol[k]) * min(1f, dt * 6f)
            loopPan[k] += (loopPanT[k] - loopPan[k]) * min(1f, dt * 6f)
            if (loopVol[k] > 0.005f && loopHandle[k] < 0) loopHandle[k] = platform.loopStart(loopIds[k])
            if (loopHandle[k] >= 0) {
                platform.loopSet(loopHandle[k], loopVol[k], loopPan[k], 1f)
                if (loopVol[k] <= 0.002f && loopTarget[k] <= 0f) { platform.loopStop(loopHandle[k]); loopHandle[k] = -1 }
            }
        }
    }

    private fun fixedTick(g: Gfx) {
        val now = System.currentTimeMillis()
        // async connection results
        pendingConn?.let { c -> pendingConn = null; onConnected(c, Session.CLIENT) }
        pendingConnError?.let { e -> pendingConnError = null; connectError = e; screen = Screen.NETWORK }
        listener?.let { l -> l.accepted?.let { c -> if (session == null) onConnected(c, Session.HOST) } }

        if (screen == Screen.NETWORK || screen == Screen.HOSTING) {
            netsT += Phys.DT
            if (netsT > 3f) { netsT = 0f; netsCache = platform.networks(); wifiName = platform.wifiName() }
        }
        val ts = platform.tailscale
        if (ts != null && tsStarted) {
            tsPollT += Phys.DT
            if (tsPollT > 1f) { tsPollT = 0f; Thread { tsStatus = ts.status() }.start() }
        }

        val s = session ?: return
        s.poll(now)
        if (s.mode == Session.HOST && s.roleRequest >= 0) {
            val want = s.roleRequest; s.roleRequest = -1
            if (want in 0..1 && s.hostRole == want) { s.hostRole = 1 - want; s.skins[s.hostRole] = mySkin[s.hostRole]; s.sendLobby(lobbyLevel) }
        }
        if (s.lobbyChanged) {
            s.lobbyChanged = false
            if (s.mode == Session.HOST) s.sendLobby(lobbyLevel)
            else if (s.mode == Session.CLIENT) { val me = s.localIdx; if (s.skins[me] != mySkin[me]) s.sendSkin(me, mySkin[me]) }
        }
        if (s.mode == Session.CLIENT && s.startRequested >= 0) {
            val idx = s.startRequested; s.startRequested = -1
            beginLevel(idx)
        }
        if (s.mode == Session.CLIENT && s.shopRequested >= 0) { openShop(s.shopRequested); s.shopRequested = -1 }
        // host: both have shopped — off we go
        if (s.mode == Session.HOST && screen == Screen.SHOP && shopReady[s.localIdx] && s.remoteReady) startFromShop()
        if (s.toLobby) { s.toLobby = false; if (s.mode == Session.CLIENT) { screen = Screen.LOBBY; s.sim = null } }
        for (m in s.marks) { val pg = Ping(m[0], m[1], m[2].toInt(), z = m.getOrElse(3) { 0f }); if (draw3d) view3.pings.add(pg) else renderer.pings.add(pg); sfx(Sfx.PING, 0.7f) }
        s.marks.clear()

        if (screen != Screen.GAME || s.sim == null) return
        if (paused && s.mode == Session.LOCAL) return
        gameInput(g)
        s.tick(inBits[0])
        val sim = s.sim ?: return
        for (e in s.events) {
            val type = e[0].toInt()
            if (draw3d) view3.onEvent(type, e[1], e[2], e[3].toInt(), e.getOrElse(4) { Float.NaN }) else renderer.onEvent(type, e[1], e[2], e[3].toInt())
            val who = e[3].toInt()
            val vol = if (type == Ev.JUMP || type == Ev.LAND) (if (s.localIdx < 0 || who == s.localIdx) 0.6f else 0.35f) else 1f
            // natural variation (no two jumps sound alike), stereo position and distance
            listener(sim, lis)
            val ex = e[1]; val ey = e[2]
            val dist = kotlin.math.sqrt((ex - lis[0]) * (ex - lis[0]) + (ey - lis[1]) * (ey - lis[1]))
            // guns and impacts are only heard nearby: a big level is full of them
            val local = type == Ev.SHOOT || type == Ev.HIT || type == Ev.LAUNCH || (type == Ev.BOOM && sim.level.big)
            val far = if (local) near(dist, 16f) else if (type == Ev.WIN || type == Ev.DIE || type == Ev.BOOM) 1f else 0.35f + 0.65f * near(dist, 22f)
            val id = if (type == Ev.SHOOT) when (who) { 1 -> Sfx.SPREAD_SHOT; 2 -> Sfx.SNIPE; else -> Sfx.SHOT } else Sfx.forEvent(type)
            if (far > 0.02f) sfx(id, (if (type == Ev.SHOOT) 0.7f else vol) * far, 0.93f + 0.14f * sndRnd.nextFloat(), panAt(ex))
            if (type == Ev.DIE && sim.cause == Cause.POOL) sfx(Sfx.SPLASH, 0.9f, 0.9f, panAt(ex))
            if (type == Ev.SAVE) toastMsg("Контрольная точка сохранена")
            if (type == Ev.RESPAWN) toastMsg("Назад к контрольной точке")
            if (type == Ev.DIE && vibrateOn) platform.vibrate(120)
            if (type == Ev.BOOM && vibrateOn) platform.vibrate(250)
        }
        ambientSounds(s, sim)
        environmentSounds(sim)
        payForGems(s, sim)
        if (sim.phase == Sim.DEAD && lastPhase != Sim.DEAD) deathFlash = 1f
        if (sim.phase == Sim.WIN && lastPhase != Sim.WIN) onWin(sim)
        lastPhase = sim.phase
        if (hintT > 0f) hintT -= Phys.DT
    }

    // footsteps and liquids: derived from the simulation state on every tick
    private val stepDist = FloatArray(2)
    private val liquidIn = IntArray(2)
    private val sloshT = FloatArray(2)
    private val sndRnd = kotlin.random.Random(7)

    private fun ambientSounds(s: Session, sim: Sim) {
        for (p in 0..1) {
            val alive = sim.phase != Sim.DEAD || sim.deadWho != p
            val vol = if (s.localIdx < 0 || p == s.localIdx) 1f else 0.6f
            val cx = (sim.px[p] + Phys.PW / 2).toInt(); val cy = (sim.py[p] + Phys.PH - 0.05f).toInt()
            val t = sim.level.tile(cx, cy)
            val liq = if (alive && (t == T.PLASMA || t == T.GOO || t == T.VOID)) t else 0
            val thick = if (liq == T.GOO) 0.78f else 1f
            val fx = sim.px[p] + Phys.PW / 2; val surf = cy + Phys.POOL_TOP
            val liqCol = when (liq) { T.PLASMA -> Pal.PLASMA_TOP; T.GOO -> Pal.GOO_TOP; else -> Pal.VOID_TOP }
            if (liq != 0 && liquidIn[p] == 0) {
                listener(sim, lis)
                sfx(Sfx.SPLASH, 0.85f * vol, thick * (0.92f + 0.16f * sndRnd.nextFloat()), panAt(fx)); sloshT[p] = 0.5f
                val sp = (if (liq == T.GOO) 3.5f else 5f) * (0.6f + 0.4f * min(1f, abs(sim.pvy[p]) / 10f))
                if (draw3d) splash3(fx, surf, if (liq == T.GOO) 12 else 20, sp, liqCol)
                else { renderer.particles.droplets(fx, surf, if (liq == T.GOO) 12 else 20, sp, liqCol); renderer.ripple(fx, cy, time, 1.3f) }
            }
            liquidIn[p] = liq
            val moving = abs(sim.pvx[p]) > 0.5f
            if (liq != 0) {
                // wading or simply standing in the liquid: it laps and bubbles around the legs
                sloshT[p] -= Phys.DT * (if (moving) 1.6f else 1f)
                if (sloshT[p] <= 0f) {
                    listener(sim, lis)
                    sfx(Sfx.SLOSH, (if (moving) 0.6f else 0.32f) * vol, thick * (0.85f + 0.3f * sndRnd.nextFloat()), panAt(fx))
                    if (draw3d) { if (moving) splash3(fx, surf, 4, 2.2f, liqCol) }
                    else { renderer.ripple(fx, cy, time, if (moving) 0.7f else 0.35f); if (moving) renderer.particles.droplets(fx, surf, 4, 2.2f, liqCol) }
                    sloshT[p] = 0.45f + 0.45f * sndRnd.nextFloat()
                }
                stepDist[p] = 0f
            } else if (alive && sim.pground[p] != 0 && moving) {
                stepDist[p] += abs(sim.pvx[p]) * Phys.DT
                if (stepDist[p] >= 0.95f) {
                    stepDist[p] = 0f
                    val ref = sim.pground[p]
                    val tile = if (ref >= 100000) sim.level.tiles[ref - 100000] else -1
                    val surface = when {
                        tile == T.ONEWAY || ref in 2000 until 3000 -> Sfx.STEP_WOOD
                        tile == T.CONV_L || tile == T.CONV_R || ref in 1000 until 2000 || ref >= 5000 && ref < 100000 -> Sfx.STEP_METAL
                        else -> Sfx.STEP
                    }
                    listener(sim, lis)
                    sfx(surface, (0.35f + 0.15f * sndRnd.nextFloat()) * vol, 0.85f + 0.3f * sndRnd.nextFloat(), panAt(fx))
                    if (draw3d) view3.particles.dust(fx, sim.py[p] + Phys.PH, 2, 0.5f, -sim.pface[p].toFloat())
                    else renderer.particles.dust(fx, sim.py[p] + Phys.PH, 2, 0.5f, -sim.pface[p].toFloat())
                }
            } else stepDist[p] = 0.6f
        }
    }

    /** Droplets thrown up from a pool in the 3D view. */
    private fun splash3(x: Float, surf: Float, n: Int, speed: Float, col: Int) {
        val pt = view3.particles
        repeat(n) {
            pt.add(x + (pt.rnd() - 0.5f) * 0.4f, surf, (pt.rnd() - 0.5f) * 0.9f, (pt.rnd() - 0.5f) * speed * 0.6f, -speed * (0.4f + pt.rnd() * 0.6f),
                (pt.rnd() - 0.5f) * speed * 0.4f, 0.6f + pt.rnd() * 0.3f, 0.045f + pt.rnd() * 0.03f, col, 14f, 2)
        }
    }

    /** A short message over the screen; long ones stay up longer. */
    private fun toastMsg(t: String) { message = t; messageT = max(4f, t.length / 18f) }

    private fun splitMid(t: String): List<String> {
        val mid = t.length / 2
        var best = -1
        for (i in t.indices) if (t[i] == ' ' && (best < 0 || abs(i - mid) < abs(best - mid))) best = i
        return if (best < 0) listOf(t) else listOf(t.substring(0, best), t.substring(best + 1))
    }

    private fun onWin(sim: Sim) {
        val i = sim.level.index
        val allGems = sim.gemCount() == sim.level.gems.size
        val clean = (session?.deaths ?: 0) == 0
        val st = 1 + (if (allGems) 1 else 0) + (if (clean) 1 else 0)
        if (st > stars[i]) { stars[i] = st; platform.prefPut("stars$i", "$st") }
        if (sim.diff == Diff.NIGHTMARE && !nightmare[i]) { nightmare[i] = true; platform.prefPut("nm$i", "1") }
        if (bestTime[i] == 0 || sim.tick < bestTime[i]) { bestTime[i] = sim.tick; platform.prefPut("time$i", "${sim.tick}") }
        unlockAfter(i)
        session?.send(msg(Proto.PROGRESS) { writeInt(unlocked) })
        winShownFor = i
    }

    // ================================================================== controls
    private class Btn(var x: Float, var y: Float, var r: Float, val kind: Int, val who: Int, val key: String) {
        val bit get() = when (kind) { 0 -> In.LEFT; 1 -> In.RIGHT; 2 -> In.JUMP; 3 -> In.DOWN; 4 -> In.SHIELD; else -> 0 }
    }
    private val buttons = Array(5) { Btn(0f, 0f, 0f, it, 0, "N0k$it") }
    private val restingStick = Btn(0f, 0f, 0f, 9, 0, "N0stick")
    private val cross = Btn(0f, 0f, 0f, 10, 0, "N0dpad")
    private val buttonLight = FloatArray(buttons.size)
    private val ctrl = ArrayList<Btn>()

    // control settings (persisted)
    /** 0 = buttons, 1 = floating joystick. */
    var ctlStyle = (platform.prefGet("ctl_style") ?: "0").toIntOrNull() ?: 0
    var ctlAlpha = (platform.prefGet("ctl_alpha") ?: "1.0").toFloatOrNull() ?: 1f
    var ctlLeftHanded = platform.prefGet("ctl_left") == "1"
    var ctlHaptic = platform.prefGet("ctl_haptic") != "0"
    var ctlSwipeJump = platform.prefGet("ctl_swipe") == "1"
    /** Joystick disappears when not touched (appears under the thumb). */
    var ctlStickHide = platform.prefGet("ctl_hide") != "0"
    /** Joystick sensitivity: 0 low, 1 medium, 2 high. */
    var ctlStickSens = (platform.prefGet("ctl_sens") ?: "1").toIntOrNull()?.coerceIn(0, 2) ?: 1
    /** 3D: walk with the floating joystick (0) or with the arrow cross in the corner (1). */
    var ctl3d = (platform.prefGet("ctl3d") ?: "0").toIntOrNull()?.coerceIn(0, 1) ?: 0
    /** Visual state per player: x, y (base), kx, ky (knob offset), alpha, dirBits. */
    private val stickVis = Array(2) { FloatArray(6) }
    /** Per-button overrides: key -> (x/width, y/height, size multiplier). */
    private val ctlOverride = HashMap<String, FloatArray>().also { m ->
        (platform.prefGet("ctl_layout") ?: "").split(";").forEach { e ->
            val kv = e.split("="); if (kv.size == 2) { val v = kv[1].split(",").mapNotNull { it.toFloatOrNull() }; if (v.size == 3) m[kv[0]] = v.toFloatArray() }
        }
    }
    private var selectedKey: String? = null
    private var dragId = -1
    private var dragKey: String? = null
    private var dragDx = 0f; private var dragDy = 0f
    private var editorDirty = false
    private var editorTop = 0f
    private var lastW = 1f; private var lastH = 1f
    private val stickOrigin = HashMap<Int, FloatArray>()
    private val pressedBefore = HashSet<String>()
    /** The floating stick is used: chosen in the settings, and always in 3D (walking anywhere across the band). */
    private val stickOn get() = ctlStyle == 1 || active3d
    /** 3D with the arrows: a fixed cross in the corner walks the 8 ways its arrows point, as seen by the camera. */
    private val dpadOn get() = active3d && ctl3d == 1
    /** The way the cross is pressed: 0 right, 1 up-right, 2 up ... 7 down-right; -1 none. */
    private var dpadDir = -1
    /** 3D stick: the camera's forward (x, z) and the stick direction (x, y) when the walking direction was set, and whether it is set. */
    private val latch = Array(2) { FloatArray(5) }
    /** Fingers that went down on jump, drop or shield (id -> button): the button stays held while the finger slides off. */
    private val holders = HashMap<Int, String>()

    private fun saveControls() {
        platform.prefPut("ctl_layout", ctlOverride.entries.joinToString(";") { "${it.key}=${it.value.joinToString(",")}" })
        platform.prefPut("ctl_style", "$ctlStyle"); platform.prefPut("ctl_alpha", "$ctlAlpha")
        platform.prefPut("ctl_left", if (ctlLeftHanded) "1" else "0"); platform.prefPut("ctl_haptic", if (ctlHaptic) "1" else "0")
        platform.prefPut("ctl_swipe", if (ctlSwipeJump) "1" else "0")
        platform.prefPut("ctl_hide", if (ctlStickHide) "1" else "0"); platform.prefPut("ctl_sens", "$ctlStickSens")
    }

    private fun layoutControls(g: Gfx) {
        ctrl.clear()
        val h = g.height; val w = g.width
        lastW = w; lastH = h
        fun add(x: Float, y: Float, r: Float, kind: Int) {
            val b = buttons[kind]
            val mx = if (ctlLeftHanded) w - x else x
            val o = ctlOverride[b.key]
            // with the stick only jump, shield (and in 3D drop, since down on the stick walks back) stay as buttons
            val joyHidden = stickOn && kind != 2 && kind != 4 && !(active3d && kind == 3)
            // the shield button is only there while you have a shield to raise (always in the editor)
            if (kind == 4 && screen != Screen.CONTROLS) { val sm = session?.sim; val pi = shieldOwner(); if (sm == null || (sm.shieldLeft[pi] <= 0 && sm.shieldOn[pi] <= 0)) return }
            if (joyHidden) return
            if (o != null) { b.x = o[0] * w; b.y = o[1] * h; b.r = r * o[2] }
            else { b.x = mx; b.y = y; b.r = r }
            ctrl += b
        }
        val r = h * 0.085f * controlScale
        val m = r * 0.35f
        val by = h - m - r
        add(m + r, by, r, 0)
        add(m + r * 3.3f, by, r, 1)
        if (active3d) {
            // 3D: a big jump under the right thumb, drop beside it, the shield above
            add(w - m - r * 1.4f, by - r * 0.3f, r * 1.4f, 2)
            add(w - m - r * 3.9f, by + r * 0.15f, r * 0.85f, 3)
            add(w - m - r * 1.15f, by - r * 3.25f, r * 0.9f, 4)
        } else {
            add(w - m - r * 1.25f, by - r * 0.15f, r * 1.25f, 2)
            add(w - m - r * 3.55f, by + r * 0.2f, r * 0.8f, 3)
            add(w - m - r * 1.25f, by - r * 2.75f, r * 0.85f, 4)
        }
    }

    /** Whose shields the shield button shows: the hero you play. */
    private fun shieldOwner(): Int = session?.localIdx?.coerceIn(0, 1) ?: 0

    /** The joystick's zone (the left half; the right one for the left-handed): 0, or -1 outside it. */
    private fun stickZone(x: Float, y: Float): Int {
        if (dpadOn) {
            // the cross and a margin round it; the rest of the screen looks around
            val c = dpad(); val dx = x - c.x; val dy = y - c.y
            return if (dx * dx + dy * dy < c.r * c.r * 1.44f) 0 else -1
        }
        if (y < lastH * 0.12f) return -1
        val left = if (ctlLeftHanded) x > lastW * 0.5f else x < lastW * 0.5f
        return if (left) 0 else -1
    }

    /** Joystick "handle" shown in the editor so its rest position can be dragged. */
    private fun stickRest(): Btn {
        val r = lastH * 0.11f * controlScale
        val o = ctlOverride[restingStick.key]
        val dx = if (ctlLeftHanded) lastW * 0.84f else lastW * 0.16f
        restingStick.x = if (o != null) o[0] * lastW else dx
        restingStick.y = if (o != null) o[1] * lastH else lastH * 0.8f
        restingStick.r = if (o != null) r * o[2] else r
        return restingStick
    }

    /** The 3D arrow cross: its centre and the reach of its arms (in the stick's corner, mirrored for the left-handed). */
    private fun dpad(): Btn {
        val r = lastH * 0.18f * controlScale
        val m = lastH * 0.03f
        cross.x = if (ctlLeftHanded) lastW - m - r else m + r
        cross.y = lastH - m - r
        cross.r = r
        return cross
    }

    private fun overStick(x: Float, y: Float): Btn? {
        if (ctlStyle != 1 || ctlStickHide) return null
        val b = stickRest()
        return if ((x - b.x) * (x - b.x) + (y - b.y) * (y - b.y) < b.r * b.r) b else null
    }

    private fun overBtn(x: Float, y: Float): Btn? {
        var best: Btn? = null; var bd = Float.MAX_VALUE
        for (b in ctrl) {
            val d = (x - b.x) * (x - b.x) + (y - b.y) * (y - b.y)
            if (d < b.r * b.r * 1.7f && d < bd) { bd = d; best = b }
        }
        return best
    }

    /** The input of the hero you play this tick (one control set: solo the partner AI plays the other hero). */
    private val inBits = IntArray(1)
    private val nowPressed = HashSet<String>()

    /** A new hero or level must never inherit a tap, held button or ongoing drag. */
    private fun clearQueuedActions() {
        queuedTouchBits = 0
        queuedKeyBits = 0
        keys.clear()
        pointers.clear()
        holders.clear()
        lookers.clear()
        pinchD = 0f
        stickOrigin.clear()
        latch[0][4] = 0f
        dpadDir = -1
        buttonLight.fill(0f)
        stickVis[0].fill(0f)
        nowPressed.clear()
        pressedBefore.clear()
    }

    /** Reads the touch controls and keys into [inBits]. */
    private fun gameInput(g: Gfx) {
        inBits[0] = 0
        if (session == null) return
        var bits = 0
        layoutControls(g)
        nowPressed.clear()
        dpadDir = -1
        if (!paused) {
            if (queuedTouchBits != 0) for (b in ctrl) if (queuedTouchBits and b.bit != 0) {
                bits = bits or b.bit
                nowPressed += b.key
            }
            // A keyboard or gamepad: both key sets play your hero.
            bits = bits or queuedKeyBits
            for ((code, bit) in keyMap) if (code in keys) bits = bits or bit
            for ((id, p) in pointers) {
                p.pendingButton = 0
                if (lookers.containsKey(id)) continue
                val o = stickOrigin[id]
                if (o != null && dpadOn) {
                    // the cross: the arrow under the thumb (it may slide from one to the next)
                    val c = dpad()
                    bits = bits or dpad3d(p.x - c.x, p.y - c.y, c.r)
                    continue
                }
                if (o != null) {
                    val r = stickRadius(g)
                    var dx = p.x - o[0]; var dy = p.y - o[1]
                    val d = kotlin.math.sqrt(dx * dx + dy * dy)
                    // the base follows the thumb when it is dragged past the rim
                    if (d > r) { val k = (d - r) / d; o[0] += dx * k; o[1] += dy * k; dx = p.x - o[0]; dy = p.y - o[1] }
                    var b = 0
                    if (active3d) {
                        b = stick3d(dx, dy, r)
                    } else {
                        val dead = r * when (ctlStickSens) { 0 -> 0.3f; 2 -> 0.1f; else -> 0.18f }
                        if (dx < -dead) b = b or In.LEFT
                        if (dx > dead) b = b or In.RIGHT
                        // "down" only for a clear downward push, so walking never drops by accident
                        if (dy > r * 0.55f && dy > abs(dx) * 1.1f) b = b or In.DOWN
                        if (ctlSwipeJump && dy < -r * 0.55f && -dy > abs(dx) * 0.9f) b = b or In.JUMP
                    }
                    bits = bits or b
                    val v = stickVis[0]
                    v[0] = o[0]; v[1] = o[1]; v[2] = dx; v[3] = dy; v[5] = b.toFloat()
                    continue
                }
                // a held button stays pressed wherever its finger slides; other fingers press what they are over
                val hk = holders[id]
                val b = (if (hk != null) ctrl.firstOrNull { it.key == hk } else overBtn(p.x, p.y)) ?: continue
                bits = bits or b.bit
                nowPressed += b.key
            }
        }
        // A short tap can fall in the first of several simulation ticks drawn in one frame.
        if (nowPressed.isNotEmpty()) for (b in ctrl) if (b.key in nowPressed) buttonLight[b.kind] = 1f
        if (ctlHaptic && vibrateOn) for (k in nowPressed) if (k !in pressedBefore) { platform.vibrate(12); break }
        pressedBefore.clear(); pressedBefore.addAll(nowPressed)
        queuedTouchBits = 0
        queuedKeyBits = 0
        // cancel contradictory directions (a key against the stick: the key wins)
        if (bits and 3 == 3) bits = if (bits and In.ANALOG != 0) bits and (In.ANALOG or (0xFFFF shl 8)).inv() and 3.inv() else bits and 3.inv()
        inBits[0] = bits
    }
    private val keyMap = arrayOf(Key.LEFT to In.LEFT, Key.RIGHT to In.RIGHT, Key.JUMP to In.JUMP, Key.DOWN to In.DOWN,
        Key.LEFT2 to In.LEFT, Key.RIGHT2 to In.RIGHT, Key.JUMP2 to In.JUMP, Key.DOWN2 to In.DOWN)

    /**
     * The 3D stick walks the way it points as seen by the camera. The free camera turns only when
     * you turn it, so the walk follows it at once (turn the camera to steer, like in big shooters).
     * The chase cameras swing round by themselves: there the direction is kept (latched) while the
     * camera swings, until the thumb lets go or turns the stick by more than 40 degrees.
     * Full speed at 80 % deflection; runs along the level snap straight.
     */
    private fun stick3d(dx: Float, dy: Float, r: Float): Int {
        val d = kotlin.math.sqrt(dx * dx + dy * dy)
        val dead = when (ctlStickSens) { 0 -> 0.2f; 2 -> 0.08f; else -> 0.13f }
        val mag = d / r
        if (mag < dead) { latch[0][4] = 0f; return 0 }
        val k = ((mag - dead) / (0.8f - dead)).coerceIn(0f, 1f).let { 0.25f + 0.75f * it }
        return walk3d(dx / d, -dy / d, k)
    }

    /**
     * The 3D arrow cross walks at full speed the way the pressed arrow points as seen by the
     * camera (up: away from it), in 8 ways. The straight arrows get the wider part of the circle,
     * so a thumb walks straight without trying; between two arrows it walks the diagonal.
     */
    private fun dpad3d(dx: Float, dy: Float, r: Float): Int {
        val d = kotlin.math.sqrt(dx * dx + dy * dy)
        if (d < r * 0.15f) { latch[0][4] = 0f; return 0 }
        val deg = (Math.toDegrees(kotlin.math.atan2(-dy, dx).toDouble()).toFloat() + 360f) % 360f
        val card = ((deg + 45f) / 90f).toInt() % 4
        var off = deg - card * 90f
        if (off > 180f) off -= 360f
        val dir = if (abs(off) <= 27f) card * 2 else (card * 2 + (if (off > 0f) 1 else -1) + 8) % 8
        dpadDir = dir
        val a = dir * PI.toFloat() / 4f
        return walk3d(cos(a), sin(a), 1f)
    }

    /** Walks the way ([sx] right, [sy] up on the screen; a unit vector) points as seen by the camera, at speed [k] (0..1). */
    private fun walk3d(sx: Float, sy: Float, k: Float): Int {
        val lt = latch[0]
        val cam = view3.cam
        val free = cam3dStyle == Cam3.FREE
        if (free || lt[4] == 0f || sx * lt[2] + sy * lt[3] < 0.766f) { lt[0] = cam.fwdX; lt[1] = cam.fwdZ; lt[2] = sx; lt[3] = sy; lt[4] = 1f }
        val fx = lt[0]; val fz = lt[1]
        var wx = -fz * sx + fx * sy
        var wz = fx * sx + fz * sy
        // within ~12 degrees of the level's own direction: run straight along it
        if (abs(wz) < abs(wx) * 0.21f) { wx = if (wx > 0f) 1f else -1f; wz = 0f }
        return In.stick(0, wx * k, wz * k)
    }

    // Both drawing backends consume the vertices immediately. The longest path is the shield timer.
    private val ctrlX = FloatArray(29)
    private val ctrlY = FloatArray(29)

    private fun controlArrow(g: Gfx, x: Float, y: Float, ux: Float, uy: Float, r: Float, color: Int, outline: Int = 0) {
        ctrlX[0] = x + ux * r; ctrlY[0] = y + uy * r
        ctrlX[1] = x - ux * r * 0.6f - uy * r; ctrlY[1] = y - uy * r * 0.6f + ux * r
        ctrlX[2] = x - ux * r * 0.6f + uy * r; ctrlY[2] = y - uy * r * 0.6f - ux * r
        if (outline != 0) g.strokePoly(ctrlX, ctrlY, 3, true, max(1.5f, r * 0.23f), outline)
        g.fillPoly(ctrlX, ctrlY, 3, Fill.solid(color))
    }

    /** Draws the on-screen controls (also used by the editor). */
    private fun drawControls(g: Gfx, col: Int, editing: Boolean, dt: Float = 0f) {
        val base = (0.22f * ctlAlpha).coerceIn(0.05f, 0.9f)
        val contrast = ctlAlpha.coerceIn(0.5f, 1.3f)
        val outline = if (editing) 0 else Col.alpha(Col.rgb(0x07132D), 0.72f * contrast)
        for (b in ctrl) {
            val pressed = !editing && !paused && b.key in nowPressed
            // Hold the highlight long enough to see even a one-tick tap on a 120 Hz screen.
            val light = when {
                editing || paused -> 0f
                pressed -> 1f
                else -> max(0f, buttonLight[b.kind] - dt * 10f)
            }
            buttonLight[b.kind] = light
            val a = (base * (1f + 1.65f * light)).coerceAtMost(0.9f)
            val edge = if (editing) Col.alpha(Col.darken(col, 0.5f), a * 0.8f) else Col.alpha(Col.darken(col, 0.78f), a + base * 0.65f)
            g.fillOval(b.x - b.r, b.y - b.r, b.r * 2, b.r * 2, Fill.radial(b.x, b.y, b.r, Col.alpha(col, a), edge))
            val sel = editing && b.key == selectedKey
            val rim = if (editing) 0.45f else 0.58f + 0.4f * light
            val width = if (editing) (if (sel) 5f else 2.5f) else max(1.5f, b.r * (0.04f + light * 0.035f))
            g.strokeOval(b.x - b.r, b.y - b.r, b.r * 2, b.r * 2, width, if (sel) Col.rgb(0xFFE070) else Col.alpha(Col.WHITE, rim * ctlAlpha.coerceIn(0.4f, 1.5f)))
            val ar = b.r * (0.4f + light * 0.04f)
            if (b.kind == 4) {
                // a shield crest with the number of shields left; the remaining time rings it while raised
                val sm = session?.sim
                val pi = shieldOwner()
                val left = sm?.shieldLeft?.get(pi) ?: 1; val on = sm?.shieldOn?.get(pi) ?: 0
                val sx = b.x; val sy = b.y - ar * 0.1f; val sw = ar * 0.85f
                val px = ctrlX; val py = ctrlY
                px[0] = sx - sw; px[1] = sx + sw; px[2] = px[1]; px[3] = sx; px[4] = px[0]
                py[0] = sy - sw; py[1] = py[0]; py[2] = sy + sw * 0.15f; py[3] = sy + sw * 1.2f; py[4] = py[2]
                g.fillPoly(px, py, 5, Fill.linear(sx, sy - sw, Col.argb(230, 200, 240, 255), sx, sy + sw, Col.argb(230, 80, 150, 220)))
                g.strokePoly(px, py, 5, true, 2f, Col.alpha(Col.WHITE, 0.8f))
                g.text("$left", sx, sy + sw * 0.35f, ar * 0.9f, Col.rgb(0x10304A), 1, true)
                if (on > 0) {
                    val k = on / Sim.SHIELD_TICKS.toFloat(); val n = 28
                    val axs = ctrlX; val ays = ctrlY
                    for (q in 0..n) { val a = -PI.toFloat() / 2 + 2 * PI.toFloat() * k * q / n; axs[q] = b.x + cos(a) * b.r * 0.92f; ays[q] = b.y + sin(a) * b.r * 0.92f }
                    g.strokePoly(axs, ays, n + 1, false, b.r * 0.12f, Col.argb(240, 190, 235, 255))
                }
                continue
            }
            val dx = when (b.kind) { 0 -> -1f; 1 -> 1f; else -> 0f }
            val dy = when (b.kind) { 2 -> -1f; 3 -> 1f; else -> 0f }
            val icon = Col.alpha(Col.WHITE, (if (editing) 0.7f else 0.86f + 0.14f * light) * contrast)
            controlArrow(g, b.x, b.y, dx, dy, ar, icon, outline)
        }
        if (dpadOn && !editing) { drawDpad(g, col); return }
        if (stickOn) {
            var active = false
            if (!editing) for ((id, _) in stickOrigin) if (pointers[id] != null) active = true
            val v = stickVis[0]
            val r = stickRadius(g)
            if (editing) {
                // show where the joystick can be summoned
                val zx = if (ctlLeftHanded) g.width * 0.5f else 0f
                val zw = g.width * 0.5f
                g.fillRect(zx, g.height * 0.12f, zw, g.height * 0.88f, Fill.solid(Col.alpha(col, 0.06f)))
                g.text("зона джойстика", zx + zw / 2, g.height * 0.55f, g.height * 0.028f, Col.argb(120, 255, 255, 255), 1, true)
                if (!ctlStickHide) { val b = stickRest(); g.strokeOval(b.x - b.r, b.y - b.r, b.r * 2, b.r * 2, 2.5f, Col.alpha(Col.WHITE, 0.35f)) }
                return
            }
            // Keep the 60 Hz fade timing on faster and slower screens.
            v[4] = if (active) min(1f, v[4] + 15f * dt) else max(0f, v[4] - 7.2f * dt)
            val a = v[4]
            if (a <= 0f) {
                if (!ctlStickHide) {
                    val b = stickRest()
                    g.strokeOval(b.x - b.r, b.y - b.r, b.r * 2, b.r * 2, 2.5f, Col.alpha(Col.WHITE, 0.3f * ctlAlpha.coerceIn(0.5f, 1.5f)))
                    g.fillOval(b.x - b.r * 0.4f, b.y - b.r * 0.4f, b.r * 0.8f, b.r * 0.8f, Fill.solid(Col.alpha(col, base)))
                }
                return
            }
            val c = col
            val ox = v[0]; val oy = v[1]
            var kx = v[2]; var ky = v[3]
            val kd = kotlin.math.sqrt(kx * kx + ky * ky)
            if (kd > r * 0.62f) { kx = kx / kd * r * 0.62f; ky = ky / kd * r * 0.62f }
            if (!active) { kx *= a; ky *= a }
            val va = (0.85f * a * ctlAlpha.coerceIn(0.5f, 1.4f)).coerceAtMost(0.95f)
            g.fillOval(ox - r, oy - r, r * 2, r * 2, Fill.radial(ox, oy, r, Col.alpha(c, 0.18f * va), Col.alpha(Col.darken(c, 0.4f), 0.32f * va)))
            g.strokeOval(ox - r, oy - r, r * 2, r * 2, 3f, Col.alpha(Col.WHITE, 0.45f * va))
            if (!active3d) {
                // direction arrows on the rim, lit when active (2D: left, right, down)
                val bitsNow = v[5].toInt()
                for (dir in 0..2) {
                    val lit = when (dir) { 0 -> bitsNow and In.LEFT != 0; 1 -> bitsNow and In.RIGHT != 0; else -> bitsNow and In.DOWN != 0 }
                    val ar = r * 0.14f
                    val dx = when (dir) { 0 -> -1f; 1 -> 1f; else -> 0f }
                    val dy = if (dir == 2) 1f else 0f
                    val icon = Col.alpha(if (lit) Col.lighten(c, 0.5f) else Col.WHITE, (if (lit) 0.95f else 0.5f) * va)
                    controlArrow(g, ox + dx * r * 0.78f, oy + dy * r * 0.78f, dx, dy, ar, icon, Col.alpha(outline, va))
                }
            } else if (kd > r * 0.1f) {
                // 3D: a glow on the rim where the stick points
                val ang = kotlin.math.atan2(ky, kx); val n = 10
                val axs = ctrlX; val ays = ctrlY
                for (q in 0..n) { val t = ang - 0.45f + 0.9f * q / n; axs[q] = ox + cos(t) * r * 0.9f; ays[q] = oy + sin(t) * r * 0.9f }
                g.strokePoly(axs, ays, n + 1, false, r * 0.09f, Col.alpha(Col.lighten(c, 0.5f), 0.8f * va))
            }
            // the knob
            val kr = r * 0.4f
            g.fillOval(ox + kx - kr, oy + ky - kr, kr * 2, kr * 2, Fill.radial(ox + kx - kr * 0.3f, oy + ky - kr * 0.3f, kr * 1.3f, Col.alpha(Col.WHITE, 0.85f * va), Col.alpha(c, 0.7f * va)))
            g.strokeOval(ox + kx - kr, oy + ky - kr, kr * 2, kr * 2, 2f, Col.alpha(Col.WHITE, 0.7f * va))
        }
    }

    private fun stickRadius(g: Gfx) = g.height * 0.12f * controlScale

    /** The 3D arrow cross: four arms with arrows, the pressed one lit (a diagonal lights both its arms). */
    private fun drawDpad(g: Gfx, col: Int) {
        val c = dpad(); val r = c.r
        val dir = if (paused) -1 else dpadDir
        val base = (0.22f * ctlAlpha).coerceIn(0.05f, 0.9f)
        val va = ctlAlpha.coerceIn(0.5f, 1.4f)
        val hw = r * 0.35f
        g.fillOval(c.x - r, c.y - r, r * 2, r * 2, Fill.radial(c.x, c.y, r, Col.alpha(col, base * 0.45f), Col.alpha(Col.darken(col, 0.5f), base * 0.2f)))
        for (k in 0 until 4) {
            // arm k points right, up, left, down
            val ux = when (k) { 0 -> 1f; 2 -> -1f; else -> 0f }; val uy = when (k) { 1 -> -1f; 3 -> 1f; else -> 0f }
            val lit = dir >= 0 && (dir == k * 2 || dir == (k * 2 + 1) % 8 || dir == (k * 2 + 7) % 8)
            val x0: Float; val x1: Float; val y0: Float; val y1: Float
            if (ux != 0f) { x0 = min(c.x + ux * hw, c.x + ux * r * 0.97f); x1 = max(c.x + ux * hw, c.x + ux * r * 0.97f); y0 = c.y - hw; y1 = c.y + hw }
            else { x0 = c.x - hw; x1 = c.x + hw; y0 = min(c.y + uy * hw, c.y + uy * r * 0.97f); y1 = max(c.y + uy * hw, c.y + uy * r * 0.97f) }
            val a = if (lit) (base * 2.6f).coerceAtMost(0.9f) else base * 1.25f
            g.fillRoundRect(x0, y0, x1 - x0, y1 - y0, hw * 0.5f, Fill.radial(c.x + ux * r * 0.6f, c.y + uy * r * 0.6f, r * 0.7f,
                Col.alpha(if (lit) Col.lighten(col, 0.35f) else col, a), Col.alpha(Col.darken(col, 0.5f), a * 0.8f)))
            g.strokeRoundRect(x0, y0, x1 - x0, y1 - y0, hw * 0.5f, if (lit) 3.5f else 2.5f, Col.alpha(Col.WHITE, (if (lit) 0.9f else 0.45f) * va))
            // the arrow near the tip
            val tx = c.x + ux * r * 0.64f; val ty = c.y + uy * r * 0.64f; val ar = hw * 0.62f
            val icon = Col.alpha(if (lit) Col.WHITE else Col.lighten(col, 0.8f), (if (lit) 1f else 0.82f) * va)
            controlArrow(g, tx, ty, ux, uy, ar, icon, Col.alpha(Col.rgb(0x07132D), 0.72f * va))
        }
        // the hub
        g.fillOval(c.x - hw, c.y - hw, hw * 2, hw * 2, Fill.radial(c.x, c.y, hw, Col.alpha(Col.darken(col, 0.2f), base * 1.3f), Col.alpha(Col.darken(col, 0.55f), base * 1.3f)))
    }

    private fun drawControlsEditor(g: Gfx) {
        menuBackground(g)
        val h = g.height; val w = g.width
        g.fillRect(0f, 0f, w, h, Fill.solid(Col.argb(90, 0, 0, 0)))
        // a sketch of the level area so placement is meaningful
        val sc = min(w / Level.W, h * 0.925f / Level.H)
        val lx = (w - Level.W * sc) / 2; val ly = h * 0.075f + (h * 0.925f - Level.H * sc) / 2
        g.strokeRoundRect(lx, ly, Level.W * sc, Level.H * sc, 12f, 2f, Col.argb(90, 255, 255, 255))
        g.text("Поле уровня", w / 2, ly + Level.H * sc / 2, h * 0.03f, Col.argb(70, 255, 255, 255), 1, true)
        layoutControls(g)
        drawControls(g, Pal.ION, true)
        // toolbar
        val bh = h * 0.07f; val gap = w * 0.006f
        val labels = 7
        val bw = (w - gap * (labels + 1)) / labels
        var x = gap; val y = h * 0.012f
        fun tb(label: String, color: Int = Col.rgb(0x34407A), action: () -> Unit) { button(g, x, y, bw, bh, label, color, small = true, action = action); x += bw + gap }
        tb(if (ctlStyle == 1) "Джойстик" else "Кнопки", Col.rgb(0x6A4BC4)) { ctlStyle = 1 - ctlStyle; selectedKey = null; saveControls() }
        tb("Размер −") { resize(0.9f) }
        tb("Размер +") { resize(1.1f) }
        tb("Видно ${(ctlAlpha * 100).toInt()}%") { ctlAlpha = when { ctlAlpha < 0.6f -> 1f; ctlAlpha < 1.4f -> 1.8f; else -> 0.45f }; saveControls() }
        tb(if (ctlLeftHanded) "Левша: да" else "Левша: нет") { ctlLeftHanded = !ctlLeftHanded; saveControls() }
        tb("Сброс", Col.rgb(0x7A3A4A)) {
            ctlOverride.keys.removeAll { it.startsWith("N") }; selectedKey = null; saveControls(); toastMsg("Раскладка сброшена")
        }
        tb("Готово", Col.rgb(0x2F9E5B)) { saveControls(); screen = Screen.SETTINGS }
        val y2 = y + bh + h * 0.012f
        val bw2 = w * 0.2f
        button(g, gap, y2, bw2, bh * 0.85f, if (ctlHaptic) "Вибро-отклик: вкл" else "Вибро-отклик: выкл", Col.rgb(0x2A3050), small = true) { ctlHaptic = !ctlHaptic; saveControls() }
        if (ctlStyle == 1) {
            var x2 = gap * 2 + bw2
            button(g, x2, y2, bw2 * 1.15f, bh * 0.85f, if (ctlSwipeJump) "Прыжок свайпом вверх: вкл" else "Прыжок свайпом вверх: выкл", Col.rgb(0x2A3050), small = true) { ctlSwipeJump = !ctlSwipeJump; saveControls() }
            x2 += bw2 * 1.15f + gap
            button(g, x2, y2, bw2, bh * 0.85f, if (ctlStickHide) "Прятать джойстик: да" else "Прятать джойстик: нет", Col.rgb(0x2A3050), small = true) { ctlStickHide = !ctlStickHide; saveControls() }
            x2 += bw2 + gap
            button(g, x2, y2, bw2, bh * 0.85f, "Чувствительность: " + when (ctlStickSens) { 0 -> "низкая"; 2 -> "высокая"; else -> "средняя" }, Col.rgb(0x2A3050), small = true) { ctlStickSens = (ctlStickSens + 1) % 3; saveControls() }
        }
        if (can3d) {
            // walking in 3D (the layout above is the flat one's)
            val bw3 = w * 0.13f
            button(g, w - gap - bw3, y2, bw3, bh * 0.85f, if (ctl3d == 1) "3D: стрелки" else "3D: джойстик", Col.rgb(0x6A4BC4), small = true) {
                ctl3d = 1 - ctl3d; platform.prefPut("ctl3d", "$ctl3d")
                toastMsg(if (ctl3d == 1) "В 3D: стрелки в углу экрана" else "В 3D: плавающий джойстик")
            }
        }
        editorTop = y2 + bh
        val hint = if (selectedKey != null) "Перетаскивайте кнопки пальцем · «Размер» меняет выбранную кнопку" else "Перетаскивайте кнопки пальцем · без выбора «Размер» меняет все кнопки"
        g.text(hint, w / 2, h * 0.985f, h * 0.026f, Col.argb(200, 220, 230, 255), 1)
    }

    private fun resize(f: Float) {
        val sel = selectedKey
        if (sel != null) {
            val b = ctrl.firstOrNull { it.key == sel }
            val o = ctlOverride[sel] ?: floatArrayOf((b?.x ?: 0f) / lastW, (b?.y ?: 0f) / lastH, 1f)
            if (b == null && !sel.endsWith("stick")) return
            if (ctlOverride[sel] == null && sel.endsWith("stick")) { val st = stickRest(); o[0] = st.x / lastW; o[1] = st.y / lastH }
            o[2] = (o[2] * f).coerceIn(0.5f, 2.2f)
            ctlOverride[sel] = o
        } else {
            controlScale = (controlScale * f).coerceIn(0.6f, 1.8f)
            platform.prefPut("ctrl", "$controlScale")
        }
        saveControls()
    }

    // ================================================================== taps
    private fun handleTaps() {
        if (keyPresses.isEmpty() && taps.isEmpty()) return
        val presses = ArrayList(keyPresses); keyPresses.clear()
        for (k in presses) if (k == Key.BACK) onBack()
        val list = ArrayList(taps); taps.clear()
        for (t in list) {
            var handled = false
            for (h in hits.asReversed()) {
                if (t[0] >= h.x && t[0] <= h.x + h.w && t[1] >= h.y && t[1] <= h.y + h.h) {
                    sfx(Sfx.CLICK, 0.6f); h.action(); handled = true; break
                }
            }
            if (!handled) onFreeTap(t[0], t[1])
        }
    }

    private fun onFreeTap(x: Float, y: Float) {
        if (screen == Screen.CONTROLS) { if (y > editorTop && overBtn(x, y) == null && overStick(x, y) == null) selectedKey = null; return }
        if (screen != Screen.GAME) return
        if (stickOn && stickZone(x, y) >= 0) return
        val s = session ?: return
        if (hintT > 0f) { hintT = 0f; return }
        if (paused || s.sim?.phase == Sim.WIN) return
        if (overBtn(x, y) != null) return
        val sim = s.sim ?: return
        val lv = sim.level
        val me = s.localIdx.coerceIn(0, 1)
        val wx: Float; val wy: Float; val wz: Float
        if (active3d) {
            // the ray through the finger runs until it meets rock (or the depth the hero walks at)
            if (!view3.cam.pick(x / lastW.coerceAtLeast(1f), y / lastH.coerceAtLeast(1f), pick3, view3.ipz(sim, me))) return
            wx = pick3[0]; wy = pick3[1]; wz = pick3[2]
        } else {
            wx = renderer.toWorldX(x); wy = renderer.toWorldY(y); wz = 0f
        }
        if (wx < -1f || wy < -1f || wx > lv.cols + 1f || wy > lv.rows + 1f) return
        val bot = s.bot
        // solo: the partner goes there (and does what the thing there is for); online: a mark for your partner
        val who = bot?.hero ?: me
        val pg = Ping(wx, wy, who, z = wz)
        if (draw3d) view3.pings.add(pg) else renderer.pings.add(pg)
        sfx(Sfx.PING, 0.7f)
        if (bot != null) bot.command(sim, wx, wy, wz) else s.sendMark(wx, wy, me, wz)
    }

    private fun onBack() {
        when (screen) {
            Screen.MAIN -> platform.exit()
            Screen.NETWORK, Screen.SETTINGS -> screen = Screen.MAIN
            Screen.CHARS -> screen = Screen.LEVELS
            Screen.CONTROLS -> { saveControls(); screen = Screen.SETTINGS }
            Screen.SHOP -> {}
            Screen.HOSTING, Screen.CONNECTING -> leaveSession()
            Screen.LOBBY -> leaveSession()
            Screen.LEVELS -> screen = if (session?.mode == Session.LOCAL) Screen.MAIN else Screen.LOBBY
            Screen.GAME -> paused = !paused
        }
    }

    // ================================================================== flows
    private fun startLocal() {
        session = Session(Session.LOCAL, null, diff = difficulty).also { it.skins[0] = mySkin[0]; it.skins[1] = mySkin[1]; it.view3d = mode3d && can3d; it.me = soloHero }
        screen = Screen.LEVELS
    }

    private fun startHosting(viaTs: Boolean) {
        stopHosting()
        connectError = ""
        try {
            var l: HostListener? = null
            for (p in Proto.GAME_PORT..Proto.GAME_PORT + 10) {
                try { l = HostListener(p); break } catch (_: Exception) {}
            }
            val lis = l ?: throw IllegalStateException("Не удалось открыть порт")
            listener = lis
            hostViaTailscale = viaTs
            if (viaTs) {
                val err = platform.tailscale?.expose(lis.port)
                if (err != null) { connectError = "Tailscale: $err"; stopHosting(); return }
            } else {
                platform.multicastLock(true)
                beacon = Beacon(playerName, lis.port) {
                    val sel = netsCache.firstOrNull { it.name == selectedIface }
                    listOfNotNull(sel?.broadcast) + netsCache.mapNotNull { it.broadcast }
                }
            }
            screen = Screen.HOSTING
        } catch (e: Exception) {
            connectError = e.message ?: "ошибка"
        }
    }

    private fun stopHosting() {
        beacon?.stop(); beacon = null
        listener?.let { l -> if (hostViaTailscale) platform.tailscale?.unexpose(l.port); l.stop() }
        listener = null
    }

    private fun joinLan(addr: String, port: Int) {
        connectError = ""
        screen = Screen.CONNECTING
        connectThread = Thread {
            try { pendingConn = Connection.connect(addr, port) } catch (e: Exception) { pendingConnError = "Не удалось подключиться к $addr: ${e.message}" }
        }.apply { isDaemon = true; start() }
    }

    private fun joinTailscale(ip: String) {
        val ts = platform.tailscale ?: return
        connectError = ""
        screen = Screen.CONNECTING
        connectThread = Thread {
            try {
                var c: Connection? = null
                var last: Exception? = null
                for (p in Proto.GAME_PORT..Proto.GAME_PORT + 2) {
                    try { val lp = ts.connect(ip, p); c = Connection.connect("127.0.0.1", lp); break } catch (e: Exception) { last = e }
                }
                pendingConn = c ?: throw last ?: IllegalStateException("нет ответа")
            } catch (e: Exception) { pendingConnError = "Tailscale: не удалось подключиться к $ip (${e.message})" }
        }.apply { isDaemon = true; start() }
    }

    private fun onConnected(c: Connection, mode: Int) {
        beacon?.stop(); beacon = null
        val s = Session(mode, c, diff = difficulty)
        if (mode == Session.HOST) { s.skins[s.hostRole] = mySkin[s.hostRole]; s.view3d = mode3d && can3d }
        session = s
        s.sendHello(playerName, unlocked)
        if (mode == Session.HOST) s.sendLobby(lobbyLevel)
        screen = Screen.LOBBY
        sfx(Sfx.KEY)
        if (vibrateOn) platform.vibrate(40)
    }

    private fun leaveSession() {
        session?.close(); session = null
        stopHosting()
        platform.multicastLock(false)
        discovery.stop()
        paused = false
        screen = Screen.MAIN
    }

    private fun beginLevel(idx: Int) {
        val s = session ?: return
        clearQueuedActions()
        s.startLevel(idx)
        lastGems = 0L; earned.fill(0)
        var ghosts = 0L
        Levels.all[idx].gems.indices.forEach { i -> if (gemOwned(idx, i)) ghosts = ghosts or (1L shl i) }
        renderer.ghostGems = ghosts
        renderer.resetVisuals()
        view3.reset()
        // the tips, once each (one per level start)
        if (s.mode == Session.LOCAL && platform.prefGet("hintBot") != "1") {
            platform.prefPut("hintBot", "1")
            toastMsg("Второй герой — напарник-ИИ. Коснитесь места — он пойдёт туда, «⇄» — сменить героя")
        } else if (draw3d && platform.prefGet("hint3dF") != "1") {
            platform.prefPut("hint3dF", "1")
            toastMsg(if (ctl3d == 1) "3D: стрелки в углу — идти, палец по экрану — вращать камеру, щипок — приблизить"
            else if (cam3dStyle == Cam3.FREE) "Двигайтесь джойстиком. Вид сбоку можно повернуть пальцем и приблизить щипком"
            else "3D: джойстик — идти куда смотрит камера; проведите по свободной части экрана — осмотреться")
        } else if (draw3d && platform.prefGet("hint3dTraps") != "1" && Levels.all[idx].let { l ->
                l.mines.isNotEmpty() || l.sentries.isNotEmpty() || l.rockets.isNotEmpty() || (l.drones.isNotEmpty() && s.diff != Diff.NORMAL) }) {
            // the traps that work across the band, the first time a level has them
            platform.prefPut("hint3dTraps", "1")
            toastMsg(if (Levels.all[idx].mines.isNotEmpty()) "3D: в ряду мин есть один проход — пройдите в него или перепрыгните. Дроны и турели доворачивают за вами — уходите рывком вбок"
            else "3D: дроны, турели и ракеты доворачивают за вами по ширине тропы — сбейте прицел рывком вбок")
        }
        if (s.mode == Session.CLIENT && s.view3d && !can3d && s.levelIndex == idx && !warned3d) {
            warned3d = true
            toastMsg(if (broken3d) "3D не запустилось на этом устройстве — вы играете в 2D" else "Хост выбрал 3D, но это устройство его не тянет — вы играете в 2D")
        }
        lobbyLevel = idx
        hintT = 8f
        paused = false
        winShownFor = -1
        lastPhase = Sim.PLAY
        screen = Screen.GAME
    }

    private fun maxUnlocked(): Int {
        val s = session
        return if (s != null && s.mode != Session.LOCAL) max(unlocked, s.remoteProgress) else unlocked
    }

    // ================================================================== rendering helpers
    private fun hit(x: Float, y: Float, w: Float, h: Float, action: () -> Unit) { nextHits.add(Hit(x, y, w, h, action)) }

    private fun button(g: Gfx, x: Float, y: Float, w: Float, h: Float, label: String, color: Int = Col.rgb(0x3A6BFF), enabled: Boolean = true, small: Boolean = false, action: () -> Unit) {
        val pressed = enabled && pointers.values.any { it.x in x..(x + w) && it.y in y..(y + h) }
        val c = if (!enabled) Col.rgb(0x3A3F52) else if (pressed) Col.lighten(color, 0.2f) else color
        val r = h * 0.3f
        g.fillRoundRect(x, y + h * 0.06f, w, h, r, Fill.solid(Col.alpha(Col.BLACK, 0.35f)))
        g.fillRoundRect(x, y, w, h, r, Fill.linear(x, y, Col.lighten(c, 0.18f), x, y + h, Col.darken(c, 0.25f)))
        g.strokeRoundRect(x, y, w, h, r, max(1.5f, h * 0.03f), Col.alpha(Col.lighten(c, 0.5f), 0.6f))
        val ts = if (small) h * 0.36f else h * 0.42f
        var label2 = label
        while (g.textWidth(label2, ts, true) > w * 0.92f && label2.length > 4) label2 = label2.dropLast(2) + "…"
        g.text(label2, x + w / 2, y + h * 0.5f + ts * 0.36f, ts, if (enabled) Col.WHITE else Col.rgb(0x8890A8), 1, true)
        if (enabled) hit(x, y, w, h, action)
    }

    /**
     * The 2D / 3D switch. Solo it can be flipped any time before a level; online the host picks
     * it and once the first level starts it holds for the whole session (the client only sees it).
     */
    private fun modeSwitch(g: Gfx, x: Float, y: Float, w: Float, h: Float) {
        val s = session
        val on3d = s?.view3d ?: mode3d
        val locked = s != null && (s.mode == Session.CLIENT || (s.mode == Session.HOST && s.modeLocked))
        val r = h * 0.5f
        g.fillRoundRect(x, y + h * 0.06f, w, h, r, Fill.solid(Col.alpha(Col.BLACK, 0.35f)))
        g.fillRoundRect(x, y, w, h, r, Fill.solid(Col.argb(215, 14, 18, 34)))
        g.strokeRoundRect(x, y, w, h, r, max(1.5f, h * 0.04f), Col.argb(if (locked) 90 else 160, 120, 150, 255))
        val half = w / 2
        val sx = if (on3d) x + half else x
        val selC = if (locked) Col.rgb(0x4A5070) else if (on3d) Col.rgb(0x8A5AD8) else Col.rgb(0x2F7BFF)
        g.fillRoundRect(sx + h * 0.07f, y + h * 0.07f, half - h * 0.14f, h * 0.86f, r * 0.86f, Fill.linear(sx, y, Col.lighten(selC, 0.2f), sx, y + h, Col.darken(selC, 0.2f)))
        val fs = h * 0.44f
        val dim = Col.argb(150, 200, 210, 255)
        g.text("2D", x + half * 0.5f, y + h * 0.5f + fs * 0.36f, fs, if (!on3d) Col.WHITE else dim, 1, true)
        g.text("3D", x + half * 1.5f, y + h * 0.5f + fs * 0.36f, fs, if (on3d) Col.WHITE else if (can3d) dim else Col.argb(80, 200, 210, 255), 1, true)
        if (locked) {
            // a small padlock on the selected half
            val lx = sx + half - h * 0.42f; val ly = y + h * 0.3f; val lw = h * 0.22f
            g.strokeOval(lx + lw * 0.15f, ly - lw * 0.45f, lw * 0.7f, lw * 0.9f, h * 0.04f, Col.argb(220, 230, 235, 255))
            g.fillRoundRect(lx, ly, lw, lw * 0.8f, lw * 0.15f, Fill.solid(Col.argb(230, 230, 235, 255)))
        }
        hit(x, y, w, h) {
            when {
                s != null && s.mode == Session.CLIENT -> toastMsg("Режим игры выбирает хост")
                locked -> toastMsg("Режим выбран на всю игру. Чтобы сменить — создайте игру заново")
                !on3d && !can3d -> toastMsg(if (broken3d) "3D не запустилось на этом устройстве" else "3D недоступно: телефону нужен OpenGL ES 3.0")
                else -> chooseMode3d(!on3d)
            }
        }
    }

    private fun chooseMode3d(on: Boolean) {
        val s = session
        // online the choice is the host's, and only until the first level starts
        if (s != null && (s.mode == Session.CLIENT || (s.mode == Session.HOST && s.modeLocked))) return
        mode3d = on; platform.prefPut("mode3d", if (on) "1" else "0")
        if (s != null) {
            s.view3d = on && can3d
            if (s.mode == Session.HOST) s.sendLobby(lobbyLevel)
        }
        toastMsg(if (on) "3D: вид из-за плеча героя. Проведите по экрану — осмотреться, щипок — приблизить" else "2D: классический вид сбоку")
    }

    private fun panel(g: Gfx, x: Float, y: Float, w: Float, h: Float) {
        g.fillRoundRect(x, y, w, h, min(w, h) * 0.06f, Fill.linear(x, y, Col.argb(225, 22, 26, 48), x, y + h, Col.argb(235, 12, 14, 28)))
        g.strokeRoundRect(x, y, w, h, min(w, h) * 0.06f, 2f, Col.argb(120, 120, 150, 255))
    }

    private fun title(g: Gfx, text: String, y: Float, size: Float) {
        g.text(text, g.width / 2 + size * 0.05f, y + size * 0.06f, size, Col.alpha(Col.BLACK, 0.5f), 1, true)
        g.text(text, g.width / 2, y, size, Col.WHITE, 1, true)
    }

    private fun menuBackground(g: Gfx) {
        menuRenderer.drawBackground(g, Pal.THEMES[0], 0, time)
        // floating glow orbs
        g.setAdditive(true)
        for (i in 0 until 8) {
            val cx = g.width * (0.1f + 0.8f * hash(i, 3)) + sin(time * 0.3f + i) * g.width * 0.03f
            val cy = g.height * (0.2f + 0.6f * hash(i, 4)) + cos(time * 0.25f + i) * g.height * 0.04f
            val r = g.height * (0.08f + 0.1f * hash(i, 5))
            val c = if (i % 2 == 0) Pal.ION else Pal.SPORE
            g.fillOval(cx - r, cy - r, r * 2, r * 2, Fill.radial(cx, cy, r, Col.alpha(c, 0.18f), Col.withA(c, 0)))
        }
        g.setAdditive(false)
    }

    // ================================================================== render
    private fun render(world: Gfx, g: Gfx, dt: Float) {
        nextHits = ArrayList()
        when (screen) {
            Screen.MAIN -> drawMain(g)
            Screen.NETWORK -> drawNetwork(g)
            Screen.HOSTING -> drawHosting(g)
            Screen.CONNECTING -> drawConnecting(g)
            Screen.LOBBY -> drawLobby(g)
            Screen.LEVELS -> drawLevels(g)
            Screen.GAME -> drawGame(world, g, dt)
            Screen.SETTINGS -> drawSettings(g)
            Screen.CHARS -> drawChars(g)
            Screen.CONTROLS -> drawControlsEditor(g)
            Screen.SHOP -> drawShop(g)
        }
        if (showFps) {
            val st = if (active3d) status3d() else platform.graphicsStatus()
            val txt = "FPS ${(1f / frameSeconds).roundToInt()}" + if (st.isNotEmpty()) " · $st" else ""
            g.text(txt, g.width - 8f, g.height - 10f, g.height * 0.026f, Col.argb(220, 140, 255, 140), 2, true)
        }
        if (messageT > 0f) {
            messageT -= dt
            val s = g.height * 0.04f
            val a = min(1f, messageT)
            // too long for one line: two lines, broken at the space nearest the middle
            val lines = if (g.textWidth(message, s, true) + s * 2 <= g.width * 0.94f) listOf(message) else splitMid(message)
            val w = lines.maxOf { g.textWidth(it, s, true) } + s * 2
            // in a level the bottom belongs to the controls: show it under the level's tip instead
            val my = g.height * if (screen == Screen.GAME) 0.25f else 0.86f - 0.05f * (lines.size - 1)
            g.fillRoundRect(g.width / 2 - w / 2, my, w, s * (2.2f + 1.2f * (lines.size - 1)), s, Fill.solid(Col.alpha(Col.argb(230, 30, 20, 40), a)))
            lines.forEachIndexed { k, ln -> g.text(ln, g.width / 2, my + s * (1.45f + 1.2f * k), s, Col.alpha(Col.WHITE, a), 1, true) }
        }
        hits = nextHits
    }

    private fun drawMain(g: Gfx) {
        menuBackground(g)
        val h = g.height; val w = g.width
        val ts = h * 0.16f
        // title
        val ty = h * 0.25f
        g.setAdditive(true)
        g.fillOval(w / 2 - ts * 3, ty - ts * 1.6f, ts * 6, ts * 2.4f, Fill.radial(w / 2, ty - ts * 0.4f, ts * 3, Col.argb(70, 120, 200, 255), Col.argb(0, 120, 200, 255)))
        g.setAdditive(false)
        title(g, "СВЯЗЬ", ty, ts)
        g.text("Ион и Спора", w / 2, ty + ts * 0.55f, ts * 0.32f, Col.rgb(0xBFD8FF), 1, false)
        // characters
        g.save()
        val cs = h * 0.21f
        g.translate(w / 2, h * 0.58f); g.scale(cs, cs)
        val bob = sin(time * 3f) * 0.05f
        menuRenderer.drawCharacter(g, ION, -1.6f, 0.5f + bob, 1f, 1f, 1, 0f, 0f, time, 0)
        menuRenderer.drawCharacter(g, SPORE, 1.6f, 0.5f - bob, 1f, 1f, -1, 0f, 0f, time, 1)
        // the bond between them
        g.setAdditive(true)
        val n = 20
        val xs = FloatArray(n + 1); val ys = FloatArray(n + 1)
        for (i in 0..n) { val t = i / n.toFloat(); xs[i] = -1.6f + 3.2f * t; ys[i] = 0.05f + sin(time * 4 + t * 8) * 0.06f + 0.35f * 4 * t * (1 - t) * 0.3f }
        g.strokePoly(xs, ys, n + 1, false, 0.12f, Col.argb(90, 200, 255, 200))
        g.strokePoly(xs, ys, n + 1, false, 0.04f, Col.argb(230, 230, 255, 230))
        g.setAdditive(false)
        g.restore()
        // buttons
        val bw = min(w * 0.36f, h * 0.9f); val bh = h * 0.1f
        val bx = w / 2 - bw / 2
        var y = h * 0.66f
        button(g, bx, y, bw, bh, "Играть по сети", Col.rgb(0x2F7BFF)) { screen = Screen.NETWORK; discovery.startListening(); platform.multicastLock(true); netsT = 99f }
        y += bh * 1.2f
        button(g, bx, y, bw * 0.49f, bh, "Один экран", Col.rgb(0x2E9E5B), small = true) { startLocal() }
        button(g, bx + bw * 0.51f, y, bw * 0.49f, bh, "Настройки", Col.rgb(0x6A4BC4), small = true) { screen = Screen.SETTINGS }
        // how the world is shown: chosen here before a level (online the host decides in the lobby)
        y += bh * 1.17f
        val sh = bh * 0.66f
        g.text("Режим игры", bx + bw * 0.47f, y + sh * 0.5f + h * 0.012f, h * 0.034f, Col.rgb(0xBFD8FF), 2, true)
        modeSwitch(g, bx + bw * 0.51f, y, bw * 0.49f, sh)
        val about = if (!can3d) "3D недоступно на этом устройстве" else if (mode3d) "3D — вид от третьего лица, как в больших играх" else "2D — классический вид сбоку"
        g.text("$about · 60 уровней для двоих", w / 2, h * 0.985f, h * 0.024f, Col.argb(150, 200, 210, 255), 1)
    }

    private fun drawSettings(g: Gfx) {
        menuBackground(g)
        val h = g.height; val w = g.width
        title(g, "Настройки", h * 0.13f, h * 0.08f)
        val pw = min(w * 0.6f, h * 1.3f); val px = w / 2 - pw / 2
        panel(g, px, h * 0.17f, pw, h * 0.71f)
        val nRows = if (can3d) 16 else 11
        val bh = min(h * 0.052f, h * 0.665f / (nRows * 1.17f))
        var y = h * 0.188f
        val lx = px + pw * 0.05f
        fun row(label: String, value: String, action: () -> Unit) {
            g.text(label, lx, y + bh * 0.66f, bh * 0.42f, Col.WHITE, 0, false)
            button(g, px + pw * 0.55f, y, pw * 0.4f, bh, value, Col.rgb(0x34407A), small = true, action = action)
            y += bh * 1.17f
        }
        row("Имя игрока", playerName) { platform.textInput("Ваше имя", playerName, "Имя") { v -> if (!v.isNullOrBlank()) { playerName = v.trim().take(16); platform.prefPut("name", playerName) } } }
        row("Звуки", if (soundOn) "Вкл" else "Выкл") { soundOn = !soundOn; platform.prefPut("sound", if (soundOn) "1" else "0") }
        row("Музыка", if (musicOn) "Вкл" else "Выкл") { musicOn = !musicOn; platform.prefPut("music", if (musicOn) "1" else "0"); platform.music(musicOn) }
        row("Вибрация", if (vibrateOn) "Вкл" else "Выкл") { vibrateOn = !vibrateOn; platform.prefPut("vibrate", if (vibrateOn) "1" else "0") }
        row("Графика", if (gfxQuality == 0) "Ультра" else "Высокая") {
            gfxQuality = 1 - gfxQuality; platform.prefPut("gfx", "$gfxQuality"); platform.setGraphics(gfxQuality)
            toastMsg(if (gfxQuality == 0) "Ультра: свечение, кино-цвет, апскейл и генерация кадров" else "Высокая: без постобработки — для слабых телефонов")
        }
        row("Свечение и эффекты", when (glowLevel) { 0 -> "Выкл"; 1 -> "Мягко"; else -> "Обычно" }) {
            glowLevel = (glowLevel + 2) % 3; platform.prefPut("glow", "$glowLevel"); platform.setGlow(glowLevel)
            toastMsg(when (glowLevel) { 0 -> "Без свечения: только чёткость и цвет"; 1 -> "Мягкое свечение — бережнее для глаз"; else -> "Обычное свечение" })
        }
        row("Подсказки ритма", if (hintsOn) "Вкл" else "Выкл") {
            hintsOn = !hintsOn; platform.prefPut("hints", if (hintsOn) "1" else "0")
            toastMsg(if (hintsOn) "Над героем появится таймер: ЖДИ, ИДИ! или ПРЫГАЙ!" else "Подсказки ритма выключены")
        }
        if (can3d) {
            row("3D-графика", Quality3.NAMES[quality3d]) {
                quality3d = (quality3d + 1) % 4; platform.prefPut("q3d", "$quality3d")
                toastMsg(when (quality3d) { 0 -> "Авто: качество подстраивается под телефон"; 1 -> "Низкая: без теней от солнца — для слабых телефонов"; 2 -> "Средняя: тени и свечение"; else -> "Высокая — рельеф, отражения и мягкие тени" })
            }
            row("3D-камера", when (cam3dStyle) { Cam3.FREE -> "Свободная"; Cam3.SIDE -> "Сбоку"; else -> "Сама за спиной" }) {
                cam3dStyle = when (cam3dStyle) { Cam3.FREE -> Cam3.BEHIND; Cam3.BEHIND -> Cam3.SIDE; else -> Cam3.FREE }; platform.prefPut("cam3d", "$cam3dStyle")
                toastMsg(when (cam3dStyle) {
                    Cam3.FREE -> "Свободный вид сбоку. Выбранный угол и масштаб сохранятся при движении"
                    Cam3.SIDE -> "Камера сбоку и чуть сверху — видно больше уровня"
                    else -> "Камера сама разворачивается за спину героя"
                })
            }
            row("Ходьба в 3D", if (ctl3d == 1) "Стрелки" else "Джойстик") {
                ctl3d = 1 - ctl3d; platform.prefPut("ctl3d", "$ctl3d")
                toastMsg(if (ctl3d == 1) "Стрелки в углу: вверх — вперёд, куда смотрит камера; между стрелками — по диагонали"
                else "Джойстик: коснитесь левой половины экрана и ведите палец")
            }
            row("Генерация кадров", when (frameGen3d) { 1 -> "Вкл"; 2 -> "Выкл"; else -> "Авто" }) {
                frameGen3d = (frameGen3d + 1) % 3; platform.prefPut("fg3d", "$frameGen3d")
                toastMsg(when (frameGen3d) {
                    1 -> "Промежуточные кадры по геометрии. При резком повороте рисуется полный кадр"
                    2 -> "Выкл: каждый кадр рисуется целиком"
                    else -> "Авто: включается сама, если телефон не держит частоту экрана в полном качестве"
                })
            }
            row("Чувствительность камеры", when (camSens) { 0 -> "Низкая"; 2 -> "Высокая"; else -> "Средняя" }) { camSens = (camSens + 1) % 3; platform.prefPut("cam_sens", "$camSens") }
        }
        row("Частота кадров", if (cap60) "До 60 к/с" else "Макс · ${displayHz.roundToInt()} Гц") {
            cap60 = !cap60; platform.prefPut("fps60", if (cap60) "1" else "0")
            toastMsg(if (cap60) "Не больше 60 кадров в секунду — телефон греется меньше" else "Столько кадров, сколько умеет экран: 90, 120 или 144 Гц")
        }
        row("FPS на экране", if (showFps) "Вкл" else "Выкл") { showFps = !showFps; platform.prefPut("fps", if (showFps) "1" else "0") }
        row("Управление", "Настроить…") { selectedKey = null; screen = Screen.CONTROLS }
        row("Прогресс", "Сбросить") {
            unlocked = 0; platform.prefPut("unlocked", "0"); unlocked2 = 30; platform.prefPut("unlocked2", "30")
            for (i in 0 until 60) { stars[i] = 0; bestTime[i] = 0; platform.prefPut("stars$i", "0"); platform.prefPut("time$i", "0") }
            toastMsg("Прогресс сброшен")
        }
        button(g, w / 2 - pw * 0.2f, h * 0.9f, pw * 0.4f, h * 0.075f, "Назад", Col.rgb(0x505A80)) { screen = Screen.MAIN }
    }

    private fun drawNetwork(g: Gfx) {
        menuBackground(g)
        val h = g.height; val w = g.width
        title(g, "Игра по сети", h * 0.1f, h * 0.07f)
        val pw = min(w * 0.92f, h * 1.9f); val px = w / 2 - pw / 2
        val top = h * 0.14f
        val bh = h * 0.08f
        // tabs
        val tw = pw / 2
        button(g, px, top, tw - 4, bh, "Wi-Fi / локальная сеть", if (netTab == 0) Col.rgb(0x2F7BFF) else Col.rgb(0x2A3050), small = true) { netTab = 0 }
        button(g, px + tw + 4, top, tw - 4, bh, "Tailscale", if (netTab == 1) Col.rgb(0x2F7BFF) else Col.rgb(0x2A3050), small = true) {
            netTab = 1
            val ts = platform.tailscale
            if (ts != null && !tsStarted && platform.prefGet("ts_on") == "1") { tsStarted = true; Thread { ts.start(platform.prefGet("ts_key") ?: "") }.start() }
        }
        val py = top + bh * 1.25f
        val ph = h * 0.98f - py - bh * 1.3f
        panel(g, px, py, pw, ph)
        if (netTab == 0) drawLanTab(g, px, py, pw, ph) else drawTsTab(g, px, py, pw, ph)
        if (connectError.isNotEmpty()) g.text(connectError, w / 2, h * 0.985f - bh * 1.35f, h * 0.03f, Col.rgb(0xFF8A8A), 1, true)
        button(g, px, h * 0.985f - bh, pw * 0.25f, bh, "Назад", Col.rgb(0x505A80)) { discovery.stop(); platform.multicastLock(false); screen = Screen.MAIN }
    }

    private fun drawLanTab(g: Gfx, px: Float, py: Float, pw: Float, ph: Float) {
        val h = g.height
        val fs = h * 0.032f
        val bh = h * 0.075f
        val colW = pw / 2 - pw * 0.04f
        val lx = px + pw * 0.03f
        var y = py + fs * 1.8f
        g.text("Сеть для игры", lx, y, fs * 1.1f, Col.rgb(0xBFD8FF), 0, true)
        y += fs * 0.8f
        val ssid = wifiName
        g.text(if (ssid != null) "Wi-Fi: $ssid" else "Wi-Fi: имя сети скрыто системой", lx, y + fs, fs * 0.85f, Col.argb(200, 220, 230, 255))
        y += fs * 1.6f
        val nets = netsCache
        if (nets.isEmpty()) {
            g.text("Нет подключения к сети. Включите Wi-Fi или точку доступа.", lx, y + fs, fs * 0.9f, Col.rgb(0xFFB070))
            y += fs * 2f
        }
        if (selectedIface.isEmpty() || nets.none { it.name == selectedIface }) nets.firstOrNull()?.let { selectedIface = it.name }
        for (n in nets.take(4)) {
            val sel = n.name == selectedIface
            button(g, lx, y, colW, bh * 0.85f, (if (sel) "● " else "○ ") + n.label, if (sel) Col.rgb(0x2B8A6B) else Col.rgb(0x2A3050), small = true) {
                selectedIface = n.name; platform.prefPut("iface", n.name)
            }
            y += bh
        }
        y += bh * 0.1f
        button(g, lx, y, colW * 0.49f, bh * 0.85f, "Выбрать Wi-Fi", Col.rgb(0x34407A), small = true) { platform.openWifiSettings() }
        button(g, lx + colW * 0.51f, y, colW * 0.49f, bh * 0.85f, "Точка доступа", Col.rgb(0x34407A), small = true) { platform.openHotspotSettings() }
        y += bh * 1.15f
        button(g, lx, y, colW, bh, "Создать игру", Col.rgb(0x2F9E5B)) { startHosting(false) }

        // right column: found games
        val rx = px + pw / 2 + pw * 0.01f
        var ry = py + fs * 1.8f
        g.text("Найденные игры", rx, ry, fs * 1.1f, Col.rgb(0xBFD8FF), 0, true)
        ry += fs * 0.8f
        val found = discovery.hosts.values.sortedBy { it.name }
        if (found.isEmpty()) {
            val dots = ".".repeat(1 + (time * 2).toInt() % 3)
            g.text("Ищем игры в этой сети$dots", rx, ry + fs * 1.2f, fs * 0.9f, Col.argb(180, 220, 230, 255))
            g.text("Оба устройства должны быть в одной Wi-Fi сети", rx, ry + fs * 2.6f, fs * 0.8f, Col.argb(140, 220, 230, 255))
            ry += fs * 3.5f
        }
        for (f in found.take(4)) {
            button(g, rx, ry, colW, bh * 0.9f, "${f.name}  (${f.address})", Col.rgb(0x2F7BFF), small = true) { joinLan(f.address, f.port) }
            ry += bh * 1.05f
        }
        button(g, rx, py + ph - bh * 1.2f, colW, bh, "Подключиться по IP", Col.rgb(0x34407A), small = true) {
            platform.textInput("IP-адрес хоста", platform.prefGet("last_ip") ?: "192.168.", "например 192.168.1.5") { v ->
                if (!v.isNullOrBlank()) {
                    val t = v.trim(); platform.prefPut("last_ip", t)
                    val parts = t.split(":")
                    joinLan(parts[0], parts.getOrNull(1)?.toIntOrNull() ?: Proto.GAME_PORT)
                }
            }
        }
    }

    private fun drawTsTab(g: Gfx, px: Float, py: Float, pw: Float, ph: Float) {
        val h = g.height
        val fs = h * 0.032f
        val bh = h * 0.075f
        val lx = px + pw * 0.03f
        val colW = pw / 2 - pw * 0.04f
        val ts = platform.tailscale
        var y = py + fs * 1.8f
        if (ts == null) {
            g.text("Tailscale недоступен в этой сборке.", lx, y, fs, Col.rgb(0xFFB070)); return
        }
        val st = tsStatus
        val stateText = when {
            !tsStarted -> "выключен"
            st.state == "Running" -> "подключён"
            st.state == "NeedsLogin" -> "нужен вход"
            st.state == "NeedsMachineAuth" -> "ждёт одобрения администратора"
            st.state == "Stopped" || st.state == "NoState" || st.state == "Starting" -> "запускается…"
            else -> st.state
        }
        g.text("Встроенный Tailscale: $stateText", lx, y, fs * 1.1f, Col.rgb(0xBFD8FF), 0, true)
        y += fs * 1.5f
        if (st.running) {
            g.text("Это устройство: ${st.selfName}  ${st.selfIp}", lx, y, fs * 0.9f, Col.WHITE); y += fs * 1.4f
        }
        if (st.error.isNotEmpty() && !st.running && tsStarted) { g.text(st.error.take(80), lx, y, fs * 0.8f, Col.rgb(0xFF9A9A)); y += fs * 1.4f }
        y += fs * 0.5f
        if (!tsStarted) {
            g.text("Играйте через интернет, как в одной сети.", lx, y, fs * 0.85f, Col.argb(200, 220, 230, 255)); y += fs * 1.3f
            g.text("Нужен бесплатный аккаунт tailscale.com на обоих устройствах.", lx, y, fs * 0.85f, Col.argb(200, 220, 230, 255)); y += fs * 1.2f
            button(g, lx, y, colW, bh, "Включить Tailscale", Col.rgb(0x2F7BFF)) {
                tsStarted = true; platform.prefPut("ts_on", "1")
                Thread { ts.start(platform.prefGet("ts_key") ?: "") }.start()
            }
            y += bh * 1.15f
            button(g, lx, y, colW, bh * 0.85f, "Войти по auth-ключу", Col.rgb(0x34407A), small = true) {
                platform.textInput("Auth-ключ Tailscale", "", "tskey-auth-…") { v ->
                    if (!v.isNullOrBlank()) {
                        platform.prefPut("ts_key", v.trim()); platform.prefPut("ts_on", "1"); tsStarted = true
                        Thread { ts.start(v.trim()) }.start()
                    }
                }
            }
        } else if (st.authUrl.isNotEmpty() && !st.running) {
            g.text("Откройте ссылку и войдите в свой аккаунт Tailscale:", lx, y, fs * 0.85f, Col.WHITE); y += fs * 1.2f
            button(g, lx, y, colW, bh, "Войти в Tailscale", Col.rgb(0x2F7BFF)) { platform.openUrl(st.authUrl) }
            y += bh * 1.1f
            button(g, lx, y, colW, bh * 0.85f, "Скопировать ссылку", Col.rgb(0x34407A), small = true) { platform.copyText(st.authUrl); toastMsg("Ссылка скопирована") }
        } else if (st.running) {
            button(g, lx, y, colW, bh, "Создать игру через Tailscale", Col.rgb(0x2F9E5B), small = true) { startHosting(true) }
            y += bh * 1.15f
            button(g, lx, y, colW, bh * 0.85f, "Выйти из аккаунта", Col.rgb(0x7A3A4A), small = true) {
                Thread { ts.logout() }.start(); tsStarted = false; platform.prefPut("ts_on", "0"); platform.prefPut("ts_key", ""); tsStatus = TsStatus()
            }
        } else {
            val dots = ".".repeat(1 + (time * 2).toInt() % 3)
            g.text("Подключаемся к сети Tailscale$dots", lx, y, fs * 0.9f, Col.WHITE)
        }
        // peers
        val rx = px + pw / 2 + pw * 0.01f
        var ry = py + fs * 1.8f
        g.text("Устройства в вашей сети", rx, ry, fs * 1.1f, Col.rgb(0xBFD8FF), 0, true)
        ry += fs * 0.8f
        if (!st.running) { g.text("Появятся после входа", rx, ry + fs * 1.2f, fs * 0.9f, Col.argb(160, 220, 230, 255)) }
        else if (st.peers.isEmpty()) {
            g.text("Других устройств пока нет.", rx, ry + fs * 1.2f, fs * 0.9f, Col.argb(180, 220, 230, 255))
            g.text("Друг должен войти в тот же tailnet", rx, ry + fs * 2.5f, fs * 0.8f, Col.argb(140, 220, 230, 255))
            g.text("(или поделитесь с ним устройством).", rx, ry + fs * 3.6f, fs * 0.8f, Col.argb(140, 220, 230, 255))
        }
        for (p in st.peers.take(6)) {
            val label = "${if (p.online) "●" else "○"} ${p.name}  ${p.ip}"
            button(g, rx, ry, colW, bh * 0.85f, label, if (p.online) Col.rgb(0x2F7BFF) else Col.rgb(0x2A3050), small = true, enabled = p.online) { joinTailscale(p.ip) }
            ry += bh
        }
    }

    private fun drawHosting(g: Gfx) {
        menuBackground(g)
        val h = g.height; val w = g.width
        title(g, "Ожидание напарника", h * 0.2f, h * 0.07f)
        val pw = min(w * 0.7f, h * 1.4f); val px = w / 2 - pw / 2
        panel(g, px, h * 0.27f, pw, h * 0.48f)
        val fs = h * 0.035f
        var y = h * 0.34f
        val port = listener?.port ?: Proto.GAME_PORT
        if (hostViaTailscale) {
            g.text("Игра доступна в вашей сети Tailscale", w / 2, y, fs, Col.WHITE, 1, true); y += fs * 1.6f
            g.text("Ваш адрес: ${tsStatus.selfName}  ${tsStatus.selfIp}", w / 2, y, fs, Col.rgb(0x9FE8FF), 1); y += fs * 1.6f
            g.text("Напарник выбирает вас в списке устройств Tailscale.", w / 2, y, fs * 0.8f, Col.argb(200, 220, 230, 255), 1)
        } else {
            val sel = netsCache.firstOrNull { it.name == selectedIface } ?: netsCache.firstOrNull()
            g.text("Игра видна в локальной сети", w / 2, y, fs, Col.WHITE, 1, true); y += fs * 1.6f
            g.text("Сеть: ${sel?.label ?: "нет сети"}", w / 2, y, fs * 0.9f, Col.rgb(0x9FE8FF), 1); y += fs * 1.5f
            g.text("Ваш IP: ${sel?.ip ?: "?"}" + (if (port != Proto.GAME_PORT) ":$port" else ""), w / 2, y, fs * 1.2f, Col.rgb(0xD8FF7A), 1, true); y += fs * 1.6f
            g.text("Напарник увидит вашу игру в списке или введёт этот IP.", w / 2, y, fs * 0.8f, Col.argb(200, 220, 230, 255), 1)
        }
        // spinner
        val cx = w / 2; val cy = h * 0.67f; val r = h * 0.035f
        for (i in 0 until 8) {
            val a = time * 4f + i * PI.toFloat() / 4
            g.fillOval(cx + cos(a) * r - r * 0.18f, cy + sin(a) * r - r * 0.18f, r * 0.36f, r * 0.36f, Fill.solid(Col.alpha(Pal.ION_GLOW, (i + 1) / 8f)))
        }
        val bh = h * 0.08f
        button(g, w / 2 - pw * 0.2f, h * 0.8f, pw * 0.4f, bh, "Отмена", Col.rgb(0x7A3A4A)) { leaveSession() }
    }

    private fun drawConnecting(g: Gfx) {
        menuBackground(g)
        val h = g.height; val w = g.width
        title(g, "Подключение…", h * 0.4f, h * 0.07f)
        val cx = w / 2; val cy = h * 0.55f; val r = h * 0.035f
        for (i in 0 until 8) {
            val a = time * 4f + i * PI.toFloat() / 4
            g.fillOval(cx + cos(a) * r - r * 0.18f, cy + sin(a) * r - r * 0.18f, r * 0.36f, r * 0.36f, Fill.solid(Col.alpha(Pal.SPORE_GLOW, (i + 1) / 8f)))
        }
        button(g, w / 2 - h * 0.25f, h * 0.7f, h * 0.5f, h * 0.08f, "Отмена", Col.rgb(0x7A3A4A)) { screen = Screen.NETWORK }
    }

    private fun drawLobby(g: Gfx) {
        menuBackground(g)
        val s = session ?: run { screen = Screen.MAIN; return }
        val h = g.height; val w = g.width
        title(g, "Команда", h * 0.12f, h * 0.07f)
        if (!s.connected) {
            g.text(s.disconnectReason.ifEmpty { "Связь потеряна" }, w / 2, h * 0.45f, h * 0.04f, Col.rgb(0xFF9A9A), 1, true)
            button(g, w / 2 - h * 0.3f, h * 0.6f, h * 0.6f, h * 0.09f, "В меню", Col.rgb(0x505A80)) { leaveSession() }
            return
        }
        val cw = min(w * 0.3f, h * 0.55f); val ch = h * 0.42f
        val gap = cw * 0.15f
        val names = arrayOf("", "")
        names[s.hostRole] = if (s.mode == Session.HOST) playerName else s.remoteName
        names[1 - s.hostRole] = if (s.mode == Session.CLIENT) playerName else s.remoteName
        for (who in 0..1) {
            val x = w / 2 + (if (who == 0) -gap / 2 - cw else gap / 2)
            val me = s.localIdx == who
            charCard(g, x, h * 0.17f, cw, ch, who, s.skins[who], names[who].ifEmpty { "…" } + if (me) " (вы)" else "", me,
                onPick = if (me) null else ({
                    if (s.mode == Session.HOST) { s.hostRole = who; s.skins[who] = mySkin[who]; s.sendLobby(lobbyLevel) }
                    else s.requestRole(who)
                }),
                onSkin = if (me) ({ d -> val n = (s.skins[who] + d + Skins.COUNT) % Skins.COUNT; mySkin[who] = n; platform.prefPut("skin$who", "$n"); if (s.mode == Session.HOST) { s.skins[who] = n; s.sendLobby(lobbyLevel) } else s.sendSkin(who, n) }) else null)
        }
        g.text("Нажмите на карточку героя, чтобы играть за него · стрелки — выбор персонажа", w / 2, h * 0.62f, h * 0.026f, Col.argb(170, 220, 230, 255), 1)
        g.text("Сложность: ${Diff.NAMES[s.diff]} · Режим: ${if (s.view3d) "3D" else "2D"}" + (if (s.mode == Session.HOST) "" else "  (выбирает хост)"), w / 2, h * 0.67f, h * 0.035f, diffColor(s.diff), 1, true)
        val ping = if (s.rttMs >= 0) "Пинг: ${s.rttMs} мс" else ""
        g.text(ping, w * 0.97f, h * 0.06f, h * 0.03f, Col.argb(180, 200, 255, 200), 2)
        val bh = h * 0.09f
        val bw = min(w * 0.22f, h * 0.5f)
        val y = h * 0.7f
        if (s.mode == Session.HOST) {
            button(g, w / 2 - bw * 1.55f, y, bw, bh, "Поменяться", Col.rgb(0x6A4BC4)) { s.hostRole = 1 - s.hostRole; s.skins[s.hostRole] = mySkin[s.hostRole]; s.sendLobby(lobbyLevel) }
            button(g, w / 2 - bw / 2, y, bw, bh, "Уровни", Col.rgb(0x34407A)) { screen = Screen.LEVELS }
            button(g, w / 2 + bw * 0.55f, y + bh * 1.25f, bw, bh * 0.8f, Diff.NAMES[s.diff], diffColor(s.diff), small = true) { cycleDifficulty() }
            val next = if (lobbyLevel >= 30) lobbyLevel.coerceAtMost(unlocked2) else lobbyLevel.coerceAtMost(maxUnlocked())
            button(g, w / 2 + bw * 0.55f, y, bw, bh, "Играть: ${next + 1}", Col.rgb(0x2F9E5B), enabled = s.helloOk) { beginLevel(next) }
        } else {
            val dots = ".".repeat(1 + (time * 2).toInt() % 3)
            g.text("Хост выбирает уровень$dots", w / 2, y + bh * 0.6f, h * 0.04f, Col.WHITE, 1, true)
        }
        button(g, w / 2 - bw / 2, y + bh * 1.25f, bw, bh * 0.8f, "Выйти", Col.rgb(0x7A3A4A), small = true) { leaveSession() }
        // 2D or 3D for the whole session: the host picks, the first level locks it
        val mx = w / 2 - bw * 1.55f; val my = y + bh * 1.25f
        modeSwitch(g, mx, my, bw, bh * 0.8f)
        val note = when {
            s.mode == Session.CLIENT -> if (s.view3d && !can3d) "Хост выбрал 3D — у вас будет 2D" else "Режим выбирает хост"
            s.modeLocked -> "Режим выбран на всю игру"
            else -> "Режим на всю игру — выберите до старта"
        }
        g.text(note, mx + bw / 2, my + bh * 0.8f + h * 0.03f, h * 0.024f, Col.argb(170, 220, 230, 255), 1)
    }

    private fun drawLevels(g: Gfx) {
        menuBackground(g)
        val h = g.height; val w = g.width
        val s = session
        title(g, "Выбор уровня", h * 0.075f, h * 0.055f)
        // chapter tabs; the third one is still being written
        val tw = h * 0.5f; val th0 = h * 0.06f
        for (ch in 0..2) {
            val tx = w / 2 + (ch - 1.5f) * (tw + h * 0.02f) + h * 0.01f
            val sel = chapter == ch
            val label = when (ch) { 0 -> "Глава 1 · Связь"; 1 -> "Глава 2 · Скованные"; else -> "Глава 3 · Тьма" }
            val col = if (ch == 2) Col.rgb(0x22242E) else if (sel) Col.rgb(if (ch == 0) 0x3A6AD8 else 0x8A5AD8) else Col.rgb(0x2A3050)
            button(g, tx, h * 0.095f, tw, th0, label, col, small = true) {
                if (ch == 2) toastMsg("Глава 3 «Тьма» — продолжение следует…") else { chapter = ch; platform.prefPut("chapter", "$ch") }
            }
            if (ch == 2) g.text("продолжение следует", tx + tw / 2, h * 0.095f + th0 + h * 0.022f, h * 0.02f, Col.argb(170, 200, 200, 230), 1)
        }
        if (s == null || s.mode != Session.CLIENT) modeSwitch(g, w - h * 0.33f, h * 0.018f, h * 0.3f, h * 0.056f)
        val cols = 6; val rows = 5
        val gw = min(w * 0.8f, h * 0.96f)
        val cell = gw / cols
        val gh = cell * rows * 0.78f
        val gx = w / 2 - gw / 2; val gy = h * 0.2f
        val maxU = maxUnlocked()
        val worlds = arrayOf("Пещеры", "Кузня", "Лаборатория", "Сад", "Обсидиан")
        for (k in 0 until 30) {
            val i = chapter * 30 + k
            val cx = gx + (k % cols) * cell; val cy = gy + (k / cols) * cell * 0.78f
            val open = isOpen(i)
            val th = Pal.THEMES[k / 6]
            val bw = cell * 0.9f; val bhh = cell * 0.7f
            val x = cx + cell * 0.05f; val y = cy
            val c = if (open) th.top else Col.rgb(0x2A2E40)
            g.fillRoundRect(x, y, bw, bhh, bw * 0.12f, Fill.linear(x, y, Col.darken(c, 0.35f), x, y + bhh, Col.darken(c, 0.75f)))
            g.strokeRoundRect(x, y, bw, bhh, bw * 0.12f, 2f, Col.alpha(c, if (i == lobbyLevel) 1f else 0.5f))
            if (i == lobbyLevel) g.strokeRoundRect(x - 3, y - 3, bw + 6, bhh + 6, bw * 0.14f, 3f, Col.WHITE)
            g.text("${k + 1}", x + bw / 2, y + bhh * 0.5f, bhh * 0.36f, if (open) Col.WHITE else Col.rgb(0x60667A), 1, true)
            if (chapter == 1 && open) {
                // two interlocked chain links
                val lx = x + bhh * 0.12f; val ly = y + bhh * 0.12f; val lw = bhh * 0.16f; val lh = bhh * 0.09f
                g.strokeOval(lx, ly, lw, lh, bhh * 0.025f, Col.argb(190, 210, 220, 235))
                g.strokeOval(lx + lw * 0.65f, ly + lh * 0.45f, lw, lh, bhh * 0.025f, Col.argb(190, 210, 220, 235))
            }
            if (open) for (k in 0 until 3) {
                val sx = x + bw / 2 + (k - 1) * bhh * 0.2f; val sy = y + bhh * 0.78f
                star(g, sx, sy, bhh * 0.08f, if (stars[i] > k) Pal.GOLD else Col.argb(90, 255, 255, 255))
            }
            if (nightmare[i]) g.fillOval(x + bw - bhh * 0.22f, y + bhh * 0.08f, bhh * 0.14f, bhh * 0.14f, Fill.solid(diffColor(Diff.NIGHTMARE)))
            if (Levels.all.getOrNull(i)?.big == true) {
                // a big scrolling fortress: a red "x5" badge
                val bx = x + bw / 2 - bhh * 0.21f; val by = y + bhh * 0.05f
                g.fillRoundRect(bx, by, bhh * 0.42f, bhh * 0.2f, bhh * 0.06f, Fill.solid(Col.argb(220, 170, 40, 40)))
                g.text("×5", bx + bhh * 0.21f, by + bhh * 0.155f, bhh * 0.15f, Col.WHITE, 1, true)
            }
            if (k % 6 == 0) g.text(worlds[k / 6], gx - cell * 0.05f, y + bhh * 0.55f, bhh * 0.16f, Col.alpha(th.topLight, 0.8f), 2, true)
            val canStart = open && (s == null || s.mode != Session.CLIENT)
            if (canStart) hit(x, y, bw, bhh) {
                lobbyLevel = i
                if (s == null) { startLocal() }
                val ss = session ?: return@hit
                if (ss.mode == Session.HOST) ss.sendLobby(i)
                beginLevel(i)
            }
        }
        val bh = h * 0.075f
        if (s == null || s.mode != Session.CLIENT) {
            val cur = s?.diff ?: difficulty
            button(g, w / 2 + h * 0.28f, gy + gh + bh * 0.4f, h * 0.5f, bh, "Сложность: ${Diff.NAMES[cur]}", diffColor(cur), small = true) { cycleDifficulty() }
        }
        if (s == null || s.mode == Session.LOCAL) button(g, w / 2 - h * 0.25f, gy + gh + bh * 0.4f, h * 0.5f, bh, "Персонажи", Col.rgb(0x6A4BC4), small = true) { screen = Screen.CHARS }
        button(g, w / 2 - h * 0.78f, gy + gh + bh * 0.4f, h * 0.5f, bh, "Назад", Col.rgb(0x505A80)) {
            screen = if (session?.mode == Session.LOCAL) { session = null; Screen.MAIN } else Screen.LOBBY
        }
    }

    // ------------------------------------------------------------------ shop
    private class Item(val name: String, val about: String, val cost: Int)
    private val items = arrayOf(
        Item("Щит", "Кнопкой: 4 с неуязвимости", 3),
        Item("Пружинные лапки", "Прыжок выше на 10%", 2),
        Item("Лёгкий шаг", "Бег быстрее на 12%", 2),
        Item("Длинная цепь", "+1 звено цепи для обоих", 4),
    )

    private fun owned(who: Int, k: Int) = when (k) { 0 -> shopPerks.shield[who]; 1 -> if (shopPerks.jump[who]) 1 else 0; 2 -> if (shopPerks.run[who]) 1 else 0; else -> if (shopPerks.chain > 0) 1 else 0 }
    private fun maxOf(k: Int) = if (k == 0) 2 else 1

    private fun openShop(next: Int) {
        shopNext = next; shopPerks.clear(); shopReady.fill(false)
        session?.perks?.clear()
        screen = Screen.SHOP
    }

    private fun buy(who: Int, k: Int) {
        val it = items[k]
        if (owned(who, k) >= maxOf(k) || wallet[who] < it.cost) return
        addToWallet(who, -it.cost)
        when (k) { 0 -> shopPerks.shield[who]++; 1 -> shopPerks.jump[who] = true; 2 -> shopPerks.run[who] = true; else -> shopPerks.chain = 1 }
        sfx(Sfx.COIN, 0.6f, 0.8f)
    }

    private fun refund(who: Int, k: Int) {
        if (owned(who, k) <= 0) return
        if (k == 3 && shopChainBuyer != who) return
        addToWallet(who, items[k].cost)
        when (k) { 0 -> shopPerks.shield[who]--; 1 -> shopPerks.jump[who] = false; 2 -> shopPerks.run[who] = false; else -> shopPerks.chain = 0 }
    }
    private var shopChainBuyer = -1

    private fun shopDone(who: Int) {
        val s = session ?: return
        shopReady[who] = true
        val mine = if (s.mode == Session.LOCAL) listOf(0, 1) else listOf(s.localIdx)
        for (p in mine) { s.perks.shield[p] = shopPerks.shield[p]; s.perks.jump[p] = shopPerks.jump[p]; s.perks.run[p] = shopPerks.run[p] }
        s.perks.chain = maxOf(s.perks.chain, shopPerks.chain)
        when (s.mode) {
            Session.LOCAL -> { shopReady.fill(true); startFromShop() }
            Session.CLIENT -> s.sendPerks(s.localIdx, shopPerks)
            else -> if (s.remoteReady) startFromShop()
        }
    }

    private fun startFromShop() {
        val n = shopNext
        if (n < 0) return
        shopNext = -1
        beginLevel(n)
    }

    private fun gemIcon(g: Gfx, cx: Float, cy: Float, r: Float, who: Int) {
        val c = if (who == ION) Col.rgb(0x3FA8FF) else Col.rgb(0x2FD26A)
        val xs = floatArrayOf(cx - r, cx - r * 0.5f, cx + r * 0.5f, cx + r, cx)
        val ys = floatArrayOf(cy - r * 0.2f, cy - r * 0.75f, cy - r * 0.75f, cy - r * 0.2f, cy + r)
        g.fillPoly(xs, ys, 5, Fill.linear(cx - r, cy - r, Col.lighten(c, 0.5f), cx + r, cy + r, Col.darken(c, 0.3f)))
        g.strokePoly(xs, ys, 5, true, r * 0.12f, Col.lighten(c, 0.6f))
    }

    private fun drawShop(g: Gfx) {
        menuBackground(g)
        val h = g.height; val w = g.width
        val s = session ?: run { screen = Screen.MAIN; return }
        title(g, "Лавка перед уровнем ${shopNext % 30 + 1}", h * 0.09f, h * 0.055f)
        g.text("Алмазы с новых уровней — валюта. Покупки действуют на следующий уровень.", w / 2, h * 0.15f, h * 0.026f, Col.argb(200, 220, 230, 255), 1)
        val sides = if (s.mode == Session.LOCAL) listOf(0, 1) else listOf(s.localIdx)
        val pw = min(w * 0.44f, h * 0.95f); val ph = h * 0.7f
        val chained = shopNext >= 0 && Levels.all[shopNext].rope
        for ((n, who) in sides.withIndex()) {
            val px = if (sides.size == 1) w / 2 - pw / 2 else w / 2 + (n - 1) * (pw + h * 0.04f) + h * 0.02f
            val py = h * 0.2f
            val c = if (who == ION) Pal.ION else Pal.SPORE
            g.fillRoundRect(px, py, pw, ph, pw * 0.05f, Fill.linear(px, py, Col.alpha(Col.darken(c, 0.6f), 0.9f), px, py + ph, Col.argb(225, 10, 12, 24)))
            g.strokeRoundRect(px, py, pw, ph, pw * 0.05f, 2.5f, Col.alpha(c, 0.8f))
            g.save(); g.translate(px + pw * 0.14f, py + ph * 0.2f); g.scale(ph * 0.17f, ph * 0.17f)
            menuRenderer.drawCharacter(g, who, 0f, 0f, 1f, 1f, 1, 0f, 0f, time, who, mySkin[who])
            g.restore()
            g.text(Skins.name(who, mySkin[who]), px + pw * 0.28f, py + ph * 0.09f, ph * 0.05f, c, 0, true)
            gemIcon(g, px + pw * 0.3f, py + ph * 0.155f, ph * 0.025f, who)
            g.text("${wallet[who]}", px + pw * 0.35f, py + ph * 0.17f, ph * 0.045f, Col.WHITE, 0, true)
            val rh = ph * 0.13f
            for (k in items.indices) {
                val it = items[k]
                val ry = py + ph * 0.27f + k * rh * 1.08f
                val have = owned(who, k)
                val usable = k != 3 || chained
                val afford = wallet[who] >= it.cost && have < maxOf(k) && usable && !shopReady[who]
                val bg = if (have > 0) Col.argb(170, 60, 140, 90) else Col.argb(150, 20, 24, 40)
                g.fillRoundRect(px + pw * 0.05f, ry, pw * 0.9f, rh, rh * 0.2f, Fill.solid(bg))
                g.text(it.name + (if (have > 1) " ×$have" else ""), px + pw * 0.09f, ry + rh * 0.42f, rh * 0.3f, if (usable) Col.WHITE else Col.argb(120, 255, 255, 255), 0, true)
                g.text(if (usable) it.about else "только на уровнях с цепью", px + pw * 0.09f, ry + rh * 0.78f, rh * 0.22f, Col.argb(190, 210, 220, 240), 0)
                gemIcon(g, px + pw * 0.71f, ry + rh * 0.46f, rh * 0.15f, who)
                g.text("${it.cost}", px + pw * 0.75f, ry + rh * 0.58f, rh * 0.32f, if (afford || have > 0) Col.WHITE else Col.argb(110, 255, 255, 255), 0, true)
                if (!shopReady[who]) hit(px + pw * 0.05f, ry, pw * 0.9f, rh) {
                    if (afford) { buy(who, k); if (k == 3) shopChainBuyer = who } else if (have > 0) refund(who, k)
                }
            }
            val bh = h * 0.075f
            val label = if (shopReady[who]) "Готов!" else "В путь"
            button(g, px + pw * 0.2f, py + ph - bh * 1.25f, pw * 0.6f, bh, label, if (shopReady[who]) Col.rgb(0x3A4A5A) else Col.rgb(0x2F9E5B), enabled = !shopReady[who]) { shopDone(who) }
        }
        if (s.mode != Session.LOCAL && shopReady[s.localIdx]) g.text("Ждём напарника…", w / 2, h * 0.96f, h * 0.03f, Col.WHITE, 1, true)
    }

    private fun charCard(g: Gfx, x: Float, y: Float, cw: Float, ch: Float, who: Int, skin: Int, player: String, highlight: Boolean,
                         onPick: (() -> Unit)?, onSkin: ((Int) -> Unit)?) {
        val c = if (who == ION) Pal.ION else Pal.SPORE
        g.fillRoundRect(x, y, cw, ch, cw * 0.08f, Fill.linear(x, y, Col.alpha(Col.darken(c, 0.55f), 0.9f), x, y + ch, Col.argb(220, 10, 12, 24)))
        g.strokeRoundRect(x, y, cw, ch, cw * 0.08f, if (highlight) 5f else 2.5f, Col.alpha(if (highlight) Col.WHITE else c, 0.85f))
        g.text(if (who == ION) "команда плазмы" else "команда слизи", x + cw / 2, y + ch * 0.08f, ch * 0.05f, Col.alpha(c, 0.9f), 1, false)
        g.text(Skins.name(who, skin).uppercase(), x + cw / 2, y + ch * 0.18f, ch * 0.085f, c, 1, true)
        g.save(); g.translate(x + cw / 2, y + ch * 0.74f); val sc = ch * 0.43f; g.scale(sc, sc)
        menuRenderer.drawCharacter(g, who, 0f, 0f, 1f, 1f, if (who == 0) 1 else -1, 0f, 0f, time, who, skin)
        g.restore()
        g.text(Skins.ABOUT[who][skin.coerceIn(0, Skins.COUNT - 1)], x + cw / 2, y + ch * 0.8f, ch * 0.04f, Col.argb(190, 220, 230, 255), 1)
        g.text(player, x + cw / 2, y + ch * 0.92f, ch * 0.06f, Col.WHITE, 1, highlight)
        if (onPick != null) {
            hit(x, y, cw, ch, onPick)
            g.text("нажмите, чтобы играть", x + cw / 2, y + ch * 0.29f, ch * 0.04f, Col.argb(200, 255, 255, 200), 1)
        }
        if (onSkin != null) {
            val bs = ch * 0.14f
            button(g, x + cw * 0.04f, y + ch * 0.5f, bs, bs, "◀", Col.rgb(0x34407A)) { onSkin(-1) }
            button(g, x + cw * 0.96f - bs, y + ch * 0.5f, bs, bs, "▶", Col.rgb(0x34407A)) { onSkin(1) }
        }
    }

    private fun drawChars(g: Gfx) {
        menuBackground(g)
        val h = g.height; val w = g.width
        title(g, "Персонажи", h * 0.12f, h * 0.065f)
        val cw = min(w * 0.3f, h * 0.55f); val ch = h * 0.52f
        val gap = cw * 0.15f
        for (who in 0..1) {
            val x = w / 2 + (if (who == 0) -gap / 2 - cw else gap / 2)
            val mine = who == soloHero
            charCard(g, x, h * 0.18f, cw, ch, who, mySkin[who], if (mine) "играете вы" else "напарник-ИИ", mine,
                if (mine) null else ({ soloHero = who; platform.prefPut("solo_me", "$who"); session?.me = who })) { d ->
                mySkin[who] = (mySkin[who] + d + Skins.COUNT) % Skins.COUNT
                platform.prefPut("skin$who", "${mySkin[who]}")
                session?.skins?.set(who, mySkin[who])
            }
        }
        button(g, w / 2 - h * 0.25f, h * 0.8f, h * 0.5f, h * 0.085f, "Готово", Col.rgb(0x2F9E5B)) { screen = Screen.LEVELS }
    }

    private fun diffColor(d: Int) = when (d) { Diff.NORMAL -> Col.rgb(0x2E9E5B); Diff.HARD -> Col.rgb(0xC46A1A); else -> Col.rgb(0xB01A3A) }

    private fun cycleDifficulty() {
        difficulty = (difficulty + 1) % 3
        platform.prefPut("diff", "$difficulty")
        val s = session ?: return
        if (s.mode != Session.CLIENT) { s.diff = difficulty; if (s.mode == Session.HOST) s.sendLobby(lobbyLevel) }
        toastMsg(when (difficulty) {
            Diff.NORMAL -> "Норма: без стражей и мигающих лазеров"
            Diff.HARD -> "Сложно: стражи, мигающие лазеры, красные шипы"
            else -> "Кошмар: вечная тьма и быстрые стражи"
        })
    }

    private fun star(g: Gfx, cx: Float, cy: Float, r: Float, c: Int) {
        val xs = FloatArray(10); val ys = FloatArray(10)
        for (i in 0 until 10) {
            val a = -PI.toFloat() / 2 + i * PI.toFloat() / 5
            val rr = if (i % 2 == 0) r else r * 0.45f
            xs[i] = cx + cos(a) * rr; ys[i] = cy + sin(a) * rr
        }
        g.fillPoly(xs, ys, 10, Fill.solid(c))
    }

    // ================================================================== game screen
    private fun drawGame(world: Gfx, g: Gfx, dt: Float) {
        val s = session ?: run { screen = Screen.MAIN; return }
        val sim = s.sim ?: run { screen = Screen.LOBBY; return }
        val lv = sim.level
        val th = Pal.THEMES[lv.world.coerceIn(0, 4)]
        tint = th.top
        val topBar = g.height * 0.075f
        renderer.hintsOn = hintsOn
        if (active3d) {
            // the world is drawn in 3D under this layer (frame3d); here only what floats over it
            renderer.drawHints3d(g, sim, time, s.localIdx, view3.cam, hintStrips)
            for (p in 0..1) if (s.localIdx < 0 || p != s.localIdx) offscreenArrow3d(g, sim, p, topBar)
        } else {
            hintStrips.clear()
            renderer.skins[0] = s.skins[0]; renderer.skins[1] = s.skins[1]
            renderer.layout(world, topBar)
            renderer.drawBackground(world, th, lv.world, time)
            renderer.drawWorld(world, sim, time, s.localIdx, dt)
        }
        drawBotOverlay(g, s, sim)

        // top bar
        g.fillRect(0f, 0f, g.width, topBar, Fill.linear(0f, 0f, Col.argb(230, 8, 10, 20), 0f, topBar, Col.argb(160, 8, 10, 20)))
        val fs = topBar * 0.45f
        button(g, topBar * 0.15f, topBar * 0.12f, topBar * 1.6f, topBar * 0.76f, "II", Col.rgb(0x34407A)) { paused = !paused }
        g.text("${lv.index + 1}. ${lv.name}", topBar * 2.0f, topBar * 0.66f, fs, Col.WHITE, 0, true)
        val tx = g.width * 0.52f
        g.text(Diff.NAMES[sim.diff], tx, topBar * 0.62f, fs * 0.8f, diffColor(sim.diff), 1, true)
        // gem counters
        var gx = g.width * 0.64f
        for (e in 0..1) {
            val total = lv.gems.count { it.element == e }
            if (total == 0) continue
            val got = lv.gems.indices.count { lv.gems[it].element == e && (sim.gems shr it) and 1L != 0L }
            val c = if (e == ION) Pal.ION else Pal.SPORE
            g.fillPoly(floatArrayOf(gx, gx + fs * 0.4f, gx, gx - fs * 0.4f), floatArrayOf(topBar * 0.2f, topBar * 0.5f, topBar * 0.8f, topBar * 0.5f), 4, Fill.solid(c))
            g.text("$got/$total", gx + fs * 0.6f, topBar * 0.66f, fs * 0.9f, Col.WHITE, 0, true)
            gx += fs * 3.4f
        }
        val bot = s.bot
        if (bot != null) {
            // solo: take over the partner's hero; tell the partner to follow or to wait
            if (!paused) {
                val bw = min(g.width * 0.11f, topBar * 2.8f); val bh = topBar * 0.76f; val by = topBar * 0.12f
                val x2 = g.width - topBar * 0.15f - bw; val x1 = x2 - bw - topBar * 0.12f
                val other = bot.hero
                button(g, x1, by, bw, bh, "⇄ " + Skins.name(other, s.skins[other]), if (other == ION) Col.rgb(0x2A5AA8) else Col.rgb(0x3E8A3A), small = true) {
                    if (s.swap()) {
                        clearQueuedActions()
                        toastMsg("Теперь вы — ${Skins.name(s.me, s.skins[s.me])}, напарник ждёт")
                        sfx(Sfx.KEY, 0.5f)
                    }
                }
                val follow = bot.mode == Bot.FOLLOW
                button(g, x2, by, bw, bh, if (follow) "Жди" else "За мной", Col.rgb(0x6A4BC4), small = true) { if (follow) bot.stay(sim) else bot.follow() }
            }
        } else {
            val ping = if (s.rttMs >= 0) "${s.rttMs} мс" else "…"
            val pc = when { s.rttMs < 0 -> Col.WHITE; s.rttMs < 80 -> Col.rgb(0x8BEA8B); s.rttMs < 180 -> Col.rgb(0xFFE070); else -> Col.rgb(0xFF8A8A) }
            g.text(ping, g.width - topBar * 0.3f, topBar * 0.66f, fs * 0.85f, pc, 2, true)
        }
        if (lv.tether > 0f) {
            val k = sim.tetherTension()
            val bw = g.width * 0.12f
            val bx = g.width * 0.52f - bw / 2; val by = topBar * 0.86f
            g.fillRect(bx, by, bw, topBar * 0.08f, Fill.solid(Col.argb(120, 255, 255, 255)))
            g.fillRect(bx, by, bw * k, topBar * 0.08f, Fill.solid(if (k > 0.8f) Pal.LASER else Pal.SPORE_GLOW))
        }

        // controls
        layoutControls(g)
        drawControls(g, if (s.localIdx == ION) Pal.ION else Pal.SPORE, false, dt)

        // death overlay
        if (sim.phase == Sim.DEAD) {
            val k = (sim.phaseT / 20f).coerceAtMost(1f)
            g.fillRect(0f, 0f, g.width, g.height, Fill.solid(Col.argb((70 * k).toInt(), 120, 0, 20)))
            val who = if (sim.deadWho in 0..1) Skins.name(sim.deadWho, s.skins[sim.deadWho]) else ""
            val text = when (sim.cause) {
                Cause.POOL -> if (sim.deadWho == SPORE) "$who — в плазме!" else "$who — в слизи!"
                Cause.VOID -> "$who — в бездне"
                Cause.SPIKE -> "$who — на шипах"
                Cause.LASER -> "$who — под лазером"
                Cause.TETHER -> "Нить порвалась — держитесь ближе!"
                Cause.DRONE -> "$who — пойман стражем"
                Cause.MINE -> "$who — на мине!"
                Cause.SHOT -> "$who — подстрелен"
                Cause.FIRE -> "$who — сгорел в огненной цепи"
                Cause.BLAST -> "$who — накрыло ракетой"
                Cause.BLADE -> "$who — под лопастями пил"
                Cause.TIME -> "Время вышло!"
                else -> "Попробуйте ещё раз"
            }
            title(g, text, g.height * 0.45f, g.height * 0.055f)
            g.text("Попытка ${s.deaths + 1}", g.width / 2, g.height * 0.52f, g.height * 0.03f, Col.argb(200, 255, 220, 220), 1)
        }
        if (deathFlash > 0f) { g.fillRect(0f, 0f, g.width, g.height, Fill.solid(Col.argb((deathFlash * 90).toInt(), 255, 255, 255))); deathFlash -= dt * 3f }
        // back at a checkpoint the world is frozen: take your time
        if (sim.hold && sim.phase == Sim.PLAY) {
            val pulse = 0.75f + 0.25f * sin(time * 3f)
            val bw = g.width * 0.56f; val bh = g.height * 0.075f; val bx = g.width / 2 - bw / 2; val by = g.height * 0.14f
            g.fillRoundRect(bx, by, bw, bh, bh / 2, Fill.solid(Col.argb(190, 10, 14, 24)))
            g.strokeRoundRect(bx, by, bw, bh, bh / 2, 2f, Col.argb((200 * pulse).toInt(), 120, 230, 170))
            g.text("Время стоит — двигайтесь, когда будете готовы", g.width / 2, by + bh * 0.64f, bh * 0.4f, Col.argb((255 * pulse).toInt(), 200, 255, 220), 1, true)
        }

        // hint banner
        if (hintT > 0f && sim.phase == Sim.PLAY) {
            val a = min(1f, hintT)
            val bw = min(g.width * 0.8f, g.height * 1.6f)
            val fs2 = g.height * 0.032f
            val lines = wrap(g, lv.hint, fs2, bw * 0.92f)
            val bh = fs2 * (lines.size * 1.35f + 1.2f)
            val bx = g.width / 2 - bw / 2; val by = topBar + g.height * 0.03f
            g.fillRoundRect(bx, by, bw, bh, fs2, Fill.solid(Col.argb((210 * a).toInt(), 12, 16, 34)))
            g.strokeRoundRect(bx, by, bw, bh, fs2, 2f, Col.alpha(th.topLight, 0.7f * a))
            lines.forEachIndexed { i, l -> g.text(l, g.width / 2, by + fs2 * (1.45f + i * 1.35f), fs2, Col.alpha(Col.WHITE, a), 1) }
        }

        if (sim.phase == Sim.WIN && winShownFor == lv.index) drawWin(g, s, sim)
        else if (paused) drawPause(g, s)
        if (!s.connected && s.mode != Session.LOCAL) drawDisconnected(g, s)
        // the world under this layer may still show the last level: cover it until the new one is built
        if (active3d && !ready3d) drawLoading3d(g, lv)
    }

    private val botT = FloatArray(3); private val scr = FloatArray(3)

    /** A world point (map x, y down; z across the band) on the screen; false when it is behind the 3D camera. */
    private fun toScreen(g: Gfx, x: Float, y: Float, z: Float, out: FloatArray): Boolean {
        if (active3d) {
            if (!view3.cam.project(x, -y, z, out)) return false
            out[0] *= g.width; out[1] *= g.height
            return true
        }
        out[0] = (x - renderer.camX) * renderer.scale + renderer.ox
        out[1] = (y - renderer.camY) * renderer.scale + renderer.oy
        return true
    }

    /** Solo: the spot the partner heads for, and what it says over its head. */
    private fun drawBotOverlay(g: Gfx, s: Session, sim: Sim) {
        val bot = s.bot ?: return
        val p = bot.hero
        val c = if (p == ION) Pal.ION else Pal.SPORE
        if (bot.target(botT)) {
            val tz = if (botT[2].isNaN()) view3.ipz(sim, p) else botT[2]
            if (toScreen(g, botT[0], botT[1], tz, scr)) {
                val k = if (active3d) view3.cam.unitAt(botT[0], -botT[1], tz) * g.height else renderer.scale
                val pulse = 0.5f + 0.5f * sin(time * 5f)
                val rr = k * (0.35f + 0.08f * pulse)
                // a ring on the floor and a little arrow bobbing over it
                g.strokeOval(scr[0] - rr, scr[1] - rr * 0.4f, rr * 2, rr * 0.8f, max(2f, k * 0.06f), Col.alpha(c, 0.55f + 0.35f * pulse))
                val ay = scr[1] - k * (0.9f + 0.15f * pulse)
                g.fillPoly(floatArrayOf(scr[0] - k * 0.18f, scr[0] + k * 0.18f, scr[0]), floatArrayOf(ay - k * 0.22f, ay - k * 0.22f, ay), 3, Fill.solid(Col.alpha(c, 0.85f)))
            }
        }
        if (bot.sayT > 0f && bot.say.isNotEmpty() && !(sim.phase == Sim.DEAD && sim.deadWho == p)) {
            val hx: Float; val hy: Float; val hz: Float
            if (active3d) { hx = view3.ipx(sim, p) + Phys.PW / 2; hy = view3.ipy(sim, p) - 0.35f; hz = view3.ipz(sim, p) }
            else { hx = renderer.ipx(sim, p) + Phys.PW / 2; hy = renderer.ipy(sim, p) - 0.35f; hz = 0f }
            if (toScreen(g, hx, hy, hz, scr)) {
                val a = min(1f, bot.sayT * 3f)
                val fs = g.height * 0.03f
                val tw = g.textWidth(bot.say, fs, true) + fs * 1.4f
                val bh = fs * 1.9f
                val bx = (scr[0] - tw / 2).coerceIn(4f, max(4f, g.width - tw - 4f))
                val by = (scr[1] - bh - fs * 0.6f).coerceIn(g.height * 0.08f, max(g.height * 0.08f, g.height - bh - 4f))
                val bg = Col.argb((200 * a).toInt(), 10, 14, 26)
                // the tail towards the speaker
                val tx = scr[0].coerceIn(bx + bh / 2, bx + tw - bh / 2)
                g.fillPoly(floatArrayOf(tx - fs * 0.3f, tx + fs * 0.3f, tx), floatArrayOf(by + bh - 1f, by + bh - 1f, by + bh + fs * 0.5f), 3, Fill.solid(bg))
                g.fillRoundRect(bx, by, tw, bh, bh / 2, Fill.solid(bg))
                g.strokeRoundRect(bx, by, tw, bh, bh / 2, 2f, Col.alpha(c, 0.8f * a))
                g.text(bot.say, bx + tw / 2, by + bh * 0.66f, fs, Col.alpha(Col.WHITE, a), 1, true)
            }
        }
    }

    private val arrowR = FloatArray(3); private val arrowU = FloatArray(3)
    /** In 3D a hero out of sight (the partner, or one of two on a shared screen) gets an arrow at the edge of the screen. */
    private fun offscreenArrow3d(g: Gfx, sim: Sim, p: Int, topBar: Float) {
        if (sim.phase == Sim.DEAD && sim.deadWho == p) return
        val a = view3.anim[p]
        val x = (if (a.rx.isNaN()) sim.px[p] else a.rx) + Phys.PW / 2
        val y = -((if (a.ry.isNaN()) sim.py[p] else a.ry) + Phys.PH / 2)
        val z = if (a.rx.isNaN()) sim.pz[p] else a.rz
        val cam = view3.cam
        val front = cam.project(x, y, z, pick3)
        if (front && pick3[0] in 0.03f..0.97f && pick3[1] * g.height in topBar..(g.height * 0.97f)) return
        // behind the camera: which way it is along the camera's own right and up
        var dx: Float; var dy: Float
        if (front) { dx = pick3[0] - 0.5f; dy = pick3[1] - 0.5f }
        else {
            cam.right(arrowR); cam.up(arrowU)
            val vx = x - cam.ex; val vy = y - cam.ey; val vz = z - cam.ez
            dx = vx * arrowR[0] + vy * arrowR[1] + vz * arrowR[2]; dy = -(vx * arrowU[0] + vy * arrowU[1] + vz * arrowU[2])
        }
        val l = kotlin.math.sqrt(dx * dx + dy * dy).coerceAtLeast(1e-4f)
        dx /= l; dy /= l
        val cx = g.width / 2 + dx * g.width * 0.44f
        val cy = (g.height + topBar) / 2 + dy * (g.height - topBar) * 0.4f
        val c = if (p == ION) Pal.ION else Pal.SPORE
        val r = g.height * 0.035f * (1f + 0.08f * sin(time * 6f))
        val ang = kotlin.math.atan2(dy, dx)
        g.save(); g.translate(cx, cy); g.rotate(ang)
        g.fillOval(-r * 1.25f, -r * 1.25f, r * 2.5f, r * 2.5f, Fill.radial(0f, 0f, r * 1.25f, Col.argb(150, 8, 10, 20), Col.argb(0, 8, 10, 20)))
        g.fillPoly(floatArrayOf(r, -r * 0.55f, -r * 0.55f), floatArrayOf(0f, -r * 0.7f, r * 0.7f), 3, Fill.solid(c))
        g.restore()
        val far = kotlin.math.sqrt((x - cam.tx) * (x - cam.tx) + (y - cam.ty) * (y - cam.ty) + (z - cam.tz) * (z - cam.tz)).toInt()
        g.text("${Skins.name(p, session?.skins?.get(p) ?: 0)} · $far м", cx - dx * r * 2.2f, cy - dy * r * 2.2f + r * 0.35f, r * 0.62f, Col.alpha(c, 0.95f), 1, true)
    }

    // ================================================================== 3D world
    /**
     * Draws the 3D world into the current GL framebuffer ([w] x [h] pixels). Call it on the GL
     * thread right after [frame], while [active3d]: the interface drawn by [frame] goes on top.
     * Returns false when nothing was drawn (3D is off, or it failed and the game fell back to 2D).
     */
    fun frame3d(gl: Gl, w: Int, h: Int, dt: Float): Boolean {
        if (!active3d) return false
        val s = session ?: return false
        val sim = s.sim ?: return false
        // building a level takes a moment: let the loading screen reach the display first
        if (r3?.ready(sim) != true && loadSkip == 0) { loadSkip = 1; return false }
        loadSkip = 0
        return try {
            val r = r3 ?: Render3D(gl).also { r3 = it }
            r.quality = quality3d
            r.frameGen = frameGen3d
            r.targetHz = renderHz
            r.ghostGems = renderer.ghostGems
            r.hintStrips = hintStrips
            r.draw(view3, sim, w, h, time, if (paused && s.mode == Session.LOCAL) 0f else dt, s.skins, s.localIdx)
            true
        } catch (e: Throwable) {
            platform.log("3D renderer failed: ${e.stackTraceToString().take(1500)}")
            broken3d = true
            r3 = null
            toastMsg("3D не запустилось на этом устройстве — игра переключена в 2D")
            false
        }
    }

    private var loadSkip = 0
    /** The 3D world of the current level is built (until then a loading screen covers it). */
    private val ready3d: Boolean get() { val r = r3 ?: return false; val sim = session?.sim ?: return false; return r.ready(sim) }

    /** The platform cannot draw 3D at all (no OpenGL ES 3 context): play in 2D from now on. */
    fun fail3d(why: String) {
        if (broken3d) return
        platform.log("3D unavailable: $why")
        broken3d = true; r3 = null
        toastMsg("3D не запустилось на этом устройстве — игра переключена в 2D")
    }

    private fun drawLoading3d(g: Gfx, lv: Level) {
        val h = g.height; val w = g.width
        g.fillRect(0f, 0f, w, h, Fill.linear(0f, 0f, Col.rgb(0x0C1228), 0f, h, Col.rgb(0x04050B)))
        val th = Pal.THEMES[lv.world.coerceIn(0, 4)]
        g.setAdditive(true)
        g.fillOval(w / 2 - h * 0.6f, h * 0.2f, h * 1.2f, h * 0.6f, Fill.radial(w / 2, h * 0.5f, h * 0.6f, Col.alpha(th.topLight, 0.16f), Col.withA(th.topLight, 0)))
        g.setAdditive(false)
        title(g, "${lv.index + 1}. ${lv.name}", h * 0.42f, h * 0.07f)
        val cx = w / 2; val cy = h * 0.56f; val r = h * 0.035f
        for (i in 0 until 8) {
            val a = time * 4f + i * PI.toFloat() / 4
            g.fillOval(cx + cos(a) * r - r * 0.18f, cy + sin(a) * r - r * 0.18f, r * 0.36f, r * 0.36f, Fill.solid(Col.alpha(if (i % 2 == 0) Pal.ION_GLOW else Pal.SPORE_GLOW, (i + 1) / 8f)))
        }
        g.text("Строим 3D-мир…", w / 2, h * 0.68f, h * 0.032f, Col.argb(200, 200, 215, 255), 1)
    }

    /** Stats of the 3D renderer for the FPS overlay ("" when 3D is off). */
    fun status3d(): String { val r = r3 ?: return ""; return "3D ${Quality3.NAMES[quality3d]} · ${(r.scale * 100).toInt()}%" + (if (r.samples > 0) " · MSAA ${r.samples}x" else "") + (if (r.halfRate) " · ½ частоты" else "") + (if (r.fgOn) " · ген. кадров" else "") + (if (r.baked) " · запечённый свет" else "") + " · ${r.drawCalls} dc" }

    /** The 3D renderer asks for every other refresh (it cannot hold 120/144 Hz crisply on this phone). */
    val halfRate3d: Boolean get() = r3?.halfRate == true

    /** The GL context is gone: its objects died with it, so just forget them (no GL calls). */
    fun drop3d() { r3 = null }

    /** Frees the 3D renderer's GPU objects (the GL context must be current). */
    fun free3d() { try { r3?.free() } catch (_: Throwable) {}; r3 = null }

    private fun wrap(g: Gfx, text: String, size: Float, maxW: Float): List<String> {
        val out = ArrayList<String>()
        var line = ""
        for (word in text.split(" ")) {
            val cand = if (line.isEmpty()) word else "$line $word"
            if (g.textWidth(cand, size) > maxW && line.isNotEmpty()) { out += line; line = word } else line = cand
        }
        if (line.isNotEmpty()) out += line
        return out
    }

    private fun drawWin(g: Gfx, s: Session, sim: Sim) {
        val h = g.height; val w = g.width
        val k = (sim.phaseT / 30f).coerceAtMost(1f)
        g.fillRect(0f, 0f, w, h, Fill.solid(Col.argb((150 * k).toInt(), 4, 6, 16)))
        if (k < 1f) return
        val pw = min(w * 0.6f, h * 1.1f); val ph = h * 0.62f
        val px = w / 2 - pw / 2; val py = h * 0.18f
        panel(g, px, py, pw, ph)
        title(g, "Уровень пройден!", py + h * 0.09f, h * 0.06f)
        val lv = sim.level
        val allGems = sim.gemCount() == lv.gems.size
        val clean = s.deaths == 0
        val st = 1 + (if (allGems) 1 else 0) + (if (clean) 1 else 0)
        for (i in 0 until 3) star(g, w / 2 + (i - 1) * h * 0.09f, py + h * 0.19f, h * 0.035f, if (i < st) Pal.GOLD else Col.argb(70, 255, 255, 255))
        val fs = h * 0.03f
        g.text(if (clean) "Без единой смерти!" else "Звезда за прохождение без смертей", w / 2, py + h * 0.28f, fs, if (clean) Col.rgb(0x8BEA8B) else Col.WHITE, 1)
        g.text("Кристаллы ${sim.gemCount()} из ${lv.gems.size}", w / 2, py + h * 0.33f, fs, if (allGems) Col.rgb(0x8BEA8B) else Col.WHITE, 1)
        g.text("Попыток: ${s.deaths + 1}", w / 2, py + h * 0.38f, fs, Col.WHITE, 1)
        // what went into the purses
        for (who in 0..1) {
            if (s.mode != Session.LOCAL && who != s.localIdx) continue
            val gx = w / 2 + (if (s.mode == Session.LOCAL) (who - 0.5f) * pw * 0.45f else 0f)
            gemIcon(g, gx - h * 0.09f, py + h * 0.445f, h * 0.022f, who)
            g.text("${Skins.name(who, mySkin[who])}: ${wallet[who]}" + (if (earned[who] > 0) "  (+${earned[who]})" else ""), gx - h * 0.06f, py + h * 0.455f, fs * 0.9f, Col.WHITE, 0)
        }
        val bh = h * 0.08f; val bw = pw * 0.28f
        val by = py + ph - bh * 1.35f
        if (s.mode == Session.CLIENT) {
            g.text("Хост выбирает, что дальше…", w / 2, by + bh * 0.6f, fs * 1.1f, Col.WHITE, 1, true)
        } else {
            val last = lv.index % 30 == 29
            button(g, w / 2 - bw * 1.55f, by, bw, bh, "Уровни", Col.rgb(0x34407A)) { screen = Screen.LEVELS; if (s.mode == Session.HOST) s.send(msg(Proto.TO_LOBBY)) }
            button(g, w / 2 - bw / 2, by, bw, bh, "Ещё раз", Col.rgb(0x6A4BC4)) { beginLevel(lv.index) }
            button(g, w / 2 + bw * 0.55f, by, bw, bh, if (last) "Финал!" else "Дальше", Col.rgb(0x2F9E5B)) {
                if (last) { screen = if (s.mode == Session.LOCAL) Screen.LEVELS else Screen.LOBBY; if (s.mode == Session.HOST) s.send(msg(Proto.TO_LOBBY)) }
                else { if (s.mode == Session.HOST) s.sendShop(lv.index + 1); openShop(lv.index + 1) }
            }
            if (last) g.text(if (lv.index < 30) "Глава 1 пройдена! Дальше — Глава 2: «Скованные»." else "Вы прошли обе главы. Цепь не разорвать!", w / 2, py + h * 0.44f, fs, Pal.GOLD, 1, true)
        }
    }

    private fun drawPause(g: Gfx, s: Session) {
        val h = g.height; val w = g.width
        g.fillRect(0f, 0f, w, h, Fill.solid(Col.argb(150, 4, 6, 16)))
        val pw = min(w * 0.45f, h * 0.8f); val bh = h * 0.085f
        val px = w / 2 - pw / 2
        val canControl = s.mode != Session.CLIENT
        val skippable = canControl && s.deaths >= 8 && s.levelIndex % 30 < 29
        val n = 4 + (if (skippable) 1 else 0)
        val ph = bh * (n * 1.2f + 1.6f)
        val py = h / 2 - ph / 2
        panel(g, px, py, pw, ph)
        title(g, if (s.mode == Session.LOCAL) "Пауза" else "Меню", py + bh * 0.95f, h * 0.05f)
        var y = py + bh * 1.4f
        button(g, px + pw * 0.1f, y, pw * 0.8f, bh, "Продолжить", Col.rgb(0x2F9E5B)) { paused = false }; y += bh * 1.2f
        button(g, px + pw * 0.1f, y, pw * 0.8f, bh, if (canControl) "Начать уровень заново" else "Попросить перезапуск", Col.rgb(0x34407A)) { s.restartLevel(); paused = false }; y += bh * 1.2f
        if (skippable) {
            button(g, px + pw * 0.1f, y, pw * 0.8f, bh, "Пропустить уровень", Col.rgb(0x8A6A2A)) {
                val i = s.levelIndex
                unlockAfter(i)
                beginLevel(i + 1)
            }
            y += bh * 1.2f
        }
        if (canControl) {
            button(g, px + pw * 0.1f, y, pw * 0.8f, bh, "Выбор уровня", Col.rgb(0x34407A)) { paused = false; screen = Screen.LEVELS; if (s.mode == Session.HOST) s.send(msg(Proto.TO_LOBBY)) }
        } else {
            button(g, px + pw * 0.1f, y, pw * 0.8f, bh, "Метка: коснитесь карты", Col.rgb(0x2A3050), enabled = false) {}
        }
        y += bh * 1.2f
        button(g, px + pw * 0.1f, y, pw * 0.8f, bh, "Выйти в меню", Col.rgb(0x7A3A4A)) { leaveSession() }
    }

    private fun drawDisconnected(g: Gfx, s: Session) {
        val h = g.height; val w = g.width
        g.fillRect(0f, 0f, w, h, Fill.solid(Col.argb(190, 4, 6, 16)))
        title(g, s.disconnectReason.ifEmpty { "Связь потеряна" }, h * 0.45f, h * 0.05f)
        button(g, w / 2 - h * 0.3f, h * 0.55f, h * 0.6f, h * 0.09f, "В меню", Col.rgb(0x505A80)) { leaveSession() }
    }
}
