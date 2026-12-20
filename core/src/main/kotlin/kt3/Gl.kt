package kt3

import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * The OpenGL ES 3.0 calls the 3D mode uses. Implemented with GLES30 on Android
 * and with LWJGL (Mesa, headless) in tests, so the very same renderer and
 * shaders run on the phone and in the screenshot tests.
 */
interface Gl {
    fun getString(name: Int): String?
    fun getError(): Int
    fun createShader(type: Int): Int
    fun shaderSource(shader: Int, src: String)
    fun compileShader(shader: Int)
    fun getShaderi(shader: Int, pname: Int): Int
    fun getShaderInfoLog(shader: Int): String
    fun deleteShader(shader: Int)
    fun createProgram(): Int
    fun attachShader(program: Int, shader: Int)
    fun bindAttribLocation(program: Int, index: Int, name: String)
    fun linkProgram(program: Int)
    fun getProgrami(program: Int, pname: Int): Int
    fun getProgramInfoLog(program: Int): String
    fun useProgram(program: Int)
    fun deleteProgram(program: Int)
    fun getUniformLocation(program: Int, name: String): Int
    fun uniform1i(loc: Int, v: Int)
    fun uniform1f(loc: Int, v: Float)
    fun uniform2f(loc: Int, x: Float, y: Float)
    fun uniform3f(loc: Int, x: Float, y: Float, z: Float)
    fun uniform4f(loc: Int, x: Float, y: Float, z: Float, w: Float)
    fun uniform1fv(loc: Int, count: Int, v: FloatArray)
    fun uniform4fv(loc: Int, count: Int, v: FloatArray)
    fun uniformMatrix4fv(loc: Int, v: FloatArray)
    fun uniformMatrix3fv(loc: Int, v: FloatArray)
    fun genBuffer(): Int
    fun deleteBuffer(b: Int)
    fun bindBuffer(target: Int, b: Int)
    fun bufferData(target: Int, data: ByteBuffer?, bytes: Int, usage: Int)
    fun bufferSubData(target: Int, offset: Int, data: ByteBuffer, bytes: Int)
    fun genVertexArray(): Int
    fun deleteVertexArray(v: Int)
    fun bindVertexArray(v: Int)
    fun enableVertexAttribArray(i: Int)
    fun vertexAttribPointer(i: Int, size: Int, type: Int, normalized: Boolean, stride: Int, offset: Int)
    fun drawArrays(mode: Int, first: Int, count: Int)
    fun drawElements(mode: Int, count: Int, type: Int, offset: Int)
    fun genTexture(): Int
    fun deleteTexture(t: Int)
    fun activeTexture(unit: Int)
    fun bindTexture(target: Int, t: Int)
    fun texParameteri(target: Int, pname: Int, v: Int)
    fun texImage2D(target: Int, level: Int, internalFormat: Int, w: Int, h: Int, format: Int, type: Int, data: ByteBuffer?)
    fun texImage3D(target: Int, level: Int, internalFormat: Int, w: Int, h: Int, d: Int, format: Int, type: Int, data: ByteBuffer?)
    fun texSubImage3D(target: Int, level: Int, x: Int, y: Int, z: Int, w: Int, h: Int, d: Int, format: Int, type: Int, data: ByteBuffer)
    fun generateMipmap(target: Int)
    fun genFramebuffer(): Int
    fun deleteFramebuffer(f: Int)
    fun bindFramebuffer(target: Int, f: Int)
    fun framebufferTexture2D(target: Int, attachment: Int, texTarget: Int, tex: Int, level: Int)
    fun genRenderbuffer(): Int
    fun deleteRenderbuffer(r: Int)
    fun bindRenderbuffer(target: Int, r: Int)
    fun renderbufferStorage(target: Int, format: Int, w: Int, h: Int)
    fun framebufferRenderbuffer(target: Int, attachment: Int, rbTarget: Int, rb: Int)
    fun checkFramebufferStatus(target: Int): Int
    /** Tells a tiled GPU it need not write [attachment] back to memory. */
    fun invalidateFramebuffer(target: Int, attachment: Int)
    fun viewport(x: Int, y: Int, w: Int, h: Int)
    fun clearColor(r: Float, g: Float, b: Float, a: Float)
    fun clear(mask: Int)
    fun enable(cap: Int)
    fun disable(cap: Int)
    fun blendFunc(s: Int, d: Int)
    fun blendFuncSeparate(sRgb: Int, dRgb: Int, sA: Int, dA: Int)
    fun depthMask(on: Boolean)
    fun depthFunc(f: Int)
    fun cullFace(mode: Int)
    fun colorMask(r: Boolean, g: Boolean, b: Boolean, a: Boolean)
    fun polygonOffset(factor: Float, units: Float)
    fun readPixels(x: Int, y: Int, w: Int, h: Int, format: Int, type: Int, out: ByteBuffer)
    /** glGetIntegerv for one value. */
    fun getInteger(pname: Int): Int
    fun renderbufferStorageMultisample(target: Int, samples: Int, format: Int, w: Int, h: Int)
    fun blitFramebuffer(sx0: Int, sy0: Int, sx1: Int, sy1: Int, dx0: Int, dy0: Int, dx1: Int, dy1: Int, mask: Int, filter: Int)

    /**
     * EXT_multisampled_render_to_texture: a tiled GPU (Adreno, Mali) keeps the samples in its tile
     * memory and writes only the resolved pixels, so MSAA costs almost nothing. False when the
     * calls are not there; the renderer then resolves with [blitFramebuffer].
     */
    fun hasMsaaToTexture(): Boolean = false
    fun framebufferTexture2DMultisample(target: Int, attachment: Int, texTarget: Int, tex: Int, level: Int, samples: Int) {}
    fun renderbufferStorageMultisampleExt(target: Int, samples: Int, format: Int, w: Int, h: Int) {}
}

/** OpenGL ES 3.0 enums (the standard values). */
object GL {
    const val DEPTH_BUFFER_BIT = 0x00000100
    const val COLOR_BUFFER_BIT = 0x00004000
    const val LINES = 0x0001
    const val TRIANGLES = 0x0004
    const val TRIANGLE_STRIP = 0x0005
    const val ARRAY_BUFFER = 0x8892
    const val ELEMENT_ARRAY_BUFFER = 0x8893
    const val STATIC_DRAW = 0x88E4
    const val DYNAMIC_DRAW = 0x88E8
    const val STREAM_DRAW = 0x88E0
    const val BYTE = 0x1400
    const val UNSIGNED_BYTE = 0x1401
    const val UNSIGNED_SHORT = 0x1403
    const val INT = 0x1404
    const val UNSIGNED_INT = 0x1405
    const val FLOAT = 0x1406
    const val FRAGMENT_SHADER = 0x8B30
    const val VERTEX_SHADER = 0x8B31
    const val COMPILE_STATUS = 0x8B81
    const val LINK_STATUS = 0x8B82
    const val TEXTURE_2D = 0x0DE1
    const val TEXTURE_2D_ARRAY = 0x8C1A
    const val TEXTURE0 = 0x84C0
    const val TEXTURE_MAG_FILTER = 0x2800
    const val TEXTURE_MIN_FILTER = 0x2801
    const val TEXTURE_WRAP_S = 0x2802
    const val TEXTURE_WRAP_T = 0x2803
    const val NEAREST = 0x2600
    const val LINEAR = 0x2601
    const val LINEAR_MIPMAP_NEAREST = 0x2701
    const val LINEAR_MIPMAP_LINEAR = 0x2703
    const val REPEAT = 0x2901
    const val CLAMP_TO_EDGE = 0x812F
    const val RGB = 0x1907
    const val RGBA = 0x1908
    const val RGBA8 = 0x8058
    const val DEPTH_COMPONENT = 0x1902
    const val DEPTH_COMPONENT16 = 0x81A5
    const val DEPTH_COMPONENT24 = 0x81A6
    const val TEXTURE_COMPARE_MODE = 0x884C
    const val TEXTURE_COMPARE_FUNC = 0x884D
    const val COMPARE_REF_TO_TEXTURE = 0x884E
    const val NEVER = 0x0200
    const val LESS = 0x0201
    const val LEQUAL = 0x0203
    const val FRAMEBUFFER = 0x8D40
    const val READ_FRAMEBUFFER = 0x8CA8
    const val DRAW_FRAMEBUFFER = 0x8CA9
    const val RENDERBUFFER = 0x8D41
    const val COLOR_ATTACHMENT0 = 0x8CE0
    const val DEPTH_ATTACHMENT = 0x8D00
    const val FRAMEBUFFER_COMPLETE = 0x8CD5
    const val DEPTH_TEST = 0x0B71
    const val BLEND = 0x0BE2
    const val CULL_FACE = 0x0B44
    const val POLYGON_OFFSET_FILL = 0x8037
    const val FRONT = 0x0404
    const val BACK = 0x0405
    const val ZERO = 0
    const val ONE = 1
    const val SRC_ALPHA = 0x0302
    const val ONE_MINUS_SRC_ALPHA = 0x0303
    const val DST_ALPHA = 0x0304
    const val RENDERER = 0x1F01
    const val VERSION = 0x1F02
    const val EXTENSIONS = 0x1F03
    const val MAX_SAMPLES = 0x8D57
    const val TEXTURE_MAX_ANISOTROPY = 0x84FE
    const val MAX_TEXTURE_MAX_ANISOTROPY = 0x84FF
}

/** Native-order direct buffers, grown on demand and reused (no garbage per frame). */
class GlBuf(initial: Int = 1 shl 16) {
    var buf: ByteBuffer = ByteBuffer.allocateDirect(initial).order(ByteOrder.nativeOrder())
        private set
    fun ints(data: IntArray, n: Int): ByteBuffer {
        ensure(n * 4)
        buf.clear(); buf.asIntBuffer().put(data, 0, n); buf.limit(n * 4)
        return buf
    }
    fun shorts(data: ShortArray, n: Int): ByteBuffer {
        ensure(n * 2)
        buf.clear(); buf.asShortBuffer().put(data, 0, n); buf.limit(n * 2)
        return buf
    }
    fun bytes(data: ByteArray, n: Int): ByteBuffer {
        ensure(n)
        buf.clear(); buf.put(data, 0, n); buf.flip()
        return buf
    }
    fun ensure(bytes: Int) {
        if (buf.capacity() < bytes) buf = ByteBuffer.allocateDirect(Integer.highestOneBit(bytes) * 2).order(ByteOrder.nativeOrder())
    }
}
