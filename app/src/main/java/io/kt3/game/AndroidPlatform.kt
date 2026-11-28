package io.kt3.game

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.view.Surface
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.SoundPool
import android.net.Uri
import android.net.wifi.WifiManager
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.provider.Settings
import android.text.InputType
import android.widget.EditText
import android.widget.Toast
import io.kt3.tailnet.Tailnet
import kt3.NetIface
import kt3.Platform
import kt3.Sfx
import kt3.Tailscale
import kt3.TsPeer
import kt3.TsStatus
import org.json.JSONObject
import java.io.File
import java.net.Inet4Address
import java.net.NetworkInterface

class AndroidPlatform(private val activity: Activity, private val post: (() -> Unit) -> Unit) : Platform {
    private val prefs = activity.getSharedPreferences("kt3", Context.MODE_PRIVATE)
    private val wifi = activity.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
    private var mlock: WifiManager.MulticastLock? = null
    private var askedLocation = false

    private val soundPool: SoundPool = SoundPool.Builder()
        .setMaxStreams(16)
        .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
        .build()
    private val soundIds = IntArray(Sfx.COUNT) { -1 }
    private var player: MediaPlayer? = null
    private var musicWanted = false
    private var musicFile: File? = null

    init {
        Thread {
            val dir = File(activity.cacheDir, "sfx").apply { mkdirs() }
            for (i in 0 until Sfx.COUNT) {
                val f = File(dir, "s${i}_v${Sfx.VERSION}.wav")
                if (!f.exists() || f.length() < 64) f.writeBytes(Sfx.wav(Sfx.generate(i)))
                soundIds[i] = soundPool.load(f.path, 1)
            }
            val m = File(dir, "music_v${Sfx.VERSION}.wav")
            if (!m.exists()) m.writeBytes(Sfx.wav(Sfx.music()))
            musicFile = m
            activity.runOnUiThread { if (musicWanted) startMusic() }
        }.start()
    }

    override fun prefGet(key: String): String? = prefs.getString(key, null)
    override fun prefPut(key: String, value: String) { prefs.edit().putString(key, value).apply() }

    override fun textInput(title: String, initial: String, hint: String, cb: (String?) -> Unit) {
        activity.runOnUiThread {
            val input = EditText(activity).apply {
                setText(initial); setHint(hint); setSingleLine()
                inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
                setSelection(text.length)
            }
            AlertDialog.Builder(activity)
                .setTitle(title)
                .setView(input)
                .setPositiveButton("OK") { _, _ -> val v = input.text.toString(); post { cb(v) } }
                .setNegativeButton("Отмена") { _, _ -> post { cb(null) } }
                .setOnCancelListener { post { cb(null) } }
                .show()
        }
    }

    override fun openUrl(url: String) {
        activity.runOnUiThread {
            try { activity.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) } catch (_: Exception) { toast("Не удалось открыть ссылку") }
        }
    }

    override fun copyText(text: String) {
        activity.runOnUiThread {
            val cm = activity.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            cm.setPrimaryClip(ClipData.newPlainText("kt3", text))
        }
    }

    override fun openWifiSettings() {
        activity.runOnUiThread {
            val i = if (Build.VERSION.SDK_INT >= 29) Intent(Settings.Panel.ACTION_WIFI) else Intent(Settings.ACTION_WIFI_SETTINGS)
            try { activity.startActivity(i) } catch (_: Exception) { activity.startActivity(Intent(Settings.ACTION_WIRELESS_SETTINGS)) }
        }
    }

    override fun openHotspotSettings() {
        activity.runOnUiThread {
            val i = Intent(Intent.ACTION_MAIN).setClassName("com.android.settings", "com.android.settings.TetherSettings")
            try { activity.startActivity(i) } catch (_: Exception) {
                try { activity.startActivity(Intent(Settings.ACTION_WIRELESS_SETTINGS)) } catch (_: Exception) {}
            }
        }
    }

    override fun networks(): List<NetIface> {
        val out = ArrayList<NetIface>()
        try {
            for (ni in NetworkInterface.getNetworkInterfaces()) {
                if (!ni.isUp || ni.isLoopback) continue
                val name = ni.name
                if (name.startsWith("tun") || name.startsWith("dummy") || name.startsWith("rmnet") || name.startsWith("ccmni")) continue
                for (ia in ni.interfaceAddresses) {
                    val a = ia.address as? Inet4Address ?: continue
                    val kind = when {
                        name.startsWith("ap") || name.startsWith("swlan") || name == "wlan1" || name.startsWith("softap") -> "Точка доступа"
                        name.startsWith("wlan") -> "Wi-Fi"
                        name.startsWith("eth") -> "Ethernet"
                        name.startsWith("rndis") || name.startsWith("usb") -> "USB-модем"
                        name.startsWith("p2p") -> "Wi-Fi Direct"
                        else -> name
                    }
                    out += NetIface(name, "$kind · ${a.hostAddress}", a.hostAddress ?: "", ia.broadcast?.hostAddress)
                }
            }
        } catch (_: Exception) {}
        return out.sortedBy { if (it.label.startsWith("Wi-Fi")) 0 else 1 }
    }

    @Suppress("DEPRECATION")
    override fun wifiName(): String? {
        val granted = activity.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        if (!granted) {
            if (!askedLocation && prefGet("asked_loc") != "1") {
                askedLocation = true; prefPut("asked_loc", "1")
                activity.runOnUiThread { activity.requestPermissions(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION), 7) }
            }
            return null
        }
        return try {
            val ssid = wifi.connectionInfo?.ssid ?: return null
            if (ssid.contains("unknown ssid")) null else ssid.trim('"')
        } catch (_: Exception) { null }
    }

    override fun multicastLock(on: Boolean) {
        try {
            if (on) {
                if (mlock == null) mlock = wifi.createMulticastLock("kt3").apply { setReferenceCounted(false) }
                mlock?.acquire()
            } else mlock?.release()
        } catch (_: Exception) {}
    }

    private fun lr(volume: Float, pan: Float): Pair<Float, Float> {
        val p = pan.coerceIn(-1f, 1f)
        // equal-power panning
        val a = (p + 1f) * (Math.PI.toFloat() / 4f)
        return Pair(volume * kotlin.math.cos(a) * 1.41f, volume * kotlin.math.sin(a) * 1.41f)
    }

    override fun playSound(id: Int, volume: Float, pitch: Float, pan: Float) {
        val s = soundIds.getOrNull(id) ?: return
        val (l, r) = lr(volume, pan)
        if (s > 0) soundPool.play(s, l.coerceIn(0f, 1f), r.coerceIn(0f, 1f), 1, 0, pitch.coerceIn(0.5f, 2f))
    }

    override fun loopStart(id: Int): Int {
        val s = soundIds.getOrNull(id) ?: return -1
        if (s <= 0) return -1
        val stream = soundPool.play(s, 0f, 0f, 2, -1, 1f)
        return if (stream == 0) -1 else stream
    }

    override fun loopSet(handle: Int, volume: Float, pan: Float, pitch: Float) {
        if (handle <= 0) return
        val (l, r) = lr(volume, pan)
        soundPool.setVolume(handle, l.coerceIn(0f, 1f), r.coerceIn(0f, 1f))
        soundPool.setRate(handle, pitch.coerceIn(0.5f, 2f))
    }

    override fun loopStop(handle: Int) { if (handle > 0) soundPool.stop(handle) }

    override fun music(on: Boolean) {
        musicWanted = on
        activity.runOnUiThread { if (on) startMusic() else stopMusic() }
    }

    private fun startMusic() {
        val f = musicFile ?: return
        if (player != null) { player?.start(); return }
        try {
            player = MediaPlayer().apply {
                setDataSource(f.path); isLooping = true; setVolume(0.45f, 0.45f); prepare(); start()
            }
        } catch (_: Exception) {}
    }

    private fun stopMusic() { player?.pause() }

    fun onPause() { activity.runOnUiThread { player?.pause() }; sensors?.unregisterListener(gravityListener) }
    fun onResume() {
        if (musicWanted) activity.runOnUiThread { startMusic() }
        val sm = sensors ?: return
        val s = sm.getDefaultSensor(Sensor.TYPE_GRAVITY) ?: sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) ?: return
        sm.registerListener(gravityListener, s, SensorManager.SENSOR_DELAY_GAME)
    }

    // ------------------------------------------------------------ tilt (gravity in screen coordinates)
    private val sensors = activity.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
    @Volatile private var gx = 0f; @Volatile private var gy = 0f; @Volatile private var gz = 9.81f
    @Volatile private var haveTilt = false
    private val gravityListener = object : SensorEventListener {
        override fun onSensorChanged(e: SensorEvent) {
            // light smoothing: accelerometers jitter, and a fallback accelerometer also sees hand shake
            val k = if (e.sensor.type == Sensor.TYPE_GRAVITY) 0.5f else 0.15f
            gx += (e.values[0] - gx) * k; gy += (e.values[1] - gy) * k; gz += (e.values[2] - gz) * k
            haveTilt = true
        }
        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
    }

    @Suppress("DEPRECATION")
    override fun tilt(out: FloatArray) {
        if (!haveTilt) return
        // device axes → screen axes for the current orientation
        val rot = activity.windowManager.defaultDisplay.rotation
        val (sx, sy) = when (rot) {
            Surface.ROTATION_90 -> gy to -gx
            Surface.ROTATION_180 -> -gx to -gy
            Surface.ROTATION_270 -> -gy to gx
            else -> gx to gy
        }
        out[0] = kotlin.math.atan2(-sx, gz)
        out[1] = kotlin.math.atan2(sy, gz)
    }

    @Suppress("DEPRECATION")
    override fun vibrate(ms: Int) {
        val v = activity.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator ?: return
        if (Build.VERSION.SDK_INT >= 26) v.vibrate(VibrationEffect.createOneShot(ms.toLong(), VibrationEffect.DEFAULT_AMPLITUDE)) else v.vibrate(ms.toLong())
    }

    override fun deviceName(): String = (Build.MODEL ?: "Android").take(16)

    override fun toast(text: String) { activity.runOnUiThread { Toast.makeText(activity, text, Toast.LENGTH_SHORT).show() } }

    override fun exit() { activity.runOnUiThread { activity.finish() } }

    @Volatile var graphicsQuality = 0
    @Volatile var status = ""
    override fun setGraphics(quality: Int) { graphicsQuality = quality }
    @Volatile var glowLevel = 2
    override fun setGlow(level: Int) { glowLevel = level }
    override fun graphicsStatus(): String = status

    override val tailscale: Tailscale = AndroidTailscale(activity)
}

/** Embedded Tailscale node (Go tsnet compiled with gomobile). */
class AndroidTailscale(private val ctx: Context) : Tailscale {
    private val dir = File(ctx.filesDir, "tailscale")

    private fun interfaces(): String {
        val sb = StringBuilder()
        try {
            for (ni in NetworkInterface.getNetworkInterfaces()) {
                val addrs = ni.interfaceAddresses.joinToString(",") { "${it.address.hostAddress}/${it.networkPrefixLength}" }
                fun b(v: Boolean) = if (v) "1" else "0"
                sb.append(ni.name).append('|').append(ni.index).append('|').append(ni.mtu).append('|')
                    .append(b(ni.isUp)).append('|').append(b(ni.interfaceAddresses.any { it.broadcast != null })).append('|')
                    .append(b(ni.isLoopback)).append('|').append(b(ni.isPointToPoint)).append('|')
                    .append(b(ni.supportsMulticast())).append('|').append(addrs).append('\n')
            }
        } catch (_: Exception) {}
        return sb.toString()
    }

    override fun start(authKey: String) {
        try {
            Tailnet.setInterfaces(interfaces())
            val host = "svyaz-" + (Build.MODEL ?: "android").lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-').take(20)
            Tailnet.start(dir.path, host, authKey)
        } catch (_: Exception) {}
    }

    override fun status(): TsStatus {
        return try {
            Tailnet.setInterfaces(interfaces())
            val j = JSONObject(Tailnet.status())
            val peers = ArrayList<TsPeer>()
            val arr = j.optJSONArray("peers")
            if (arr != null) for (i in 0 until arr.length()) {
                val p = arr.getJSONObject(i)
                peers += TsPeer(p.optString("name"), p.optString("ip"), p.optString("os"), p.optBoolean("online"))
            }
            TsStatus(j.optString("state"), j.optBoolean("running"), j.optString("authUrl"), j.optString("selfIp"), j.optString("selfName"), j.optString("error"), peers)
        } catch (e: Exception) { TsStatus(error = e.message ?: "") }
    }

    override fun expose(port: Int): String? = try { Tailnet.expose(port.toLong()); null } catch (e: Exception) { e.message ?: "ошибка" }
    override fun unexpose(port: Int) { try { Tailnet.unexpose(port.toLong()) } catch (_: Exception) {} }
    override fun connect(ip: String, port: Int): Int = Tailnet.connect(ip, port.toLong()).toInt()
    override fun logout() { try { Tailnet.logout() } catch (_: Exception) {} }
}
