package kt3

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/** A linked shader program with cached uniform locations. */
class Prog(private val gl: Gl, vs: String, fs: String, name: String) {
    val id: Int
    private val locs = HashMap<String, Int>()

    init {
        val v = compile(GL.VERTEX_SHADER, vs, name)
        val f = compile(GL.FRAGMENT_SHADER, fs, name)
        id = gl.createProgram()
        gl.attachShader(id, v); gl.attachShader(id, f)
        gl.linkProgram(id)
        if (gl.getProgrami(id, GL.LINK_STATUS) == 0) throw IllegalStateException("3D: cannot link '$name': " + gl.getProgramInfoLog(id))
        gl.deleteShader(v); gl.deleteShader(f)
    }

    private fun compile(type: Int, src: String, name: String): Int {
        val s = gl.createShader(type)
        gl.shaderSource(s, src)
        gl.compileShader(s)
        if (gl.getShaderi(s, GL.COMPILE_STATUS) == 0) throw IllegalStateException("3D: cannot compile '$name' (${if (type == GL.VERTEX_SHADER) "vertex" else "fragment"}): " + gl.getShaderInfoLog(s))
        return s
    }

    fun u(name: String): Int = locs.getOrPut(name) { gl.getUniformLocation(id, name) }
}

/**
 * Graphics presets of the 3D mode. The render scale never drops low enough to smear the image:
 * when a phone cannot keep up, the frame rate halves (120 -> 60) before the picture goes soft.
 * [msaa]: samples of multisample anti-aliasing; [detail]: close-up surface detail.
 */
class Quality3(val maxScale: Float, val minScale: Float, val shadow: Int, val pcf: Int, val lights: Int, val bump: Float, val glowHalos: Boolean,
               val msaa: Int, val detail: Float) {
    companion object {
        /** For weak phones: no shadow map (soft blob shadows instead), fewer lights, lighter anti-aliasing. */
        val LOW = Quality3(0.85f, 0.72f, 0, 1, 4, 0.8f, false, 2, 0f)
        val MEDIUM = Quality3(1f, 0.8f, 1024, 1, 6, 1f, true, 4, 0.9f)
        val HIGH = Quality3(1f, 0.9f, 2048, 4, 8, 1.05f, true, 4, 1.18f)
        /** Settings index: 0 auto, 1 low, 2 medium, 3 high. */
        val NAMES = arrayOf("Авто", "Низкая", "Средняя", "Высокая")
    }
}

/**
 * The 3D renderer: draws the same level, machines and heroes as the 2D renderer, in real 3D
 * from an adjustable side view. Forward lighting (sun + sky + up to 8 point lights), a shadow
 * map, glows and particles, a quarter-resolution bloom and a final grade. Everything runs at
 * a dynamic resolution so weak phones keep their frame rate.
 */
class Render3D(private val gl: Gl) {
    /** The small dressing starts to dissolve here (metres from the camera) and is gone here. */
    private val FINE_NEAR = 17f
    private val FINE_FAR = 25f
    private val lit = Prog(gl, Shaders3.LIT_VS, Shaders3.LIT_FS, "lit")
    private val depthP = Prog(gl, Shaders3.DEPTH_VS, Shaders3.DEPTH_FS, "depth")
    private val glowP = Prog(gl, Shaders3.GLOW_VS, Shaders3.GLOW_FS, "glow")
    private val liqP = Prog(gl, Shaders3.LIQ_VS, Shaders3.LIQ_FS, "liquid")
    private val downP = Prog(gl, Shaders3.POST_VS, Shaders3.DOWN_FS, "down")
    private val blurP = Prog(gl, Shaders3.POST_VS, Shaders3.BLUR_FS, "blur")
    private val compP = Prog(gl, Shaders3.POST_VS, Shaders3.COMP_FS, "composite")
    private val skyP = Prog(gl, Shaders3.SKY_VS, Shaders3.SKY_FS, "sky")
    private val reproP = Prog(gl, Shaders3.REPRO_VS, Shaders3.REPRO_FS, "reproject")
    val models = Models3(gl)
    private val glows = GlowBatch(gl)
    private val albTex: Int
    private val surfTex: Int
    private val dummyShadow: Int
    private val postVao = gl.genVertexArray()

    // ---- the level
    private var level: Level? = null
    private var levelDiff = -1
    var world: World3? = null
        private set
    private var chunks: Array<Mesh3?> = emptyArray()
    /** What each chunk is dressed with (lit by the probe grid). */
    private var decos: Array<Mesh3?> = emptyArray()
    /** The small dressing of each chunk, drawn near the camera only; which were on the last real frame. */
    private var fines: Array<Mesh3?> = emptyArray()
    private var fineOn = BooleanArray(0)
    private var liquid: Mesh3? = null
    private var farMesh: Mesh3? = null
    private var farRanges: FarRanges3? = null
    internal var cullFar = true
    private var extraMesh: Mesh3? = null
    private var lvModels: LevelModels3? = null
    /** The light baked in Blender for this level (null: lit live, as on levels without a bake). */
    private var lmap: Lightmap? = null
    private var lmTex = 0; private var probeTex = 0
    private val lmVbo = ArrayList<Int>()
    private val lmBuf = GlBuf(1 shl 16)
    /** The level has baked light (tests, overlay). */
    val baked get() = lmap != null
    private var lockCells = IntArray(0)
    private var springCells = IntArray(0)
    private var fieldCells = IntArray(0)
    private var shockCells = IntArray(0)

    // ---- render targets
    /** MSAA samples of the scene target right now (tests, overlay). */
    val samples get() = scene.samples
    private var maxSamples = -1
    /** Anisotropic filtering of the surface textures (1: none). */
    var anisotropy = 1
        private set
    private val bloomFbo = IntArray(4); private val bloomTex = IntArray(4)
    private var bw = 0; private var bh = 0
    private var shadowFbo = 0; private var shadowTex = 0; private var shadowSize = 0

    // ---- quality
    /** 0 auto, 1 low, 2 medium, 3 high. */
    var quality = 0
    /** Auto starts at the top and steps down only if the phone cannot keep up. */
    private var autoLevel = 3
    var scale = 1f
    private val pacing = FramePacing3()
    /**
     * The phone cannot hold the screen's 120/144 Hz even at the sharpness floor: draw on every
     * other refresh instead (a steady 60/72) and keep the picture crisp. Kept for the session.
     */
    var halfRate = false
        private set
    /** Stats of the last frame (tests, debug overlay). */
    var drawCalls = 0; var triangles = 0
    /** Floor stretches of the rhythm hints (x0, x1, floor y, danger 0/1, alpha), filled by the HUD each frame. */
    var hintStrips: List<FloatArray> = emptyList()

    init {
        val ext = gl.getString(GL.EXTENSIONS) ?: ""
        if (ext.contains("GL_EXT_texture_filter_anisotropic")) {
            anisotropy = gl.getInteger(GL.MAX_TEXTURE_MAX_ANISOTROPY).coerceIn(1, 8)
            while (gl.getError() != 0) { /* a driver that lists it but refuses the query */ }
        }
        val layers = MatTex.get()
        val n = layers.size
        albTex = arrayTex(layers.albedo, n)
        surfTex = arrayTex(layers.surface, n)
        dummyShadow = gl.genTexture()
        gl.bindTexture(GL.TEXTURE_2D, dummyShadow)
        gl.texImage2D(GL.TEXTURE_2D, 0, GL.DEPTH_COMPONENT16, 1, 1, GL.DEPTH_COMPONENT, GL.UNSIGNED_SHORT, GlBuf(16).bytes(ByteArray(2) { -1 }, 2))
        shadowParams()
    }

    private fun arrayTex(data: ByteArray, n: Int): Int {
        val t = gl.genTexture()
        gl.bindTexture(GL.TEXTURE_2D_ARRAY, t)
        gl.texImage3D(GL.TEXTURE_2D_ARRAY, 0, GL.RGBA8, n, n, Lay.COUNT, GL.RGBA, GL.UNSIGNED_BYTE, GlBuf(data.size).bytes(data, data.size))
        gl.generateMipmap(GL.TEXTURE_2D_ARRAY)
        gl.texParameteri(GL.TEXTURE_2D_ARRAY, GL.TEXTURE_MIN_FILTER, GL.LINEAR_MIPMAP_LINEAR)
        gl.texParameteri(GL.TEXTURE_2D_ARRAY, GL.TEXTURE_MAG_FILTER, GL.LINEAR)
        gl.texParameteri(GL.TEXTURE_2D_ARRAY, GL.TEXTURE_WRAP_S, GL.REPEAT)
        gl.texParameteri(GL.TEXTURE_2D_ARRAY, GL.TEXTURE_WRAP_T, GL.REPEAT)
        // Keep the floor sharp at shallow viewing angles.
        if (anisotropy > 1) { gl.texParameteri(GL.TEXTURE_2D_ARRAY, GL.TEXTURE_MAX_ANISOTROPY, anisotropy); while (gl.getError() != 0) { } }
        return t
    }

    private fun tex2D(w: Int, h: Int, rgba: ByteArray): Int {
        val t = gl.genTexture()
        gl.bindTexture(GL.TEXTURE_2D, t)
        gl.texImage2D(GL.TEXTURE_2D, 0, GL.RGBA8, w, h, GL.RGBA, GL.UNSIGNED_BYTE, lmBuf.bytes(rgba, rgba.size))
        gl.texParameteri(GL.TEXTURE_2D, GL.TEXTURE_MIN_FILTER, GL.LINEAR)
        gl.texParameteri(GL.TEXTURE_2D, GL.TEXTURE_MAG_FILTER, GL.LINEAR)
        gl.texParameteri(GL.TEXTURE_2D, GL.TEXTURE_WRAP_S, GL.CLAMP_TO_EDGE)
        gl.texParameteri(GL.TEXTURE_2D, GL.TEXTURE_WRAP_T, GL.CLAMP_TO_EDGE)
        return t
    }

    private fun shadowParams() {
        gl.texParameteri(GL.TEXTURE_2D, GL.TEXTURE_MIN_FILTER, GL.LINEAR)
        gl.texParameteri(GL.TEXTURE_2D, GL.TEXTURE_MAG_FILTER, GL.LINEAR)
        gl.texParameteri(GL.TEXTURE_2D, GL.TEXTURE_WRAP_S, GL.CLAMP_TO_EDGE)
        gl.texParameteri(GL.TEXTURE_2D, GL.TEXTURE_WRAP_T, GL.CLAMP_TO_EDGE)
        gl.texParameteri(GL.TEXTURE_2D, GL.TEXTURE_COMPARE_MODE, GL.COMPARE_REF_TO_TEXTURE)
        gl.texParameteri(GL.TEXTURE_2D, GL.TEXTURE_COMPARE_FUNC, GL.LEQUAL)
    }

    /** Frees every GPU object (call with the context still current). */
    fun free() {
        dropLevel()
        models.free(gl); glows.free()
        gl.deleteTexture(albTex); gl.deleteTexture(surfTex); gl.deleteTexture(dummyShadow)
        freeTargets(); freeShadow()
        gl.deleteVertexArray(postVao)
        for (p in listOf(lit, depthP, glowP, liqP, downP, blurP, compP, skyP, reproP)) gl.deleteProgram(p.id)
    }

    private fun dropLevel() {
        for (c in chunks) c?.free(gl)
        chunks = emptyArray()
        for (c in decos) c?.free(gl)
        decos = emptyArray()
        for (c in fines) c?.free(gl)
        fines = emptyArray(); fineOn = BooleanArray(0)
        liquid?.free(gl); liquid = null
        farMesh?.free(gl); farMesh = null
        farRanges = null
        extraMesh?.free(gl); extraMesh = null
        lvModels?.free(gl); lvModels = null
        for (b in lmVbo) gl.deleteBuffer(b)
        lmVbo.clear()
        if (lmTex != 0) { gl.deleteTexture(lmTex); lmTex = 0 }
        if (probeTex != 0) { gl.deleteTexture(probeTex); probeTex = 0 }
        lmap = null
        world = null; level = null
    }

    /** The level of [sim] is built and on the GPU (otherwise the next [draw] takes a while). */
    fun ready(sim: Sim) = level === sim.level && levelDiff == sim.diff

    private fun ensureLevel(sim: Sim) {
        val lv = sim.level
        if (lv === level && sim.diff == levelDiff) return
        dropLevel()
        pacing.reset()
        frameSource.clear()
        val w = World3(lv, sim.diff)
        world = w
        chunks = Array(w.chunks.size) { i -> val b = w.chunks[i]; if (b.verts == 0) null else b.upload(gl) }
        decos = Array(w.deco.size) { i -> val b = w.deco[i]; if (b.verts == 0) null else b.upload(gl) }
        fines = Array(w.fine.size) { i -> val b = w.fine[i]; if (b.verts == 0) null else b.upload(gl) }
        fineOn = BooleanArray(fines.size)
        val lb = w.liquids()
        liquid = if (lb.verts > 0) lb.upload(gl) else null
        farMesh = if (w.far.verts > 0) w.far.upload(gl) else null
        farRanges = if (farMesh != null) FarRanges3(w.far) else null
        extraMesh = if (w.extra.verts > 0) w.extra.upload(gl) else null
        Lightmap.load(w)?.let { lm ->
            // the atlas coordinates ride in a buffer of their own, attribute 5 of each chunk
            for (i in chunks.indices) {
                val m = chunks[i] ?: continue
                val uv = lm.uv2[i] ?: continue
                gl.bindVertexArray(m.vao)
                val vb = gl.genBuffer()
                gl.bindBuffer(GL.ARRAY_BUFFER, vb)
                gl.bufferData(GL.ARRAY_BUFFER, lmBuf.shorts(uv, uv.size), uv.size * 2, GL.STATIC_DRAW)
                gl.enableVertexAttribArray(5); gl.vertexAttribPointer(5, 2, GL.UNSIGNED_SHORT, true, 4, 0)
                lmVbo += vb
            }
            gl.bindVertexArray(0)
            lmTex = tex2D(lm.w, lm.h, lm.rgba)
            probeTex = tex2D(lm.pw, lm.ph, lm.probe)
            lmap = lm
        }
        lvModels = LevelModels3(gl, lv)
        val locks = ArrayList<Int>(); val springs = ArrayList<Int>(); val fields = ArrayList<Int>(); val shocks = ArrayList<Int>()
        for (i in lv.tiles.indices) when (lv.tiles[i]) {
            T.LOCK -> locks += i
            T.SPRING -> springs += i
            T.FIELD_ION, T.FIELD_SPORE -> fields += i
            T.SHOCK -> shocks += i
        }
        lockCells = locks.toIntArray(); springCells = springs.toIntArray(); fieldCells = fields.toIntArray(); shockCells = shocks.toIntArray()
        level = lv; levelDiff = sim.diff
    }

    // ================================================================ targets
    private fun freeTargets() {
        scene.free(); stat.free(); freeBloom()
    }

    private fun freeBloom() {
        for (i in 0 until 4) if (bloomFbo[i] != 0) { gl.deleteFramebuffer(bloomFbo[i]); gl.deleteTexture(bloomTex[i]); bloomFbo[i] = 0 }
    }

    private fun depthBuffer(w: Int, h: Int, samples: Int, ext: Boolean): Int {
        val rb = gl.genRenderbuffer()
        gl.bindRenderbuffer(GL.RENDERBUFFER, rb)
        when {
            samples <= 0 -> gl.renderbufferStorage(GL.RENDERBUFFER, GL.DEPTH_COMPONENT24, w, h)
            ext -> gl.renderbufferStorageMultisampleExt(GL.RENDERBUFFER, samples, GL.DEPTH_COMPONENT24, w, h)
            else -> gl.renderbufferStorageMultisample(GL.RENDERBUFFER, samples, GL.DEPTH_COMPONENT24, w, h)
        }
        return rb
    }

    private fun colorTex(w: Int, h: Int): Int {
        val t = gl.genTexture()
        gl.bindTexture(GL.TEXTURE_2D, t)
        gl.texImage2D(GL.TEXTURE_2D, 0, GL.RGBA8, w, h, GL.RGBA, GL.UNSIGNED_BYTE, null)
        gl.texParameteri(GL.TEXTURE_2D, GL.TEXTURE_MIN_FILTER, GL.LINEAR)
        gl.texParameteri(GL.TEXTURE_2D, GL.TEXTURE_MAG_FILTER, GL.LINEAR)
        gl.texParameteri(GL.TEXTURE_2D, GL.TEXTURE_WRAP_S, GL.CLAMP_TO_EDGE)
        gl.texParameteri(GL.TEXTURE_2D, GL.TEXTURE_WRAP_T, GL.CLAMP_TO_EDGE)
        return t
    }

    /**
     * A colour target with multisample anti-aliasing. Smooth edges are what makes a full-resolution
     * image look clean rather than jagged: on tiled GPUs the samples stay on chip (mode 1); elsewhere
     * they go to buffers of their own that a blit resolves (mode 2); failing both, none (mode 0).
     */
    private inner class Rt {
        var fbo = 0; var tex = 0; var depth = 0
        var mode = 0; var msFbo = 0; var msColor = 0; var msDepth = 0
        var samples = 0; var w = 0; var h = 0; var want = -1
        /** Where to draw (the multisampled buffers in mode 2). */
        val drawFbo get() = if (mode == 2) msFbo else fbo

        fun free() {
            if (fbo != 0) { gl.deleteFramebuffer(fbo); gl.deleteTexture(tex); fbo = 0; tex = 0 }
            if (depth != 0) { gl.deleteRenderbuffer(depth); depth = 0 }
            if (msFbo != 0) { gl.deleteFramebuffer(msFbo); msFbo = 0 }
            if (msColor != 0) { gl.deleteRenderbuffer(msColor); msColor = 0 }
            if (msDepth != 0) { gl.deleteRenderbuffer(msDepth); msDepth = 0 }
            mode = 0; samples = 0; w = 0; h = 0; want = -1
        }

        /** [w] x [h] with [want] samples (0: none); true when it had to be (re)built. */
        fun ensure(w: Int, h: Int, want: Int): Boolean {
            if (w == this.w && h == this.h && want == this.want && fbo != 0) return false
            free()
            this.w = w; this.h = h; this.want = want
            if (maxSamples < 0) { maxSamples = max(0, gl.getInteger(GL.MAX_SAMPLES)); while (gl.getError() != 0) { } }
            val ns = if (want >= 2 && maxSamples >= 2) min(want, maxSamples) else 0
            tex = colorTex(w, h)
            fbo = gl.genFramebuffer()
            gl.bindFramebuffer(GL.FRAMEBUFFER, fbo)
            if (ns > 0 && gl.hasMsaaToTexture()) {
                gl.framebufferTexture2DMultisample(GL.FRAMEBUFFER, GL.COLOR_ATTACHMENT0, GL.TEXTURE_2D, tex, 0, ns)
                depth = depthBuffer(w, h, ns, true)
                gl.framebufferRenderbuffer(GL.FRAMEBUFFER, GL.DEPTH_ATTACHMENT, GL.RENDERBUFFER, depth)
                if (gl.getError() == 0 && gl.checkFramebufferStatus(GL.FRAMEBUFFER) == GL.FRAMEBUFFER_COMPLETE) { mode = 1; samples = ns }
                else {
                    while (gl.getError() != 0) { }
                    gl.framebufferRenderbuffer(GL.FRAMEBUFFER, GL.DEPTH_ATTACHMENT, GL.RENDERBUFFER, 0)
                    gl.deleteRenderbuffer(depth); depth = 0
                }
            }
            if (mode == 0) {
                gl.framebufferTexture2D(GL.FRAMEBUFFER, GL.COLOR_ATTACHMENT0, GL.TEXTURE_2D, tex, 0)
                if (ns > 0) {
                    msColor = gl.genRenderbuffer()
                    gl.bindRenderbuffer(GL.RENDERBUFFER, msColor)
                    gl.renderbufferStorageMultisample(GL.RENDERBUFFER, ns, GL.RGBA8, w, h)
                    msDepth = depthBuffer(w, h, ns, false)
                    msFbo = gl.genFramebuffer()
                    gl.bindFramebuffer(GL.FRAMEBUFFER, msFbo)
                    gl.framebufferRenderbuffer(GL.FRAMEBUFFER, GL.COLOR_ATTACHMENT0, GL.RENDERBUFFER, msColor)
                    gl.framebufferRenderbuffer(GL.FRAMEBUFFER, GL.DEPTH_ATTACHMENT, GL.RENDERBUFFER, msDepth)
                    if (gl.getError() == 0 && gl.checkFramebufferStatus(GL.FRAMEBUFFER) == GL.FRAMEBUFFER_COMPLETE) { mode = 2; samples = ns }
                    else {
                        while (gl.getError() != 0) { }
                        if (msFbo != 0) { gl.deleteFramebuffer(msFbo); msFbo = 0 }
                        if (msColor != 0) { gl.deleteRenderbuffer(msColor); msColor = 0 }
                        if (msDepth != 0) { gl.deleteRenderbuffer(msDepth); msDepth = 0 }
                    }
                    gl.bindFramebuffer(GL.FRAMEBUFFER, fbo)
                }
                if (mode == 0) {
                    depth = depthBuffer(w, h, 0, false)
                    gl.framebufferRenderbuffer(GL.FRAMEBUFFER, GL.DEPTH_ATTACHMENT, GL.RENDERBUFFER, depth)
                }
            }
            if (gl.checkFramebufferStatus(GL.FRAMEBUFFER) != GL.FRAMEBUFFER_COMPLETE || gl.getError() != 0) {
                gl.bindFramebuffer(GL.FRAMEBUFFER, 0)
                free()
                if (this !== stat) error("3D: render target incomplete")
                // A failed overscan allocation must not disable the entire 3D renderer.
                for (i in 0..7) if (gl.getError() == 0) break
                return false
            }
            gl.bindFramebuffer(GL.FRAMEBUFFER, 0)
            return true
        }

        /** The samples into [tex] (on chip that happens by itself when drawing moves on). */
        fun resolve() {
            if (mode != 2) return
            gl.bindFramebuffer(GL.READ_FRAMEBUFFER, msFbo)
            gl.bindFramebuffer(GL.DRAW_FRAMEBUFFER, fbo)
            gl.blitFramebuffer(0, 0, w, h, 0, 0, w, h, GL.COLOR_BUFFER_BIT, GL.NEAREST)
            gl.invalidateFramebuffer(GL.READ_FRAMEBUFFER, GL.COLOR_ATTACHMENT0)
            drawCalls++
        }
    }

    /** The scene: everything of the frame, before bloom and the final grade. */
    private val scene = Rt()
    /** Frame generation: the static world as drawn on the last real frame, with a margin around it. */
    private val stat = Rt()
    private var failedStaticPixels = Int.MAX_VALUE

    private fun ensureTargets(w: Int, h: Int, want: Int) {
        if (!scene.ensure(w, h, want) && bloomFbo[0] != 0) return
        freeBloom()
        bw = max(1, w / 4); bh = max(1, h / 4)
        for (i in 0 until 4) {
            val q = if (i < 2) 1 else 2
            bloomTex[i] = colorTex(max(1, bw / q), max(1, bh / q))
            bloomFbo[i] = gl.genFramebuffer()
            gl.bindFramebuffer(GL.FRAMEBUFFER, bloomFbo[i])
            gl.framebufferTexture2D(GL.FRAMEBUFFER, GL.COLOR_ATTACHMENT0, GL.TEXTURE_2D, bloomTex[i], 0)
        }
        gl.bindFramebuffer(GL.FRAMEBUFFER, 0)
        frameSource.clear()
    }

    private fun freeShadow() {
        if (shadowFbo != 0) { gl.deleteFramebuffer(shadowFbo); gl.deleteTexture(shadowTex); shadowFbo = 0; shadowSize = 0 }
    }

    private fun ensureShadow(size: Int) {
        if (size == shadowSize && shadowFbo != 0) return
        freeShadow()
        if (size <= 0) return
        shadowTex = gl.genTexture()
        gl.bindTexture(GL.TEXTURE_2D, shadowTex)
        gl.texImage2D(GL.TEXTURE_2D, 0, GL.DEPTH_COMPONENT16, size, size, GL.DEPTH_COMPONENT, GL.UNSIGNED_SHORT, null)
        shadowParams()
        shadowFbo = gl.genFramebuffer()
        gl.bindFramebuffer(GL.FRAMEBUFFER, shadowFbo)
        gl.framebufferTexture2D(GL.FRAMEBUFFER, GL.DEPTH_ATTACHMENT, GL.TEXTURE_2D, shadowTex, 0)
        gl.bindFramebuffer(GL.FRAMEBUFFER, 0)
        shadowSize = size
    }

    // ================================================================ quality
    private fun preset(): Quality3 = when (if (quality == 0) autoLevel else quality) { 1 -> Quality3.LOW; 3 -> Quality3.HIGH; else -> Quality3.MEDIUM }

    /** The frame rate to hold (the screen's refresh rate, or 60 when capped): the resolution follows it. */
    var targetHz = 60f
        set(value) {
            if (abs(value - field) > 1f) { pacing.reset(); frameSource.clear() }
            field = value
        }

    private fun adapt(dt: Float, q: Quality3) {
        if (dt <= 0f) return
        when (pacing.update(dt, targetHz, frameGen, quality, q, scale)) {
            FramePacing3.Change.REDUCE -> when {
                scale > q.minScale + 0.01f -> scale = max(q.minScale, scale - 0.05f)
                quality == 0 && autoLevel > 2 -> autoLevel--
                frameGen == 2 && !halfRate && targetHz > 100f -> { halfRate = true; scale = q.maxScale }
                quality == 0 && autoLevel > 1 -> autoLevel--
            }
            FramePacing3.Change.RESTORE -> if (scale < q.maxScale - 0.01f) scale = min(q.maxScale, scale + 0.05f)
            // Keep the existing resolution across a preset change, then ramp up separately.
            FramePacing3.Change.PROMOTE -> autoLevel++
            FramePacing3.Change.HOLD -> Unit
        }
        val p = preset()
        scale = scale.coerceIn(p.minScale, p.maxScale)
    }

    // ================================================================ frame
    private val shadowVP = FloatArray(16)
    private val shadowFrustum = Frustum3()
    private var shadowTexel = 0f
    /** Tests can render the same scene with all moving casters as a reference. */
    internal var cullDynamicShadows = true
    private val lightView = FloatArray(16); private val lightProj = FloatArray(16)
    private val ident = M4.identity()
    private val mModel = FloatArray(16); private val mNorm = FloatArray(9)
    private val mA = FloatArray(16); private val mB = FloatArray(16); private val mC = FloatArray(16)
    private val tmp4 = FloatArray(4)
    private val boltTmp = FloatArray(64)
    private val mineZ = FloatArray(16)
    private var depthPass = false

    // the lights of this frame
    private val lPos = FloatArray(32); private val lCol = FloatArray(32); private var lN = 0
    private val candX = FloatArray(96); private val candY = FloatArray(96); private val candZ = FloatArray(96)
    private val candR = FloatArray(96); private val candC = IntArray(96); private val candK = FloatArray(96); private val candS = FloatArray(96)
    private var candN = 0

    private val shP = FloatArray(4)

    // ---- frame generation
    /** Frame generation: 0 auto (once the phone cannot hold the screen's rate at full sharpness), 1 on, 2 off. */
    var frameGen = 0
        set(v) {
            if (v == field) return
            pacing.reset()
            frameSource.clear()
            halfRate = false
            field = v
        }
    /** Frame generation runs: the static world is drawn on every other refresh and re-projected on the others. */
    var fgOn = false
        private set
    /** Frames generated so far (tests, overlay). */
    var generated = 0
        private set
    private val frameSource = FrameSource3()
    private val wideVP = frameSource.vp

    /** How much close-up grit ([Lay.DETAIL]) each material takes, indexed by [Lay]: rough stone most, skin and glass hardly any. */
    private val DETAIL_K = floatArrayOf(1f, 0.9f, 0.3f, 0.55f, 0.2f, 0.15f, 0.5f, 0.9f, 1f, 0.1f, 0.3f, 0.8f, 1f, 0f, 0f, 0f)

    /** Towards the sun: low over the valley (the open side, +z), so the walkway and the cliffs catch it. */
    private val sun = floatArrayOf(0.34f, 0.6f, 0.72f).also { val l = sqrt(it[0] * it[0] + it[1] * it[1] + it[2] * it[2]); for (i in 0..2) it[i] /= l }

    /**
     * Draws one frame into the current default framebuffer of size [w] x [h].
     * [local] is the hero this screen follows (-1: both on one screen).
     */
    fun draw(view: View3D, sim: Sim, w: Int, h: Int, time: Float, dt: Float, skins: IntArray, local: Int, noDark: Boolean = false) {
        if (w <= 0 || h <= 0) return
        ensureLevel(sim)
        val wd = world ?: return
        adapt(dt, preset())
        val q = preset()
        drawCalls = 0; triangles = 0
        val cam = view.cam
        cam.aspect = w / h.toFloat()
        cam.compute()
        cam.extractPlanes()
        val st = wd.style
        val dark = sim.dark && !noDark
        val t = view.t(sim)

        gatherLights(view, sim, time, q.lights, dark, local, skins)

        // ---- frame generation: the static world is drawn on every other refresh only; the frames
        // between re-project it (by its geometry, so depth stays exact), heroes and machines are
        // drawn fresh every time
        val tw = max(16, (w * scale).toInt()); val th = max(16, (h * scale).toInt())
        var fg = pacing.enabled(frameGen, targetHz) && tw * th < failedStaticPixels
        // Release obsolete buffers before allocating a larger scene, not after.
        if (stat.fbo != 0 && (!fg || scene.w != tw || scene.h != th || scene.want != q.msaa)) {
            stat.free(); frameSource.clear()
        }
        ensureTargets(tw, th, q.msaa)
        // the static frame has a margin around the screen (a multiple of the 4-pixel dither cell),
        // so a turn of the camera between two real frames stays inside it
        val mx = if (fg) (max(8, tw / 25) + 3) and 3.inv() else 0; val my = if (fg) (max(8, th / 25) + 3) and 3.inv() else 0
        var real = true
        if (fg) {
            if (stat.ensure(tw + 2 * mx, th + 2 * my, q.msaa)) frameSource.clear()
            if (stat.fbo == 0) {
                failedStaticPixels = tw * th
                fg = false
                frameSource.clear()
            } else {
                real = !frameSource.take(sim, cam, q, local, dark, time, targetHz)
                if (!real) generated++
            }
        }
        fgOn = fg

        // ---- shadow map (generated frames keep the last one)
        val shadowsOn = q.shadow > 0 && !dark
        if (!shadowsOn) freeShadow() else if (real) shadowPass(view, sim, q, time, skins)

        val fogC = if (dark) 0x030208 else st.fog
        gl.enable(GL.DEPTH_TEST); gl.depthFunc(GL.LEQUAL); gl.depthMask(true)
        gl.enable(GL.CULL_FACE); gl.cullFace(GL.BACK)
        gl.disable(GL.BLEND)

        gl.useProgram(lit.id)
        gl.uniformMatrix4fv(lit.u("uShadowVP"), if (shadowsOn) shadowVP else ident)
        gl.uniform1f(lit.u("uTime"), time % 1000f)
        gl.uniform1f(lit.u("uScroll"), -((time * 1.5f) % 1f))
        gl.activeTexture(GL.TEXTURE0); gl.bindTexture(GL.TEXTURE_2D_ARRAY, albTex); gl.uniform1i(lit.u("uAlb"), 0)
        gl.activeTexture(GL.TEXTURE0 + 1); gl.bindTexture(GL.TEXTURE_2D_ARRAY, surfTex); gl.uniform1i(lit.u("uSurf"), 1)
        gl.activeTexture(GL.TEXTURE0 + 2); gl.bindTexture(GL.TEXTURE_2D, if (shadowsOn) shadowTex else dummyShadow); gl.uniform1i(lit.u("uShadow"), 2)
        gl.activeTexture(GL.TEXTURE0)
        gl.uniform3f(lit.u("uCam"), cam.ex, cam.ey, cam.ez)
        gl.uniform3f(lit.u("uSunDir"), sun[0], sun[1], sun[2])
        val sunK = if (dark) 0.05f else st.sunK
        gl.uniform3f(lit.u("uSunCol"), r(st.sun) * sunK, g(st.sun) * sunK, b(st.sun) * sunK)
        val amb = if (dark) 0.12f else 1f
        gl.uniform3f(lit.u("uSky"), r(st.sky) * amb, g(st.sky) * amb, b(st.sky) * amb)
        gl.uniform3f(lit.u("uGround"), r(st.ground) * amb, g(st.ground) * amb, b(st.ground) * amb)
        gl.uniform4fv(lit.u("uLPos"), 8, lPos)
        gl.uniform4fv(lit.u("uLCol"), 8, lCol)
        gl.uniform1i(lit.u("uLN"), lN)
        gl.uniform1i(lit.u("uSkipL"), -1)
        val fogD = if (dark) 0.06f else st.fogD
        gl.uniform4f(lit.u("uFog"), r(fogC), g(fogC), b(fogC), fogD)
        // what stands between the camera and the hero dissolves
        val fx: Float; val fy: Float; val fz: Float; val fr: Float
        if (local >= 0) { val a = view.anim[local]; fx = (if (a.rx.isNaN()) sim.px[local] else a.rx) + Phys.PW / 2; fy = -((if (a.ry.isNaN()) sim.py[local] else a.ry) + Phys.PH * 0.5f); fz = heroZ(view, sim, local); fr = 1.25f }
        else { fx = cam.tx; fy = cam.ty; fz = cam.tz; fr = 2.2f }
        fadeX = fx; fadeY = fy; fadeZ = fz; fadeR = fr
        gl.uniform4f(lit.u("uFade"), fx, fy, fz, fr)
        gl.uniform4f(lit.u("uTint"), 1f, 1f, 1f, 0f)
        shP[0] = if (shadowsOn) 1f else 0f; shP[1] = if (shadowSize > 0) 1f / shadowSize else 0f; shP[2] = if (q.pcf > 1) 0.00043f else 0.0009f; shP[3] = q.pcf.toFloat()
        gl.uniform4f(lit.u("uShadowP"), shP[0], shP[1], shP[2], shP[3])
        gl.uniform1f(lit.u("uExposure"), if (dark) 1.25f else 1.05f)
        gl.uniform1f(lit.u("uBump"), q.bump)
        gl.uniform1f(lit.u("uDetail"), q.detail)
        gl.uniform1fv(lit.u("uDetK"), DETAIL_K.size, DETAIL_K)
        // the light baked in Blender: the atlas for the static rock, its probe grid for whatever moves
        val lmOn = lmap != null && !dark
        gl.activeTexture(GL.TEXTURE0 + 3); gl.bindTexture(GL.TEXTURE_2D, if (lmOn) lmTex else 0); gl.uniform1i(lit.u("uLmap"), 3)
        gl.activeTexture(GL.TEXTURE0 + 4); gl.bindTexture(GL.TEXTURE_2D, if (lmOn) probeTex else 0); gl.uniform1i(lit.u("uProbe"), 4)
        gl.activeTexture(GL.TEXTURE0)
        depthPass = false

        if (fg && real) {
            // the static world into its own target, wider than the screen by the margin
            frameSource.prepare(cam, tw, th, mx, my)
            gl.bindFramebuffer(GL.FRAMEBUFFER, stat.drawFbo)
            gl.viewport(0, 0, stat.w, stat.h)
            gl.clearColor(r(fogC), g(fogC), b(fogC), 0f)
            gl.clear(GL.COLOR_BUFFER_BIT or GL.DEPTH_BUFFER_BIT)
            gl.uniformMatrix4fv(lit.u("uVP"), wideVP)
            // Cull against the actual overscan instead of growing every box by four metres.
            cam.extractPlanes(wideVP)
            drawStatic(cam, lmOn, 0.1f)
            drawFar(cam, wideVP)
            drawLiquids(wideVP, cam, time, st, sunK, amb, fogC, fogD, dark, 0f)
            cam.extractPlanes()
            gl.useProgram(lit.id)
            gl.invalidateFramebuffer(GL.FRAMEBUFFER, GL.DEPTH_ATTACHMENT)
            stat.resolve()
            frameSource.save(sim, cam, q, local, dark, time)
        }

        // ---- the scene
        gl.bindFramebuffer(GL.FRAMEBUFFER, scene.drawFbo)
        gl.viewport(0, 0, tw, th)
        gl.clearColor(r(fogC), g(fogC), b(fogC), 0f)
        gl.clear(GL.COLOR_BUFFER_BIT or GL.DEPTH_BUFFER_BIT)
        if (fg) {
            drawRepro(cam, time, if (real) mx else -1, my)
            gl.useProgram(lit.id)
        }
        gl.uniformMatrix4fv(lit.u("uVP"), cam.vp)
        if (!fg) drawStatic(cam, lmOn, 0f)
        litMode(false, lmOn)
        drawObjects(view, sim, time, t)
        // the heroes themselves never dissolve (only if the camera ends up inside one)
        gl.uniform4f(lit.u("uFade"), 0f, 0f, 0f, -1f)
        drawHeroes(view, sim, time, skins)
        gl.uniform4f(lit.u("uFade"), fx, fy, fz, fr)
        if (!fg) {
            // the view: valley, ridge, mountains — far away, lit by the sun and the sky only
            drawFar(cam)
            drawLiquids(cam.vp, cam, time, st, sunK, amb, fogC, fogD, dark, 0f)
        }

        // the backdrop beyond the cavern, only where nothing was drawn
        gl.useProgram(skyP.id)
        gl.uniform3f(skyP.u("uR"), cam.view[0], cam.view[4], cam.view[8])
        gl.uniform3f(skyP.u("uU"), cam.view[1], cam.view[5], cam.view[9])
        gl.uniform3f(skyP.u("uF"), -cam.view[2], -cam.view[6], -cam.view[10])
        val tanY = kotlin.math.tan(Cam3.FOV / 2f)
        gl.uniform2f(skyP.u("uTan"), tanY * cam.aspect, tanY)
        gl.uniform3f(skyP.u("uHor"), r(fogC), g(fogC), b(fogC))
        val skyTop = if (dark) 0x000000 else st.skyTop; val skyLow = if (dark) 0x020104 else st.skyLow
        gl.uniform3f(skyP.u("uTop"), r(skyTop), g(skyTop), b(skyTop))
        gl.uniform3f(skyP.u("uLow"), r(skyLow), g(skyLow), b(skyLow))
        gl.uniform3f(skyP.u("uAcc"), r(st.accent), g(st.accent), b(st.accent))
        gl.uniform1f(skyP.u("uTime"), time % 1000f)
        gl.uniform1f(skyP.u("uKind"), if (dark) 4f else st.skyKind.toFloat())
        gl.uniform3f(skyP.u("uSunDir"), sun[0], sun[1], sun[2])
        gl.uniform3f(skyP.u("uSunCol"), r(st.sun), g(st.sun), b(st.sun))
        gl.depthMask(false); gl.disable(GL.CULL_FACE)
        gl.bindVertexArray(postVao)
        gl.drawArrays(GL.TRIANGLES, 0, 3)
        gl.bindVertexArray(0)
        gl.depthMask(true); gl.enable(GL.CULL_FACE)
        drawCalls++

        // glows, sparks, smoke
        glows.begin(cam)
        blobShadows(view, sim, shadowsOn)
        view.particles.emit(glows, false)
        val alphaEnd = glows.count
        addGlows(view, sim, time, t, q, dark, local, view.particles.ambientTick(dt))
        view.particles.emit(glows, true)
        glows.upload()
        gl.useProgram(glowP.id)
        gl.uniformMatrix4fv(glowP.u("uVP"), cam.vp)
        gl.uniform3f(glowP.u("uCam"), cam.ex, cam.ey, cam.ez)
        gl.uniform1f(glowP.u("uFogD"), fogD * 0.6f)
        gl.depthMask(false); gl.disable(GL.CULL_FACE); gl.enable(GL.BLEND)
        gl.blendFuncSeparate(GL.ONE, GL.ONE_MINUS_SRC_ALPHA, GL.ZERO, GL.ONE)
        glows.draw(0, alphaEnd)
        gl.blendFuncSeparate(GL.ONE, GL.ONE, GL.ONE, GL.ONE)
        glows.draw(alphaEnd, glows.count)
        drawCalls += 2
        gl.depthMask(true); gl.disable(GL.BLEND)
        gl.invalidateFramebuffer(GL.FRAMEBUFFER, GL.DEPTH_ATTACHMENT)
        scene.resolve()

        // ---- bloom and the final image
        gl.disable(GL.DEPTH_TEST)
        gl.bindVertexArray(postVao)
        gl.useProgram(downP.id)
        gl.uniform1i(downP.u("uTex"), 0)
        pass(bloomFbo[0], bw, bh) { gl.bindTexture(GL.TEXTURE_2D, scene.tex); gl.uniform2f(downP.u("uTexel"), 1f / tw, 1f / th) }
        blur(0, 1, bw, bh)
        gl.useProgram(downP.id)
        val bw2 = max(1, bw / 2); val bh2 = max(1, bh / 2)
        pass(bloomFbo[2], bw2, bh2) { gl.bindTexture(GL.TEXTURE_2D, bloomTex[0]); gl.uniform2f(downP.u("uTexel"), 1f / bw, 1f / bh) }
        blur(2, 3, bw2, bh2)

        gl.bindFramebuffer(GL.FRAMEBUFFER, 0)
        gl.viewport(0, 0, w, h)
        gl.useProgram(compP.id)
        gl.activeTexture(GL.TEXTURE0); gl.bindTexture(GL.TEXTURE_2D, scene.tex); gl.uniform1i(compP.u("uScene"), 0)
        gl.activeTexture(GL.TEXTURE0 + 1); gl.bindTexture(GL.TEXTURE_2D, bloomTex[0]); gl.uniform1i(compP.u("uBloom"), 1)
        gl.activeTexture(GL.TEXTURE0 + 2); gl.bindTexture(GL.TEXTURE_2D, bloomTex[2]); gl.uniform1i(compP.u("uBloom2"), 2)
        gl.activeTexture(GL.TEXTURE0)
        gl.uniform1f(compP.u("uBloomK"), if (dark) 1.15f else 0.95f)
        val gs = max(r(st.sky), max(g(st.sky), b(st.sky))).coerceAtLeast(0.01f)
        gl.uniform3f(compP.u("uGrade"), r(st.sky) / gs, g(st.sky) / gs, b(st.sky) / gs)
        gl.uniform1f(compP.u("uTime"), time % 100f)
        gl.uniform1f(compP.u("uVignette"), if (dark) 1.3f else 0.6f)
        gl.uniform4f(compP.u("uFlash"), 1f, 1f, 1f, 0f)
        // contrast-adaptive sharpening: crisp texture detail, stronger when the scene was rendered smaller
        gl.uniform2f(compP.u("uSrc"), 1f / tw, 1f / th)
        gl.uniform1f(compP.u("uSharp"), (0.45f + (1f - tw / w.toFloat()) * 2.5f).coerceIn(0.45f, 1f))
        gl.drawArrays(GL.TRIANGLES, 0, 3)
        drawCalls += 7
        gl.bindVertexArray(0)
    }

    private inline fun pass(fbo: Int, w: Int, h: Int, setup: () -> Unit) {
        gl.bindFramebuffer(GL.FRAMEBUFFER, fbo)
        gl.viewport(0, 0, w, h)
        gl.activeTexture(GL.TEXTURE0)
        setup()
        gl.drawArrays(GL.TRIANGLES, 0, 3)
    }

    private fun blur(a: Int, b: Int, w: Int, h: Int) {
        gl.useProgram(blurP.id)
        gl.uniform1i(blurP.u("uTex"), 0)
        pass(bloomFbo[b], w, h) { gl.bindTexture(GL.TEXTURE_2D, bloomTex[a]); gl.uniform2f(blurP.u("uDir"), 1f / w, 0f) }
        pass(bloomFbo[a], w, h) { gl.bindTexture(GL.TEXTURE_2D, bloomTex[b]); gl.uniform2f(blurP.u("uDir"), 0f, 1f / h) }
    }

    /** The level's static geometry, lit (by its light atlas where it has one). [grow]: culling margin. */
    private fun drawStatic(cam: Cam3, lmOn: Boolean, grow: Float) {
        setModel(ident)
        litMode(lmOn, false)
        for (i in chunks.indices) {
            val m = chunks[i] ?: continue
            if (!cam.visible(m.minX - grow, m.minY - grow, m.minZ - grow, m.maxX + grow, m.maxY + grow, m.maxZ + grow)) continue
            m.draw(gl); drawCalls++; triangles += m.count / 3
        }
        litMode(false, lmOn)
        extraMesh?.let { if (cam.visible(it.minX - grow, it.minY - grow, it.minZ - grow, it.maxX + grow, it.maxY + grow, it.maxZ + grow)) { it.draw(gl); drawCalls++; triangles += it.count / 3 } }
        for (m in decos) {
            if (m == null || !cam.visible(m.minX - grow, m.minY - grow, m.minZ - grow, m.maxX + grow, m.maxY + grow, m.maxZ + grow)) continue
            m.draw(gl); drawCalls++; triangles += m.count / 3
        }
        // the small things, near the camera only (dissolving on the way out)
        gl.uniform2f(lit.u("uFar"), FINE_NEAR, FINE_FAR)
        for (i in fines.indices) {
            val m = fines[i]
            fineOn[i] = m != null && near(cam, m, FINE_FAR) && cam.visible(m.minX - grow, m.minY - grow, m.minZ - grow, m.maxX + grow, m.maxY + grow, m.maxZ + grow)
            if (!fineOn[i]) continue
            m!!.draw(gl); drawCalls++; triangles += m.count / 3
        }
        gl.uniform2f(lit.u("uFar"), 0f, 0f)
    }

    /** Is the box of [m] within [d] of the camera? */
    private fun near(cam: Cam3, m: Mesh3, d: Float): Boolean {
        val dx = max(0f, max(m.minX - cam.ex, cam.ex - m.maxX))
        val dy = max(0f, max(m.minY - cam.ey, cam.ey - m.maxY))
        val dz = max(0f, max(m.minZ - cam.ez, cam.ez - m.maxZ))
        return dx * dx + dy * dy + dz * dz < d * d
    }

    /** Valley, ridge, mountains: far away, lit by the sun and the sky only. */
    private fun drawFar(cam: Cam3, vp: FloatArray = cam.vp, reproject: Boolean = false) {
        val mesh = farMesh ?: return
        val ranges = if (cullFar) farRanges else null
        val count = if (ranges != null) ranges.select(cam, vp) else mesh.count
        if (count == 0) return
        if (!reproject) {
            litMode(false, false)
            gl.uniform1i(lit.u("uLN"), 0)
            gl.uniform4f(lit.u("uShadowP"), 0f, 0f, 0.0009f, 1f)
            gl.uniform4f(lit.u("uFade"), 0f, 0f, 0f, 0f)
            setModel(ident); noTint()
        }
        if (ranges == null) mesh.draw(gl) else {
            gl.bindVertexArray(mesh.vao)
            gl.drawElements(GL.TRIANGLES, count, GL.UNSIGNED_INT, ranges.offsetBytes)
        }
        drawCalls++; triangles += count / 3
        if (reproject) return
        gl.uniform1i(lit.u("uLN"), lN)
        gl.uniform4f(lit.u("uShadowP"), shP[0], shP[1], shP[2], shP[3])
        gl.uniform4f(lit.u("uFade"), fadeX, fadeY, fadeZ, fadeR)
    }

    /** The pools. */
    private fun drawLiquids(vp: FloatArray, cam: Cam3, time: Float, st: Style3, sunK: Float, amb: Float, fogC: Int, fogD: Float, dark: Boolean, grow: Float) {
        val lq = liquid ?: return
        if (!cam.visible(lq.minX - grow, lq.minY - 0.3f - grow, lq.minZ - grow, lq.maxX + grow, lq.maxY + 0.3f + grow, lq.maxZ + grow)) return
        gl.useProgram(liqP.id)
        gl.uniformMatrix4fv(liqP.u("uVP"), vp)
        // The lit pass has already bound the shadow map and the level's probe grid.
        gl.uniformMatrix4fv(liqP.u("uShadowVP"), if (shP[0] > 0f) shadowVP else ident)
        gl.uniform1i(liqP.u("uShadow"), 2)
        gl.uniform1f(liqP.u("uShadows"), shP[0])
        gl.uniform1i(liqP.u("uProbe"), 4)
        val lm = lmap
        if (lm != null && !dark) gl.uniform4f(liqP.u("uPrb"), lm.px0, lm.py0, 1f / lm.pw, 1f / lm.ph)
        else gl.uniform4f(liqP.u("uPrb"), 0f, 0f, -1f, 0f)
        gl.uniform4f(liqP.u("uCliff"), r(st.backCol), g(st.backCol), b(st.backCol), st.backLayer.toFloat())
        gl.uniform1f(liqP.u("uDetail"), preset().detail)
        gl.uniform1f(liqP.u("uTime"), time % 1000f)
        gl.uniform3f(liqP.u("uCam"), cam.ex, cam.ey, cam.ez)
        gl.uniform3f(liqP.u("uSunDir"), sun[0], sun[1], sun[2])
        gl.uniform3f(liqP.u("uSunCol"), r(st.sun) * sunK, g(st.sun) * sunK, b(st.sun) * sunK)
        gl.activeTexture(GL.TEXTURE0); gl.bindTexture(GL.TEXTURE_2D_ARRAY, albTex); gl.uniform1i(liqP.u("uAlb"), 0)
        gl.activeTexture(GL.TEXTURE0 + 1); gl.bindTexture(GL.TEXTURE_2D_ARRAY, surfTex); gl.uniform1i(liqP.u("uSurf"), 1)
        gl.activeTexture(GL.TEXTURE0)
        gl.uniform3f(liqP.u("uSky"), r(st.sky) * amb, g(st.sky) * amb, b(st.sky) * amb)
        gl.uniform3f(liqP.u("uGround"), r(st.ground) * amb, g(st.ground) * amb, b(st.ground) * amb)
        gl.uniform4f(liqP.u("uFog"), r(fogC), g(fogC), b(fogC), fogD)
        gl.uniform4fv(liqP.u("uLPos"), 8, lPos)
        for (i in 0 until lN) lCol[i * 4 + 3] = 1f
        gl.uniform4fv(liqP.u("uLCol"), 8, lCol)
        gl.uniform1i(liqP.u("uLN"), lN)
        gl.uniform1f(liqP.u("uExposure"), if (dark) 1.25f else 1.05f)
        gl.disable(GL.CULL_FACE)
        lq.draw(gl); drawCalls++; triangles += lq.count / 3
        gl.enable(GL.CULL_FACE)
    }

    /**
     * A generated frame's static world: its geometry again, now with a trivial shader that takes
     * each point's colour from where the point was on the last real frame. Depth is exact, so
     * heroes and machines drawn after it sit in the world as on a real frame.
     */
    private fun drawRepro(cam: Cam3, time: Float, sourceX: Int, sourceY: Int) {
        gl.useProgram(reproP.id)
        gl.uniform2f(reproP.u("uExactOffset"), sourceX.toFloat(), sourceY.toFloat())
        gl.uniformMatrix4fv(reproP.u("uVP"), cam.vp)
        gl.uniformMatrix4fv(reproP.u("uVP0"), frameSource.vp)
        gl.uniform1f(reproP.u("uTime"), time % 1000f)
        gl.uniform1f(reproP.u("uTime0"), frameSource.shaderTime)
        gl.uniform3f(reproP.u("uCam"), cam.ex, cam.ey, cam.ez)
        gl.uniform4f(reproP.u("uFade"), fadeX, fadeY, fadeZ, fadeR)
        gl.uniform1f(reproP.u("uLiq"), 0f)
        gl.uniform2f(reproP.u("uSize"), stat.w.toFloat(), stat.h.toFloat())
        gl.activeTexture(GL.TEXTURE0 + 5); gl.bindTexture(GL.TEXTURE_2D, stat.tex); gl.uniform1i(reproP.u("uStatic"), 5)
        gl.activeTexture(GL.TEXTURE0)
        for (i in chunks.indices) {
            val m = chunks[i] ?: continue
            if (!cam.visible(m.minX, m.minY, m.minZ, m.maxX, m.maxY, m.maxZ)) continue
            m.draw(gl); drawCalls++; triangles += m.count / 3
        }
        extraMesh?.let { if (cam.visible(it.minX, it.minY, it.minZ, it.maxX, it.maxY, it.maxZ)) { it.draw(gl); drawCalls++ } }
        for (m in decos) {
            if (m == null || !cam.visible(m.minX, m.minY, m.minZ, m.maxX, m.maxY, m.maxZ)) continue
            m.draw(gl); drawCalls++; triangles += m.count / 3
        }
        gl.uniform2f(reproP.u("uFar"), FINE_NEAR, FINE_FAR)
        for (i in fines.indices) {
            val m = fines[i] ?: continue
            if (!fineOn[i] || !cam.visible(m.minX, m.minY, m.minZ, m.maxX, m.maxY, m.maxZ)) continue
            m.draw(gl); drawCalls++; triangles += m.count / 3
        }
        gl.uniform2f(reproP.u("uFar"), 0f, 0f)
        gl.uniform4f(reproP.u("uFade"), 0f, 0f, 0f, 0f)
        drawFar(cam, reproject = true)
        liquid?.let {
            if (!cam.visible(it.minX, it.minY - 0.3f, it.minZ, it.maxX, it.maxY + 0.3f, it.maxZ)) return@let
            gl.uniform1f(reproP.u("uLiq"), 1f)
            gl.disable(GL.CULL_FACE)
            it.draw(gl); drawCalls++
            gl.enable(GL.CULL_FACE)
        }
    }

    // ================================================================ shadow map
    internal companion object {
        /** Snap the world origin in shadow-map pixels after applying each axis's own scale. */
        fun shadowProjection(view: FloatArray, proj: FloatArray, vp: FloatArray, size: Int): Float {
            val hx = 16f; val hy = 12f
            M4.ortho(proj, -hx, hx, -hy, hy, 5f, 58f)
            M4.mul(vp, proj, view)
            val half = size * 0.5f
            vp[12] = floor(vp[12] * half + 0.5f) / half
            vp[13] = floor(vp[13] * half + 0.5f) / half
            // Caster bounds need the larger world-space texel as padding on all axes.
            return max(hx, hy) / half
        }
    }

    private fun shadowPass(view: View3D, sim: Sim, q: Quality3, time: Float, skins: IntArray) {
        ensureShadow(q.shadow)
        val cam = view.cam
        val cx = cam.tx + cam.fwdX * 6f; val cy = cam.ty + 1f; val cz = (cam.tz + cam.fwdZ * 6f).coerceIn(-Z3.H, Z3.H)
        M4.lookAt(lightView, cx + sun[0] * 30f, cy + sun[1] * 30f, cz + sun[2] * 30f, cx, cy, cz, 0f, 1f, 0f)
        val texel = shadowProjection(lightView, lightProj, shadowVP, q.shadow)
        gl.bindFramebuffer(GL.FRAMEBUFFER, shadowFbo)
        gl.viewport(0, 0, q.shadow, q.shadow)
        gl.depthMask(true)
        gl.clear(GL.DEPTH_BUFFER_BIT)
        gl.colorMask(false, false, false, false)
        gl.enable(GL.DEPTH_TEST); gl.depthFunc(GL.LEQUAL)
        gl.disable(GL.CULL_FACE)
        gl.enable(GL.POLYGON_OFFSET_FILL); gl.polygonOffset(1.6f, 3f)
        gl.useProgram(depthP.id)
        gl.uniformMatrix4fv(depthP.u("uVP"), shadowVP)
        depthPass = true
        setModel(ident)
        // A caster outside the camera view can still shadow a visible surface.
        // Cull against the light instead, with a texel of padding for edge precision.
        shadowFrustum.set(shadowVP)
        shadowTexel = texel
        fun drawCasters(meshes: Array<Mesh3?>, fine: Boolean) {
            for (m in meshes) {
                if (m == null || (fine && !near(cam, m, FINE_NEAR))) continue
                if (m.maxX < cx - 24f || m.minX > cx + 24f || m.maxY < cy - 24f || m.minY > cy + 24f) continue
                if (!shadowFrustum.visible(m.minX - texel, m.minY - texel, m.minZ - texel,
                        m.maxX + texel, m.maxY + texel, m.maxZ + texel)) continue
                m.draw(gl); drawCalls++
            }
        }
        drawCasters(chunks, false)
        drawCasters(decos, false)
        drawCasters(fines, true)
        drawObjects(view, sim, time, view.t(sim), shadowOnly = true)
        drawHeroes(view, sim, time, skins)
        depthPass = false
        gl.disable(GL.POLYGON_OFFSET_FILL)
        gl.colorMask(true, true, true, true)
    }

    // ================================================================ lights
    private fun cand(x: Float, y: Float, z: Float, col: Int, k: Float, r: Float, prio: Float = 1f, lamp: Boolean = false) {
        if (candN >= candX.size || k <= 0.01f) return
        candX[candN] = x; candY[candN] = y; candZ[candN] = z; candC[candN] = col; candK[candN] = k; candR[candN] = r; candS[candN] = prio
        candL[candN] = lamp; candN++
    }
    private val candL = BooleanArray(96)
    /** Which of this frame's lights are the level's own lamps (baked into the light atlas). */
    private val lampSel = BooleanArray(8)
    private val usedL = BooleanArray(96)
    /** Which candidate / which of this frame's lights is each hero's own glow (-1: none). */
    private val heroCand = IntArray(2); private val heroLight = intArrayOf(-1, -1)

    private fun gatherLights(view: View3D, sim: Sim, time: Float, max: Int, dark: Boolean, local: Int, skins: IntArray) {
        candN = 0
        val cam = view.cam
        val wd = world!!
        val lv = sim.level
        // what matters is what lies ahead of the camera
        val fx = cam.tx + cam.fwdX * 3.5f; val fy = cam.ty; val fz = cam.tz + cam.fwdZ * 3.5f
        // the heroes glow
        for (p in 0..1) {
            heroCand[p] = -1
            if (sim.phase == Sim.DEAD && sim.deadWho == p) continue
            val a = view.anim[p]
            val x = (if (a.rx.isNaN()) sim.px[p] else a.rx) + Phys.PW / 2; val y = -((if (a.ry.isNaN()) sim.py[p] else a.ry) + Phys.PH * 0.55f)
            val z = if (a.rx.isNaN()) sim.pz[p] else a.rz
            val ch = models.chars[p][skins[p].coerceIn(0, Skins.COUNT - 1)]
            val own = local < 0 || p == local
            val before = candN
            if (dark) cand(x, y + 0.4f, z + 0.3f, if (p == ION) 0xBFEFFF else 0xE8FFC0, if (own) 2.6f else 1.6f, if (own) 7f else 4.5f, 4f)
            else cand(x, y + 0.3f, z + 0.3f, ch.glow, 0.8f * ch.glowK, 3.2f, 3f)
            if (candN > before) heroCand[p] = before
        }
        // exits
        for (e in lv.exits) cand(e.x + 0.5f, -(e.y + 1.1f), 0f, if (e.element == ION) 0x3FD8FF else 0x9BEA4C, 1.8f, 5f, 2f)
        // event flashes
        for (f in view.flashes) { val k = f[4] / f[5]; cand(f[0], -f[1], f[6], f[3].toRawBits(), 3.5f * k, f[2], 6f) }
        // machines that burn or shine
        val t = view.t(sim)
        for (o in lv.firebars) { val a0 = sim.spinAngle(o, t); for (arm in 0 until min(o.need, 2)) { val a = a0 + arm * 6.2831855f / o.need; val rr = o.range * 0.6f; cand(o.x + cos(a) * rr, -(o.y + sin(a) * rr), 0f, 0xFF7A20, 2.4f, 5f, 2f) } }
        lv.lasers.forEachIndexed { i, o -> val len = sim.laserLen[i]; if (len > 0f) { val ddx = when (o.dir) { 0 -> 1f; 2 -> -1f; else -> 0f }; val ddy = when (o.dir) { 1 -> 1f; 3 -> -1f; else -> 0f }; val m = 0.5f + len / 2; cand(o.x + 0.5f + ddx * m, -(o.y + 0.5f + ddy * m), 0f, 0xFF3B5C, 1.4f, 3.5f + len * 0.3f) } }
        for (i in lv.rockets.indices) if (sim.rkLife[i] > 0) cand(sim.rkX[i], -sim.rkY[i], sim.rkZ[i], 0xFFA050, 2f, 4.5f, 2f)
        for (i in lv.mines.indices) if (sim.mineT[i] > 0) cand(lv.mines[i].x + 0.5f, -(lv.mines[i].y + 0.7f), 0f, 0xFF3030, 1.4f, 3.5f)
        lv.gems.forEachIndexed { i, o -> if ((sim.gems shr i) and 1L == 0L) cand(o.x + 0.5f, -(o.y + 0.5f), Band.gemZ(o.x, o.y), if (o.element == ION) 0x3FA8FF else 0x2FD26A, 0.9f, 2.4f, 0.8f) }
        // the level's own lamps
        for ((i, l) in wd.lights.withIndex()) {
            if (abs(l.x - fx) > 26f || abs(l.y - fy) > 18f) continue
            var k = l.k
            if (l.flicker == 1) k *= 0.82f + 0.12f * sin(time * 13f + i * 1.7f) + 0.06f * sin(time * 31f + i)
            else if (l.flicker == 2) k *= 0.85f + 0.15f * sin(time * 1.8f + i * 2.1f)
            if (dark) k *= 0.35f
            cand(l.x, l.y, l.z, l.col, k, l.r, 1f, lamp = true)
        }
        // keep the strongest near the focus; lights behind the camera count for little
        for (i in 0 until candN) {
            val dx = candX[i] - fx; val dy = candY[i] - fy; val dz = candZ[i] - fz
            var s0 = candS[i] * candK[i] * candR[i] / (4f + dx * dx + dy * dy + dz * dz)
            val ahead = (candX[i] - cam.ex) * cam.fwdX + (candZ[i] - cam.ez) * cam.fwdZ
            if (ahead < -candR[i]) s0 *= 0.15f
            candS[i] = s0
        }
        lN = 0
        heroLight[0] = -1; heroLight[1] = -1
        java.util.Arrays.fill(usedL, false)
        while (lN < max && lN < 8) {
            var best = -1; var bs = 0f
            for (i in 0 until candN) if (!usedL[i] && candS[i] > bs) { bs = candS[i]; best = i }
            if (best < 0) break
            usedL[best] = true
            for (p in 0..1) if (best == heroCand[p]) heroLight[p] = lN
            lampSel[lN] = candL[best]
            lPos[lN * 4] = candX[best]; lPos[lN * 4 + 1] = candY[best]; lPos[lN * 4 + 2] = candZ[best]; lPos[lN * 4 + 3] = candR[best]
            val c = candC[best]; val k = candK[best]
            lCol[lN * 4] = r(c) * k; lCol[lN * 4 + 1] = g(c) * k; lCol[lN * 4 + 2] = b(c) * k; lCol[lN * 4 + 3] = 1f
            lN++
        }
    }

    // ================================================================ drawing helpers
    /**
     * [baked]: the static rock, lit by its light atlas (the level's lamps are in the bake: they add
     * only their highlights); otherwise lit live, shaded by the probe grid when [probe] is set.
     */
    private fun litMode(baked: Boolean, probe: Boolean) {
        gl.uniform1f(lit.u("uLM"), if (baked) 1f else 0f)
        val lm = lmap
        if ((probe || baked) && lm != null) gl.uniform4f(lit.u("uPrb"), lm.px0, lm.py0, 1f / lm.pw, 1f / lm.ph)
        else gl.uniform4f(lit.u("uPrb"), 0f, 0f, -1f, 0f)
        for (i in 0 until lN) lCol[i * 4 + 3] = if (baked && lampSel[i]) 0f else 1f
        gl.uniform4fv(lit.u("uLCol"), 8, lCol)
    }

    private fun setModel(m: FloatArray) {
        if (depthPass) { gl.uniformMatrix4fv(depthP.u("uModel"), m); return }
        gl.uniformMatrix4fv(lit.u("uModel"), m)
        M4.normal(mNorm, m)
        gl.uniformMatrix3fv(lit.u("uNormal"), mNorm)
    }

    private var fadeX = 0f; private var fadeY = 0f; private var fadeZ = 0f; private var fadeR = 0f
    /**
     * [on]: what is drawn next never dissolves in front of the hero (hazards, pickups: you must see
     * them), only right at the camera; off: back to dissolving what stands in the way.
     */
    private fun solid(on: Boolean) {
        if (depthPass) return
        if (on) gl.uniform4f(lit.u("uFade"), 0f, 0f, 0f, -1f) else gl.uniform4f(lit.u("uFade"), fadeX, fadeY, fadeZ, fadeR)
    }

    private fun tint(rr: Float, gg: Float, bb: Float, add: Float = 0f) { if (!depthPass) gl.uniform4f(lit.u("uTint"), rr, gg, bb, add) }
    private fun tint(c: Int, add: Float = 0f) = tint(r(c), g(c), b(c), add)
    private fun noTint() = tint(1f, 1f, 1f, 0f)

    private fun mesh(m: Mesh3, model: FloatArray) {
        // DEPTH_VS uses only the final model matrix, with no vertex displacement.
        if (depthPass && cullDynamicShadows && !shadowFrustum.visibleCaster(m, model, shadowTexel)) return
        setModel(model)
        m.draw(gl); drawCalls++; triangles += m.count / 3
    }

    private fun at(m: Mesh3, x: Float, y: Float, z: Float, ry: Float = 0f, rx: Float = 0f, rz: Float = 0f, sx: Float = 1f, sy: Float = 1f, sz: Float = 1f) {
        M4.trs(mModel, x, y, z, ry, rx, rz, sx, sy, sz)
        mesh(m, mModel)
    }

    /** Is something spanning the band around (x, y) with radius [r] in view? */
    private fun vis(x: Float, y: Float, r: Float): Boolean = depthPass || run {
        val cam = worldCam ?: return@run true
        cam.visible(x - r, y - r, -Z3.H - 0.3f, x + r, y + r, Z3.H + 0.3f)
    }
    /** Is a small thing at (x, y, z) in view? */
    private fun visAt(x: Float, y: Float, z: Float, r: Float): Boolean = depthPass || run {
        val cam = worldCam ?: return@run true
        cam.visible(x - r, y - r, z - r, x + r, y + r, z + r)
    }
    private var worldCam: Cam3? = null

    private fun chColor(ch: Int): Int = if (ch < 0) 0xFFFFFF else Pal.CHANNEL[ch % Pal.CHANNEL.size] and 0xFFFFFF

    private fun heroZ(view: View3D, sim: Sim, p: Int): Float { val a = view.anim[p]; return if (a.rx.isNaN()) sim.pz[p] else a.rz }

    private fun lerpAng(a: Float, b: Float, k: Float): Float {
        var d = b - a
        while (d > PI.toFloat()) d -= 2f * PI.toFloat()
        while (d < -PI.toFloat()) d += 2f * PI.toFloat()
        return a + d * k
    }

    // ================================================================ machines and things
    /** Tests only: puts extra models in the scene (mesh, position, turn about y, scale). */
    internal var showcase: (((Mesh3, Float, Float, Float, Float, Float) -> Unit) -> Unit)? = null

    private fun drawObjects(view: View3D, sim: Sim, time: Float, t: Float, shadowOnly: Boolean = false) {
        val lv = sim.level
        val lm = lvModels ?: return
        val md = models
        worldCam = view.cam
        showcase?.invoke { m, x, y, z, ry, s -> at(m, x, y, z, ry = ry, sx = s, sy = s, sz = s) }
        // doors slide into the rock
        lv.doors.forEachIndexed { i, d ->
            if (!sim.doorRect(i, tmp4)) return@forEachIndexed
            val k = 1f - view.lerpSnap(sim.prevDoorOpen[i], sim.doorOpen[i])
            val vertical = d.w <= d.h
            val ox = if (vertical) 0f else d.w * (1f - k)
            val oy = if (vertical) d.h * (1f - k) else 0f
            if (!vis(d.x + d.w / 2, -(d.y + d.h / 2), max(d.w, d.h))) return@forEachIndexed
            at(lm.doors[i], d.x + ox, -d.y + oy, 0f)
        }
        // moving platforms
        lv.platforms.forEachIndexed { i, p ->
            val tt = view.lerpSnap(sim.prevPlatT[i], sim.platT[i])
            val x = p.x + p.dx * tt; val y = p.y + p.dy * tt
            if (!vis(x + p.w / 2, -y, p.w)) return@forEachIndexed
            at(lm.platforms[i], x, -y, 0f)
        }
        // crates: a strapped row across the band
        lv.boxes.forEachIndexed { i, bx ->
            val x = view.lerpSnap(sim.prevBx[i], sim.bx[i]); val y = view.lerpSnap(sim.prevBy[i], sim.by[i])
            if (!vis(x + bx.w / 2, -(y + bx.h / 2), 1f)) return@forEachIndexed
            at(if (bx.heavy) md.heavy else md.crate, x + bx.w / 2, -(y + bx.h / 2), 0f, sx = bx.w / 0.96f, sy = bx.h / 0.96f, sz = 1f)
        }
        // shelves of stalactites
        lv.fallers.forEachIndexed { i, f ->
            val stt = sim.fallState[i]
            val shake = if (stt > 0) sin(time * 90f) * 0.03f else 0f
            val grow = if (stt < -1) ((stt + 242) / 240f).coerceIn(0f, 1f).let { if (it > 0.75f) (it - 0.75f) / 0.25f else 0f } else 1f
            if (grow <= 0f) return@forEachIndexed
            val y0 = if (stt == -1) view.lerpSnap(sim.prevFallY[i], sim.fallY[i]) else f.y
            if (!vis(f.x + 0.5f, -y0 - 0.5f, 1f)) return@forEachIndexed
            at(md.faller, f.x + shake, -y0, 0f, sx = 1f, sy = grow, sz = 1f)
        }
        // crumbling blocks
        for (k in lv.crumbles.indices) {
            val ct = sim.crumbleT[k]
            if (ct < 0) continue
            val cell = lv.crumbles[k]; val cx = cell % lv.cols; val cy = cell / lv.cols
            if (!vis(cx + 0.5f, -(cy + 0.5f), 0.8f)) continue
            val sh = if (ct > 0) (hash(cx, cy, sim.tick) - 0.5f) * 0.08f else 0f
            at(md.crumble, cx + 0.5f + sh, -(cy + 0.5f), 0f)
        }
        // locked blocks
        for (cell in lockCells) {
            if ((sim.locksOpen shr lv.lockGroup[cell]) and 1L != 0L) continue
            val cx = cell % lv.cols; val cy = cell / lv.cols
            if (!vis(cx + 0.5f, -(cy + 0.5f), 0.8f)) continue
            at(md.lock, cx + 0.5f, -(cy + 0.5f), 0f)
        }
        // hazards that move: all of them span the band (and they never fade out of sight)
        solid(true)
        lv.saws.forEachIndexed { i, _ ->
            val sx = sim.sawX(i, t); val sy = sim.sawY(i, t)
            if (vis(sx, -sy, 0.6f)) at(md.saw, sx, -sy, 0f, rz = -time * 22f)
        }
        lv.pendulums.forEachIndexed { i, o ->
            val a = sim.pendAngle(i, t)
            val bx = sim.pendX(i, t); val by = sim.pendY(i, t)
            if (!vis((o.x + bx) / 2, -(o.y + by) / 2, o.range)) return@forEachIndexed
            at(md.rod, o.x, -o.y, 0f, rz = a, sy = o.range)
            at(md.mace, bx, -by, 0f, rz = a + time * 0.3f)
        }
        lv.sawArms.forEach { o ->
            if (!vis(o.x, -o.y, o.range + 0.6f)) return@forEach
            val a0 = sim.spinAngle(o, t)
            for (arm in 0 until o.need) {
                val a = a0 + arm * 6.2831855f / o.need
                at(md.arm, o.x, -o.y, 0f, rz = -a, sx = o.range)
                at(md.saw, o.x + cos(a) * o.range, -(o.y + sin(a) * o.range), 0f, rz = -time * 20f - arm, sx = 1.2f, sy = 1.2f, sz = 1f)
            }
        }
        // aimed guns ride their rails across the band; the head is kept upright whichever way it aims
        lv.sentries.forEachIndexed { i, o ->
            val z = view.lerpSnap(sim.prevSentZ[i], sim.sentZ[i])
            if (!visAt(o.x + 0.5f, -(o.y + 0.5f), z, 1f)) return@forEachIndexed
            val kick = if (sim.sentT[i] < 8) (1f - sim.sentT[i] / 8f) * 0.12f else 0f
            val a = lerpAng(sim.prevSentA[i], sim.sentA[i], view.alpha)
            val x = o.x + 0.5f - cos(a) * kick; val y = -(o.y + 0.5f) + sin(a) * kick
            if (cos(a) >= 0f) at(md.sentryHead, x, y, z, rz = -a) else at(md.sentryHead, x, y, z, ry = PI.toFloat(), rz = a - PI.toFloat())
        }
        // rockets fly in depth: the nose follows where they go, across the band too
        lv.rockets.forEachIndexed { i, o ->
            if (sim.rkLife[i] <= 0) return@forEachIndexed
            val x = view.lerpSnap(sim.prevRkX[i], sim.rkX[i]); val y = view.lerpSnap(sim.prevRkY[i], sim.rkY[i]); val z = view.lerpSnap(sim.prevRkZ[i], sim.rkZ[i])
            val a = lerpAng(sim.prevRkA[i], sim.rkA[i], view.alpha)
            val spd = o.speed * (0.5f + 0.5f * sim.calm) / 60f
            val dz = (sim.rkZ[i] - sim.prevRkZ[i]).coerceIn(-spd, spd)
            val dx = cos(a) * spd; val dy = -sin(a) * spd
            at(md.rocket, x, -y, z, ry = atan2(-dz, dx), rz = atan2(dy, sqrt(dx * dx + dz * dz)))
        }
        lv.spinLasers.forEach { o ->
            if (!vis(o.x, -o.y, 1f)) return@forEach
            val a0 = sim.spinAngle(o, t)
            for (bm in 0 until o.need) at(md.emitterHead, o.x, -o.y, 0f, rz = -(a0 + bm * 6.2831855f / o.need))
        }
        // drones hunt across the band: each turns its eye on the nearest hero and banks as it slides
        if (sim.dronesActive) lv.drones.forEachIndexed { i, _ ->
            val cx = sim.droneX(i, t); val cy = sim.droneY(i, t)
            val z = view.lerpSnap(sim.prevDnZ[i], sim.dnZ[i])
            if (!visAt(cx, -cy, z, 0.8f)) return@forEachIndexed
            val bob = sin(time * 3.1f + i) * 0.05f
            val yaw = view.droneYaw.getOrElse(i) { 0f }.let { if (it.isNaN()) 0f else it }
            // lean into the slide (worked out in the drone's own frame, as the yaw is applied last)
            val lean = ((sim.dnZ[i] - sim.prevDnZ[i]) * 60f / 3.4f).coerceIn(-1f, 1f) * 0.35f
            at(md.drone, cx, -cy + bob, z, ry = yaw, rx = lean * cos(yaw), rz = lean * sin(yaw) + sin(time * 0.9f + i * 2f) * 0.08f)
        }
        if (shadowOnly) { solid(false); return }
        // mechanisms on the floor
        lv.plates.forEachIndexed { i, o ->
            if (!vis(o.x + o.w / 2, -(o.y + 1f), o.w)) return@forEachIndexed
            at(lm.plateBases[i], o.x, -(o.y + 1f), 0f)
            at(lm.plates[i], o.x, -(o.y + 1f) + if (sim.plateDown[i]) -0.01f else 0.04f, 0f)
        }
        // levers and buttons stand in the middle of the band: walk up to them
        lv.levers.forEachIndexed { i, o ->
            if (!visAt(o.x + 0.5f, -(o.y + 1f), 0f, 1f)) return@forEachIndexed
            at(md.leverBase, o.x + 0.5f, -(o.y + 1f), 0f, sx = 1.25f, sy = 1.25f, sz = 1.25f)
            at(md.leverHandle, o.x + 0.5f, -(o.y + 1f) + 0.12f, 0f, rz = -view.leverAng.getOrElse(i * 2) { 0f }, sx = 1.25f, sy = 1.25f, sz = 1.25f)
        }
        lv.buttons.forEachIndexed { i, o ->
            if (!visAt(o.x + 0.5f, -(o.y + 1f), 0f, 1f)) return@forEachIndexed
            val on = sim.buttonT[i] > 0
            at(md.buttonBase, o.x + 0.5f, -(o.y + 1f), 0f, sx = 1.25f, sy = 1.25f, sz = 1.25f)
            tint(chColor(o.ch), if (on) 0.6f else 0.05f)
            at(md.buttonCap, o.x + 0.5f, -(o.y + 1f) + 0.1f - (if (on) 0.08f else 0f), 0f, sx = 1.25f, sy = 1.25f, sz = 1.25f)
            noTint()
        }
        lv.fans.forEach { f ->
            if (!vis(f.x + 0.5f, -(f.y + 1f), 1f)) return@forEach
            val on = sim.active(f)
            for ((k, z) in Z3.ROW3.withIndex()) at(md.fanBlades, f.x + 0.5f, -(f.y + 1f) + 0.2f, z, ry = if (on) time * 14f + k else 0.3f + k)
        }
        for (cell in springCells) {
            val cx = cell % lv.cols; val cy = cell / lv.cols
            if (!vis(cx + 0.5f, -(cy + 1f), 1f)) continue
            val st = if (view.springT.isEmpty()) null else view.springT[cell]
            val off = if (st != null) sin(min(1f, st / 0.3f) * PI.toFloat()) * 0.22f * (1f - st).coerceAtLeast(0f) else 0f
            val by = -(cy + 1f)
            at(md.coil, cx + 0.5f, by, 0f, sy = 1f + off * 2f)
            at(md.springPad, cx + 0.5f, by + 0.38f + off * 0.76f, 0f)
        }
        for (i in lv.traps.indices) {
            val out = sim.trapOut(i)
            if (out <= 0f) continue
            val cell = lv.traps[i]; val cx = cell % lv.cols; val cy = cell / lv.cols
            if (!vis(cx + 0.5f, -(cy + 0.5f), 1f)) continue
            at(md.trapSpikes, cx + 0.5f, -(cy + 1f) + 0.075f - 0.72f * (1f - out), 0f)
        }
        // a row of mines across the band, wired together on each side of the one gap
        lv.mines.forEachIndexed { i, m ->
            if (sim.mineT[i] < 0) return@forEachIndexed
            if (!vis(m.x + 0.5f, -(m.y + 1f), 1f)) return@forEachIndexed
            val n = sim.mineZs(i, mineZ)
            val g = sim.mineGapZ(i)
            for (k in 0 until n) {
                at(md.mine, m.x + 0.5f, -(m.y + 1f), mineZ[k], ry = k * 1.3f)
                // a wire to the next one out (the list runs outwards from the gap on each side)
                if (k + 1 < n && (mineZ[k] - g) * (mineZ[k + 1] - g) > 0f) {
                    val z0 = min(mineZ[k], mineZ[k + 1]) + 0.29f; val z1 = max(mineZ[k], mineZ[k + 1]) - 0.29f
                    if (z1 > z0) at(md.mineWire, m.x + 0.5f, -(m.y + 1f), z0, sz = z1 - z0)
                }
            }
        }
        lv.keys.forEachIndexed { i, o ->
            val stt = sim.keyState[i]
            if (stt == -2) return@forEachIndexed
            keyPos(view, sim, o, stt, time)
            if (!visAt(kX, -kY, kZ, 0.5f)) return@forEachIndexed
            at(md.key, kX, -kY, kZ, ry = time * 1.6f + i, rz = 0.12f * sin(time * 1.7f), sx = 1.3f, sy = 1.3f, sz = 1.3f)
        }
        lv.gems.forEachIndexed { i, o ->
            if ((sim.gems shr i) and 1L != 0L) return@forEachIndexed
            val ghost = (ghostGems shr i) and 1L != 0L
            if (ghost) return@forEachIndexed
            val cx = o.x + 0.5f; val cy = o.y + 0.5f + 0.06f * sin(time * 2.2f + i); val cz = Band.gemZ(o.x, o.y)
            if (!visAt(cx, -cy, cz, 0.6f)) return@forEachIndexed
            tint(if (o.element == ION) 0x3FA8FF else 0x2FD26A, 0.15f + 0.08f * sin(time * 3f + i))
            at(md.gem, cx, -cy, cz, ry = time * 1.3f + i, sx = 1.3f, sy = 1.3f, sz = 1.3f)
            noTint()
        }
        // checkpoint banners on their masts at the back of the band
        lv.checkpoints.forEachIndexed { i, c ->
            val on = (sim.cpFlags shr i) and 1L != 0L
            val rz = view.cpRaise[i]
            val hoist = rz?.let { val e = 1f - (1f - it) * (1f - it) * (1f - it); (1f - e) * 1.6f } ?: 0f
            val mx = c.x + 0.5f; val base = -(c.y + 1f)
            if (!vis(mx, base + 1.5f, 1.6f)) return@forEachIndexed
            tint(if (on) 0x46D68A else 0x6A6E78, if (on) 0.12f else 0f)
            at(md.banner, mx + 0.05f, base + 2.42f - hoist, -Z3.H + 0.45f, sx = 2.1f, sy = 2.1f, sz = 2.1f)
            noTint()
        }
        // the chain of chained levels
        if (lv.rope && lv.tether > 0f) drawChain(view, sim, time)
        solid(false)
    }

    var ghostGems = 0L

    private var kX = 0f; private var kY = 0f; private var kZ = 0f
    /** Where a key floats (map x, y down, z) into [kX], [kY], [kZ]: on its spot, or over the hero carrying it. */
    private fun keyPos(view: View3D, sim: Sim, o: ObjDef, stt: Int, time: Float) {
        if (stt >= 0) { kX = view.ipx(sim, stt) + Phys.PW / 2; kY = view.ipy(sim, stt) - 0.3f + 0.05f * sin(time * 4f); kZ = view.ipz(sim, stt) }
        else { kX = o.x + 0.5f; kY = o.y + 0.5f + 0.08f * sin(time * 2f); kZ = Band.keyZ(o.x, o.y) }
    }

    // ---- the chain: a catenary of real links between the two heroes, alternating face-on and edge-on
    private val chX = FloatArray(90); private val chY = FloatArray(90); private val chZ = FloatArray(90)
    private fun drawChain(view: View3D, sim: Sim, time: Float) {
        val ax = view.ipx(sim, 0) + Phys.PW / 2; val ay = view.ipy(sim, 0) + Phys.PH * 0.5f; val az = view.ipz(sim, 0)
        val bx = view.ipx(sim, 1) + Phys.PW / 2; val by = view.ipy(sim, 1) + Phys.PH * 0.5f; val bz = view.ipz(sim, 1)
        val len = sim.chainLen
        val cx = sim.chainCorner[0]; val cy = sim.chainCorner[1]
        if (!cx.isNaN()) {
            val l1 = sqrt((cx - ax) * (cx - ax) + (cy - ay) * (cy - ay)); val l2 = sqrt((bx - cx) * (bx - cx) + (by - cy) * (by - cy))
            val cz = az + (bz - az) * l1 / (l1 + l2 + 1e-4f)
            val slack = max(0f, len - l1 - l2)
            chainSeg(ax, ay, az, cx, cy, cz, l1 + slack * l1 / (l1 + l2 + 1e-4f), time, 0)
            chainSeg(cx, cy, cz, bx, by, bz, l2 + slack * l2 / (l1 + l2 + 1e-4f), time, (l1 / 0.2f).toInt())
        } else chainSeg(ax, ay, az, bx, by, bz, len, time, 0)
    }

    private fun chainSeg(ax: Float, ay: Float, az: Float, bx: Float, by: Float, bz: Float, len: Float, time: Float, first: Int) {
        val dx = bx - ax; val dy = by - ay; val dz = bz - az
        val d = sqrt(dx * dx + dy * dy + dz * dz).coerceAtLeast(0.01f)
        val sag = sqrt(max(0f, len * len - d * d)) * 0.5f
        val n = (len / 0.2f).toInt().coerceIn(2, 80)
        for (i in 0..n) {
            val tt = i / n.toFloat()
            chX[i] = ax + dx * tt; chZ[i] = az + dz * tt
            chY[i] = min(ay + dy * tt + sag * 4f * tt * (1f - tt) + sin(time * 2f + tt * 6f) * 0.015f * (sag / len), max(ay, by) + Phys.PH * 0.47f)
        }
        for (i in 1..n) {
            val x0 = chX[i - 1]; val y0 = chY[i - 1]; val z0 = chZ[i - 1]; val x1 = chX[i]; val y1 = chY[i]; val z1 = chZ[i]
            val ux = x1 - x0; val uy = -(y1 - y0); val uz = z1 - z0
            val hz = sqrt(ux * ux + uz * uz)
            val seg = sqrt(hz * hz + uy * uy)
            val s = (seg / 0.2f).coerceIn(0.7f, 1.3f)
            M4.trs(mA, (x0 + x1) / 2, -(y0 + y1) / 2, (z0 + z1) / 2, ry = atan2(-uz, ux), rz = atan2(uy, hz), sx = s)
            if ((i + first) % 2 == 0) mesh(models.chainLink, mA)
            else { M4.trs(mB, 0f, 0f, 0f, rx = PI.toFloat() / 2); M4.mul(mC, mA, mB); mesh(models.chainLink, mC) }
        }
    }

    // ================================================================ heroes
    private val partM = FloatArray(16)
    private fun drawHeroes(view: View3D, sim: Sim, time: Float, skins: IntArray) {
        for (p in 0..1) {
            val a = view.anim[p]
            if (a.rx.isNaN()) continue
            val dead = sim.phase == Sim.DEAD && sim.deadWho == p
            var popX = 1f; var popY = 1f
            if (dead) {
                if (a.deadT >= 0.28f) continue
                val k = (a.deadT / 0.28f).coerceIn(0f, 1f)
                popX = 1f + k * 0.9f; popY = (1f - k).coerceAtLeast(0.05f) * (1f + 0.2f * (1f - k))
            }
            val cm = models.chars[p][skins[p].coerceIn(0, Skins.COUNT - 1)]
            val fx = a.rx + Phys.PW / 2; val fy = -(a.ry + Phys.PH); val fz = a.rz
            if (!visAt(fx, fy + 0.5f, fz, 1f)) continue
            if (!depthPass) gl.uniform1i(lit.u("uSkipL"), heroLight[p])
            val moving = abs(a.vx) > 0.5f || abs(a.vz) > 0.5f
            val yaw = if (a.yaw.isNaN()) (if (a.face < 0f) -PI.toFloat() / 2 else PI.toFloat() / 2) else a.yaw
            val sp = (a.spawnT / 0.45f).coerceIn(0f, 1f)
            val appear = if (sp >= 1f) 1f else 1f + 2.2f * (sp - 1f).let { it * it * it } + 1.2f * (sp - 1f).let { it * it }
            val stretch = (if (!a.grounded) (-a.vy / 40f).coerceIn(-0.12f, 0.15f) else 0f) + a.launch * 0.16f
            val wob = cm.wobble * sin(time * 9f + p) * 0.05f
            val sqx = (1f + a.squash * 0.8f - stretch * 0.6f + wob) * appear * popX
            val sqy = (1f - a.squash + stretch - wob) * appear * popY
            // the body frame: feet on the floor, turned towards where it walks, leaning into the run
            M4.trs(mA, fx, fy, fz, ry = yaw, rx = a.lean + a.pitch, rz = a.roll, sx = sqx, sy = sqy, sz = sqx)
            val walk = a.walk
            val sw = sin(walk * PI.toFloat())
            val bobY = if (moving && a.grounded) abs(sw) * 0.045f * cm.bob else 0.012f * sin(time * 2.4f + p) * cm.bob
            for (part in 0 until 6) {
                var rx = 0f; var rz = 0f; var oy = 0f; var sy = 1f
                when (part) {
                    0 -> oy = bobY
                    1 -> { oy = bobY; if (a.blink > 0f) sy = 0.12f }
                    2, 3 -> {
                        val sg = if (part == 2) -1f else 1f
                        oy = bobY
                        when {
                            !a.grounded -> { rz = sg * -1.0f; rx = -0.3f }
                            moving -> rx = sg * sw * 0.7f
                            else -> rz = sg * -(0.08f + 0.05f * sin(time * 2f + p))
                        }
                    }
                    else -> {
                        val sg = if (part == 4) -1f else 1f
                        when {
                            !a.grounded -> { rx = -0.45f; oy = 0.04f }
                            moving -> { rx = -sg * sw * 0.75f; oy = max(0f, sg * sw) * 0.06f }
                        }
                    }
                }
                val pv = cm.pivots
                M4.trs(mB, pv[part * 3], pv[part * 3 + 1] + oy, pv[part * 3 + 2], rx = rx, rz = rz, sy = sy)
                M4.mul(partM, mA, mB)
                mesh(cm.parts[part], partM)
            }
        }
        if (!depthPass) gl.uniform1i(lit.u("uSkipL"), -1)
    }

    // ================================================================ glows
    private fun blobShadows(view: View3D, sim: Sim, contactOnly: Boolean) {
        val lv = sim.level
        for (p in 0..1) {
            val a = view.anim[p]
            if (a.rx.isNaN() || (sim.phase == Sim.DEAD && sim.deadWho == p)) continue
            val x = a.rx + Phys.PW / 2; val feet = a.ry + Phys.PH
            val fy = floorBelow(lv, x, feet)
            val hgt = fy - feet
            if (hgt < -0.02f || hgt > 5f) continue
            // Soft contact under the feet is independent of the direction of the sun.
            // It uses the existing translucent batch and fades during a jump.
            val k = if (contactOnly) 0.47f * (1f - hgt / 1.6f) else 0.55f * (1f - hgt / 5f)
            if (k <= 0f) continue
            glows.flat(x, -fy + 0.015f, a.rz, 0.42f * (1f + hgt * 0.1f), 0.36f * (1f + hgt * 0.1f), 0x000000, k, Gl3Fx.BLOB, 0f)
        }
        if (contactOnly) return
        lv.boxes.forEachIndexed { i, bx ->
            val x = sim.bx[i] + bx.w / 2; val y = sim.by[i] + bx.h
            val fy = floorBelow(lv, x, y)
            if (fy - y < 3f) glows.flat(x, -fy + 0.015f, 0f, 0.62f * bx.w, Z3.H - 0.1f, 0x000000, 0.5f, Gl3Fx.SHEET, 0f)
        }
    }

    private fun floorBelow(lv: Level, x: Float, y: Float, maxN: Int = 8): Float {
        val cx = floor(x).toInt()
        var cy = floor(y - 0.01f).toInt().coerceAtLeast(-1)
        var n = 0
        while (n < maxN) {
            val t = lv.tile(cx, cy)
            if (t == T.SOLID || t == T.ICE || t == T.CONV_L || t == T.CONV_R || t == T.CRUMBLE || t == T.LOCK || t == T.ONEWAY || t == T.FAKE)
                return if (t == T.ONEWAY) cy.toFloat() + 0.0f else cy.toFloat()
            if (T.isPool(t)) return cy + Phys.POOL_TOP
            cy++; n++
        }
        return y + 99f
    }

    private fun addGlows(view: View3D, sim: Sim, time: Float, t: Float, q: Quality3, dark: Boolean, local: Int, emit: Boolean) {
        val lv = sim.level
        val gb = glows
        val cam = view.cam
        val H = Z3.H
        // halos around the level's lamps: light hanging in the air
        if (q.glowHalos) world?.lights?.forEachIndexed { i, l ->
            if (abs(l.x - cam.tx) > 24f || abs(l.y - cam.ty) > 14f) return@forEachIndexed
            val fl = if (l.flicker == 1) 0.85f + 0.15f * sin(time * 13f + i) else 1f
            gb.blob(l.x, l.y, l.z + 0.1f, 0.9f * fl, l.col, (if (dark) 0.12f else 0.22f) * fl, Gl3Fx.BLOB, 0.6f)
        }
        // far lights out in the valley: craters, beacons, big crystals
        if (!dark) world?.farGlows?.forEach { fg -> gb.blob(fg.x, fg.y, fg.z, fg.r, fg.col, 0.3f, Gl3Fx.BLOB, 0.5f) }
        // exits: a vortex of light filling the doorway (it faces along x)
        lv.exits.forEachIndexed { p, e ->
            val col = if (p == ION) 0x3FD8FF else 0x9BEA4C
            val inside = sim.inExit(p)
            val k = if (inside) 1f else 0.55f + 0.1f * sin(time * 2f + p)
            val cx = e.x + 0.5f; val yB = -(e.y + 2f); val cy = yB + 0.95f
            if (!vis(cx, cy, 2f)) return@forEachIndexed
            val dir = if (p == ION) 1f else -1f
            gb.sheet(cx, yB + 0.05f, cx, yB + 1.85f, -0.85f, 0.85f, col, 0.5f * k, Gl3Fx.BLOB, 0.7f)
            for (layer in 0..1) for (arm in 0 until 3) {
                val rot = time * (if (layer == 0) 1.1f else 0.6f) * dir + arm * 2.094f + layer
                for (s in 0 until 9) {
                    val tt = s / 8f
                    val rr = 0.08f + tt * 0.9f
                    val an = rot + dir * tt * 3.4f
                    gb.blob(cx + (layer - 0.5f) * 0.06f, cy + sin(an) * 0.8f * rr, cos(an) * 0.72f * rr, (0.09f - tt * 0.05f) * (1f - layer * 0.3f), lighten(col, 0.4f + 0.3f * (1f - tt)), (0.55f - tt * 0.35f) * (0.5f + k) * (1f - layer * 0.4f), Gl3Fx.SPARK)
                }
            }
            val core = 0.2f + 0.05f * sin(time * 3f + p)
            gb.blob(cx, cy, 0f, core * 2.4f, lighten(col, 0.7f), 0.5f * (0.4f + k), Gl3Fx.BLOB)
            gb.flat(cx, yB + 0.07f, 0f, 1.1f, 1.3f, col, 0.35f * k, Gl3Fx.BLOB, 0.3f)
            if (inside && sim.exitT > 0) { val f = (sim.exitT / 40f).coerceIn(0f, 1f); gb.sheet(cx, yB, cx, yB + f * 1.9f, -0.8f, 0.8f, lighten(col, 0.5f), 0.5f, Gl3Fx.SHEET, 1f) }
        }
        // the calm around flags and exits: a band of light across the walk
        lv.checkpoints.forEachIndexed { i, c ->
            val on = (sim.cpFlags shr i) and 1L != 0L
            val zc = c.x + 0.5f; val base = -(c.y + 1f)
            if (!vis(zc, base, 2f)) return@forEachIndexed
            gb.flat(zc, base + 0.02f, 0f, Sim.SAFE_R, H - 0.15f, 0x78FFAA, if (on) 0.16f else 0.08f, Gl3Fx.SHEET, 0.3f)
            gb.beam(zc, base + 0.03f, -H + 0.3f, zc, base + 0.03f, H - 0.3f, 0.1f, 0x78FFAA, if (on) 0.7f else 0.35f, Gl3Fx.HARD_BEAM, 0.5f)
            if (on) gb.blob(c.x + 0.9f, base + 2.25f, -H + 0.45f, 0.8f, 0xA0FFBE, 0.6f, Gl3Fx.BLOB)
        }
        for (e in lv.exits) gb.flat(e.x + 0.5f, -(e.y + 2f) + 0.02f, 0f, Sim.SAFE_R, H - 0.15f, 0x78FFAA, 0.09f, Gl3Fx.SHEET, 0.3f)
        // gems glow, and ghosts of gems already taken
        lv.gems.forEachIndexed { i, o ->
            if ((sim.gems shr i) and 1L != 0L) return@forEachIndexed
            val c = if (o.element == ION) 0x3FA8FF else 0x2FD26A
            val cx = o.x + 0.5f; val cy = -(o.y + 0.5f + 0.06f * sin(time * 2.2f + i)); val cz = Band.gemZ(o.x, o.y)
            if ((ghostGems shr i) and 1L != 0L) { gb.blob(cx, cy, cz, 0.35f, c, 0.25f, Gl3Fx.HALO); return@forEachIndexed }
            gb.blob(cx, cy, cz, 0.85f, c, 0.45f, Gl3Fx.BLOB)
            gb.flat(cx, -(o.y + 1f) + 0.03f, cz, 0.45f, 0.45f, c, 0.25f, Gl3Fx.BLOB, 0.4f)
            val bucket = (time * 1.7f + i).toInt(); val ph = (time * 1.7f + i) % 1f
            if (hash(bucket, i, 70) > 0.5f) { val s = sin(ph * PI.toFloat()); gb.blob(cx + (hash(bucket, i, 71) - 0.5f) * 0.3f, cy + (hash(bucket, i, 72) - 0.5f) * 0.3f, cz + 0.1f, 0.18f * s, 0xFFFFFF, s, Gl3Fx.SPARK) }
        }
        for (pk in view.pickups) {
            val tt = pk[3] / 0.7f; val e = 1f - (1f - tt) * (1f - tt)
            gb.blob(pk[0], -(pk[1] - 1.4f * e), pk[4], 0.6f * (1f + 0.6f * e), pk[2].toRawBits(), 0.8f * (1f - tt), Gl3Fx.BLOB)
        }
        // keys
        lv.keys.forEachIndexed { i, o ->
            val stt = sim.keyState[i]; if (stt == -2) return@forEachIndexed
            keyPos(view, sim, o, stt, time)
            gb.blob(kX, -kY, kZ, 0.55f, 0xFFC43D, 0.4f, Gl3Fx.BLOB)
        }
        // lasers: a fence of beams across the band
        lv.lasers.forEachIndexed { i, o ->
            if (o.blinkOn > 0f && sim.diff != Diff.NORMAL) {
                val w = sim.blinkWarn(o)
                if (w > 0f) {
                    // about to switch on: the lens flickers yellow along the whole band
                    val ddx = when (o.dir) { 0 -> 1f; 2 -> -1f; else -> 0f }; val ddy = when (o.dir) { 1 -> 1f; 3 -> -1f; else -> 0f }
                    val lx = o.x + 0.5f + ddx * 0.42f; val ly = o.y + 0.5f + ddy * 0.42f
                    val k = w * (0.5f + 0.5f * sin(time * 40f))
                    gb.beam(lx, -ly, -Z3.ZW, lx, -ly, Z3.ZW, 0.35f, 0xFFD23A, 0.7f * k, Gl3Fx.BEAM)
                    gb.beam(lx, -ly, -Z3.ZW, lx, -ly, Z3.ZW, 0.08f, 0xFFF2B0, k, Gl3Fx.HARD_BEAM)
                }
            }
            val len = sim.laserLen[i]
            if (len <= 0f) return@forEachIndexed
            val ddx = when (o.dir) { 0 -> 1f; 2 -> -1f; else -> 0f }; val ddy = when (o.dir) { 1 -> 1f; 3 -> -1f; else -> 0f }
            val sx = o.x + 0.5f + ddx * 0.5f; val sy = o.y + 0.5f + ddy * 0.5f
            val ex = sx + ddx * len; val ey = sy + ddy * len
            if (!vis((sx + ex) / 2, -(sy + ey) / 2, len / 2 + 0.5f)) return@forEachIndexed
            laserFence(if (emit) view.particles else null, sx, sy, ex, ey, time, i)
        }
        lv.spinLasers.forEach { o ->
            val a0 = sim.spinAngle(o, t)
            for (bm in 0 until o.need) {
                val a = a0 + bm * 6.2831855f / o.need; val ax = cos(a); val ay = sin(a)
                val len = sim.beamLen(o, a)
                laserFence(if (emit) view.particles else null, o.x + ax * 0.46f, o.y + ay * 0.46f, o.x + ax * len, o.y + ay * len, time, bm)
            }
        }
        // receivers that see their beam
        lv.receivers.forEachIndexed { i, o -> if (sim.recvHit[i]) for (z in Z3.ROW3) gb.blob(o.x + 0.5f, -(o.y + 0.5f), z, 0.8f, chColor(o.ch), 0.5f, Gl3Fx.BLOB) }
        // plates, levers, buttons: their channel lights
        lv.plates.forEachIndexed { i, o -> if (sim.plateDown[i]) gb.flat(o.x + o.w / 2, -(o.y + 1f) + 0.12f, 0f, o.w / 2 + 0.2f, H - 0.1f, chColor(o.ch), 0.3f, Gl3Fx.SHEET, 0.4f) }
        lv.levers.forEachIndexed { i, o ->
            val c = chColor(o.ch)
            if (sim.leverOn[i]) gb.blob(o.x + 0.5f, -(o.y + 1f) + 0.25f, 0f, 0.5f, c, 0.5f, Gl3Fx.BLOB)
            // where to stand to reach it
            gb.flat(o.x + 0.5f, -(o.y + 1f) + 0.02f, 0f, 0.7f, Band.REACH + 0.1f, c, 0.22f + 0.06f * sin(time * 3f + i), Gl3Fx.RING, 0.3f)
        }
        lv.buttons.forEachIndexed { i, o ->
            val c = chColor(o.ch)
            gb.flat(o.x + 0.5f, -(o.y + 1f) + 0.02f, 0f, 0.7f, Band.REACH + 0.1f, c, 0.22f + 0.06f * sin(time * 3f + i), Gl3Fx.RING, 0.3f)
            if (sim.buttonT[i] <= 0) return@forEachIndexed
            val frac = sim.buttonT[i] / (o.time * 60f)
            val n = 16
            for (k in 0 until n) {
                val lit = k < frac * n
                val an = PI.toFloat() / 2 - 2 * PI.toFloat() * k / n
                gb.blob(o.x + 0.5f + cos(an) * 0.5f, -(o.y + 1f) + 0.9f + sin(an) * 0.5f, 0f, 0.07f, c, if (lit) 0.95f else 0.15f, Gl3Fx.SPARK)
            }
        }
        // fans: columns of moving air across the band
        lv.fans.forEachIndexed { i, f ->
            if (!sim.active(f)) return@forEachIndexed
            val x = f.x + 0.5f; val y0 = -(f.y + 1f) + 0.3f; val top = y0 + lv.fanReach[i]
            if (!vis(x, (y0 + top) / 2, lv.fanReach[i] / 2 + 0.5f)) return@forEachIndexed
            for (z in Z3.ROW3) {
                for (k in 0 until 3) {
                    val ph = ((time * 1.4f + k / 3f + z * 0.1f) % 1f)
                    val yy = y0 + (top - y0) * ph
                    gb.flat(x, yy, z, 0.45f * (1f + ph * 0.3f), 0.45f * (1f + ph * 0.3f), 0xFFFFFF, 0.12f * (1f - ph), Gl3Fx.RING, 0.1f)
                }
                gb.beam(x, y0, z, x, top, z, 0.9f, 0xFFFFFF, 0.05f, Gl3Fx.BEAM, 0.1f)
            }
        }
        // teleport pads: a curtain of light across the band
        lv.teleports.forEach { o ->
            if (o.kind == 3) return@forEach
            if (!vis(o.x + 0.5f, -(o.y + 0.5f), 1.5f)) return@forEach
            if (o.kind == 1 || o.kind == 2) {
                val col = if (o.kind == 1) 0x3FD8FF else 0x9BEA4C
                val cx = o.x + 0.5f; val yB = -(o.y + 1f)
                gb.sheet(cx, yB, cx, yB + 1.95f, -Z3.ZW, Z3.ZW, col, 0.35f, Gl3Fx.SHEET, 0.7f)
                for (arm in 0 until 3) for (s in 0 until 8) { val tt = s / 7f; val an = -time * 1.1f + arm * 2.094f - tt * 3.4f; gb.blob(cx, yB + 1f + sin(an) * 0.8f * (0.08f + tt * 0.9f), cos(an) * 2.8f * (0.08f + tt * 0.9f), 0.08f - tt * 0.04f, lighten(col, 0.5f), 0.5f - tt * 0.3f, Gl3Fx.SPARK) }
                return@forEach
            }
            val c = Pal.CHANNEL[(o.pair + 4) % Pal.CHANNEL.size] and 0xFFFFFF
            val cx = o.x + 0.5f; val by = -(o.y + 1f) + 0.06f
            for (k in 0 until 3) {
                val ph = ((time * 0.8f + k / 3f) % 1f)
                gb.flat(cx, by + ph * 1.1f, 0f, 0.45f * (1f - ph * 0.3f), Z3.ZW * (1f - ph * 0.08f), c, 0.6f * (1f - ph), Gl3Fx.RING, 0.8f)
            }
            gb.sheet(cx, by, cx, by + 1.3f, -Z3.ZW, Z3.ZW, c, 0.22f, Gl3Fx.SHEET, 0.6f)
        }
        // fields that only one of the two may pass: curtains at their ends, haze on the open side
        for (cell in fieldCells) {
            val cx = cell % lv.cols; val cy = cell / lv.cols
            if (!vis(cx + 0.5f, -(cy + 0.5f), 1f)) continue
            val tl = lv.tiles[cell]
            val ion = tl == T.FIELD_ION
            val c = if (ion) 0x3FD8FF else 0x9BEA4C
            val a = 0.16f + 0.05f * sin(time * 3f + cx + cy)
            if (lv.tile(cx - 1, cy) != tl) gb.sheet(cx.toFloat(), -cy.toFloat(), cx.toFloat(), -(cy + 1f), -H, H, c, a * 1.4f, Gl3Fx.SHEET, 0.5f)
            if (lv.tile(cx + 1, cy) != tl) gb.sheet(cx + 1f, -cy.toFloat(), cx + 1f, -(cy + 1f), -H, H, c, a * 1.4f, Gl3Fx.SHEET, 0.5f)
            gb.wall(cx + 0.5f, -(cy + 0.5f), H, 0.5f, 0.5f, c, a, Gl3Fx.SMOKE, 0.5f, ((cx * 7 + cy * 3) % 17) / 17f)
            for (k in 0 until 3) {
                val lx = cx + ((k * 0.37f + time * 0.4f + hash(cx, cy, k) * 0.3f) % 1f)
                val lz = (hash(cx, cy, k + 9) * 2f - 1f) * (H - 0.3f)
                gb.beam(lx, -cy.toFloat(), lz, lx, -(cy + 1f), lz, 0.08f, c, 0.4f, Gl3Fx.BEAM, 0.8f)
            }
        }
        // electrified plates
        for (cell in shockCells) {
            val cx = cell % lv.cols; val cy = cell / lv.cols
            val on = sim.shockOn(cx); val warn = sim.shockWarn(cx)
            if (!on && !warn) continue
            if (!vis(cx + 0.5f, -(cy + 0.5f), 1f)) continue
            val yB = -(cy + 1f) + 0.12f
            val a = if (on) 1f else 0.35f * (0.5f + 0.5f * sin(time * 50f))
            gb.flat(cx + 0.5f, yB, 0f, 0.55f, H - 0.15f, 0x8CC8FF, 0.45f * a, Gl3Fx.SHEET, 0.8f)
            if (on) for (k in 0 until 6) {
                val seed = (time * 20f).toInt() + k * 7 + cx * 13
                var lx = cx + hash(seed, 1); var ly = yB; var lz = (hash(seed, 9) - 0.5f) * 2f * (H - 0.3f)
                for (s in 0 until 4) {
                    val nx = lx + (hash(seed, s + 2) - 0.5f) * 0.3f; val ny = ly + 0.13f; val nz = lz + (hash(seed, s + 12) - 0.5f) * 0.25f
                    gb.beam(lx, ly, lz, nx, ny, nz, 0.06f, 0xDCEEFF, 0.9f, Gl3Fx.HARD_BEAM)
                    lx = nx; ly = ny; lz = nz
                }
            }
        }
        // traps about to fire
        for (i in lv.traps.indices) if (sim.trapT[i] in 1..18) { val cell = lv.traps[i]; gb.flat(cell % lv.cols + 0.5f, -(cell / lv.cols + 1f) + 0.09f, 0f, 0.5f, H - 0.15f, 0xFF5A3C, 0.5f, Gl3Fx.SHEET, 0.8f) }
        // guns: charge, muzzle flash, bolts (a bar of fire across the band)
        for (s in sim.stX.indices) {
            val ax = sim.stAx[s]; val ay = sim.stAy[s]
            val n = sim.bolts(s, t, boltTmp)
            for (k in 0 until n) {
                val d = boltTmp[k]
                val x = sim.stX[s] + ax * d; val y = sim.stY[s] + ay * d
                if (!vis(x, -y, 0.5f)) continue
                val tail = min(d, 0.8f)
                gb.sheet(x, -y, x - ax * tail, -(y - ay * tail), -H + 0.4f, H - 0.4f, 0xFF7828, 0.22f, Gl3Fx.SHEET)
                for (z in Z3.ROW5) {
                    gb.beam(x, -y, z, x - ax * tail, -(y - ay * tail), z, 0.22f, 0xFF7828, 0.5f, Gl3Fx.BEAM)
                    gb.blob(x, -y, z, 0.1f, 0xFFF0D0, 1f, Gl3Fx.SPARK)
                }
            }
            val ch = sim.charge(s, t)
            val age = (t + sim.stPh[s]) % sim.stPer[s]
            if (ch <= 0f && age >= 4f) continue
            if (!vis(sim.stX[s], -sim.stY[s], 1f)) continue
            for (z in Z3.ROW5) {
                if (ch > 0f) gb.blob(sim.stX[s], -sim.stY[s], z, 0.12f + 0.2f * ch, 0xFFAA5A, 0.8f * ch, Gl3Fx.BLOB)
                if (age < 4f) gb.blob(sim.stX[s] + ax * 0.15f, -(sim.stY[s] + ay * 0.15f), z, 0.55f * (1f - age / 4f), 0xFFE6B4, 0.9f, Gl3Fx.BLOB)
            }
        }
        // aimed guns: the eye, and the laser sight at the rail's z (it passes you by until the gun has lined up)
        lv.sentries.forEachIndexed { i, o ->
            val cx = o.x + 0.5f; val cy = o.y + 0.5f; val a = lerpAng(sim.prevSentA[i], sim.sentA[i], view.alpha)
            val z = view.lerpSnap(sim.prevSentZ[i], sim.sentZ[i])
            if (!visAt(cx, -cy, z, 1.5f) && !sim.sentSee[i]) return@forEachIndexed
            val ax = cos(a); val ay = sin(a)
            val up = if (ax >= 0f) 1f else -1f // the head is drawn upright either way
            val eye = if (sim.sentSee[i]) 0.4f + 0.6f * (sim.sentT[i] / (o.time * 60f)).coerceIn(0f, 1f) else 0.15f
            gb.blob(cx + ax * 0.25f + up * 0.21f * ay, -(cy + ay * 0.25f - up * 0.21f * ax), z, 0.1f + 0.08f * eye, 0xFF3030, eye, Gl3Fx.BLOB)
            if (!sim.sentSee[i]) return@forEachIndexed
            val len = sim.rayLen(cx + ax * 0.7f, cy + ay * 0.7f, ax, ay, 25f)
            val k = (sim.sentT[i] / (o.time * 60f)).coerceIn(0f, 1f)
            val al = (0.2f + 0.6f * k * k) * (if (k > 0.85f) 0.6f + 0.4f * sin(time * 40f) else 1f)
            val x0 = cx + ax * 0.72f; val y0 = cy + ay * 0.72f; val x1 = cx + ax * (0.7f + len); val y1 = cy + ay * (0.7f + len)
            gb.beam(x0, -y0, z, x1, -y1, z, 0.13f, 0xFF3B5C, al * 0.22f, Gl3Fx.BEAM)
            gb.beam(x0, -y0, z, x1, -y1, z, 0.035f, 0xFF3B5C, al * 0.9f, Gl3Fx.HARD_BEAM)
            gb.blob(x1, -y1, z, 0.12f, 0xFFFFFF, al, Gl3Fx.SPARK)
            gb.blob(x1, -y1, z, 0.35f, 0xFF3B5C, al * 0.4f, Gl3Fx.BLOB)
        }
        // their bullets: hot slugs with a streak, at the z they were fired from
        for (k in sim.sbLife.indices) {
            if (sim.sbLife[k] <= 0) continue
            val x = sim.sbX[k] + sim.sbVX[k] * (view.alpha - 1f); val y = sim.sbY[k] + sim.sbVY[k] * (view.alpha - 1f); val z = sim.sbZ[k]
            val tx0 = x - sim.sbVX[k] * 5f; val ty0 = y - sim.sbVY[k] * 5f
            gb.beam(x, -y, z, tx0, -ty0, z, 0.12f, 0xFFE6AA, 0.65f, Gl3Fx.BEAM)
            gb.blob(x, -y, z, 0.26f, 0xFFB050, 0.4f, Gl3Fx.BLOB)
            gb.blob(x, -y, z, 0.13f, 0xFFFFFF, 1f, Gl3Fx.SPARK)
        }
        // rocket flames, along each rocket's own heading in depth
        lv.rockets.forEachIndexed { i, o ->
            if (sim.rkLife[i] <= 0) return@forEachIndexed
            val a = lerpAng(sim.prevRkA[i], sim.rkA[i], view.alpha)
            val rx = view.lerpSnap(sim.prevRkX[i], sim.rkX[i]); val ry = view.lerpSnap(sim.prevRkY[i], sim.rkY[i]); val rz = view.lerpSnap(sim.prevRkZ[i], sim.rkZ[i])
            val spd = o.speed * (0.5f + 0.5f * sim.calm) / 60f
            val vx = cos(a) * spd; val vy = sin(a) * spd; val vz = (sim.rkZ[i] - sim.prevRkZ[i]).coerceIn(-spd, spd)
            val vl = sqrt(vx * vx + vy * vy + vz * vz).coerceAtLeast(1e-5f)
            val ux = vx / vl; val uy = vy / vl; val uz = vz / vl
            val x = rx - ux * 0.38f; val y = ry - uy * 0.38f; val z = rz - uz * 0.38f
            val f = 0.8f + 0.2f * sin(time * 50f + i)
            gb.beam(x, -y, z, x - ux * 0.55f * f, -(y - uy * 0.55f * f), z - uz * 0.55f * f, 0.22f * f, 0xFF8C32, 0.75f, Gl3Fx.BEAM)
            gb.blob(x, -y, z, 0.34f, 0xFFA03C, 0.5f, Gl3Fx.BLOB)
            gb.blob(x, -y, z, 0.1f, 0xFFF8E0, 1f, Gl3Fx.SPARK)
        }
        // fire chains: rows of fire across the band
        for (o in lv.firebars) {
            if (!vis(o.x, -o.y, o.range + 0.5f)) continue
            val a0 = sim.spinAngle(o, t)
            for (arm in 0 until o.need) {
                val a = a0 + arm * 6.2831855f / o.need; val ax = cos(a); val ay = sin(a)
                gb.sheet(o.x + ax * 0.4f, -(o.y + ay * 0.4f), o.x + ax * (o.range + 0.2f), -(o.y + ay * (o.range + 0.2f)), -H + 0.3f, H - 0.3f, 0xFF6E1E, 0.22f, Gl3Fx.SHEET, 0.6f)
                var rr = 0.5f; var qn = 0
                while (rr <= o.range + 0.01f) {
                    val x = o.x + ax * rr; val y = o.y + ay * rr
                    for ((zi, z) in Z3.ROW5.withIndex()) {
                        val fl = 0.85f + 0.15f * sin(time * 31f + qn * 2.3f + arm + zi * 1.7f)
                        gb.blob(x, -y, z, 0.42f * fl, 0xFF781E, 0.55f, Gl3Fx.BLOB)
                        gb.blob(x, -y, z + 0.02f, 0.18f, 0xFFF4C8, 1f, Gl3Fx.SPARK)
                    }
                    if (emit && view.particles.rnd() < 0.08f) view.particles.add(x, y, (view.particles.rnd() * 2f - 1f) * (H - 0.4f), (view.particles.rnd() - 0.5f) * 0.8f, -0.8f - view.particles.rnd(), 0f, 0.6f, 0.035f, 0xFFB040, -0.5f)
                    rr += 0.5f; qn++
                }
            }
        }
        // mines: blinking lamps, the blast radius when armed
        // mines: a blinking lamp on each, a pale lane through the gap, the blast's reach once lit
        lv.mines.forEachIndexed { i, m ->
            val tt = sim.mineT[i]
            val cx = m.x + 0.5f; val by = -(m.y + 1f)
            if (!vis(cx, by, 1.5f)) return@forEachIndexed
            val n = sim.mineZs(i, mineZ)
            if (tt < 0) { for (k in 0 until n) gb.flat(cx, by + 0.01f, mineZ[k], 0.5f, 0.5f, 0x000000, 0.7f, Gl3Fx.BLOB, 0f); return@forEachIndexed }
            val armed = tt > 0
            for (k in 0 until n) {
                val lamp = if (armed) ((tt / 4 + k) % 2 == 0) else (time * 1.5f + i + k * 0.13f) % 1f < 0.2f
                gb.blob(cx, by + 0.23f, mineZ[k], if (lamp) 0.16f else 0.05f, 0xFF3030, if (lamp) 1f else 0.4f, Gl3Fx.SPARK)
                if (lamp) gb.blob(cx, by + 0.3f, mineZ[k], 0.45f, 0xFF2828, 0.35f, Gl3Fx.BLOB)
            }
            if (armed) {
                val k = 1f - tt / Diff.mineFuse(sim.diff).toFloat()
                val r0 = Diff.mineRadius(sim.diff)
                gb.flat(cx, by + 0.03f, 0f, r0, H - 0.1f, 0xFF3C28, 0.15f + 0.3f * k, Gl3Fx.SHEET, 0.6f)
            } else gb.flat(cx, by + 0.012f, sim.mineGapZ(i), 0.42f, Sim.MINE_GAP - Sim.MINE_TRIG, 0x9AF8C0, 0.1f + 0.04f * sin(time * 2f + i), Gl3Fx.SHEET, 0.5f)
        }
        // drones: a red halo and a burning thruster under each; in the air it is hard to tell how
        // far away something is, so each one also marks the floor right below it (shadow, red ring,
        // a faint scan line down to it): that is where it is
        if (sim.dronesActive) lv.drones.forEachIndexed { i, _ ->
            val my = sim.droneY(i, t)
            val cx = sim.droneX(i, t); val cy = -my + sin(time * 3.1f + i) * 0.05f
            val z = view.lerpSnap(sim.prevDnZ[i], sim.dnZ[i])
            val fy = floorBelow(lv, cx, my + Sim.DRONE_R, 14)
            val hgt = fy - my
            if (hgt > 0.2f && hgt < 13f && visAt(cx, -fy, z, 1f)) {
                val k = 1f - hgt / 13f
                gb.flat(cx, -fy + 0.03f, z, 0.55f, 0.55f, 0x000000, 0.6f * k, Gl3Fx.BLOB, 0f)
                gb.flat(cx, -fy + 0.033f, z, Sim.DRONE_R + 0.1f, Sim.DRONE_R + 0.1f, 0xFF2020, 0.18f + 0.12f * k, Gl3Fx.SHEET, 0.2f)
                gb.flat(cx, -fy + 0.035f, z, Sim.DRONE_R + 0.14f, Sim.DRONE_R + 0.14f, 0xFF3030, 0.55f + 0.4f * k, Gl3Fx.RING, 0.5f)
                gb.beam(cx, cy - 0.32f, z, cx, -fy + 0.05f, z, 0.06f, 0xFF4040, 0.16f + 0.12f * k, Gl3Fx.BEAM, 0.2f)
            }
            if (!visAt(cx, cy, z, 1f)) return@forEachIndexed
            gb.blob(cx, cy, z, 0.75f, 0xFF3C3C, 0.25f, Gl3Fx.BLOB)
            gb.beam(cx, cy - 0.24f, z, cx, cy - 0.55f - 0.06f * sin(time * 40f + i), z, 0.14f, 0xFFAA5A, 0.7f, Gl3Fx.BEAM)
        }
        // shields and the light of (re)appearing
        for (p in 0..1) {
            val a = view.anim[p]
            if (a.rx.isNaN() || (sim.phase == Sim.DEAD && sim.deadWho == p)) continue
            val cx = a.rx + Phys.PW / 2; val cy = -(a.ry + Phys.PH * 0.5f); val cz = a.rz
            val sp = (a.spawnT / 0.45f).coerceIn(0f, 1f)
            if (sp < 1f) gb.blob(cx, cy, cz, 0.4f + sp * 1.1f, 0xE6FAFF, 0.9f * (1f - sp), Gl3Fx.BLOB)
            if (sim.shieldOn[p] > 0) {
                val ending = sim.shieldOn[p] < 60 && (sim.shieldOn[p] / 6) % 2 == 0
                val k = (if (ending) 0.4f else 0.85f) + 0.15f * sin(time * 5f) + (if (sim.invuln[p] > 0) 0.4f else 0f)
                gb.blob(cx, cy, cz, 0.78f, 0x96DCFF, 0.55f * k, Gl3Fx.HALO)
                gb.blob(cx, cy, cz, 0.8f, 0xD2F5FF, 0.5f * k, Gl3Fx.RING)
                for (qn in 0 until 6) { val an = time * 0.8f + qn * 1.047f; gb.blob(cx + cos(an) * 0.45f, cy + sin(an * 0.7f) * 0.3f, cz + sin(an) * 0.45f, 0.09f, 0xC8F0FF, 0.5f * k, Gl3Fx.RING) }
            }
            if (dark) gb.blob(cx, cy, cz, 1.6f, if (p == ION) 0x7FEBFF else 0xD8FF7A, if (local < 0 || p == local) 0.1f else 0.06f, Gl3Fx.BLOB, 0.3f)
        }
        // the energy tether of chained levels without a rope
        if (lv.tether > 0f && !lv.rope && !(sim.phase == Sim.DEAD && sim.cause == Cause.TETHER)) {
            val ax = view.ipx(sim, 0) + Phys.PW / 2; val ay = view.ipy(sim, 0) + Phys.PH * 0.5f; val az = view.ipz(sim, 0)
            val bx = view.ipx(sim, 1) + Phys.PW / 2; val by = view.ipy(sim, 1) + Phys.PH * 0.5f; val bz = view.ipz(sim, 1)
            val k = sim.tetherTension()
            val sag = (1f - k) * 1.2f
            val c = if (k > 0.8f) 0xFF7050 else 0xACF6C6
            var px0 = ax; var py0 = ay; var pz0 = az
            for (i in 1..16) {
                val tt = i / 16f
                val wob = if (k > 0.85f) sin(time * 40f + tt * 20f) * 0.05f else sin(time * 3f + tt * 6f) * 0.04f
                val x = ax + (bx - ax) * tt; val y = ay + (by - ay) * tt + sag * 4 * tt * (1 - tt) + wob; val z = az + (bz - az) * tt
                gb.beam(px0, -py0, pz0, x, -y, z, 0.16f, c, 0.8f, Gl3Fx.HARD_BEAM)
                px0 = x; py0 = y; pz0 = z
            }
        }
        // dust in the air around the focus, catching the light
        if (emit && q.glowHalos && view.particles.rnd() < 0.35f) {
            val pt = view.particles
            pt.add(cam.tx + cam.fwdX * 4f + (pt.rnd() - 0.5f) * 16f, -(cam.ty + (pt.rnd() - 0.5f) * 8f), (pt.rnd() * 2f - 1f) * H, (pt.rnd() - 0.5f) * 0.1f, -0.05f - pt.rnd() * 0.06f, (pt.rnd() - 0.5f) * 0.1f, 4f, 0.025f, world?.style?.accent ?: 0xFFFFFF, 0f, 0, 0.35f)
        }
        // marks the players tapped: rings spreading on the spot and a bobbing arrow above it
        for (pg in view.pings) {
            val c = if (pg.who == ION) 0x7FEBFF else 0xD8FF7A
            val fade = (1f - pg.t / 2.5f).coerceIn(0f, 1f)
            val x = pg.x; val y = -pg.y; val z = pg.z
            for (k in 0 until 3) {
                val ph = (pg.t * 1.2f + k / 3f) % 1f
                gb.blob(x, y, z, 0.2f + ph * 1.2f, c, (1f - ph) * fade * 0.9f, Gl3Fx.RING, 0.8f)
            }
            val bob = sin(pg.t * 8f) * 0.1f
            gb.beam(x, y + 0.35f, z, x, y + 1.05f + bob, z, 0.12f, c, fade * 0.8f, Gl3Fx.HARD_BEAM)
            gb.blob(x, y + 1.15f + bob, z, 0.26f, c, fade, Gl3Fx.BLOB)
            gb.blob(x, y + 1.15f + bob, z + 0.02f, 0.08f, 0xFFFFFF, fade, Gl3Fx.SPARK)
        }
        // rhythm hints: the stretch of floor a hazard sweeps, red while it is dangerous, green while it is clear
        for (si in hintStrips.indices) {
            val st = hintStrips[si]
            val a = st[4]; if (a <= 0f) continue
            val c = if (st[3] > 0.5f) 0xFF5A4A else 0x52F08A
            val hw = ((st[1] - st[0]) / 2f).coerceAtLeast(0.25f)
            val cx = (st[0] + st[1]) / 2f; val y = -st[2] + 0.04f
            gb.flat(cx, y, 0f, hw, H - 0.15f, c, 0.3f * a, Gl3Fx.SHEET, 0.5f)
            for (e in 0..1) { val z = if (e == 0) -H + 0.3f else H - 0.3f; gb.beam(cx - hw, y + 0.02f, z, cx + hw, y + 0.02f, z, 0.08f, c, 0.8f * a, Gl3Fx.HARD_BEAM, 0.7f) }
        }
    }

    /**
     * A laser: one wall of light across the whole band (it kills wherever you cross it, so it must
     * look that way): a dense curtain of beams, hot edges marking where the wall ends, a burning
     * line and sparks where it hits.
     */
    private fun laserFence(pt: Particles3?, sx: Float, sy: Float, ex: Float, ey: Float, time: Float, i: Int) {
        val z0 = -Z3.ZW; val z1 = Z3.ZW
        val fl = 0.9f + 0.1f * sin(time * 30f + i)
        glows.sheet(sx, -sy, ex, -ey, z0, z1, 0xFF3B5C, 0.5f * fl, Gl3Fx.CURTAIN, 0.6f, (time * 0.9f + i * 0.37f) % 1f)
        glows.sheet(sx, -sy, ex, -ey, z0 - 0.15f, z1 + 0.15f, 0xFF3B5C, 0.12f, Gl3Fx.SHEET, 0.4f)
        for (side in 0..1) {
            val z = if (side == 0) z0 + 0.04f else z1 - 0.04f
            glows.beam(sx, -sy, z, ex, -ey, z, 0.3f, 0xFF3B5C, 0.45f, Gl3Fx.BEAM)
            glows.beam(sx, -sy, z, ex, -ey, z, 0.09f, 0xFFB0C0, 1f, Gl3Fx.HARD_BEAM)
        }
        // where it hits: a burning seam across the band
        glows.beam(ex, -ey, z0, ex, -ey, z1, 0.22f * fl, 0xFFD0DA, 0.85f, Gl3Fx.HARD_BEAM)
        glows.beam(ex, -ey, z0, ex, -ey, z1, 0.6f, 0xFF3B5C, 0.35f, Gl3Fx.BEAM)
        if (pt != null && pt.rnd() < 0.6f) pt.add(ex, ey, (pt.rnd() * 2f - 1f) * (Z3.ZW - 0.2f), (pt.rnd() - 0.5f) * 3f, (pt.rnd() - 0.5f) * 3f, (pt.rnd() - 0.5f) * 2f, 0.3f, 0.05f, 0xFF3B5C)
    }

    // ================================================================ colour helpers
    private fun r(c: Int) = ((c shr 16) and 255) / 255f
    private fun g(c: Int) = ((c shr 8) and 255) / 255f
    private fun b(c: Int) = (c and 255) / 255f
    private fun lighten(c: Int, k: Float): Int {
        val rr = ((c shr 16) and 255); val gg = ((c shr 8) and 255); val bb = c and 255
        return ((rr + ((255 - rr) * k).toInt()) shl 16) or ((gg + ((255 - gg) * k).toInt()) shl 8) or (bb + ((255 - bb) * k).toInt())
    }

    /** For the HUD: where a world point (map coordinates) lands on the screen, 0..1. */
    fun project(view: View3D, x: Float, y: Float, z: Float, out: FloatArray) = view.cam.project(x, -y, z, out)

}
