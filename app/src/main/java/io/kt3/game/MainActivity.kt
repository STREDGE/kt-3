package io.kt3.game

import android.app.Activity
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.PixelFormat
import android.graphics.PorterDuff
import android.hardware.display.DisplayManager
import android.opengl.EGL14
import android.opengl.GLES30
import android.os.Build
import android.os.Bundle
import android.view.Display
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.widget.FrameLayout
import kt3.App
import kt3.FrameCadence
import kt3.Key
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.locks.LockSupport
import kotlin.math.abs
import kotlin.math.roundToInt

private fun SurfaceView.requestSurfaceRate(hz: Float) {
    if (Build.VERSION.SDK_INT < 30) return
    try {
        val s = holder.surface
        if (s.isValid) s.setFrameRate(hz, android.view.Surface.FRAME_RATE_COMPATIBILITY_DEFAULT)
    } catch (_: Exception) {} // the surface may be between generations
}

class MainActivity : Activity(), DisplayManager.DisplayListener {
    private lateinit var view: GameView
    private var world: WorldView? = null
    private lateinit var platform: AndroidPlatform

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        // pictures packed with the game (the light baked in Blender): Android's own decoder
        kt3.Images.decoder = { bytes ->
            val o = BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.ARGB_8888; inPremultiplied = false; inScaled = false }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, o)?.let { b ->
                val px = IntArray(b.width * b.height)
                b.getPixels(px, 0, b.width, 0, 0, b.width, b.height)
                kt3.Images.Image(b.width, b.height, px).also { b.recycle() }
            }
        }
        view = GameView(this) { cap60 -> runOnUiThread { requestRefreshRate(cap60) } }
        platform = AndroidPlatform(this) { r -> view.post(r) }
        view.platform = platform
        view.app = App(platform)
        if (platform.supports3d) {
            // the 3D world lies on its own GL surface under the interface, which is see-through
            val w = WorldView(this)
            world = w
            view.world = w
            view.setZOrderMediaOverlay(true)
            view.holder.setFormat(PixelFormat.TRANSLUCENT)
            setContentView(FrameLayout(this).apply {
                addView(w, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
                addView(view, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
            })
        } else setContentView(view)
        immersive()
        requestRefreshRate(view.app?.cap60 == true)
    }

    @Suppress("DEPRECATION")
    private fun immersive() {
        if (Build.VERSION.SDK_INT >= 30) {
            window.setDecorFitsSystemWindows(false)
            window.insetsController?.let {
                it.hide(WindowInsets.Type.statusBars() or WindowInsets.Type.navigationBars())
                it.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            }
        } else {
            window.decorView.systemUiVisibility = (View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or View.SYSTEM_UI_FLAG_FULLSCREEN
                or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN)
        }
    }

    private val displays by lazy { getSystemService(Context.DISPLAY_SERVICE) as DisplayManager }

    @Suppress("DEPRECATION")
    private fun gameDisplay(): Display = (if (Build.VERSION.SDK_INT >= 30) display else null)
        ?: windowManager.defaultDisplay

    override fun onStart() {
        super.onStart()
        displays.registerDisplayListener(this, null)
        view.refreshHz = gameDisplay().refreshRate
    }

    override fun onStop() {
        displays.unregisterDisplayListener(this)
        super.onStop()
    }

    override fun onDisplayAdded(displayId: Int) {}
    override fun onDisplayRemoved(displayId: Int) {}
    override fun onDisplayChanged(displayId: Int) {
        // The system can override the requested mode, e.g. for battery or thermal limits.
        val d = gameDisplay()
        if (d.displayId == displayId) view.refreshHz = d.refreshRate
    }

    /** Prefer a clean 60 fps cadence when available. Surface votes are hints only. */
    private fun requestRefreshRate(cap60: Boolean) {
        try {
            val d = gameDisplay()
            val cur = d.mode
            val modes = d.supportedModes.filter { it.physicalWidth == cur.physicalWidth && it.physicalHeight == cur.physicalHeight }
            val fastest = modes.maxByOrNull { it.refreshRate } ?: return
            val preferred = if (cap60) {
                modes.firstOrNull { abs(it.refreshRate - 60f) < 0.5f }
                    ?: modes.firstOrNull { abs(it.refreshRate - 120f) < 0.5f } ?: fastest
            } else fastest
            val vote = if (cap60) minOf(60f, preferred.refreshRate) else preferred.refreshRate
            view.requestedHz = vote
            world?.refreshHz = vote
            view.requestSurfaceRate(vote)
            world?.requestSurfaceRate(vote)
            window.attributes = window.attributes.apply { preferredDisplayModeId = preferred.modeId }
        } catch (_: Exception) {}
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) immersive()
    }

    override fun onPause() {
        super.onPause()
        view.post { view.app?.onPause() }
        platform.onPause()
    }

    override fun onResume() {
        super.onResume()
        platform.onResume()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() { view.post { view.app?.back() } }

    private fun mapKey(code: Int): Int = when (code) {
        KeyEvent.KEYCODE_A -> Key.LEFT
        KeyEvent.KEYCODE_D -> Key.RIGHT
        KeyEvent.KEYCODE_W, KeyEvent.KEYCODE_SPACE, KeyEvent.KEYCODE_BUTTON_A, KeyEvent.KEYCODE_BUTTON_B -> Key.JUMP
        KeyEvent.KEYCODE_S -> Key.DOWN
        KeyEvent.KEYCODE_DPAD_DOWN -> Key.DOWN2
        KeyEvent.KEYCODE_DPAD_LEFT -> Key.LEFT2
        KeyEvent.KEYCODE_DPAD_RIGHT -> Key.RIGHT2
        KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_BUTTON_X -> Key.JUMP2
        KeyEvent.KEYCODE_ESCAPE, KeyEvent.KEYCODE_BUTTON_START -> Key.BACK
        else -> 0
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val k = mapKey(event.keyCode)
        if (k == 0) return super.dispatchKeyEvent(event)
        if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
            if (k == Key.BACK) view.post { view.app?.back() } else view.post { view.app?.keyDown(k) }
        } else if (event.action == KeyEvent.ACTION_UP) view.post { view.app?.keyUp(k) }
        return true
    }

    override fun dispatchGenericMotionEvent(event: MotionEvent): Boolean {
        // analog stick / d-pad hat on gamepads
        if (event.source and InputDevice.SOURCE_JOYSTICK == InputDevice.SOURCE_JOYSTICK && event.action == MotionEvent.ACTION_MOVE) {
            val x = event.getAxisValue(MotionEvent.AXIS_X) + event.getAxisValue(MotionEvent.AXIS_HAT_X)
            view.post {
                val a = view.app ?: return@post
                if (x < -0.4f) a.keyDown(Key.LEFT2) else a.keyUp(Key.LEFT2)
                if (x > 0.4f) a.keyDown(Key.RIGHT2) else a.keyUp(Key.RIGHT2)
            }
            return true
        }
        return super.dispatchGenericMotionEvent(event)
    }
}

/** Surface with its own render thread. All App calls happen on that thread. */
class GameView(ctx: Context, private val onLimitChange: (Boolean) -> Unit) : SurfaceView(ctx), SurfaceHolder.Callback {
    @Volatile var app: App? = null
    @Volatile var platform: AndroidPlatform? = null
    @Volatile var refreshHz = 60f
        set(value) { if (value.isFinite() && value > 0f) field = value }
    var requestedHz = 60f
    private var post: Any? = null
    private var uiGfx: CanvasGfx? = null
    private var postBroken = false
    private var clock = 0f
    private val queue = ConcurrentLinkedQueue<() -> Unit>()
    @Volatile private var running = false
    private var thread: Thread? = null
    private var gfx: CanvasGfx? = null
    /** The 3D world's surface under this one (null on phones without OpenGL ES 3). */
    var world: WorldView? = null
    private val egl = Egl3()
    private var gl3: AndroidGl? = null
    private val size3 = IntArray(2)
    private var resync = true
    /** The world surface shows a 3D frame (blanked once 3D stops, so nothing stale shows through the interface). */
    private var worldShown = false

    init {
        holder.addCallback(this)
        isFocusable = true
        isFocusableInTouchMode = true
    }

    fun post(r: () -> Unit) { queue.add(r) }

    override fun surfaceCreated(holder: SurfaceHolder) {
        requestSurfaceRate(requestedHz)
        running = true
        world?.renderAlive = true
        thread = Thread({ try { loop() } finally { release3d() } }, "kt3-render").apply { start() }
    }

    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {}

    override fun surfaceDestroyed(holder: SurfaceHolder) {
        running = false
        // building a 3D level can hold the thread for a moment; it frees its GL objects on the way out
        try { thread?.join(2500) } catch (_: InterruptedException) {}
        thread = null
    }

    /** The render thread is ending: GL objects die with the context, so the app forgets them. */
    private fun release3d() {
        try { app?.drop3d() } catch (_: Throwable) {}
        try { egl.release() } catch (_: Throwable) {}
        gl3 = null
        val wv = world ?: return
        synchronized(wv.lock) { wv.seen = wv.gen; wv.renderAlive = false; wv.lock.notifyAll() }
    }

    /** Catches up with the world surface: lets go of a dead one, takes the current one when 3D is drawn. */
    private fun syncWorld(need: Boolean) {
        val wv = world ?: return
        synchronized(wv.lock) {
            if (resync || wv.seen != wv.gen) {
                egl.detach()
                worldShown = false // a new surface starts empty
                wv.seen = wv.gen; resync = false
                wv.lock.notifyAll()
            }
            if (need && !egl.hasSurface && !egl.failed) {
                val s = wv.surface
                if (s != null && s.isValid) egl.attach(s)
            }
        }
    }

    /** Draws the 3D world into its surface (right after the app's frame, which drew the interface). */
    private fun draw3d(a: App, dt: Float) {
        syncWorld(true)
        if (egl.failed) { a.fail3d("no EGL / OpenGL ES 3 context"); return }
        if (!egl.makeCurrent()) return
        // EGL stays at interval one. Both surfaces share the render-loop deadline.
        egl.size(size3)
        if (size3[0] <= 0 || size3[1] <= 0) return
        val gl = gl3 ?: AndroidGl().also {
            gl3 = it
            platform?.log("3D: ${GLES30.glGetString(GLES30.GL_RENDERER)} · ${GLES30.glGetString(GLES30.GL_VERSION)} · ${size3[0]}x${size3[1]}")
        }
        if (!a.frame3d(gl, size3[0], size3[1], dt)) return
        when (egl.swap()) {
            0 -> worldShown = true
            EGL14.EGL_CONTEXT_LOST -> { a.drop3d(); egl.release(); gl3 = null }
            else -> egl.detach() // the surface went away under us: the next frame takes the new one
        }
    }

    /** Paints the world surface black once: 2D screens then look exactly as they do without it. */
    private fun blankWorld() {
        worldShown = false
        if (!egl.makeCurrent()) return
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
        GLES30.glDisable(GLES30.GL_SCISSOR_TEST)
        GLES30.glColorMask(true, true, true, true)
        GLES30.glClearColor(0f, 0f, 0f, 1f)
        GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT)
        egl.swap()
    }

    private fun loop() {
        resync = true
        worldShown = false
        val cadence = FrameCadence()
        var capped = app?.cap60 == true
        var last = System.nanoTime()
        while (running) {
            val a = app
            val hz = refreshHz
            a?.displayHz = hz
            val cap = a?.cap60 == true
            if (cap != capped) { capped = cap; onLimitChange(cap) }
            val target = a?.renderHz ?: hz
            // Hardware Canvas and EGL normally pace themselves. The software Canvas
            // also needs a deadline at full refresh. Never sleep while holding a surface.
            val limit = if (cap || target < hz || Build.VERSION.SDK_INT < 26) target else 0f
            var now = System.nanoTime()
            val start = cadence.startNanos(now, limit)
            while (running && start > now) {
                LockSupport.parkNanos(start - now)
                now = System.nanoTime()
            }
            if (!running) break
            val dt = (now - last) / 1e9f
            last = now
            while (true) { val r = queue.poll() ?: break; try { r() } catch (_: Exception) {} }
            // let go of a world surface that is being destroyed, even if this frame draws nothing
            if (world != null) syncWorld(false)
            var c: Canvas? = null
            try {
                c = if (Build.VERSION.SDK_INT >= 26) holder.lockHardwareCanvas() else holder.lockCanvas()
                if (c == null) { Thread.sleep(16); continue }
                val g = gfx?.also { it.canvas = c; it.width = c.width.toFloat(); it.height = c.height.toFloat() }
                    ?: CanvasGfx(c, c.width.toFloat(), c.height.toFloat()).also { gfx = it }
                clock += dt
                val pl = platform
                // with a 3D surface below, this layer starts see-through every frame
                if (world != null) c.drawColor(0, PorterDuff.Mode.CLEAR)
                val ultra = pl?.graphicsQuality == 0 && Build.VERSION.SDK_INT >= 31 && !postBroken && c.isHardwareAccelerated
                if (ultra && a != null && a.showsWorld && !a.active3d) {
                    val fx = (post as? PostFx) ?: PostFx().also { post = it }
                    val ug = uiGfx ?: CanvasGfx(c, c.width.toFloat(), c.height.toFloat()).also { uiGfx = it }
                    ug.width = c.width.toFloat(); ug.height = c.height.toFloat()
                    try {
                        fx.pace(dt * 1000f, target)
                        fx.glow = pl?.glowLevel ?: 2
                        fx.frame(c, c.width, c.height, clock, a.tint) { wc, uc -> g.canvas = wc; ug.canvas = uc; a.frame(g, dt, ug) }
                        pl?.status = "${fx.shaderMode} · ${hz.roundToInt()} Гц · рендер ${(fx.scale * 100).toInt()}%"
                    } catch (e: Throwable) {
                        android.util.Log.e("kt3", "post-processing disabled", e)
                        postBroken = true
                        g.canvas = c
                        a.frame(g, 0f)
                    }
                } else {
                    a?.frame(g, dt)
                    pl?.status = "${hz.roundToInt()} Гц" + when { postBroken -> " · постобработка недоступна"; ultra -> " · меню без эффектов"; else -> "" }
                }
                if (a != null && world != null) {
                    if (a.active3d) {
                        try { draw3d(a, dt) } catch (e: Throwable) { android.util.Log.e("kt3", "3D frame", e); a.fail3d(e.toString()) }
                    } else {
                        syncWorld(false)
                        if (worldShown) try { blankWorld() } catch (_: Throwable) {}
                    }
                }
            } catch (e: Exception) {
                android.util.Log.e("kt3", "frame", e)
            } finally {
                if (c != null) try { holder.unlockCanvasAndPost(c) } catch (_: Exception) {}
            }
        }
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        val a = app ?: return true
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                val i = e.actionIndex; val id = e.getPointerId(i); val x = e.getX(i); val y = e.getY(i)
                post { a.touchDown(id, x, y) }
            }
            MotionEvent.ACTION_MOVE -> {
                for (i in 0 until e.pointerCount) { val id = e.getPointerId(i); val x = e.getX(i); val y = e.getY(i); post { a.touchMove(id, x, y) } }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> {
                val i = e.actionIndex; val id = e.getPointerId(i); val x = e.getX(i); val y = e.getY(i)
                post { a.touchUp(id, x, y) }
            }
            MotionEvent.ACTION_CANCEL -> {
                for (i in 0 until e.pointerCount) { val id = e.getPointerId(i); post { a.touchCancel(id) } }
            }
        }
        return true
    }
}
