package io.kt3.game

import android.app.Activity
import android.content.Context
import android.graphics.Canvas
import android.os.Build
import android.os.Bundle
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import kt3.App
import kt3.Key
import java.util.concurrent.ConcurrentLinkedQueue

class MainActivity : Activity() {
    private lateinit var view: GameView
    private lateinit var platform: AndroidPlatform

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        view = GameView(this)
        platform = AndroidPlatform(this) { r -> view.post(r) }
        view.platform = platform
        view.app = App(platform)
        setContentView(view)
        immersive()
        preferHighRefreshRate()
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

    /** Ask for the display's fastest mode (90/120/144 Hz) at the current resolution. */
    @Suppress("DEPRECATION")
    private fun preferHighRefreshRate() {
        try {
            val d = if (Build.VERSION.SDK_INT >= 30) display else windowManager.defaultDisplay
            d ?: return
            val cur = d.mode
            val best = d.supportedModes.filter { it.physicalWidth == cur.physicalWidth && it.physicalHeight == cur.physicalHeight }
                .maxByOrNull { it.refreshRate } ?: return
            window.attributes = window.attributes.apply { preferredDisplayModeId = best.modeId }
            view.refreshHz = best.refreshRate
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
class GameView(ctx: Context) : SurfaceView(ctx), SurfaceHolder.Callback {
    @Volatile var app: App? = null
    @Volatile var platform: AndroidPlatform? = null
    @Volatile var refreshHz = 60f
    private var post: Any? = null
    private var uiGfx: CanvasGfx? = null
    private var postBroken = false
    private var clock = 0f
    private val queue = ConcurrentLinkedQueue<() -> Unit>()
    @Volatile private var running = false
    private var thread: Thread? = null
    private var gfx: CanvasGfx? = null

    init {
        holder.addCallback(this)
        isFocusable = true
        isFocusableInTouchMode = true
    }

    fun post(r: () -> Unit) { queue.add(r) }

    override fun surfaceCreated(holder: SurfaceHolder) {
        if (Build.VERSION.SDK_INT >= 30) {
            try { holder.surface.setFrameRate(refreshHz, android.view.Surface.FRAME_RATE_COMPATIBILITY_DEFAULT) } catch (_: Exception) {}
        }
        running = true
        thread = Thread({ loop() }, "kt3-render").apply { start() }
    }

    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {}

    override fun surfaceDestroyed(holder: SurfaceHolder) {
        running = false
        try { thread?.join(500) } catch (_: InterruptedException) {}
        thread = null
    }

    private fun loop() {
        var last = System.nanoTime()
        while (running) {
            val now = System.nanoTime()
            val dt = (now - last) / 1e9f
            last = now
            while (true) { val r = queue.poll() ?: break; try { r() } catch (_: Exception) {} }
            var c: Canvas? = null
            try {
                c = if (Build.VERSION.SDK_INT >= 26) holder.lockHardwareCanvas() else holder.lockCanvas()
                if (c == null) { Thread.sleep(16); continue }
                val g = gfx?.also { it.canvas = c; it.width = c.width.toFloat(); it.height = c.height.toFloat() }
                    ?: CanvasGfx(c, c.width.toFloat(), c.height.toFloat()).also { gfx = it }
                clock += dt
                val a = app
                val pl = platform
                val ultra = pl?.graphicsQuality == 0 && Build.VERSION.SDK_INT >= 31 && !postBroken && c.isHardwareAccelerated
                if (ultra && a != null && a.showsWorld) {
                    val fx = (post as? PostFx) ?: PostFx().also { post = it }
                    val ug = uiGfx ?: CanvasGfx(c, c.width.toFloat(), c.height.toFloat()).also { uiGfx = it }
                    ug.width = c.width.toFloat(); ug.height = c.height.toFloat()
                    try {
                        fx.pace(dt * 1000f, refreshHz)
                        fx.glow = pl?.glowLevel ?: 2
                        fx.frame(c, c.width, c.height, clock, a.tint) { wc, uc -> g.canvas = wc; ug.canvas = uc; a.frame(g, dt, ug) }
                        pl?.status = "${fx.shaderMode} · ${refreshHz.toInt()} Гц · рендер ${(fx.scale * 100).toInt()}%"
                    } catch (e: Throwable) {
                        android.util.Log.e("kt3", "post-processing disabled", e)
                        postBroken = true
                        g.canvas = c
                        a.frame(g, 0f)
                    }
                } else {
                    a?.frame(g, dt)
                    pl?.status = "${refreshHz.toInt()} Гц" + when { postBroken -> " · постобработка недоступна"; ultra -> " · меню без эффектов"; else -> "" }
                }
            } catch (e: Exception) {
                android.util.Log.e("kt3", "frame", e)
            } finally {
                if (c != null) try { holder.unlockCanvasAndPost(c) } catch (_: Exception) {}
            }
            if (Build.VERSION.SDK_INT < 26) {
                val spent = (System.nanoTime() - now) / 1_000_000
                if (spent < 16) Thread.sleep(16 - spent)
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
