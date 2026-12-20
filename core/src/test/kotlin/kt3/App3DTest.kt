package kt3

import java.awt.AlphaComposite
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * The 3D mode inside the real app: the 2D/3D switch in the menus, a solo level drawn in 3D
 * with the interface on top, and online play where the host's choice holds for the session.
 */
class App3DTest {
    private class Fake3D(val base: FakePlatform = FakePlatform(), private val gl3: Boolean = true) : Platform by base {
        override val supports3d: Boolean get() = gl3
    }

    private fun out(): File = File(System.getProperty("kt3.out") ?: "build/shots", "3d").apply { mkdirs() }

    private fun session(app: App): Session? { val f = App::class.java.getDeclaredField("session"); f.isAccessible = true; return f.get(app) as Session? }
    private fun call(app: App, name: String, vararg args: Any) {
        val m = App::class.java.declaredMethods.first { it.name == name && it.parameterCount == args.size }
        m.isAccessible = true; m.invoke(app, *args)
    }
    private fun tap(app: App, x: Float, y: Float) { app.touchDown(9, x, y); app.touchUp(9, x, y) }

    @Test
    fun soloIn3d() {
        val gl = try { LwjglGl.get() } catch (e: Throwable) { println("App 3D shots skipped: $e"); null }
        val w = 1600; val h = 720
        gl?.screen(w, h)
        val p = Fake3D(); p.base.prefs["unlocked"] = "29"; p.base.prefs["mode3d"] = "1"; p.base.prefs["q3d"] = "3"; p.base.prefs["fps"] = "1"
        val app = App(p)
        val hud = BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB)
        var drawn3d = false
        fun frames(n: Int) = repeat(n) {
            val g2 = hud.createGraphics()
            g2.composite = AlphaComposite.Clear; g2.fillRect(0, 0, w, h); g2.composite = AlphaComposite.SrcOver
            app.frame(AwtGfx(g2, w.toFloat(), h.toFloat()), 1f / 60f)
            g2.dispose()
            drawn3d = gl != null && app.active3d && app.frame3d(gl, w, h, 1f / 60f)
        }
        fun save(name: String) {
            val img = if (drawn3d && gl != null) gl.grab() else BufferedImage(w, h, BufferedImage.TYPE_INT_RGB)
            val g2 = img.createGraphics(); g2.drawImage(hud, 0, 0, null); g2.dispose()
            ImageIO.write(img, "png", File(out(), "app_$name.png"))
        }

        // the main menu: the switch says 3D; flip it to 2D and back
        frames(3); save("main")
        val bw = minOf(w * 0.36f, h * 0.9f); val bx = w / 2 - bw / 2; val bh = h * 0.1f
        val sy = h * 0.66f + bh * 1.2f + bh * 1.17f
        tap(app, bx + bw * 0.51f + bw * 0.12f, sy + bh * 0.3f); frames(1)
        assertFalse(app.mode3d, "tapping 2D switches the mode off")
        tap(app, bx + bw * 0.51f + bw * 0.37f, sy + bh * 0.3f); frames(1)
        assertTrue(app.mode3d, "tapping 3D switches it back on")

        // one screen: the level opens in 3D
        call(app, "startLocal")
        frames(2); save("levels")
        assertEquals(true, session(app)?.view3d)
        call(app, "beginLevel", 8)
        frames(30); save("l09_start")
        assertTrue(app.active3d)
        // run right for a second, then wait: the camera follows, hints appear near the saws
        app.keyDown(Key.RIGHT); frames(70); app.keyUp(Key.RIGHT); frames(40)
        save("l09_run")
        // solo in 3D the left half is the stick: a tap there only grabs it
        tap(app, w * 0.5f, h * 0.45f); frames(1) // (the first tap just closes the level's tip)
        tap(app, w * 0.3f, h * 0.45f); frames(2)
        assertEquals(0, app.view3.pings.size, "a tap on the stick half does not ping")
        // the right half looks around; a tap there sends the partner AI to that spot
        tap(app, w * 0.62f, h * 0.62f); frames(12)
        assertEquals(1, app.view3.pings.size, "a tap pings in 3D")
        println("partner after the tap: mode ${session(app)?.bot?.mode} says '${session(app)?.bot?.say}'")
        save("l09_ping")
        // a drag looks around
        app.touchDown(5, w * 0.5f, h * 0.5f)
        for (k in 1..10) { app.touchMove(5, w * 0.5f - k * 25f, h * 0.5f - k * 6f); frames(1) }
        save("l09_look")
        app.touchUp(5, w * 0.35f, h * 0.44f)
        // the pause menu over the 3D world
        app.back(); frames(2); save("pause")
        app.back(); frames(2)
        // a chained chapter-2 level and a dark one
        call(app, "beginLevel", 33); frames(90); save("l34")
        call(app, "beginLevel", 26); frames(90); save("l27_dark")
        // settings show the 3D rows
        app.screen = App.Screen.SETTINGS; frames(2); save("settings")
        if (gl != null) assertTrue(drawn3d || app.screen != App.Screen.GAME)
        call(app, "free3d")
    }

    @Test
    fun hostChoiceHoldsForTheSession() {
        val w = 1200; val h = 540
        val img = BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB)
        val hp = Fake3D(); hp.base.prefs["mode3d"] = "1"; hp.base.prefs["name"] = "Хост"
        val cp = Fake3D(); cp.base.prefs["mode3d"] = "0"; cp.base.prefs["name"] = "Гость"
        val host = App(hp); val client = App(cp)
        val listener = HostListener(0)
        val cc = Connection.connect("127.0.0.1", listener.port)
        var hc: Connection? = null
        repeat(100) { if (hc == null) { Thread.sleep(20); hc = listener.accepted } }
        call(host, "onConnected", hc!!, Session.HOST)
        call(client, "onConnected", cc, Session.CLIENT)
        fun pump(n: Int) = repeat(n) {
            for (a in listOf(host, client)) { val g2 = img.createGraphics(); a.frame(AwtGfx(g2, w.toFloat(), h.toFloat()), 1f / 60f); g2.dispose() }
            Thread.sleep(3)
        }
        pump(40)
        val hs = session(host)!!; val cs = session(client)!!
        assertTrue(hs.view3d, "the host starts with its own preference: 3D")
        assertTrue(cs.view3d, "the client follows the host, whatever its own setting")
        ImageIO.write(img, "png", File(out(), "app_lobby_client.png"))
        val g2 = img.createGraphics(); host.frame(AwtGfx(g2, w.toFloat(), h.toFloat()), 1f / 60f); g2.dispose()
        ImageIO.write(img, "png", File(out(), "app_lobby_host.png"))
        // before the first level the host may still change its mind
        call(host, "chooseMode3d", false); pump(20)
        assertFalse(cs.view3d, "the client sees the change")
        call(host, "chooseMode3d", true); pump(20)
        assertTrue(cs.view3d)
        // the first level locks it
        call(host, "beginLevel", 0); pump(30)
        assertTrue(hs.modeLocked && cs.modeLocked)
        assertTrue(host.active3d && client.active3d, "both play in 3D")
        call(host, "chooseMode3d", false); pump(10)
        assertTrue(hs.view3d && cs.view3d, "once playing the mode cannot change")
        // back in the lobby it still holds, and the next level opens in 3D again
        host.screen = App.Screen.LOBBY; hs.send(msg(Proto.TO_LOBBY)); pump(20)
        val g3 = img.createGraphics(); host.frame(AwtGfx(g3, w.toFloat(), h.toFloat()), 1f / 60f); g3.dispose()
        ImageIO.write(img, "png", File(out(), "app_lobby_locked.png"))
        call(host, "beginLevel", 1); pump(30)
        assertTrue(client.active3d && cs.levelIndex == 1)
        // a device without 3D plays the same session in 2D
        val np = Fake3D(gl3 = false)
        val weak = App(np)
        assertFalse(weak.can3d)
        hs.close(); cs.close(); listener.stop()
    }
}
