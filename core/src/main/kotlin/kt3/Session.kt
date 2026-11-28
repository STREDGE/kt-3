package kt3

import kotlin.math.abs

/**
 * Runs one co-op game: either both players on this device (LOCAL), or networked
 * (HOST simulates authoritatively, CLIENT predicts its own movement and
 * reconciles with host snapshots).
 */
class Session(val mode: Int, val conn: Connection?, var hostRole: Int = ION, var diff: Int = Diff.HARD) {
    companion object {
        const val LOCAL = 0
        const val HOST = 1
        const val CLIENT = 2
        private const val HIST = 1024
    }

    var sim: Sim? = null
    var levelIndex = -1
    var remoteName = ""
    var connected = conn != null
    var disconnectReason = ""
    var rttMs = -1
    var lastPingSent = 0L
    var deaths = 0
    /** Look chosen for each team (index into Skins). */
    val skins = IntArray(2)
    var wins = 0

    /** Which character this device controls. -1 in LOCAL mode (both). */
    val localIdx: Int get() = when (mode) { LOCAL -> -1; HOST -> hostRole; else -> 1 - hostRole }
    val remoteIdx: Int get() = if (localIdx < 0) -1 else 1 - localIdx

    // host side
    private val clientQueue = ArrayDeque<Long>() // (seq shl 8) | bits
    private var clientBits = 0
    private var ackSeq = 0
    private var snapCounter = 0

    // client side
    private var seq = 0
    private val history = IntArray(HIST)
    private var pendingSnap: ByteArray? = null
    private var pendingAck = 0
    private var pendingHostBits = 0
    private var hostBits = 0

    val events = ArrayList<FloatArray>()     // to render/sound this frame
    private val netEvents = ArrayList<FloatArray>()
    val marks = ArrayList<FloatArray>()      // pings received
    var lobbyChanged = false
    var remoteProgress = 0
    var startRequested = -1
    var roleRequest = -1
    var toLobby = false
    var helloOk = mode != CLIENT

    fun send(m: Msg) { conn?.send(m) }

    fun sendHello(name: String, progress: Int) {
        send(msg(Proto.HELLO) { writeInt(Proto.VERSION); writeUTF(name); writeInt(progress) })
    }

    fun sendLobby(level: Int) { send(msg(Proto.LOBBY) { writeByte(hostRole); writeInt(level); writeByte(diff); writeByte(skins[0]); writeByte(skins[1]) }) }

    /** Client: ask the host to let us play [role]. */
    fun requestRole(role: Int) { send(msg(Proto.ROLE) { writeByte(role) }) }
    fun sendSkin(role: Int, skin: Int) { skins[role] = skin; send(msg(Proto.SKIN) { writeByte(role); writeByte(skin) }) }

    /** Shop purchases for the next level (both players). */
    val perks = Perks()
    /** Client: the host sent us to the shop before this level (-1 none). */
    var shopRequested = -1
    /** Host: the client has finished shopping. */
    var remoteReady = false

    fun startLevel(index: Int) {
        levelIndex = index
        sim = Sim(Levels.all[index], diff, Perks().also { it.copyFrom(perks) }).also { it.authority = mode != CLIENT }
        clientQueue.clear(); clientBits = 0; ackSeq = 0; seq = 0; pendingSnap = null; hostBits = 0
        deaths = 0
        if (mode == HOST) send(msg(Proto.START) { writeInt(index); writeByte(hostRole); writeByte(diff); writeByte(skins[0]); writeByte(skins[1]); perks.write(this) })
        perks.clear(); remoteReady = false
    }

    fun sendShop(index: Int) { remoteReady = false; send(msg(Proto.SHOP) { writeInt(index) }) }
    fun sendPerks(role: Int, mine: Perks) { send(msg(Proto.PERKS) { writeByte(role); writeByte(mine.shield[role]); writeBoolean(mine.jump[role]); writeBoolean(mine.run[role]); writeByte(mine.chain) }) }

    fun restartLevel() {
        when (mode) {
            CLIENT -> send(msg(Proto.RESTART))
            else -> { sim?.reset(); if (mode == HOST) send(msg(Proto.START) { writeInt(levelIndex); writeByte(hostRole); writeByte(diff); writeByte(skins[0]); writeByte(skins[1]); (sim?.perks ?: Perks()).write(this) }) }
        }
    }

    /** The partner's lantern direction (radians), NaN until known. */
    var remoteAim = Float.NaN
    private var lastAimSent = Float.NaN
    private var lastAimAt = 0L
    /** Sends where my lantern points, at most ~12 times a second and only when it moved. */
    fun sendAim(a: Float, now: Long) {
        if (mode == LOCAL || !connected) return
        if (now - lastAimAt < 80 || (!lastAimSent.isNaN() && abs(a - lastAimSent) < 0.03f)) return
        lastAimAt = now; lastAimSent = a
        send(msg(Proto.AIM) { writeShort((a * 1000f).toInt().coerceIn(-32000, 32000)) })
    }

    fun sendMark(x: Float, y: Float, who: Int) {
        send(msg(Proto.MARK) { writeFloat(x); writeFloat(y); writeByte(who) })
    }

    /** Handles network messages. Call once per tick before [tick]. */
    fun poll(now: Long) {
        val c = conn ?: return
        while (true) {
            val m = c.incoming.poll() ?: break
            val r = m.reader()
            when (m.type) {
                Proto.HELLO -> {
                    val v = r.readInt()
                    if (v != Proto.VERSION) { disconnectReason = "Разные версии игры ($v ≠ ${Proto.VERSION})"; c.close(); break }
                    remoteName = r.readUTF(); remoteProgress = r.readInt(); helloOk = true; lobbyChanged = true
                }
                Proto.LOBBY -> { hostRole = r.readByte().toInt(); r.readInt(); diff = r.readByte().toInt(); skins[0] = r.readByte().toInt(); skins[1] = r.readByte().toInt(); lobbyChanged = true }
                Proto.ROLE -> if (mode == HOST) { roleRequest = r.readByte().toInt() }
                Proto.SKIN -> { val role = r.readByte().toInt(); val sk = r.readByte().toInt(); if (role in 0..1) skins[role] = sk.coerceIn(0, Skins.COUNT - 1); lobbyChanged = true }
                Proto.START -> {
                    val idx = r.readInt(); hostRole = r.readByte().toInt(); diff = r.readByte().toInt(); skins[0] = r.readByte().toInt(); skins[1] = r.readByte().toInt()
                    perks.read(r)
                    if (mode == CLIENT) { startRequested = idx }
                }
                Proto.INPUT -> if (mode == HOST) {
                    val s = r.readInt(); val b = r.readByte().toInt() and 0xFF
                    clientQueue.addLast((s.toLong() shl 8) or b.toLong())
                }
                Proto.SNAP -> if (mode == CLIENT) {
                    val lvl = r.readInt()
                    val ack = r.readInt(); val hb = r.readByte().toInt()
                    val len = r.readInt(); val data = ByteArray(len); r.readFully(data)
                    if (lvl == levelIndex) { pendingSnap = data; pendingAck = ack; pendingHostBits = hb }
                }
                Proto.EVENT -> if (mode == CLIENT) {
                    val lvl = r.readInt()
                    val e = floatArrayOf(r.readByte().toFloat(), r.readFloat(), r.readFloat(), r.readByte().toFloat())
                    if (lvl == levelIndex) netEvents.add(e)
                    if (e[0].toInt() == Ev.DIE) deaths++
                }
                Proto.PING -> send(msg(Proto.PONG) { writeLong(r.readLong()) })
                Proto.PONG -> rttMs = (now - r.readLong()).toInt()
                Proto.AIM -> remoteAim = r.readShort() / 1000f
                Proto.MARK -> marks.add(floatArrayOf(r.readFloat(), r.readFloat(), r.readByte().toFloat()))
                Proto.RESTART -> if (mode == HOST) restartLevel()
                Proto.TO_LOBBY -> toLobby = true
                Proto.SHOP -> if (mode == CLIENT) shopRequested = r.readInt()
                Proto.PERKS -> if (mode == HOST) {
                    val role = r.readByte().toInt().coerceIn(0, 1)
                    perks.shield[role] = r.readByte().toInt(); perks.jump[role] = r.readBoolean(); perks.run[role] = r.readBoolean()
                    perks.chain = maxOf(perks.chain, r.readByte().toInt())
                    remoteReady = true
                }
                Proto.PROGRESS -> remoteProgress = r.readInt()
                Proto.BYE -> { disconnectReason = "Напарник вышел из игры"; c.close() }
            }
        }
        if (c.closed && connected) {
            connected = false
            if (disconnectReason.isEmpty()) disconnectReason = "Связь потеряна" + (c.error?.let { " ($it)" } ?: "")
        }
        if (now - lastPingSent > 1000) { lastPingSent = now; send(msg(Proto.PING) { writeLong(now) }) }
    }

    /** Advances the game one fixed step. localBits: this device's input (LOCAL: Ion's), local2: Spore's in LOCAL mode. */
    fun tick(localBits: Int, local2: Int = 0) {
        val s = sim ?: return
        s.capturePrev()
        events.clear()
        events.addAll(netEvents); netEvents.clear()
        when (mode) {
            LOCAL -> {
                val before = s.phase
                s.step(localBits, local2)
                events.addAll(s.events)
                if (before == Sim.PLAY && s.phase == Sim.DEAD) deaths++
            }
            HOST -> {
                // consume one client input per tick; catch up if the queue grows
                while (clientQueue.size > 4) clientQueue.removeFirst()
                val next = clientQueue.removeFirstOrNull()
                if (next != null) { clientBits = (next and 0xFF).toInt(); ackSeq = (next shr 8).toInt() }
                val inp = IntArray(2)
                inp[hostRole] = localBits; inp[1 - hostRole] = clientBits
                val before = s.phase
                s.step(inp[0], inp[1])
                if (before == Sim.PLAY && s.phase == Sim.DEAD) deaths++
                events.addAll(s.events)
                for (e in s.events) if (Ev.authoritative(e[0].toInt())) {
                    send(msg(Proto.EVENT) { writeInt(levelIndex); writeByte(e[0].toInt()); writeFloat(e[1]); writeFloat(e[2]); writeByte(e[3].toInt()) })
                }
                snapCounter++
                if (snapCounter % 2 == 0 || s.events.isNotEmpty()) {
                    val state = s.save()
                    send(msg(Proto.SNAP) { writeInt(levelIndex); writeInt(ackSeq); writeByte(localBits); writeInt(state.size); write(state) })
                }
            }
            CLIENT -> {
                seq++
                history[seq % HIST] = localBits
                send(msg(Proto.INPUT) { writeInt(seq); writeByte(localBits) })
                val me = localIdx
                val snap = pendingSnap
                if (snap != null) {
                    pendingSnap = null
                    s.load(snap)
                    hostBits = pendingHostBits
                    // replay inputs the host has not seen yet (events suppressed)
                    val from = pendingAck + 1
                    if (seq - from < HIST - 1) {
                        for (q in from until seq) {
                            val inp = IntArray(2); inp[me] = history[q % HIST]; inp[1 - me] = hostBits
                            s.step(inp[0], inp[1])
                        }
                    }
                }
                val inp = IntArray(2); inp[me] = localBits; inp[1 - me] = hostBits
                s.step(inp[0], inp[1])
                // only non-authoritative feedback comes from prediction
                for (e in s.events) if (!Ev.authoritative(e[0].toInt())) events.add(e)
            }
        }
    }

    fun close() {
        conn?.send(msg(Proto.BYE))
        Thread { Thread.sleep(150); conn?.close() }.start()
    }
}
