package kt3

import org.lwjgl.egl.EGL
import org.lwjgl.egl.EGL15.*
import org.lwjgl.opengles.GLES
import org.lwjgl.opengles.GLES30
import org.lwjgl.system.MemoryStack
import org.lwjgl.system.MemoryUtil
import java.awt.image.BufferedImage
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer

/** [Gl] on desktop OpenGL ES (Mesa llvmpipe, headless): the screenshot tests run the phone's renderer as is. */
class LwjglGl : Gl {
    private val fb: FloatBuffer = MemoryUtil.memAllocFloat(64)
    override fun getString(name: Int): String? = GLES30.glGetString(name)
    override fun getError(): Int = GLES30.glGetError()
    override fun createShader(type: Int) = GLES30.glCreateShader(type)
    override fun shaderSource(shader: Int, src: String) = GLES30.glShaderSource(shader, src)
    override fun compileShader(shader: Int) = GLES30.glCompileShader(shader)
    override fun getShaderi(shader: Int, pname: Int) = GLES30.glGetShaderi(shader, pname)
    override fun getShaderInfoLog(shader: Int): String = GLES30.glGetShaderInfoLog(shader)
    override fun deleteShader(shader: Int) = GLES30.glDeleteShader(shader)
    override fun createProgram() = GLES30.glCreateProgram()
    override fun attachShader(program: Int, shader: Int) = GLES30.glAttachShader(program, shader)
    override fun bindAttribLocation(program: Int, index: Int, name: String) = GLES30.glBindAttribLocation(program, index, name)
    override fun linkProgram(program: Int) = GLES30.glLinkProgram(program)
    override fun getProgrami(program: Int, pname: Int) = GLES30.glGetProgrami(program, pname)
    override fun getProgramInfoLog(program: Int): String = GLES30.glGetProgramInfoLog(program)
    override fun useProgram(program: Int) = GLES30.glUseProgram(program)
    override fun deleteProgram(program: Int) = GLES30.glDeleteProgram(program)
    override fun getUniformLocation(program: Int, name: String) = GLES30.glGetUniformLocation(program, name)
    override fun uniform1i(loc: Int, v: Int) = GLES30.glUniform1i(loc, v)
    override fun uniform1f(loc: Int, v: Float) = GLES30.glUniform1f(loc, v)
    override fun uniform2f(loc: Int, x: Float, y: Float) = GLES30.glUniform2f(loc, x, y)
    override fun uniform3f(loc: Int, x: Float, y: Float, z: Float) = GLES30.glUniform3f(loc, x, y, z)
    override fun uniform4f(loc: Int, x: Float, y: Float, z: Float, w: Float) = GLES30.glUniform4f(loc, x, y, z, w)
    override fun uniform1fv(loc: Int, count: Int, v: FloatArray) { fb.clear(); fb.put(v, 0, count); fb.flip(); GLES30.glUniform1fv(loc, fb) }
    override fun uniform4fv(loc: Int, count: Int, v: FloatArray) { fb.clear(); fb.put(v, 0, count * 4); fb.flip(); GLES30.glUniform4fv(loc, fb) }
    override fun uniformMatrix4fv(loc: Int, v: FloatArray) { fb.clear(); fb.put(v, 0, 16); fb.flip(); GLES30.glUniformMatrix4fv(loc, false, fb) }
    override fun uniformMatrix3fv(loc: Int, v: FloatArray) { fb.clear(); fb.put(v, 0, 9); fb.flip(); GLES30.glUniformMatrix3fv(loc, false, fb) }
    override fun genBuffer() = GLES30.glGenBuffers()
    override fun deleteBuffer(b: Int) = GLES30.glDeleteBuffers(b)
    override fun bindBuffer(target: Int, b: Int) = GLES30.glBindBuffer(target, b)
    override fun bufferData(target: Int, data: ByteBuffer?, bytes: Int, usage: Int) {
        if (data == null) GLES30.glBufferData(target, bytes.toLong(), usage)
        else { val d = data.duplicate(); d.position(0); d.limit(bytes); GLES30.glBufferData(target, d, usage) }
    }
    override fun bufferSubData(target: Int, offset: Int, data: ByteBuffer, bytes: Int) { val d = data.duplicate(); d.position(0); d.limit(bytes); GLES30.glBufferSubData(target, offset.toLong(), d) }
    override fun genVertexArray() = GLES30.glGenVertexArrays()
    override fun deleteVertexArray(v: Int) = GLES30.glDeleteVertexArrays(v)
    override fun bindVertexArray(v: Int) = GLES30.glBindVertexArray(v)
    override fun enableVertexAttribArray(i: Int) = GLES30.glEnableVertexAttribArray(i)
    override fun vertexAttribPointer(i: Int, size: Int, type: Int, normalized: Boolean, stride: Int, offset: Int) = GLES30.glVertexAttribPointer(i, size, type, normalized, stride, offset.toLong())
    override fun drawArrays(mode: Int, first: Int, count: Int) = GLES30.glDrawArrays(mode, first, count)
    override fun drawElements(mode: Int, count: Int, type: Int, offset: Int) = GLES30.glDrawElements(mode, count, type, offset.toLong())
    override fun genTexture() = GLES30.glGenTextures()
    override fun deleteTexture(t: Int) = GLES30.glDeleteTextures(t)
    override fun activeTexture(unit: Int) = GLES30.glActiveTexture(unit)
    override fun bindTexture(target: Int, t: Int) = GLES30.glBindTexture(target, t)
    override fun texParameteri(target: Int, pname: Int, v: Int) = GLES30.glTexParameteri(target, pname, v)
    override fun texImage2D(target: Int, level: Int, internalFormat: Int, w: Int, h: Int, format: Int, type: Int, data: ByteBuffer?) =
        GLES30.glTexImage2D(target, level, internalFormat, w, h, 0, format, type, data)
    override fun texImage3D(target: Int, level: Int, internalFormat: Int, w: Int, h: Int, d: Int, format: Int, type: Int, data: ByteBuffer?) =
        GLES30.glTexImage3D(target, level, internalFormat, w, h, d, 0, format, type, data)
    override fun texSubImage3D(target: Int, level: Int, x: Int, y: Int, z: Int, w: Int, h: Int, d: Int, format: Int, type: Int, data: ByteBuffer) =
        GLES30.glTexSubImage3D(target, level, x, y, z, w, h, d, format, type, data)
    override fun generateMipmap(target: Int) = GLES30.glGenerateMipmap(target)
    override fun genFramebuffer() = GLES30.glGenFramebuffers()
    override fun deleteFramebuffer(f: Int) = GLES30.glDeleteFramebuffers(f)
    override fun bindFramebuffer(target: Int, f: Int) = GLES30.glBindFramebuffer(target, if (f == 0) defaultFbo else f)
    override fun framebufferTexture2D(target: Int, attachment: Int, texTarget: Int, tex: Int, level: Int) = GLES30.glFramebufferTexture2D(target, attachment, texTarget, tex, level)
    override fun genRenderbuffer() = GLES30.glGenRenderbuffers()
    override fun deleteRenderbuffer(r: Int) = GLES30.glDeleteRenderbuffers(r)
    override fun bindRenderbuffer(target: Int, r: Int) = GLES30.glBindRenderbuffer(target, r)
    override fun renderbufferStorage(target: Int, format: Int, w: Int, h: Int) = GLES30.glRenderbufferStorage(target, format, w, h)
    override fun framebufferRenderbuffer(target: Int, attachment: Int, rbTarget: Int, rb: Int) = GLES30.glFramebufferRenderbuffer(target, attachment, rbTarget, rb)
    override fun checkFramebufferStatus(target: Int) = GLES30.glCheckFramebufferStatus(target)
    override fun invalidateFramebuffer(target: Int, attachment: Int) = GLES30.glInvalidateFramebuffer(target, attachment)
    override fun viewport(x: Int, y: Int, w: Int, h: Int) = GLES30.glViewport(x, y, w, h)
    override fun clearColor(r: Float, g: Float, b: Float, a: Float) = GLES30.glClearColor(r, g, b, a)
    override fun clear(mask: Int) = GLES30.glClear(mask)
    override fun enable(cap: Int) = GLES30.glEnable(cap)
    override fun disable(cap: Int) = GLES30.glDisable(cap)
    override fun blendFunc(s: Int, d: Int) = GLES30.glBlendFunc(s, d)
    override fun blendFuncSeparate(sRgb: Int, dRgb: Int, sA: Int, dA: Int) = GLES30.glBlendFuncSeparate(sRgb, dRgb, sA, dA)
    override fun depthMask(on: Boolean) = GLES30.glDepthMask(on)
    override fun depthFunc(f: Int) = GLES30.glDepthFunc(f)
    override fun cullFace(mode: Int) = GLES30.glCullFace(mode)
    override fun colorMask(r: Boolean, g: Boolean, b: Boolean, a: Boolean) = GLES30.glColorMask(r, g, b, a)
    override fun polygonOffset(factor: Float, units: Float) = GLES30.glPolygonOffset(factor, units)
    override fun readPixels(x: Int, y: Int, w: Int, h: Int, format: Int, type: Int, out: ByteBuffer) = GLES30.glReadPixels(x, y, w, h, format, type, out)
    override fun getInteger(pname: Int): Int = GLES30.glGetInteger(pname)
    override fun renderbufferStorageMultisample(target: Int, samples: Int, format: Int, w: Int, h: Int) =
        GLES30.glRenderbufferStorageMultisample(target, samples, format, w, h)
    override fun blitFramebuffer(sx0: Int, sy0: Int, sx1: Int, sy1: Int, dx0: Int, dy0: Int, dx1: Int, dy1: Int, mask: Int, filter: Int) =
        GLES30.glBlitFramebuffer(sx0, sy0, sx1, sy1, dx0, dy0, dx1, dy1, mask, filter)
    /** KT3_MSAA=blit forces the resolve-by-blit path even where the driver has the extension. */
    private val msaaToTexture by lazy { System.getenv("KT3_MSAA") != "blit" && GLES.getCapabilities().GL_EXT_multisampled_render_to_texture }
    override fun hasMsaaToTexture() = msaaToTexture
    override fun framebufferTexture2DMultisample(target: Int, attachment: Int, texTarget: Int, tex: Int, level: Int, samples: Int) =
        org.lwjgl.opengles.EXTMultisampledRenderToTexture.glFramebufferTexture2DMultisampleEXT(target, attachment, texTarget, tex, level, samples)
    override fun renderbufferStorageMultisampleExt(target: Int, samples: Int, format: Int, w: Int, h: Int) =
        org.lwjgl.opengles.EXTMultisampledRenderToTexture.glRenderbufferStorageMultisampleEXT(target, samples, format, w, h)

    /** Headless: "the screen" is an offscreen framebuffer of this size. */
    var defaultFbo = 0
    private var screenRb = 0; private var screenDepth = 0
    var width = 0; var height = 0
    fun screen(w: Int, h: Int) {
        if (w == width && h == height && defaultFbo != 0) return
        if (defaultFbo != 0) { GLES30.glDeleteFramebuffers(defaultFbo); GLES30.glDeleteRenderbuffers(screenRb); GLES30.glDeleteRenderbuffers(screenDepth) }
        width = w; height = h
        screenRb = GLES30.glGenRenderbuffers()
        GLES30.glBindRenderbuffer(GL.RENDERBUFFER, screenRb)
        GLES30.glRenderbufferStorage(GL.RENDERBUFFER, GL.RGBA8, w, h)
        screenDepth = GLES30.glGenRenderbuffers()
        GLES30.glBindRenderbuffer(GL.RENDERBUFFER, screenDepth)
        GLES30.glRenderbufferStorage(GL.RENDERBUFFER, GL.DEPTH_COMPONENT24, w, h)
        defaultFbo = GLES30.glGenFramebuffers()
        GLES30.glBindFramebuffer(GL.FRAMEBUFFER, defaultFbo)
        GLES30.glFramebufferRenderbuffer(GL.FRAMEBUFFER, GL.COLOR_ATTACHMENT0, GL.RENDERBUFFER, screenRb)
        GLES30.glFramebufferRenderbuffer(GL.FRAMEBUFFER, GL.DEPTH_ATTACHMENT, GL.RENDERBUFFER, screenDepth)
        check(GLES30.glCheckFramebufferStatus(GL.FRAMEBUFFER) == GL.FRAMEBUFFER_COMPLETE)
    }

    /** Reads "the screen" into an image (top row first). */
    fun grab(): BufferedImage {
        val w = width; val h = height
        val buf = ByteBuffer.allocateDirect(w * h * 4).order(ByteOrder.nativeOrder())
        GLES30.glBindFramebuffer(GL.FRAMEBUFFER, defaultFbo)
        GLES30.glReadPixels(0, 0, w, h, GL.RGBA, GL.UNSIGNED_BYTE, buf)
        val img = BufferedImage(w, h, BufferedImage.TYPE_INT_RGB)
        for (y in 0 until h) for (x in 0 until w) {
            val i = ((h - 1 - y) * w + x) * 4
            val r = buf.get(i).toInt() and 255; val g = buf.get(i + 1).toInt() and 255; val b = buf.get(i + 2).toInt() and 255
            img.setRGB(x, y, (r shl 16) or (g shl 8) or b)
        }
        return img
    }

    companion object {
        private var made: LwjglGl? = null
        /** One headless GLES 3 context per test JVM. */
        fun get(): LwjglGl {
            made?.let { return it }
            EGL.getCapabilities()
            val disp = eglGetDisplay(EGL_DEFAULT_DISPLAY)
            MemoryStack.stackPush().use { st ->
                val maj = st.mallocInt(1); val min = st.mallocInt(1)
                check(eglInitialize(disp, maj, min)) { "EGL init failed" }
                EGL.createDisplayCapabilities(disp, maj[0], min[0])
                eglBindAPI(EGL_OPENGL_ES_API)
                val cfg = st.mallocPointer(1); val n = st.mallocInt(1)
                eglChooseConfig(disp, st.ints(EGL_RENDERABLE_TYPE, 0x40, EGL_SURFACE_TYPE, EGL_PBUFFER_BIT, EGL_RED_SIZE, 8, EGL_DEPTH_SIZE, 24, EGL_NONE), cfg, n)
                check(n[0] > 0) { "no EGL config" }
                val ctx = eglCreateContext(disp, cfg[0], EGL_NO_CONTEXT, st.ints(EGL_CONTEXT_MAJOR_VERSION, 3, EGL_NONE))
                check(eglMakeCurrent(disp, EGL_NO_SURFACE, EGL_NO_SURFACE, ctx)) { "EGL make current failed" }
            }
            GLES.createCapabilities()
            return LwjglGl().also { made = it }
        }
    }
}
