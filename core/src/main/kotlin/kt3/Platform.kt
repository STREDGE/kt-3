package kt3

/** A local network interface the user can pick for hosting / discovery. */
class NetIface(val name: String, val label: String, val ip: String, val broadcast: String?)

class TsPeer(val name: String, val ip: String, val os: String, val online: Boolean)

class TsStatus(
    val state: String = "Stopped",
    val running: Boolean = false,
    val authUrl: String = "",
    val selfIp: String = "",
    val selfName: String = "",
    val error: String = "",
    val peers: List<TsPeer> = emptyList(),
)

/** The embedded Tailscale node (implemented on Android with tsnet). */
interface Tailscale {
    fun start(authKey: String)
    fun status(): TsStatus
    fun expose(port: Int): String?        // returns error or null
    fun unexpose(port: Int)
    fun connect(ip: String, port: Int): Int // local port on 127.0.0.1, throws on failure
    fun logout()
}

interface Platform {
    fun prefGet(key: String): String?
    fun prefPut(key: String, value: String)
    fun textInput(title: String, initial: String, hint: String, cb: (String?) -> Unit)
    fun openUrl(url: String)
    fun copyText(text: String)
    fun openWifiSettings()
    fun openHotspotSettings()
    fun networks(): List<NetIface>
    fun wifiName(): String?
    fun multicastLock(on: Boolean)
    /** pan: -1 = left .. 1 = right. */
    fun playSound(id: Int, volume: Float, pitch: Float = 1f, pan: Float = 0f)
    /** Starts a looping sound at zero volume; returns a handle or -1 if not ready yet. */
    fun loopStart(id: Int): Int = -1
    fun loopSet(handle: Int, volume: Float, pan: Float = 0f, pitch: Float = 1f) {}
    fun loopStop(handle: Int) {}
    fun music(on: Boolean)
    fun vibrate(ms: Int)
    fun deviceName(): String
    fun toast(text: String)
    fun exit()
    /** 0 = Ultra (GPU post-processing + adaptive resolution), 1 = High (plain). */
    fun setGraphics(quality: Int) {}
    /** Post-processing intensity: 0 = off, 1 = soft, 2 = normal. */
    fun setGlow(level: Int) {}
    /** Short description of the active graphics pipeline, for the FPS overlay. */
    fun graphicsStatus(): String = ""
    /**
     * How the phone is tilted relative to the screen: out[0] left/right, out[1] towards/away,
     * radians (0 when lying flat). Left untouched when there is no sensor.
     */
    fun tilt(out: FloatArray) {}
    val tailscale: Tailscale?
}
