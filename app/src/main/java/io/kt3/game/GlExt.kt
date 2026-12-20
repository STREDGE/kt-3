package io.kt3.game

/**
 * OpenGL ES extension calls that android.opengl has no Java binding for, through a tiny native
 * library (src/main/jni). Everything degrades gracefully: no library, no functions -> false.
 */
object GlExt {
    private val loaded: Boolean = try { System.loadLibrary("kt3gl"); true } catch (_: Throwable) { false }

    @JvmStatic private external fun nInit(): Boolean
    @JvmStatic external fun nFbTexMs(target: Int, attachment: Int, texTarget: Int, tex: Int, level: Int, samples: Int)
    @JvmStatic external fun nRbMs(target: Int, samples: Int, format: Int, w: Int, h: Int)

    /** Looks the EXT_multisampled_render_to_texture entry points up (a GL context must be current). */
    fun initMsaaToTexture(): Boolean = loaded && try { nInit() } catch (_: Throwable) { false }
}
