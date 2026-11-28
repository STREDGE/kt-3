package kt3

import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketTimeoutException
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

object Proto {
    const val VERSION = 9
    const val GAME_PORT = 47800
    const val DISCOVERY_PORT = 47801

    const val HELLO = 1
    const val LOBBY = 2
    const val START = 3
    const val INPUT = 4
    const val SNAP = 5
    const val EVENT = 6
    const val PING = 7
    const val PONG = 8
    const val MARK = 9
    const val RESTART = 10
    const val TO_LOBBY = 11
    const val BYE = 12
    const val PROGRESS = 13
    const val SKIP = 14
    const val ROLE = 15      // client asks to play a role
    const val SKIN = 16      // a player picks a look for their role
    const val SHOP = 17      // host: everyone to the shop before level N
    const val PERKS = 18     // client: what I bought, and I am ready
    const val AIM = 19       // where my lantern points (cosmetic)
}

class Msg(val type: Int, val data: ByteArray) {
    fun reader() = DataInputStream(data.inputStream())
}

fun msg(type: Int, build: DataOutputStream.() -> Unit = {}): Msg {
    val bo = ByteArrayOutputStream(64)
    DataOutputStream(bo).apply(build).flush()
    return Msg(type, bo.toByteArray())
}

/** A framed TCP connection with background reader and writer threads. */
class Connection(private val socket: Socket) {
    val incoming = ConcurrentLinkedQueue<Msg>()
    private val outgoing = LinkedBlockingQueue<Msg>()
    @Volatile var closed = false
        private set
    @Volatile var error: String? = null
    val remote: String = socket.inetAddress?.hostAddress ?: "?"

    init {
        socket.tcpNoDelay = true
        socket.keepAlive = true
        val input = DataInputStream(BufferedInputStream(socket.getInputStream(), 16384))
        val output = DataOutputStream(BufferedOutputStream(socket.getOutputStream(), 16384))
        Thread({
            try {
                while (!closed) {
                    val len = input.readInt()
                    if (len < 1 || len > 1 shl 20) throw IllegalStateException("bad frame $len")
                    val type = input.readUnsignedByte()
                    val data = ByteArray(len - 1)
                    input.readFully(data)
                    incoming.add(Msg(type, data))
                }
            } catch (e: Exception) {
                if (!closed) error = e.message ?: e.javaClass.simpleName
            }
            close()
        }, "kt3-net-read").apply { isDaemon = true }.start()
        Thread({
            try {
                while (!closed) {
                    val m = outgoing.poll(200, TimeUnit.MILLISECONDS) ?: continue
                    output.writeInt(m.data.size + 1)
                    output.writeByte(m.type)
                    output.write(m.data)
                    // batch whatever else is queued
                    while (true) {
                        val n = outgoing.poll() ?: break
                        output.writeInt(n.data.size + 1); output.writeByte(n.type); output.write(n.data)
                    }
                    output.flush()
                }
            } catch (e: Exception) {
                if (!closed) error = e.message ?: e.javaClass.simpleName
            }
            close()
        }, "kt3-net-write").apply { isDaemon = true }.start()
    }

    fun send(m: Msg) { if (!closed) outgoing.add(m) }

    fun close() {
        if (closed) return
        closed = true
        try { socket.close() } catch (_: Exception) {}
    }

    companion object {
        fun connect(host: String, port: Int, timeoutMs: Int = 6000): Connection {
            val s = Socket()
            s.connect(InetSocketAddress(host, port), timeoutMs)
            return Connection(s)
        }
    }
}

/** Accepts a single client on the game port. */
class HostListener(port: Int = Proto.GAME_PORT) {
    private val server = ServerSocket()
    @Volatile var accepted: Connection? = null
    @Volatile var error: String? = null
    @Volatile private var stopped = false
    val port: Int

    init {
        server.reuseAddress = true
        server.bind(InetSocketAddress(port))
        this.port = server.localPort
        Thread({
            while (!stopped) {
                try {
                    server.soTimeout = 500
                    val s = server.accept()
                    if (accepted == null || accepted!!.closed) accepted = Connection(s)
                    else s.close() // room is full
                } catch (_: SocketTimeoutException) {
                } catch (e: Exception) {
                    if (!stopped) error = e.message
                    break
                }
            }
        }, "kt3-accept").apply { isDaemon = true }.start()
    }

    fun stop() { stopped = true; try { server.close() } catch (_: Exception) {} }
}

class FoundHost(val name: String, val address: String, val port: Int, var seen: Long)

/** UDP broadcast beacons for finding games on the local network. */
class LanDiscovery {
    val hosts = java.util.concurrent.ConcurrentHashMap<String, FoundHost>()
    @Volatile private var running = false
    private var socket: DatagramSocket? = null

    fun startListening() {
        if (running) return
        running = true
        Thread({
            try {
                val s = DatagramSocket(null)
                s.reuseAddress = true
                s.broadcast = true
                s.bind(InetSocketAddress(Proto.DISCOVERY_PORT))
                s.soTimeout = 500
                socket = s
                val buf = ByteArray(512)
                while (running) {
                    try {
                        val p = DatagramPacket(buf, buf.size)
                        s.receive(p)
                        val text = String(p.data, 0, p.length, Charsets.UTF_8)
                        val f = text.split("|")
                        if (f.size >= 4 && f[0] == "KT3" && f[1] == Proto.VERSION.toString()) {
                            val addr = p.address.hostAddress ?: continue
                            val port = f[3].toIntOrNull() ?: continue
                            hosts[addr] = FoundHost(f[2], addr, port, System.currentTimeMillis())
                        }
                    } catch (_: SocketTimeoutException) {
                    }
                    val now = System.currentTimeMillis()
                    hosts.values.removeIf { now - it.seen > 4000 }
                }
                s.close()
            } catch (_: Exception) {
                running = false
            }
        }, "kt3-discover").apply { isDaemon = true }.start()
    }

    fun stop() { running = false; try { socket?.close() } catch (_: Exception) {} }
}

class Beacon(private val name: String, private val port: Int, private val targets: () -> List<String>) {
    @Volatile private var running = true

    init {
        Thread({
            try {
                val s = DatagramSocket()
                s.broadcast = true
                val data = "KT3|${Proto.VERSION}|${name.replace("|", " ")}|$port".toByteArray(Charsets.UTF_8)
                while (running) {
                    val list = (targets() + "255.255.255.255").distinct()
                    for (t in list) {
                        try { s.send(DatagramPacket(data, data.size, InetAddress.getByName(t), Proto.DISCOVERY_PORT)) } catch (_: Exception) {}
                    }
                    Thread.sleep(1000)
                }
                s.close()
            } catch (_: Exception) {
            }
        }, "kt3-beacon").apply { isDaemon = true }.start()
    }

    fun stop() { running = false }
}
