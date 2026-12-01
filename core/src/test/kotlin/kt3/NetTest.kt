package kt3

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class NetTest {
    @Test
    fun hostAndClientStayInSync() {
        val listener = HostListener(0)
        val clientConn = Connection.connect("127.0.0.1", listener.port)
        var hostConn: Connection? = null
        repeat(100) { if (hostConn == null) { Thread.sleep(20); hostConn = listener.accepted } }
        val host = Session(Session.HOST, hostConn!!, hostRole = ION, diff = Diff.NORMAL)
        val client = Session(Session.CLIENT, clientConn, diff = Diff.NORMAL)
        host.sendHello("host", 0); client.sendHello("client", 3)

        fun pump(ms: Long) { Thread.sleep(ms); val now = System.currentTimeMillis(); host.poll(now); client.poll(now) }
        pump(100)
        assertEquals("client", host.remoteName)
        assertEquals("host", client.remoteName)
        assertEquals(3, host.remoteProgress)

        host.startLevel(0)
        pump(100)
        assertEquals(0, client.startRequested)
        client.startRequested = -1
        client.startLevel(0)
        assertEquals(SPORE, client.localIdx)

        // run ~3 seconds: host (Ion) walks right, client (Spore) walks right and jumps
        var clientMovedEarly = false
        for (t in 0 until 180) {
            val now = System.currentTimeMillis()
            host.poll(now); client.poll(now)
            val hostIn = if (t < 40) In.RIGHT else 0
            val clientIn = if (t in 10..70) In.RIGHT or (if (t % 40 < 20) In.JUMP else 0) else 0
            host.tick(hostIn)
            client.tick(clientIn)
            // prediction: the client's own character reacts immediately
            if (t == 20 && client.sim!!.px[SPORE] > host.sim!!.px[SPORE] - 0.01f) clientMovedEarly = true
            Thread.sleep(2)
        }
        // let the last snapshots arrive with no input
        for (t in 0 until 60) {
            val now = System.currentTimeMillis(); host.poll(now); client.poll(now)
            host.tick(0); client.tick(0); Thread.sleep(2)
        }
        val h = host.sim!!; val c = client.sim!!
        println("host ion=${h.px[ION]},${h.py[ION]} spore=${h.px[SPORE]},${h.py[SPORE]} phase=${h.phase}")
        println("client ion=${c.px[ION]},${c.py[ION]} spore=${c.px[SPORE]},${c.py[SPORE]} phase=${c.phase} rtt=${client.rttMs}")
        assertTrue(clientMovedEarly, "client prediction should move Spore before the host confirms")
        for (p in 0..1) {
            assertTrue(abs(h.px[p] - c.px[p]) < 0.05f && abs(h.py[p] - c.py[p]) < 0.05f, "player $p out of sync")
        }
        assertEquals(h.phase, c.phase)
        assertTrue(h.px[SPORE] > 5f, "Spore moved on the host: ${h.px[SPORE]}")

        // marks travel both ways
        client.sendMark(5f, 5f, SPORE)
        pump(100)
        assertEquals(1, host.marks.size)
        host.close(); client.close(); listener.stop()
    }

    @Test
    fun discoveryBeacon() {
        val d = LanDiscovery()
        d.startListening()
        Thread.sleep(200)
        val b = Beacon("Тест", 47800) { listOf("127.0.0.1") }
        var found = false
        repeat(30) { if (!found) { Thread.sleep(100); found = d.hosts.values.any { it.name == "Тест" } } }
        b.stop(); d.stop()
        assertTrue(found, "beacon should be discovered")
    }

    @Test
    fun secondPlayersShieldOverTheNetwork() {
        val listener = HostListener(0)
        val clientConn = Connection.connect("127.0.0.1", listener.port)
        var hostConn: Connection? = null
        repeat(100) { if (hostConn == null) { Thread.sleep(20); hostConn = listener.accepted } }
        val host = Session(Session.HOST, hostConn!!, hostRole = ION, diff = Diff.NORMAL)
        val client = Session(Session.CLIENT, clientConn, diff = Diff.NORMAL)
        fun pump(ms: Long) { Thread.sleep(ms); val now = System.currentTimeMillis(); host.poll(now); client.poll(now) }
        // Spore (the client) bought a shield in the shop
        client.sendPerks(SPORE, Perks().also { it.shield[SPORE] = 2 })
        pump(100)
        assertEquals(2, host.perks.shield[SPORE])
        host.startLevel(30)
        pump(100)
        client.startRequested = -1
        client.startLevel(30)
        assertEquals(2, host.sim!!.shieldLeft[SPORE]); assertEquals(2, client.sim!!.shieldLeft[SPORE])
        // the client presses its shield button for a few frames
        var raised = false
        for (t in 0 until 90) {
            val now = System.currentTimeMillis(); host.poll(now); client.poll(now)
            host.tick(0); client.tick(if (t in 5..10) In.SHIELD else 0)
            if (host.sim!!.shieldOn[SPORE] > 0) raised = true
            Thread.sleep(2)
        }
        assertTrue(raised, "the host raised Spore's shield")
        assertEquals(1, host.sim!!.shieldLeft[SPORE], "one shield used on the host")
        assertEquals(0, host.sim!!.shieldOn[ION], "Ion's shield untouched")
        listener.stop(); host.close(); client.close()
    }
}
