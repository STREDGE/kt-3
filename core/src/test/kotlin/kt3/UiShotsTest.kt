package kt3

import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import kotlin.test.Test

class FakePlatform : Platform {
    val prefs = HashMap<String, String>()
    override fun prefGet(key: String) = prefs[key]
    override fun prefPut(key: String, value: String) { prefs[key] = value }
    override fun textInput(title: String, initial: String, hint: String, cb: (String?) -> Unit) = cb(null)
    override fun openUrl(url: String) {}
    override fun copyText(text: String) {}
    override fun openWifiSettings() {}
    override fun openHotspotSettings() {}
    override fun networks() = listOf(NetIface("wlan0", "Wi-Fi · 192.168.1.23", "192.168.1.23", "192.168.1.255"), NetIface("ap0", "Точка доступа · 192.168.43.1", "192.168.43.1", "192.168.43.255"))
    override fun wifiName() = "Home-5G"
    override fun multicastLock(on: Boolean) {}
    override fun playSound(id: Int, volume: Float, pitch: Float, pan: Float) {}
    override fun music(on: Boolean) {}
    override fun vibrate(ms: Int) {}
    override fun deviceName() = "Pixel 8"
    override fun toast(text: String) {}
    override fun exit() {}
    override val tailscale: Tailscale = object : Tailscale {
        override fun start(authKey: String) {}
        override fun status() = TsStatus("Running", true, "", "100.101.7.12", "svyaz-pixel-8", "",
            listOf(TsPeer("svyaz-galaxy-s23", "100.88.1.4", "android", true), TsPeer("laptop", "100.70.2.9", "linux", false)))
        override fun expose(port: Int): String? = null
        override fun unexpose(port: Int) {}
        override fun connect(ip: String, port: Int) = 0
        override fun logout() {}
    }
}

/** Renders the main screens to PNG for visual review. */
class UiShotsTest {
    private fun shot(app: App, name: String, w: Int = 2400, h: Int = 1080, frames: Int = 3, before: (Int) -> Unit = {}) {
        val out = File(System.getProperty("kt3.out") ?: "build/shots").apply { mkdirs() }
        val img = BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB)
        repeat(frames) { i ->
            before(i)
            val g2 = img.createGraphics()
            app.frame(AwtGfx(g2, w.toFloat(), h.toFloat()), 1f / 60f)
            g2.dispose()
        }
        ImageIO.write(img, "png", File(out, "ui_$name.png"))
    }

    private fun tap(app: App, x: Float, y: Float) { app.touchDown(9, x, y); app.touchUp(9, x, y) }

    @Test
    fun screens() {
        val p = FakePlatform()
        p.prefs["unlocked"] = "7"; p.prefs["stars0"] = "3"; p.prefs["stars1"] = "2"; p.prefs["stars2"] = "1"
        val app = App(p)
        shot(app, "main", frames = 30)
        app.screen = App.Screen.SETTINGS; shot(app, "settings")
        app.screen = App.Screen.NETWORK; shot(app, "network_lan", frames = 200)
        // switch to Tailscale tab: tap its button
        tap(app, 2400 * 0.5f + 300f, 1080 * 0.14f + 30f)
        shot(app, "network_ts", frames = 3)
        // local game on level 9 with gameplay frames
        app.screen = App.Screen.MAIN
        shot(app, "main2", frames = 1)
        // start local mode via the "Один экран" button region
        val f = App::class.java.getDeclaredMethod("startLocal"); f.isAccessible = true; f.invoke(app)
        shot(app, "levels", frames = 2)
        val b = App::class.java.getDeclaredMethod("beginLevel", Int::class.java); b.isAccessible = true; b.invoke(app, 8)
        shot(app, "game_hint", frames = 20)
        shot(app, "game", frames = 240)
        b.invoke(app, 26)
        shot(app, "game_dark", frames = 240)
        b.invoke(app, 18)
        shot(app, "game_tether", frames = 240)
        app.back()
        shot(app, "pause", frames = 2)
        // the shop before a chained level, with some gems in both purses
        p.prefs["wallet0"] = "7"; p.prefs["wallet1"] = "4"
        app.wallet[0] = 7; app.wallet[1] = 4
        val o = App::class.java.getDeclaredMethod("openShop", Int::class.java); o.isAccessible = true; o.invoke(app, 31)
        shot(app, "shop", frames = 3)
    }
}
