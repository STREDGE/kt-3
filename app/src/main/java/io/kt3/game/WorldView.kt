package io.kt3.game

import android.content.Context
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLExt
import android.opengl.EGLSurface
import android.os.Build
import android.os.SystemClock
import android.view.Surface
import android.view.SurfaceHolder
import android.view.SurfaceView
import kotlin.math.max

/**
 * The surface the 3D world is drawn into. It lies under the game's interface (a translucent
 * surface on top), and the game's render thread draws into it with OpenGL ES 3.0.
 *
 * The world is rendered at most [MAX_SIDE] pixels along the long side: the display hardware
 * scales it up for free, while the interface on top stays at full sharpness.
 */
class WorldView(ctx: Context) : SurfaceView(ctx), SurfaceHolder.Callback {
    companion object { const val MAX_SIDE = 2560 }

    /** Guards [surface], [gen] and [seen] between the UI thread and the render thread. */
    val lock = Object()
    /** The surface to draw into (null while there is none) and a counter of its changes. */
    var surface: Surface? = null
    var gen = 0
    /** The last [gen] the render thread has caught up with. */
    var seen = 0
    /** Set while the render thread runs: it then has to let go of a dying surface before we return. */
    @Volatile var renderAlive = false
    @Volatile var refreshHz = 60f

    init { holder.addCallback(this) }

    override fun surfaceCreated(h: SurfaceHolder) {
        if (Build.VERSION.SDK_INT >= 30) {
            try { h.surface.setFrameRate(refreshHz, Surface.FRAME_RATE_COMPATIBILITY_DEFAULT) } catch (_: Exception) {}
        }
        synchronized(lock) { surface = h.surface; gen++ }
    }

    override fun surfaceChanged(h: SurfaceHolder, format: Int, w: Int, hh: Int) {
        // EGL window surfaces follow the new size by themselves; the size is read every frame
    }

    override fun surfaceDestroyed(h: SurfaceHolder) {
        synchronized(lock) {
            surface = null; gen++
            // the render thread must drop its EGL surface before this one goes away
            val until = SystemClock.uptimeMillis() + 1500
            while (renderAlive && seen != gen && SystemClock.uptimeMillis() < until) {
                try { lock.wait(20) } catch (_: InterruptedException) { break }
            }
        }
    }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        super.onSizeChanged(w, h, ow, oh)
        if (w <= 0 || h <= 0) return
        val k = MAX_SIDE.toFloat() / max(w, h)
        if (k < 1f) holder.setFixedSize((w * k).toInt(), (h * k).toInt()) else holder.setSizeFromLayout()
    }
}

/** EGL for the world surface. Used only on the render thread. */
class Egl3 {
    private var dpy: EGLDisplay = EGL14.EGL_NO_DISPLAY
    private var ctx: EGLContext = EGL14.EGL_NO_CONTEXT
    private var cfg: EGLConfig? = null
    private var surf: EGLSurface = EGL14.EGL_NO_SURFACE
    /** EGL or OpenGL ES 3 is not there: stop trying. */
    var failed = false
        private set
    val hasSurface get() = surf != EGL14.EGL_NO_SURFACE
    private var swapN = 1
    val hasContext get() = ctx != EGL14.EGL_NO_CONTEXT
    private val tmp = IntArray(1)

    private fun attr(c: EGLConfig, a: Int): Int { EGL14.eglGetConfigAttrib(dpy, c, a, tmp, 0); return tmp[0] }

    private fun ensureContext(): Boolean {
        if (ctx != EGL14.EGL_NO_CONTEXT) return true
        if (failed) return false
        if (dpy == EGL14.EGL_NO_DISPLAY) {
            dpy = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
            val v = IntArray(2)
            if (dpy == EGL14.EGL_NO_DISPLAY || !EGL14.eglInitialize(dpy, v, 0, v, 1)) { failed = true; return false }
        }
        val want = intArrayOf(
            EGL14.EGL_RENDERABLE_TYPE, EGLExt.EGL_OPENGL_ES3_BIT_KHR,
            EGL14.EGL_SURFACE_TYPE, EGL14.EGL_WINDOW_BIT,
            EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8,
            EGL14.EGL_DEPTH_SIZE, 0, EGL14.EGL_STENCIL_SIZE, 0,
            EGL14.EGL_NONE,
        )
        val list = arrayOfNulls<EGLConfig>(16); val n = IntArray(1)
        if (!EGL14.eglChooseConfig(dpy, want, 0, list, 0, list.size, n, 0) || n[0] <= 0) { failed = true; return false }
        // plain 8-bit RGB without alpha, depth or multisampling: the scene keeps its own depth buffer
        val all = (0 until n[0]).mapNotNull { list[it] }
        cfg = all.firstOrNull { attr(it, EGL14.EGL_RED_SIZE) == 8 && attr(it, EGL14.EGL_ALPHA_SIZE) == 0 && attr(it, EGL14.EGL_SAMPLES) == 0 }
            ?: all.firstOrNull { attr(it, EGL14.EGL_RED_SIZE) == 8 } ?: all.first()
        ctx = EGL14.eglCreateContext(dpy, cfg, EGL14.EGL_NO_CONTEXT, intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 3, EGL14.EGL_NONE), 0)
        if (ctx == EGL14.EGL_NO_CONTEXT) { ctx = EGL14.EGL_NO_CONTEXT; failed = true; return false }
        return true
    }

    /** Starts drawing into [s] (makes the context current on this thread). */
    fun attach(s: Surface): Boolean {
        detach()
        if (!ensureContext()) return false
        surf = EGL14.eglCreateWindowSurface(dpy, cfg, s, intArrayOf(EGL14.EGL_NONE), 0)
        if (surf == EGL14.EGL_NO_SURFACE) { surf = EGL14.EGL_NO_SURFACE; return false }
        if (!EGL14.eglMakeCurrent(dpy, surf, surf, ctx)) { detach(); return false }
        EGL14.eglSwapInterval(dpy, 1); swapN = 1
        return true
    }

    /** Presents every [n]-th refresh: 1 runs at the screen's own rate (90/120/144 Hz), 2 halves it when the player caps it at 60. */
    fun interval(n: Int) { if (n != swapN && hasSurface) { EGL14.eglSwapInterval(dpy, n); swapN = n } }

    fun makeCurrent(): Boolean = hasSurface && EGL14.eglMakeCurrent(dpy, surf, surf, ctx)

    fun size(out: IntArray) {
        EGL14.eglQuerySurface(dpy, surf, EGL14.EGL_WIDTH, out, 0)
        EGL14.eglQuerySurface(dpy, surf, EGL14.EGL_HEIGHT, out, 1)
    }

    /** Presents the frame; returns the EGL error, or 0 when all went well. */
    fun swap(): Int = if (EGL14.eglSwapBuffers(dpy, surf)) 0 else EGL14.eglGetError()

    /** Lets go of the window surface; the context (and every GPU object in it) lives on. */
    fun detach() {
        if (surf == EGL14.EGL_NO_SURFACE) return
        EGL14.eglMakeCurrent(dpy, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
        EGL14.eglDestroySurface(dpy, surf)
        surf = EGL14.EGL_NO_SURFACE
    }

    /** Destroys everything (all GPU objects go with the context). */
    fun release() {
        detach()
        if (ctx != EGL14.EGL_NO_CONTEXT) {
            EGL14.eglMakeCurrent(dpy, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
            EGL14.eglDestroyContext(dpy, ctx)
            ctx = EGL14.EGL_NO_CONTEXT
        }
    }
}
