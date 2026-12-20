package io.kt3.game

import android.opengl.GLES30
import kt3.Gl
import java.nio.ByteBuffer

/** [Gl] on the phone: OpenGL ES 3.0 through android.opengl.GLES30 (the context must be current on this thread). */
class AndroidGl : Gl {
    private val one = IntArray(1)
    private fun gen(f: (IntArray) -> Unit): Int { one[0] = 0; f(one); return one[0] }
    private fun del(id: Int, f: (IntArray) -> Unit) { if (id != 0) { one[0] = id; f(one) } }

    override fun getString(name: Int): String? = GLES30.glGetString(name)
    override fun getError(): Int = GLES30.glGetError()
    override fun createShader(type: Int) = GLES30.glCreateShader(type)
    override fun shaderSource(shader: Int, src: String) = GLES30.glShaderSource(shader, src)
    override fun compileShader(shader: Int) = GLES30.glCompileShader(shader)
    override fun getShaderi(shader: Int, pname: Int): Int { GLES30.glGetShaderiv(shader, pname, one, 0); return one[0] }
    override fun getShaderInfoLog(shader: Int): String = GLES30.glGetShaderInfoLog(shader) ?: ""
    override fun deleteShader(shader: Int) = GLES30.glDeleteShader(shader)
    override fun createProgram() = GLES30.glCreateProgram()
    override fun attachShader(program: Int, shader: Int) = GLES30.glAttachShader(program, shader)
    override fun bindAttribLocation(program: Int, index: Int, name: String) = GLES30.glBindAttribLocation(program, index, name)
    override fun linkProgram(program: Int) = GLES30.glLinkProgram(program)
    override fun getProgrami(program: Int, pname: Int): Int { GLES30.glGetProgramiv(program, pname, one, 0); return one[0] }
    override fun getProgramInfoLog(program: Int): String = GLES30.glGetProgramInfoLog(program) ?: ""
    override fun useProgram(program: Int) = GLES30.glUseProgram(program)
    override fun deleteProgram(program: Int) = GLES30.glDeleteProgram(program)
    override fun getUniformLocation(program: Int, name: String) = GLES30.glGetUniformLocation(program, name)
    override fun uniform1i(loc: Int, v: Int) = GLES30.glUniform1i(loc, v)
    override fun uniform1f(loc: Int, v: Float) = GLES30.glUniform1f(loc, v)
    override fun uniform2f(loc: Int, x: Float, y: Float) = GLES30.glUniform2f(loc, x, y)
    override fun uniform3f(loc: Int, x: Float, y: Float, z: Float) = GLES30.glUniform3f(loc, x, y, z)
    override fun uniform4f(loc: Int, x: Float, y: Float, z: Float, w: Float) = GLES30.glUniform4f(loc, x, y, z, w)
    override fun uniform1fv(loc: Int, count: Int, v: FloatArray) = GLES30.glUniform1fv(loc, count, v, 0)
    override fun uniform4fv(loc: Int, count: Int, v: FloatArray) = GLES30.glUniform4fv(loc, count, v, 0)
    override fun uniformMatrix4fv(loc: Int, v: FloatArray) = GLES30.glUniformMatrix4fv(loc, 1, false, v, 0)
    override fun uniformMatrix3fv(loc: Int, v: FloatArray) = GLES30.glUniformMatrix3fv(loc, 1, false, v, 0)
    override fun genBuffer() = gen { GLES30.glGenBuffers(1, it, 0) }
    override fun deleteBuffer(b: Int) = del(b) { GLES30.glDeleteBuffers(1, it, 0) }
    override fun bindBuffer(target: Int, b: Int) = GLES30.glBindBuffer(target, b)
    override fun bufferData(target: Int, data: ByteBuffer?, bytes: Int, usage: Int) {
        if (data == null) GLES30.glBufferData(target, bytes, null, usage)
        else { val d = data.duplicate(); d.position(0); d.limit(bytes); GLES30.glBufferData(target, bytes, d, usage) }
    }
    override fun bufferSubData(target: Int, offset: Int, data: ByteBuffer, bytes: Int) {
        val d = data.duplicate(); d.position(0); d.limit(bytes); GLES30.glBufferSubData(target, offset, bytes, d)
    }
    override fun genVertexArray() = gen { GLES30.glGenVertexArrays(1, it, 0) }
    override fun deleteVertexArray(v: Int) = del(v) { GLES30.glDeleteVertexArrays(1, it, 0) }
    override fun bindVertexArray(v: Int) = GLES30.glBindVertexArray(v)
    override fun enableVertexAttribArray(i: Int) = GLES30.glEnableVertexAttribArray(i)
    override fun vertexAttribPointer(i: Int, size: Int, type: Int, normalized: Boolean, stride: Int, offset: Int) = GLES30.glVertexAttribPointer(i, size, type, normalized, stride, offset)
    override fun drawArrays(mode: Int, first: Int, count: Int) = GLES30.glDrawArrays(mode, first, count)
    override fun drawElements(mode: Int, count: Int, type: Int, offset: Int) = GLES30.glDrawElements(mode, count, type, offset)
    override fun genTexture() = gen { GLES30.glGenTextures(1, it, 0) }
    override fun deleteTexture(t: Int) = del(t) { GLES30.glDeleteTextures(1, it, 0) }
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
    override fun genFramebuffer() = gen { GLES30.glGenFramebuffers(1, it, 0) }
    override fun deleteFramebuffer(f: Int) = del(f) { GLES30.glDeleteFramebuffers(1, it, 0) }
    override fun bindFramebuffer(target: Int, f: Int) = GLES30.glBindFramebuffer(target, f)
    override fun framebufferTexture2D(target: Int, attachment: Int, texTarget: Int, tex: Int, level: Int) = GLES30.glFramebufferTexture2D(target, attachment, texTarget, tex, level)
    override fun genRenderbuffer() = gen { GLES30.glGenRenderbuffers(1, it, 0) }
    override fun deleteRenderbuffer(r: Int) = del(r) { GLES30.glDeleteRenderbuffers(1, it, 0) }
    override fun bindRenderbuffer(target: Int, r: Int) = GLES30.glBindRenderbuffer(target, r)
    override fun renderbufferStorage(target: Int, format: Int, w: Int, h: Int) = GLES30.glRenderbufferStorage(target, format, w, h)
    override fun framebufferRenderbuffer(target: Int, attachment: Int, rbTarget: Int, rb: Int) = GLES30.glFramebufferRenderbuffer(target, attachment, rbTarget, rb)
    override fun checkFramebufferStatus(target: Int) = GLES30.glCheckFramebufferStatus(target)
    override fun invalidateFramebuffer(target: Int, attachment: Int) { one[0] = attachment; GLES30.glInvalidateFramebuffer(target, 1, one, 0) }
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
    override fun getInteger(pname: Int): Int { one[0] = 0; GLES30.glGetIntegerv(pname, one, 0); return one[0] }
    override fun renderbufferStorageMultisample(target: Int, samples: Int, format: Int, w: Int, h: Int) =
        GLES30.glRenderbufferStorageMultisample(target, samples, format, w, h)
    override fun blitFramebuffer(sx0: Int, sy0: Int, sx1: Int, sy1: Int, dx0: Int, dy0: Int, dx1: Int, dy1: Int, mask: Int, filter: Int) =
        GLES30.glBlitFramebuffer(sx0, sy0, sx1, sy1, dx0, dy0, dx1, dy1, mask, filter)

    private val msaaToTexture: Boolean by lazy {
        (GLES30.glGetString(GLES30.GL_EXTENSIONS) ?: "").contains("GL_EXT_multisampled_render_to_texture") && GlExt.initMsaaToTexture()
    }
    override fun hasMsaaToTexture(): Boolean = msaaToTexture
    override fun framebufferTexture2DMultisample(target: Int, attachment: Int, texTarget: Int, tex: Int, level: Int, samples: Int) =
        GlExt.nFbTexMs(target, attachment, texTarget, tex, level, samples)
    override fun renderbufferStorageMultisampleExt(target: Int, samples: Int, format: Int, w: Int, h: Int) =
        GlExt.nRbMs(target, samples, format, w, h)
}
