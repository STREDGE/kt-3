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

/** Graphics presets of the 3D mode. */
class Quality3(val maxScale: Float, val minScale: Float, val shadow: Int, val pcf: Int, val lights: Int, val bump: Float, val glowHalos: Boolean) {
    companion object {
        /** For weak phones: no shadow map (soft blob shadows instead), fewer lights, lower resolution. */
        val LOW = Quality3(0.62f, 0.45f, 0, 1, 4, 0.7f, false)
        val MEDIUM = Quality3(0.8f, 0.5f, 1024, 1, 6, 1f, true)
        val HIGH = Quality3(1f, 0.6f, 2048, 4, 8, 1f, true)
        /** Settings index: 0 auto, 1 low, 2 medium, 3 high. */
        val NAMES = arrayOf("Авто", "Низкая", "Средняя", "Высокая")
    }
}

/**
 * The 3D renderer: draws the same level, machines and heroes as the 2D renderer, in real 3D
 * behind the hero's shoulder. Forward lighting (sun + sky + up to 8 point lights), a shadow
 * map, glows and particles, a quarter-resolution bloom and a final grade. Everything runs at
 * a dynamic resolution so weak phones keep their frame rate.
 */
class Render3D(private val gl: Gl) {
    private val lit = Prog(gl, Shaders3.LIT_VS, Shaders3.LIT_FS, "lit")
    private val depthP = Prog(gl, Shaders3.DEPTH_VS, Shaders3.DEPTH_FS, "depth")
    private val glowP = Prog(gl, Shaders3.GLOW_VS, Shaders3.GLOW_FS, "glow")
    private val liqP = Prog(gl, Shaders3.LIQ_VS, Shaders3.LIQ_FS, "liquid")
    private val downP = Prog(gl, Shaders3.POST_VS, Shaders3.DOWN_FS, "down")
    private val blurP = Prog(gl, Shaders3.POST_VS, Shaders3.BLUR_FS, "blur")
    private val compP = Prog(gl, Shaders3.POST_VS, Shaders3.COMP_FS, "composite")
    private val skyP = Prog(gl, Shaders3.SKY_VS, Shaders3.SKY_FS, "sky")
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
    private var liquid: Mesh3? = null
    private var farMesh: Mesh3? = null
    private var lvModels: LevelModels3? = null
    private var lockCells = IntArray(0)
    private var springCells = IntArray(0)
    private var fieldCells = IntArray(0)
    private var shockCells = IntArray(0)

    // ---- render targets
    private var sceneFbo = 0; private var sceneTex = 0; private var sceneDepth = 0
    private var sw = 0; private var sh = 0
    private val bloomFbo = IntArray(4); private val bloomTex = IntArray(4)
    private var bw = 0; private var bh = 0
    private var shadowFbo = 0; private var shadowTex = 0; private var shadowSize = 0

    // ---- quality
    /** 0 auto, 1 low, 2 medium, 3 high. */
    var quality = 0
    private var autoLevel = 2
    var scale = 0.8f
    private var slowT = 0f; private var fastT = 0f
    /** Stats of the last frame (tests, debug overlay). */
    var drawCalls = 0; var triangles = 0
    /** Floor stretches of the rhythm hints (x0, x1, floor y, danger 0/1, alpha), filled by the HUD each frame. */
    var hintStrips: List<FloatArray> = emptyList()

    init {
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
        for (p in listOf(lit, depthP, glowP, liqP, downP, blurP, compP, skyP)) gl.deleteProgram(p.id)
    }

    private fun dropLevel() {
        for (c in chunks) c?.free(gl)
        chunks = emptyArray()
        liquid?.free(gl); liquid = null
        farMesh?.free(gl); farMesh = null
        lvModels?.free(gl); lvModels = null
        world = null; level = null
    }

    /** The level of [sim] is built and on the GPU (otherwise the next [draw] takes a while). */
    fun ready(sim: Sim) = level === sim.level && levelDiff == sim.diff

    private fun ensureLevel(sim: Sim) {
        val lv = sim.level
        if (lv === level && sim.diff == levelDiff) return
        dropLevel()
        val w = World3(lv, sim.diff)
        world = w
        chunks = Array(w.chunks.size) { i -> val b = w.chunks[i]; if (b.verts == 0) null else b.upload(gl) }
        val lb = w.liquids()
        liquid = if (lb.verts > 0) lb.upload(gl) else null
        farMesh = if (w.far.verts > 0) w.far.upload(gl) else null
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
        if (sceneFbo != 0) { gl.deleteFramebuffer(sceneFbo); gl.deleteTexture(sceneTex); gl.deleteRenderbuffer(sceneDepth); sceneFbo = 0 }
        for (i in 0 until 4) if (bloomFbo[i] != 0) { gl.deleteFramebuffer(bloomFbo[i]); gl.deleteTexture(bloomTex[i]); bloomFbo[i] = 0 }
        sw = 0; sh = 0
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

    private fun ensureTargets(w: Int, h: Int) {
        if (w == sw && h == sh && sceneFbo != 0) return
        freeTargets()
        sw = w; sh = h
        sceneTex = colorTex(w, h)
        sceneDepth = gl.genRenderbuffer()
        gl.bindRenderbuffer(GL.RENDERBUFFER, sceneDepth)
        gl.renderbufferStorage(GL.RENDERBUFFER, GL.DEPTH_COMPONENT24, w, h)
        sceneFbo = gl.genFramebuffer()
        gl.bindFramebuffer(GL.FRAMEBUFFER, sceneFbo)
        gl.framebufferTexture2D(GL.FRAMEBUFFER, GL.COLOR_ATTACHMENT0, GL.TEXTURE_2D, sceneTex, 0)
        gl.framebufferRenderbuffer(GL.FRAMEBUFFER, GL.DEPTH_ATTACHMENT, GL.RENDERBUFFER, sceneDepth)
        check(gl.checkFramebufferStatus(GL.FRAMEBUFFER) == GL.FRAMEBUFFER_COMPLETE) { "3D: scene target incomplete" }
        bw = max(1, w / 4); bh = max(1, h / 4)
        for (i in 0 until 4) {
            val q = if (i < 2) 1 else 2
            bloomTex[i] = colorTex(max(1, bw / q), max(1, bh / q))
            bloomFbo[i] = gl.genFramebuffer()
            gl.bindFramebuffer(GL.FRAMEBUFFER, bloomFbo[i])
            gl.framebufferTexture2D(GL.FRAMEBUFFER, GL.COLOR_ATTACHMENT0, GL.TEXTURE_2D, bloomTex[i], 0)
        }
        gl.bindFramebuffer(GL.FRAMEBUFFER, 0)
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

    /** Dynamic resolution: drops the render scale when frames take too long, raises it when there is room. */
    private fun adapt(dt: Float, q: Quality3) {
        if (dt <= 0f || dt > 0.25f) return
        if (dt > 0.024f) { slowT += dt; fastT = 0f } else if (dt < 0.0175f) { fastT += dt; slowT = 0f } else { slowT = max(0f, slowT - dt); fastT = max(0f, fastT - dt) }
        if (slowT > 0.6f) {
            slowT = 0f
            if (scale > q.minScale + 0.01f) scale = max(q.minScale, scale - 0.08f)
            else if (quality == 0 && autoLevel > 1) { autoLevel--; scale = preset().maxScale }
        }
        if (fastT > 2.5f) {
            fastT = 0f
            if (scale < q.maxScale - 0.01f) scale = min(q.maxScale, scale + 0.05f)
        }
        scale = scale.coerceIn(q.minScale, q.maxScale)
    }

    // ================================================================ frame
    private val shadowVP = FloatArray(16)
    private val lightView = FloatArray(16); private val lightProj = FloatArray(16)
    private val ident = M4.identity()
    private val mModel = FloatArray(16); private val mNorm = FloatArray(9)
    private val mA = FloatArray(16); private val mB = FloatArray(16); private val mC = FloatArray(16)
    private val tmp4 = FloatArray(4)
    private val boltTmp = FloatArray(64)
    private var depthPass = false

    // the lights of this frame
    private val lPos = FloatArray(32); private val lCol = FloatArray(32); private var lN = 0
    private val candX = FloatArray(96); private val candY = FloatArray(96); private val candZ = FloatArray(96)
    private val candR = FloatArray(96); private val candC = IntArray(96); private val candK = FloatArray(96); private val candS = FloatArray(96)
    private var candN = 0

    private val sun = floatArrayOf(0.22f, 0.78f, 0.58f).also { val l = sqrt(it[0] * it[0] + it[1] * it[1] + it[2] * it[2]); for (i in 0..2) it[i] /= l }

    /**
     * Draws one frame into the current default framebuffer of size [w] x [h].
     * [local] is the hero this screen follows (-1: both on one screen).
     */
    fun draw(view: View3D, sim: Sim, w: Int, h: Int, time: Float, dt: Float, skins: IntArray, local: Int, noDark: Boolean = false) {
        if (w <= 0 || h <= 0) return
        ensureLevel(sim)
        val wd = world ?: return
        val q = preset()
        adapt(dt, q)
        drawCalls = 0; triangles = 0
        val cam = view.cam
        cam.aspect = w / h.toFloat()
        cam.compute()
        cam.extractPlanes()
        val st = wd.style
        val dark = sim.dark && !noDark
        val t = view.t(sim)

        gatherLights(view, sim, time, q.lights, dark, local)

        // ---- shadow map
        val shadowsOn = q.shadow > 0 && !dark
        if (shadowsOn) shadowPass(view, sim, q, time, skins) else freeShadow()

        // ---- the scene
        val tw = max(16, (w * scale).toInt()); val th = max(16, (h * scale).toInt())
        ensureTargets(tw, th)
        gl.bindFramebuffer(GL.FRAMEBUFFER, sceneFbo)
        gl.viewport(0, 0, tw, th)
        val fogC = if (dark) 0x030208 else st.fog
        gl.clearColor(r(fogC), g(fogC), b(fogC), 0f)
        gl.clear(GL.COLOR_BUFFER_BIT or GL.DEPTH_BUFFER_BIT)
        gl.enable(GL.DEPTH_TEST); gl.depthFunc(GL.LEQUAL); gl.depthMask(true)
        gl.enable(GL.CULL_FACE); gl.cullFace(GL.BACK)
        gl.disable(GL.BLEND)

        gl.useProgram(lit.id)
        gl.uniformMatrix4fv(lit.u("uVP"), cam.vp)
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
        gl.uniform4f(lit.u("uFog"), r(fogC), g(fogC), b(fogC), if (dark) 0.06f else st.fogD)
        // what stands between the camera and the hero dissolves
        val fx: Float; val fy: Float; val fr: Float
        if (local >= 0) { val a = view.anim[local]; fx = (if (a.rx.isNaN()) sim.px[local] else a.rx) + Phys.PW / 2; fy = -((if (a.ry.isNaN()) sim.py[local] else a.ry) + Phys.PH * 0.5f); fr = 1.25f }
        else { fx = cam.tx; fy = cam.ty; fr = 2.2f }
        gl.uniform4f(lit.u("uFade"), fx, fy, 0f, fr)
        gl.uniform4f(lit.u("uTint"), 1f, 1f, 1f, 0f)
        gl.uniform4f(lit.u("uShadowP"), if (shadowsOn) 1f else 0f, if (shadowSize > 0) 1f / shadowSize else 0f, 0.0009f, q.pcf.toFloat())
        gl.uniform1f(lit.u("uExposure"), if (dark) 1.25f else 1.05f)
        gl.uniform1f(lit.u("uBump"), q.bump)
        depthPass = false

        // static level
        setModel(ident)
        for (i in chunks.indices) {
            val m = chunks[i] ?: continue
            if (!cam.visible(m.minX, m.minY, m.minZ, m.maxX, m.maxY, m.maxZ)) continue
            m.draw(gl); drawCalls++; triangles += m.count / 3
        }
        farMesh?.let { if (cam.visible(it.minX, it.minY, it.minZ, it.maxX, it.maxY, it.maxZ)) { it.draw(gl); drawCalls++; triangles += it.count / 3 } }
        drawObjects(view, sim, time, t)
        drawHeroes(view, sim, time, skins)

        // pools
        val lq = liquid
        if (lq != null && cam.visible(lq.minX, lq.minY - 0.3f, lq.minZ, lq.maxX, lq.maxY + 0.3f, lq.maxZ)) {
            gl.useProgram(liqP.id)
            gl.uniformMatrix4fv(liqP.u("uVP"), cam.vp)
            gl.uniform1f(liqP.u("uTime"), time % 1000f)
            gl.uniform3f(liqP.u("uCam"), cam.ex, cam.ey, cam.ez)
            gl.uniform3f(liqP.u("uSunDir"), sun[0], sun[1], sun[2])
            gl.uniform3f(liqP.u("uSky"), r(st.sky) * amb, g(st.sky) * amb, b(st.sky) * amb)
            gl.uniform3f(liqP.u("uGround"), r(st.ground) * amb, g(st.ground) * amb, b(st.ground) * amb)
            gl.uniform4f(liqP.u("uFog"), r(fogC), g(fogC), b(fogC), if (dark) 0.06f else st.fogD)
            gl.uniform4fv(liqP.u("uLPos"), 8, lPos)
            gl.uniform4fv(liqP.u("uLCol"), 8, lCol)
            gl.uniform1i(liqP.u("uLN"), lN)
            gl.uniform1f(liqP.u("uExposure"), if (dark) 1.25f else 1.05f)
            gl.disable(GL.CULL_FACE)
            lq.draw(gl); drawCalls++; triangles += lq.count / 3
            gl.enable(GL.CULL_FACE)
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
        gl.depthMask(false); gl.disable(GL.CULL_FACE)
        gl.bindVertexArray(postVao)
        gl.drawArrays(GL.TRIANGLES, 0, 3)
        gl.bindVertexArray(0)
        gl.depthMask(true); gl.enable(GL.CULL_FACE)
        drawCalls++

        // glows, sparks, smoke
        glows.begin(cam)
        if (q.shadow == 0 || dark) blobShadows(view, sim)
        view.particles.emit(glows, false)
        val alphaEnd = glows.count
        addGlows(view, sim, time, t, q, dark, local)
        view.particles.emit(glows, true)
        glows.upload()
        gl.useProgram(glowP.id)
        gl.uniformMatrix4fv(glowP.u("uVP"), cam.vp)
        gl.uniform3f(glowP.u("uCam"), cam.ex, cam.ey, cam.ez)
        gl.uniform1f(glowP.u("uFogD"), (if (dark) 0.06f else st.fogD) * 0.6f)
        gl.depthMask(false); gl.disable(GL.CULL_FACE); gl.enable(GL.BLEND)
        gl.blendFuncSeparate(GL.ONE, GL.ONE_MINUS_SRC_ALPHA, GL.ZERO, GL.ONE)
        glows.draw(0, alphaEnd)
        gl.blendFuncSeparate(GL.ONE, GL.ONE, GL.ONE, GL.ONE)
        glows.draw(alphaEnd, glows.count)
        drawCalls += 2
        gl.depthMask(true); gl.disable(GL.BLEND)
        gl.invalidateFramebuffer(GL.FRAMEBUFFER, GL.DEPTH_ATTACHMENT)

        // ---- bloom and the final image
        gl.disable(GL.DEPTH_TEST)
        gl.bindVertexArray(postVao)
        gl.useProgram(downP.id)
        gl.uniform1i(downP.u("uTex"), 0)
        pass(bloomFbo[0], bw, bh) { gl.bindTexture(GL.TEXTURE_2D, sceneTex); gl.uniform2f(downP.u("uTexel"), 1f / tw, 1f / th) }
        blur(0, 1, bw, bh)
        gl.useProgram(downP.id)
        val bw2 = max(1, bw / 2); val bh2 = max(1, bh / 2)
        pass(bloomFbo[2], bw2, bh2) { gl.bindTexture(GL.TEXTURE_2D, bloomTex[0]); gl.uniform2f(downP.u("uTexel"), 1f / bw, 1f / bh) }
        blur(2, 3, bw2, bh2)

        gl.bindFramebuffer(GL.FRAMEBUFFER, 0)
        gl.viewport(0, 0, w, h)
        gl.useProgram(compP.id)
        gl.activeTexture(GL.TEXTURE0); gl.bindTexture(GL.TEXTURE_2D, sceneTex); gl.uniform1i(compP.u("uScene"), 0)
        gl.activeTexture(GL.TEXTURE0 + 1); gl.bindTexture(GL.TEXTURE_2D, bloomTex[0]); gl.uniform1i(compP.u("uBloom"), 1)
        gl.activeTexture(GL.TEXTURE0 + 2); gl.bindTexture(GL.TEXTURE_2D, bloomTex[2]); gl.uniform1i(compP.u("uBloom2"), 2)
        gl.activeTexture(GL.TEXTURE0)
        gl.uniform1f(compP.u("uBloomK"), if (dark) 1.15f else 0.95f)
        val gs = max(r(st.sky), max(g(st.sky), b(st.sky))).coerceAtLeast(0.01f)
        gl.uniform3f(compP.u("uGrade"), r(st.sky) / gs, g(st.sky) / gs, b(st.sky) / gs)
        gl.uniform1f(compP.u("uTime"), time % 100f)
        gl.uniform1f(compP.u("uVignette"), if (dark) 1.5f else 0.95f)
        gl.uniform4f(compP.u("uFlash"), 1f, 1f, 1f, 0f)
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

    // ================================================================ shadow map
    private fun shadowPass(view: View3D, sim: Sim, q: Quality3, time: Float, skins: IntArray) {
        ensureShadow(q.shadow)
        val cam = view.cam
        // a box around what the camera looks at, snapped to shadow texels so edges do not crawl
        val hx = 15f; val hy = 11f
        val fdx = cam.tx - cam.ex; val fdy = cam.ty - cam.ey
        val fl = sqrt(fdx * fdx + fdy * fdy).coerceAtLeast(1e-3f)
        val cx = cam.tx + fdx / fl * 5f; val cy = cam.ty + fdy / fl * 2f; val cz = 0f
        M4.lookAt(lightView, cx + sun[0] * 30f, cy + sun[1] * 30f, cz + sun[2] * 30f, cx, cy, cz, 0f, 1f, 0f)
        val texel = 2f * hx / q.shadow
        M4.xform(lightView, 0f, 0f, 0f, tmp4)
        val ox = tmp4[0] - floor(tmp4[0] / texel) * texel; val oy = tmp4[1] - floor(tmp4[1] / texel) * texel
        M4.ortho(lightProj, -hx - ox, hx - ox, -hy - oy, hy - oy, 5f, 58f)
        M4.mul(shadowVP, lightProj, lightView)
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
        // static chunks near the camera's focus
        val r = 24f
        for (m in chunks) {
            if (m == null) continue
            if (m.maxX < cx - r || m.minX > cx + r || m.maxY < cy - r || m.minY > cy + r) continue
            m.draw(gl); drawCalls++
        }
        drawObjects(view, sim, time, view.t(sim), shadowOnly = true)
        drawHeroes(view, sim, time, skins)
        depthPass = false
        gl.disable(GL.POLYGON_OFFSET_FILL)
        gl.colorMask(true, true, true, true)
    }

    // ================================================================ lights
    private fun cand(x: Float, y: Float, z: Float, col: Int, k: Float, r: Float, prio: Float = 1f) {
        if (candN >= candX.size || k <= 0.01f) return
        candX[candN] = x; candY[candN] = y; candZ[candN] = z; candC[candN] = col; candK[candN] = k; candR[candN] = r; candS[candN] = prio; candN++
    }

    private fun gatherLights(view: View3D, sim: Sim, time: Float, max: Int, dark: Boolean, local: Int) {
        candN = 0
        val cam = view.cam
        val wd = world!!
        val lv = sim.level
        val tx = cam.tx; val ty = cam.ty
        // the heroes glow
        for (p in 0..1) {
            if (sim.phase == Sim.DEAD && sim.deadWho == p) continue
            val a = view.anim[p]
            val x = (if (a.rx.isNaN()) sim.px[p] else a.rx) + Phys.PW / 2; val y = -((if (a.ry.isNaN()) sim.py[p] else a.ry) + Phys.PH * 0.55f)
            val ch = models.chars[p][0]
            val own = local < 0 || p == local
            if (dark) cand(x, y, 0.9f, if (p == ION) 0xBFEFFF else 0xE8FFC0, if (own) 2.6f else 1.6f, if (own) 7f else 4.5f, 4f)
            else cand(x, y, 0.6f, ch.glow, 0.8f * ch.glowK, 3.2f, 3f)
        }
        // exits
        for (e in lv.exits) cand(e.x + 0.5f, -(e.y + 1.1f), 0.3f, if (e.element == ION) 0x3FD8FF else 0x9BEA4C, 1.6f, 4.5f, 2f)
        // event flashes
        for (f in view.flashes) { val k = f[4] / f[5]; cand(f[0], -f[1], 0.6f, f[3].toRawBits(), 3.5f * k, f[2], 6f) }
        // machines that burn or shine
        val t = view.t(sim)
        for (o in lv.firebars) { val a0 = sim.spinAngle(o, t); for (arm in 0 until min(o.need, 2)) { val a = a0 + arm * 6.2831855f / o.need; val rr = o.range * 0.6f; cand(o.x + cos(a) * rr, -(o.y + sin(a) * rr), 0.4f, 0xFF7A20, 2.2f, 4.5f, 2f) } }
        lv.lasers.forEachIndexed { i, o -> val len = sim.laserLen[i]; if (len > 0f) { val ddx = when (o.dir) { 0 -> 1f; 2 -> -1f; else -> 0f }; val ddy = when (o.dir) { 1 -> 1f; 3 -> -1f; else -> 0f }; val m = 0.5f + len / 2; cand(o.x + 0.5f + ddx * m, -(o.y + 0.5f + ddy * m), 0.4f, 0xFF3B5C, 1.2f, 2.5f + len * 0.3f) } }
        for (i in lv.rockets.indices) if (sim.rkLife[i] > 0) cand(sim.rkX[i], -sim.rkY[i], 0.3f, 0xFFA050, 1.8f, 3.5f, 2f)
        for (i in lv.mines.indices) if (sim.mineT[i] > 0) cand(lv.mines[i].x + 0.5f, -(lv.mines[i].y + 0.7f), 0.3f, 0xFF3030, 1.2f, 2.5f)
        lv.gems.forEachIndexed { i, o -> if ((sim.gems shr i) and 1L == 0L) cand(o.x + 0.5f, -(o.y + 0.5f), 0.3f, if (o.element == ION) 0x3FA8FF else 0x2FD26A, 0.9f, 2.4f, 0.8f) }
        // the level's own lamps
        for ((i, l) in wd.lights.withIndex()) {
            if (abs(l.x - tx) > 26f || abs(l.y - ty) > 18f) continue
            var k = l.k
            if (l.flicker == 1) k *= 0.82f + 0.12f * sin(time * 13f + i * 1.7f) + 0.06f * sin(time * 31f + i)
            else if (l.flicker == 2) k *= 0.85f + 0.15f * sin(time * 1.8f + i * 2.1f)
            if (dark) k *= 0.35f
            cand(l.x, l.y, l.z, l.col, k, l.r, 1f)
        }
        // keep the strongest near the focus
        for (i in 0 until candN) {
            val dx = candX[i] - tx; val dy = candY[i] - ty
            candS[i] = candS[i] * candK[i] * candR[i] / (4f + dx * dx + dy * dy)
        }
        lN = 0
        val used = BooleanArray(candN)
        while (lN < max && lN < 8) {
            var best = -1; var bs = 0f
            for (i in 0 until candN) if (!used[i] && candS[i] > bs) { bs = candS[i]; best = i }
            if (best < 0) break
            used[best] = true
            lPos[lN * 4] = candX[best]; lPos[lN * 4 + 1] = candY[best]; lPos[lN * 4 + 2] = candZ[best]; lPos[lN * 4 + 3] = candR[best]
            val c = candC[best]; val k = candK[best]
            lCol[lN * 4] = r(c) * k; lCol[lN * 4 + 1] = g(c) * k; lCol[lN * 4 + 2] = b(c) * k; lCol[lN * 4 + 3] = 1f
            lN++
        }
    }

    // ================================================================ drawing helpers
    private fun setModel(m: FloatArray) {
        if (depthPass) { gl.uniformMatrix4fv(depthP.u("uModel"), m); return }
        gl.uniformMatrix4fv(lit.u("uModel"), m)
        M4.normal(mNorm, m)
        gl.uniformMatrix3fv(lit.u("uNormal"), mNorm)
    }

    private fun tint(rr: Float, gg: Float, bb: Float, add: Float = 0f) { if (!depthPass) gl.uniform4f(lit.u("uTint"), rr, gg, bb, add) }
    private fun tint(c: Int, add: Float = 0f) = tint(r(c), g(c), b(c), add)
    private fun noTint() = tint(1f, 1f, 1f, 0f)

    private fun mesh(m: Mesh3, model: FloatArray) {
        setModel(model)
        m.draw(gl); drawCalls++; triangles += m.count / 3
    }

    private fun at(m: Mesh3, x: Float, y: Float, z: Float, ry: Float = 0f, rx: Float = 0f, rz: Float = 0f, sx: Float = 1f, sy: Float = 1f, sz: Float = 1f) {
        M4.trs(mModel, x, y, z, ry, rx, rz, sx, sy, sz)
        mesh(m, mModel)
    }

    private fun vis(x: Float, y: Float, r: Float): Boolean = depthPass || world == null || run {
        val cam = worldCam ?: return@run true
        cam.visible(x - r, y - r, -1.6f, x + r, y + r, 1.8f)
    }
    private var worldCam: Cam3? = null

    private fun chColor(ch: Int): Int = if (ch < 0) 0xFFFFFF else Pal.CHANNEL[ch % Pal.CHANNEL.size] and 0xFFFFFF

    // ================================================================ machines and things
    private fun drawObjects(view: View3D, sim: Sim, time: Float, t: Float, shadowOnly: Boolean = false) {
        val lv = sim.level
        val lm = lvModels ?: return
        val md = models
        worldCam = view.cam
        // doors slide into the rock
        lv.doors.forEachIndexed { i, d ->
            if (!sim.doorRect(i, tmp4)) return@forEachIndexed
            val k = 1f - sim.doorOpen[i]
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
        // crates
        lv.boxes.forEachIndexed { i, bx ->
            val x = view.lerpSnap(sim.prevBx[i], sim.bx[i]); val y = view.lerpSnap(sim.prevBy[i], sim.by[i])
            if (!vis(x + bx.w / 2, -(y + bx.h / 2), 1f)) return@forEachIndexed
            at(if (bx.heavy) md.heavy else md.crate, x + bx.w / 2, -(y + bx.h / 2), 0f, sx = bx.w / 0.96f, sy = bx.h / 0.96f, sz = 1f)
        }
        // stalactites
        lv.fallers.forEachIndexed { i, f ->
            val stt = sim.fallState[i]
            val shake = if (stt > 0) sin(time * 90f) * 0.03f else 0f
            val grow = if (stt < -1) ((stt + 242) / 240f).coerceIn(0f, 1f).let { if (it > 0.75f) (it - 0.75f) / 0.25f else 0f } else 1f
            if (grow <= 0f) return@forEachIndexed
            val y0 = if (stt == -1) sim.fallY[i] else f.y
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
            at(md.crumble, cx + 0.5f + sh, -(cy + 0.5f), (Z3.ZF - Z3.ZB) / 2)
        }
        // locked blocks
        for (cell in lockCells) {
            if ((sim.locksOpen shr lv.lockGroup[cell]) and 1L != 0L) continue
            val cx = cell % lv.cols; val cy = cell / lv.cols
            if (!vis(cx + 0.5f, -(cy + 0.5f), 0.8f)) continue
            at(md.lock, cx + 0.5f, -(cy + 0.5f), (Z3.ZF - Z3.ZB) / 2)
        }
        // hazards that move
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
                at(md.arm, o.x, -o.y, 0.05f, rz = -a, sx = o.range)
                at(md.saw, o.x + cos(a) * o.range, -(o.y + sin(a) * o.range), 0.1f, rz = -time * 20f - arm, sx = 1.2f, sy = 1.2f, sz = 1.2f)
            }
        }
        lv.sentries.forEachIndexed { i, o ->
            if (!vis(o.x + 0.5f, -(o.y + 0.5f), 1f)) return@forEachIndexed
            val kick = if (sim.sentT[i] < 8) (1f - sim.sentT[i] / 8f) * 0.12f else 0f
            val a = sim.sentA[i]
            at(md.sentryHead, o.x + 0.5f - cos(a) * kick, -(o.y + 0.5f) + sin(a) * kick, 0f, rz = -a)
        }
        for (i in lv.rockets.indices) if (sim.rkLife[i] > 0) at(md.rocket, sim.rkX[i], -sim.rkY[i], 0f, rz = -sim.rkA[i], rx = time * 6f)
        lv.spinLasers.forEach { o ->
            if (!vis(o.x, -o.y, 1f)) return@forEach
            val a0 = sim.spinAngle(o, t)
            for (bm in 0 until o.need) at(md.emitterHead, o.x, -o.y, 0.05f, rz = -(a0 + bm * 6.2831855f / o.need))
        }
        if (sim.dronesActive) lv.drones.forEachIndexed { i, _ ->
            val cx = sim.droneX(i, t); val cy = sim.droneY(i, t)
            if (!vis(cx, -cy, 0.8f)) return@forEachIndexed
            val bob = sin(time * 3.1f + i) * 0.05f
            var tx = sim.px[0] + Phys.PW / 2
            if (abs(sim.px[1] + Phys.PW / 2 - cx) < abs(tx - cx)) tx = sim.px[1] + Phys.PW / 2
            at(md.drone, cx, -cy + bob, 0f, ry = atan2(tx - cx, 2.5f), rz = sin(time * 0.9f + i * 2f) * 0.12f)
        }
        if (shadowOnly) return
        // mechanisms on the floor
        lv.plates.forEachIndexed { i, o ->
            if (!vis(o.x + o.w / 2, -(o.y + 1f), o.w)) return@forEachIndexed
            at(lm.plateBases[i], o.x, -(o.y + 1f), 0f)
            at(lm.plates[i], o.x, -(o.y + 1f) + if (sim.plateDown[i]) -0.01f else 0.04f, 0f)
        }
        lv.levers.forEachIndexed { i, o ->
            if (!vis(o.x + 0.5f, -(o.y + 1f), 1f)) return@forEachIndexed
            at(md.leverBase, o.x + 0.5f, -(o.y + 1f), 0f)
            at(md.leverHandle, o.x + 0.5f, -(o.y + 1f) + 0.1f, 0f, rz = -view.leverAng.getOrElse(i * 2) { 0f })
        }
        lv.buttons.forEachIndexed { i, o ->
            if (!vis(o.x + 0.5f, -(o.y + 1f), 1f)) return@forEachIndexed
            val on = sim.buttonT[i] > 0
            at(md.buttonBase, o.x + 0.5f, -(o.y + 1f), 0f)
            tint(chColor(o.ch), if (on) 0.6f else 0.05f)
            at(md.buttonCap, o.x + 0.5f, -(o.y + 1f) + 0.08f - (if (on) 0.07f else 0f), 0f)
            noTint()
        }
        lv.fans.forEach { f ->
            if (!vis(f.x + 0.5f, -(f.y + 1f), 1f)) return@forEach
            val on = sim.active(f)
            at(md.fanBlades, f.x + 0.5f, -(f.y + 1f) + 0.2f, 0f, ry = if (on) time * 14f else 0.3f)
        }
        for (cell in springCells) {
            val cx = cell % lv.cols; val cy = cell / lv.cols
            if (!vis(cx + 0.5f, -(cy + 1f), 1f)) continue
            val st = view.springT[cell]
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
        lv.mines.forEachIndexed { i, m ->
            if (sim.mineT[i] < 0) return@forEachIndexed
            if (!vis(m.x + 0.5f, -(m.y + 1f), 1f)) return@forEachIndexed
            at(md.mine, m.x + 0.5f, -(m.y + 1f), 0f)
        }
        lv.keys.forEachIndexed { i, o ->
            val stt = sim.keyState[i]
            if (stt == -2) return@forEachIndexed
            val (cx, cy) = keyPos(view, sim, o, stt, time)
            at(md.key, cx, -cy, 0.1f, ry = time * 1.6f + i, rz = 0.12f * sin(time * 1.7f))
        }
        lv.gems.forEachIndexed { i, o ->
            if ((sim.gems shr i) and 1L != 0L) return@forEachIndexed
            val ghost = (ghostGems shr i) and 1L != 0L
            if (ghost) return@forEachIndexed
            val cx = o.x + 0.5f; val cy = o.y + 0.5f + 0.06f * sin(time * 2.2f + i)
            if (!vis(cx, -cy, 0.6f)) return@forEachIndexed
            tint(if (o.element == ION) 0x3FA8FF else 0x2FD26A, 0.15f + 0.08f * sin(time * 3f + i))
            at(md.gem, cx, -cy, 0f, ry = time * 1.3f + i, sx = 1.15f, sy = 1.15f, sz = 1.15f)
            noTint()
        }
        // checkpoint banners
        lv.checkpoints.forEachIndexed { i, c ->
            val on = (sim.cpFlags shr i) and 1L != 0L
            val rz = view.cpRaise[i]
            val hoist = rz?.let { val e = 1f - (1f - it) * (1f - it) * (1f - it); (1f - e) * 1.2f } ?: 0f
            val mx = c.x + 0.3f; val base = -(c.y + 1f)
            if (!vis(mx, base + 1f, 1.2f)) return@forEachIndexed
            tint(if (on) 0x46D68A else 0x6A6E78, if (on) 0.12f else 0f)
            at(md.banner, mx + 0.04f, base + 1.55f - hoist, -0.3f)
            noTint()
        }
        // the chain of chained levels
        if (lv.rope && lv.tether > 0f) drawChain(view, sim, time)
    }

    var ghostGems = 0L

    private fun keyPos(view: View3D, sim: Sim, o: ObjDef, stt: Int, time: Float): Pair<Float, Float> =
        if (stt >= 0) (view.ipx(sim, stt) + Phys.PW / 2) to (view.ipy(sim, stt) - 0.3f + 0.05f * sin(time * 4f))
        else (o.x + 0.5f) to (o.y + 0.5f + 0.08f * sin(time * 2f))

    // ---- the chain: a catenary of real links, alternating face-on and edge-on
    private val chX = FloatArray(90); private val chY = FloatArray(90)
    private fun drawChain(view: View3D, sim: Sim, time: Float) {
        val ax = view.ipx(sim, 0) + Phys.PW / 2; val ay = view.ipy(sim, 0) + Phys.PH * 0.5f
        val bx = view.ipx(sim, 1) + Phys.PW / 2; val by = view.ipy(sim, 1) + Phys.PH * 0.5f
        val len = sim.chainLen
        val cx = sim.chainCorner[0]; val cy = sim.chainCorner[1]
        if (!cx.isNaN()) {
            val l1 = sqrt((cx - ax) * (cx - ax) + (cy - ay) * (cy - ay)); val l2 = sqrt((bx - cx) * (bx - cx) + (by - cy) * (by - cy))
            val slack = max(0f, len - l1 - l2)
            chainSeg(ax, ay, cx, cy, l1 + slack * l1 / (l1 + l2 + 1e-4f), time, 0)
            chainSeg(cx, cy, bx, by, l2 + slack * l2 / (l1 + l2 + 1e-4f), time, (l1 / 0.2f).toInt())
        } else chainSeg(ax, ay, bx, by, len, time, 0)
    }

    private fun chainSeg(ax: Float, ay: Float, bx: Float, by: Float, len: Float, time: Float, first: Int) {
        val dx = bx - ax; val dy = by - ay
        val d = sqrt(dx * dx + dy * dy).coerceAtLeast(0.01f)
        val sag = sqrt(max(0f, len * len - d * d)) * 0.5f
        val n = (len / 0.2f).toInt().coerceIn(2, 80)
        for (i in 0..n) {
            val tt = i / n.toFloat()
            chX[i] = ax + dx * tt
            chY[i] = min(ay + dy * tt + sag * 4f * tt * (1f - tt) + sin(time * 2f + tt * 6f) * 0.015f * (sag / len), max(ay, by) + Phys.PH * 0.47f)
        }
        for (i in 1..n) {
            val x0 = chX[i - 1]; val y0 = chY[i - 1]; val x1 = chX[i]; val y1 = chY[i]
            val ang = atan2(-(y1 - y0), x1 - x0)
            val seg = sqrt((x1 - x0) * (x1 - x0) + (y1 - y0) * (y1 - y0))
            val s = (seg / 0.2f).coerceIn(0.7f, 1.3f)
            at(models.chainLink, (x0 + x1) / 2, -(y0 + y1) / 2, 0.02f, rz = ang, rx = if ((i + first) % 2 == 0) 0f else PI.toFloat() / 2, sx = s)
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
            val fx = a.rx + Phys.PW / 2; val fy = -(a.ry + Phys.PH)
            if (!vis(fx, fy + 0.5f, 1f)) continue
            val moving = abs(a.vx) > 0.5f
            val face = if (a.face.isNaN()) 1f else a.face
            val yaw = face * a.turn
            val sp = (a.spawnT / 0.45f).coerceIn(0f, 1f)
            val appear = if (sp >= 1f) 1f else 1f + 2.2f * (sp - 1f).let { it * it * it } + 1.2f * (sp - 1f).let { it * it }
            val stretch = (if (!a.grounded) (-a.vy / 40f).coerceIn(-0.12f, 0.15f) else 0f) + a.launch * 0.16f
            val wob = cm.wobble * sin(time * 9f + p) * 0.05f
            val sqx = (1f + a.squash * 0.8f - stretch * 0.6f + wob) * appear * popX
            val sqy = (1f - a.squash + stretch - wob) * appear * popY
            // the body frame: feet on the floor, turned towards where it runs, leaning into the run
            M4.trs(mA, fx, fy, 0f, ry = yaw, rx = a.lean, sx = sqx, sy = sqy, sz = sqx)
            val walk = a.walk
            val sw = sin(walk * PI.toFloat())
            val bobY = if (moving && a.grounded) abs(sw) * 0.045f * cm.bob else 0.012f * sin(time * 2.4f + p) * cm.bob
            for (part in 0 until 6) {
                var rx = 0f; var rz = 0f; var ox = 0f; var oy = 0f; var oz = 0f; var sy = 1f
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
                M4.trs(mB, pv[part * 3] + ox, pv[part * 3 + 1] + oy, pv[part * 3 + 2] + oz, rx = rx, rz = rz, sy = sy)
                M4.mul(partM, mA, mB)
                mesh(cm.parts[part], partM)
            }
        }
    }

    // ================================================================ glows
    private fun blobShadows(view: View3D, sim: Sim) {
        val lv = sim.level
        for (p in 0..1) {
            val a = view.anim[p]
            if (a.rx.isNaN() || (sim.phase == Sim.DEAD && sim.deadWho == p)) continue
            val x = a.rx + Phys.PW / 2; val feet = a.ry + Phys.PH
            val fy = floorBelow(lv, x, feet)
            val hgt = fy - feet
            if (hgt > 5f) continue
            val k = (1f - hgt / 5f)
            glows.flat(x, -fy + 0.015f, 0f, 0.42f * (1f + hgt * 0.1f), 0.32f, 0x000000, 0.55f * k, Gl3Fx.BLOB, 0f)
        }
        lv.boxes.forEachIndexed { i, bx ->
            val x = sim.bx[i] + bx.w / 2; val y = sim.by[i] + bx.h
            val fy = floorBelow(lv, x, y)
            if (fy - y < 3f) glows.flat(x, -fy + 0.015f, 0f, 0.62f, 0.7f, 0x000000, 0.5f, Gl3Fx.BLOB, 0f)
        }
    }

    private fun floorBelow(lv: Level, x: Float, y: Float): Float {
        val cx = floor(x).toInt()
        var cy = floor(y - 0.01f).toInt().coerceAtLeast(-1)
        var n = 0
        while (n < 8) {
            val t = lv.tile(cx, cy)
            if (t == T.SOLID || t == T.ICE || t == T.CONV_L || t == T.CONV_R || t == T.CRUMBLE || t == T.LOCK || t == T.ONEWAY || t == T.FAKE)
                return if (t == T.ONEWAY) cy.toFloat() + 0.0f else cy.toFloat()
            if (T.isPool(t)) return cy + Phys.POOL_TOP
            cy++; n++
        }
        return y + 99f
    }

    private fun addGlows(view: View3D, sim: Sim, time: Float, t: Float, q: Quality3, dark: Boolean, local: Int) {
        val lv = sim.level
        val gb = glows
        val cam = view.cam
        // halos around the level's lamps: light hanging in the air
        if (q.glowHalos) world?.lights?.forEachIndexed { i, l ->
            if (abs(l.x - cam.tx) > 22f || abs(l.y - cam.ty) > 14f) return@forEachIndexed
            val fl = if (l.flicker == 1) 0.85f + 0.15f * sin(time * 13f + i) else 1f
            gb.blob(l.x, l.y, l.z + 0.1f, 0.9f * fl, l.col, (if (dark) 0.12f else 0.22f) * fl, Gl3Fx.BLOB, 0.6f)
        }
        // exits: a vortex of light in the arch
        lv.exits.forEachIndexed { p, e ->
            val col = if (p == ION) 0x3FD8FF else 0x9BEA4C
            val inside = sim.inExit(p)
            val k = if (inside) 1f else 0.55f + 0.1f * sin(time * 2f + p)
            val cx = e.x + 0.5f; val cy = -(e.y + 1.15f); val z = -0.3f
            if (!vis(cx, cy, 2f)) return@forEachIndexed
            val dir = if (p == ION) 1f else -1f
            gb.wall(cx, cy, z, 0.5f, 0.95f, col, 0.55f * k, Gl3Fx.BLOB, 0.7f)
            for (layer in 0..1) for (arm in 0 until 3) {
                val rot = time * (if (layer == 0) 1.1f else 0.6f) * dir + arm * 2.094f + layer
                for (s in 0 until 9) {
                    val tt = s / 8f
                    val rr = 0.08f + tt * 0.9f
                    val an = rot + dir * tt * 3.4f
                    gb.blob(cx + cos(an) * 0.44f * rr, cy + sin(an) * 0.8f * rr, z + 0.02f, (0.09f - tt * 0.05f) * (1f - layer * 0.3f), lighten(col, 0.4f + 0.3f * (1f - tt)), (0.55f - tt * 0.35f) * (0.5f + k) * (1f - layer * 0.4f), Gl3Fx.SPARK)
                }
            }
            val core = 0.2f + 0.05f * sin(time * 3f + p)
            gb.blob(cx, cy, z + 0.05f, core * 2.4f, lighten(col, 0.7f), 0.5f * (0.4f + k), Gl3Fx.BLOB)
            gb.flat(cx, -(e.y + 2f) + 0.02f, -0.1f, 1.2f, 0.8f, col, 0.35f * k, Gl3Fx.BLOB, 0.3f)
            if (inside && sim.exitT > 0) { val f = (sim.exitT / 40f).coerceIn(0f, 1f); gb.wall(cx, -(e.y + 2f) + f * 0.95f, z + 0.1f, 0.45f, f * 0.95f, lighten(col, 0.5f), 0.5f, Gl3Fx.BLOB, 1f) }
        }
        // the calm around flags and exits
        lv.checkpoints.forEachIndexed { i, c ->
            val on = (sim.cpFlags shr i) and 1L != 0L
            val zc = c.x + 0.5f; val base = -(c.y + 1f)
            if (!vis(zc, base, 2f)) return@forEachIndexed
            gb.flat(zc, base + 0.02f, 0f, Sim.SAFE_R, 0.85f, 0x78FFAA, if (on) 0.35f else 0.18f, Gl3Fx.RING, 0.3f)
            gb.flat(zc, base + 0.015f, 0f, Sim.SAFE_R, 0.85f, 0x78FFAA, if (on) 0.12f else 0.05f, Gl3Fx.BLOB, 0.2f)
            if (on) gb.blob(c.x + 0.3f, base + 1.66f, -0.3f, 0.5f, 0xA0FFBE, 0.6f, Gl3Fx.BLOB)
        }
        for (e in lv.exits) gb.flat(e.x + 0.5f, -(e.y + 2f) + 0.02f, 0f, Sim.SAFE_R, 0.85f, 0x78FFAA, 0.2f, Gl3Fx.RING, 0.3f)
        // gems glow, and ghosts of gems already taken
        lv.gems.forEachIndexed { i, o ->
            if ((sim.gems shr i) and 1L != 0L) return@forEachIndexed
            val c = if (o.element == ION) 0x3FA8FF else 0x2FD26A
            val cx = o.x + 0.5f; val cy = -(o.y + 0.5f + 0.06f * sin(time * 2.2f + i))
            if ((ghostGems shr i) and 1L != 0L) { gb.blob(cx, cy, 0f, 0.35f, c, 0.25f, Gl3Fx.HALO); return@forEachIndexed }
            gb.blob(cx, cy, 0f, 0.75f, c, 0.45f, Gl3Fx.BLOB)
            val bucket = (time * 1.7f + i).toInt(); val ph = (time * 1.7f + i) % 1f
            if (hash(bucket, i, 70) > 0.5f) { val s = sin(ph * PI.toFloat()); gb.blob(cx + (hash(bucket, i, 71) - 0.5f) * 0.3f, cy + (hash(bucket, i, 72) - 0.5f) * 0.3f, 0.25f, 0.18f * s, 0xFFFFFF, s, Gl3Fx.SPARK) }
        }
        for (pk in view.pickups) {
            val tt = pk[3] / 0.7f; val e = 1f - (1f - tt) * (1f - tt)
            gb.blob(pk[0], -(pk[1] - 1.4f * e), 0.2f, 0.6f * (1f + 0.6f * e), pk[2].toRawBits(), 0.8f * (1f - tt), Gl3Fx.BLOB)
        }
        // keys
        lv.keys.forEachIndexed { i, o ->
            val stt = sim.keyState[i]; if (stt == -2) return@forEachIndexed
            val (cx, cy) = keyPos(view, sim, o, stt, time)
            gb.blob(cx, -cy, 0.1f, 0.5f, 0xFFC43D, 0.4f, Gl3Fx.BLOB)
        }
        // lasers
        lv.lasers.forEachIndexed { i, o ->
            if (o.blinkOn > 0f && sim.diff != Diff.NORMAL) {
                val w = sim.blinkWarn(o)
                if (w > 0f) gb.blob(o.x + 0.5f, -(o.y + 0.5f), 0.4f, 0.5f, 0xFFD23A, 0.6f * w * (0.5f + 0.5f * sin(time * 40f)), Gl3Fx.RING)
            }
            val len = sim.laserLen[i]
            if (len <= 0f) return@forEachIndexed
            val ddx = when (o.dir) { 0 -> 1f; 2 -> -1f; else -> 0f }; val ddy = when (o.dir) { 1 -> 1f; 3 -> -1f; else -> 0f }
            val sx = o.x + 0.5f + ddx * 0.5f; val sy = o.y + 0.5f + ddy * 0.5f
            val ex = sx + ddx * len; val ey = sy + ddy * len
            laserBeam(view.particles, sx, sy, ex, ey, time, i)
        }
        lv.spinLasers.forEach { o ->
            val a0 = sim.spinAngle(o, t)
            for (bm in 0 until o.need) {
                val a = a0 + bm * 6.2831855f / o.need; val ax = cos(a); val ay = sin(a)
                val len = sim.beamLen(o, a)
                laserBeam(view.particles, o.x + ax * 0.46f, o.y + ay * 0.46f, o.x + ax * len, o.y + ay * len, time, bm)
            }
        }
        // receivers that see their beam
        lv.receivers.forEachIndexed { i, o -> if (sim.recvHit[i]) gb.blob(o.x + 0.5f, -(o.y + 0.5f), 0.4f, 0.8f, chColor(o.ch), 0.6f, Gl3Fx.BLOB) }
        // plates, levers, buttons: their channel lights
        lv.plates.forEachIndexed { i, o -> if (sim.plateDown[i]) gb.flat(o.x + o.w / 2, -(o.y + 1f) + 0.12f, 0f, o.w * 0.7f + 0.3f, 0.8f, chColor(o.ch), 0.35f, Gl3Fx.BLOB, 0.4f) }
        lv.levers.forEachIndexed { i, o -> if (sim.leverOn[i]) gb.blob(o.x + 0.5f, -(o.y + 1f) + 0.2f, 0.35f, 0.4f, chColor(o.ch), 0.5f, Gl3Fx.BLOB) }
        lv.buttons.forEachIndexed { i, o ->
            if (sim.buttonT[i] <= 0) return@forEachIndexed
            val frac = sim.buttonT[i] / (o.time * 60f)
            val c = chColor(o.ch)
            val n = 16
            for (k in 0 until n) {
                val lit = k < frac * n
                val an = PI.toFloat() / 2 - 2 * PI.toFloat() * k / n
                gb.blob(o.x + 0.5f + cos(an) * 0.42f, -(o.y + 1f) + 0.75f + sin(an) * 0.42f, 0.3f, 0.06f, c, if (lit) 0.95f else 0.15f, Gl3Fx.SPARK)
            }
        }
        // fans: the column of moving air
        lv.fans.forEachIndexed { i, f ->
            if (!sim.active(f)) return@forEachIndexed
            val x = f.x + 0.5f; val y0 = -(f.y + 1f) + 0.3f; val top = y0 + lv.fanReach[i]
            for (k in 0 until 3) {
                val ph = ((time * 1.4f + k / 3f) % 1f)
                val yy = y0 + (top - y0) * ph
                gb.flat(x, yy, 0f, 0.45f * (1f + ph * 0.3f), 0.6f, 0xFFFFFF, 0.12f * (1f - ph), Gl3Fx.RING, 0.1f)
            }
            gb.beam(x, y0, 0f, x, top, 0f, 0.9f, 0xFFFFFF, 0.05f, Gl3Fx.BEAM, 0.1f)
        }
        // teleport pads
        lv.teleports.forEach { o ->
            if (o.kind == 3) return@forEach
            if (o.kind == 1 || o.kind == 2) {
                val col = if (o.kind == 1) 0x3FD8FF else 0x9BEA4C
                val cx = o.x + 0.5f; val cy = -(o.y + 0.15f)
                gb.wall(cx, cy, -0.3f, 0.5f, 0.95f, col, 0.45f, Gl3Fx.BLOB, 0.7f)
                for (arm in 0 until 3) for (s in 0 until 8) { val tt = s / 7f; val an = -time * 1.1f + arm * 2.094f - tt * 3.4f; gb.blob(cx + cos(an) * 0.44f * (0.08f + tt * 0.9f), cy + sin(an) * 0.8f * (0.08f + tt * 0.9f), -0.28f, 0.08f - tt * 0.04f, lighten(col, 0.5f), 0.5f - tt * 0.3f, Gl3Fx.SPARK) }
                return@forEach
            }
            val c = Pal.CHANNEL[(o.pair + 4) % Pal.CHANNEL.size] and 0xFFFFFF
            val cx = o.x + 0.5f; val by = -(o.y + 1f) + 0.06f
            for (k in 0 until 3) {
                val ph = ((time * 0.8f + k / 3f) % 1f)
                gb.flat(cx, by + ph * 1.1f, 0f, 0.42f * (1f - ph * 0.4f), 0.42f * (1f - ph * 0.4f), c, 0.7f * (1f - ph), Gl3Fx.RING, 0.8f)
            }
            gb.blobXY(cx, by + 0.6f, 0f, 0.4f, 0.7f, c, 0.3f, Gl3Fx.BLOB)
        }
        // fields that only one of the two may pass
        for (cell in fieldCells) {
            val cx = cell % lv.cols; val cy = cell / lv.cols
            if (!vis(cx + 0.5f, -(cy + 0.5f), 1f)) continue
            val ion = lv.tiles[cell] == T.FIELD_ION
            val c = if (ion) 0x3FD8FF else 0x9BEA4C
            gb.wall(cx + 0.5f, -(cy + 0.5f), 0f, 0.5f, 0.5f, c, 0.16f + 0.05f * sin(time * 3f + cx + cy), Gl3Fx.SMOKE, 0.5f, ((cx * 7 + cy * 3) % 17) / 17f)
            for (k in 0 until 2) {
                val lx = cx + ((k * 0.5f + time * 0.4f + hash(cx, cy, k) * 0.3f) % 1f)
                gb.beam(lx, -cy.toFloat(), 0.02f, lx, -(cy + 1f), 0.02f, 0.08f, c, 0.4f, Gl3Fx.BEAM, 0.8f)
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
            gb.flat(cx + 0.5f, yB, 0f, 0.6f, 0.9f, 0x8CC8FF, 0.5f * a, Gl3Fx.BLOB, 0.8f)
            if (on) for (k in 0 until 3) {
                val seed = (time * 20f).toInt() + k * 7 + cx * 13
                var lx = cx + hash(seed, 1); var ly = yB; var lz = (hash(seed, 9) - 0.5f) * 1.4f
                for (s in 0 until 4) {
                    val nx = lx + (hash(seed, s + 2) - 0.5f) * 0.3f; val ny = ly + 0.13f; val nz = lz + (hash(seed, s + 12) - 0.5f) * 0.2f
                    gb.beam(lx, ly, lz, nx, ny, nz, 0.06f, 0xDCEEFF, 0.9f, Gl3Fx.HARD_BEAM)
                    lx = nx; ly = ny; lz = nz
                }
            }
        }
        // traps about to fire
        for (i in lv.traps.indices) if (sim.trapT[i] in 1..18) { val cell = lv.traps[i]; gb.flat(cell % lv.cols + 0.5f, -(cell / lv.cols + 1f) + 0.09f, 0f, 0.5f, 0.9f, 0xFF5A3C, 0.6f, Gl3Fx.BLOB, 0.8f) }
        // guns: charge, muzzle flash, bolts
        for (s in sim.stX.indices) {
            val ax = sim.stAx[s]; val ay = sim.stAy[s]
            val n = sim.bolts(s, t, boltTmp)
            for (k in 0 until n) {
                val d = boltTmp[k]
                val x = sim.stX[s] + ax * d; val y = sim.stY[s] + ay * d
                if (!vis(x, -y, 0.5f)) continue
                val tail = min(d, 0.8f)
                gb.beam(x, -y, 0f, x - ax * tail, -(y - ay * tail), 0f, 0.22f, 0xFF7828, 0.5f, Gl3Fx.BEAM)
                gb.blob(x, -y, 0f, 0.3f, 0xFF9640, 0.7f, Gl3Fx.BLOB)
                gb.blob(x, -y, 0f, 0.1f, 0xFFF0D0, 1f, Gl3Fx.SPARK)
            }
            val ch = sim.charge(s, t)
            if (ch > 0f) gb.blob(sim.stX[s], -sim.stY[s], 0f, 0.12f + 0.2f * ch, 0xFFAA5A, 0.8f * ch, Gl3Fx.BLOB)
            val age = (t + sim.stPh[s]) % sim.stPer[s]
            if (age < 4f) gb.blob(sim.stX[s] + ax * 0.15f, -(sim.stY[s] + ay * 0.15f), 0f, 0.55f * (1f - age / 4f), 0xFFE6B4, 0.9f, Gl3Fx.BLOB)
        }
        lv.sentries.forEachIndexed { i, o ->
            val cx = o.x + 0.5f; val cy = o.y + 0.5f; val a = sim.sentA[i]
            val ax = cos(a); val ay = sin(a)
            val eye = if (sim.sentSee[i]) 0.4f + 0.6f * (sim.sentT[i] / (o.time * 60f)).coerceIn(0f, 1f) else 0.15f
            gb.blob(cx + ax * 0.14f, -(cy + ay * 0.14f), 0.22f, 0.12f + 0.1f * eye, 0xFF3030, eye, Gl3Fx.BLOB)
            if (!sim.sentSee[i]) return@forEachIndexed
            val len = sim.rayLen(cx + ax * 0.7f, cy + ay * 0.7f, ax, ay, 25f)
            val k = (sim.sentT[i] / (o.time * 60f)).coerceIn(0f, 1f)
            val al = (0.2f + 0.6f * k * k) * (if (k > 0.85f) 0.6f + 0.4f * sin(time * 40f) else 1f)
            gb.beam(cx + ax * 0.62f, -(cy + ay * 0.62f), 0f, cx + ax * (0.7f + len), -(cy + ay * (0.7f + len)), 0f, 0.05f, 0xFF3B5C, al, Gl3Fx.HARD_BEAM)
            gb.blob(cx + ax * (0.7f + len), -(cy + ay * (0.7f + len)), 0f, 0.1f, 0xFFFFFF, al, Gl3Fx.SPARK)
        }
        for (k in sim.sbLife.indices) {
            if (sim.sbLife[k] <= 0) continue
            val x = sim.sbX[k] + sim.sbVX[k] * (view.alpha - 1f); val y = sim.sbY[k] + sim.sbVY[k] * (view.alpha - 1f)
            gb.beam(x, -y, 0f, x - sim.sbVX[k] * 5f, -(y - sim.sbVY[k] * 5f), 0f, 0.08f, 0xFFE6AA, 0.8f, Gl3Fx.HARD_BEAM)
            gb.blob(x, -y, 0f, 0.14f, 0xFFFFFF, 1f, Gl3Fx.SPARK)
        }
        for (i in lv.rockets.indices) {
            if (sim.rkLife[i] <= 0) continue
            val a = sim.rkA[i]; val x = sim.rkX[i] - cos(a) * 0.36f; val y = sim.rkY[i] - sin(a) * 0.36f
            val f = 0.8f + 0.2f * sin(time * 50f + i)
            val ex = x - cos(a) * 0.5f * f; val ey = y - sin(a) * 0.5f * f
            gb.beam(x, -y, 0f, ex, -ey, 0f, 0.22f * f, 0xFF8C32, 0.7f, Gl3Fx.BEAM)
            gb.blob(x, -y, 0f, 0.38f, 0xFFA03C, 0.5f, Gl3Fx.BLOB)
            gb.blob(x, -y, 0f, 0.1f, 0xFFF8E0, 1f, Gl3Fx.SPARK)
        }
        // fire chains
        for (o in lv.firebars) {
            if (!vis(o.x, -o.y, o.range + 0.5f)) continue
            val a0 = sim.spinAngle(o, t)
            for (arm in 0 until o.need) {
                val a = a0 + arm * 6.2831855f / o.need; val ax = cos(a); val ay = sin(a)
                var rr = 0.5f; var qn = 0
                while (rr <= o.range + 0.01f) {
                    val x = o.x + ax * rr; val y = o.y + ay * rr
                    val fl = 0.85f + 0.15f * sin(time * 31f + qn * 2.3f + arm)
                    val tl = kotlin.math.sign(o.dx) * min(0.5f, abs(o.dx) * rr * 0.1f)
                    gb.beam(x, -y, 0f, x + ay * tl, -(y - ax * tl), 0f, 0.32f, 0xFF6E1E, 0.35f, Gl3Fx.BEAM)
                    gb.blob(x, -y, 0f, 0.45f * fl, 0xFF781E, 0.6f, Gl3Fx.BLOB)
                    gb.blob(x, -y, 0.02f, 0.2f, 0xFFF4C8, 1f, Gl3Fx.SPARK)
                    if (view.particles.rnd() < 0.04f) view.particles.add(x, y, 0f, (view.particles.rnd() - 0.5f) * 0.8f, -0.8f - view.particles.rnd(), 0f, 0.6f, 0.035f, 0xFFB040, -0.5f)
                    rr += 0.5f; qn++
                }
            }
        }
        // mines: blinking lamps, the blast radius when armed
        lv.mines.forEachIndexed { i, m ->
            val tt = sim.mineT[i]
            val cx = m.x + 0.5f; val by = -(m.y + 1f)
            if (tt < 0) { gb.flat(cx, by + 0.01f, 0f, 0.6f, 0.6f, 0x000000, 0.6f, Gl3Fx.BLOB, 0f); return@forEachIndexed }
            val armed = tt > 0
            val lamp = if (armed) ((tt / 4) % 2 == 0) else (time * 1.5f + i) % 1f < 0.2f
            gb.blob(cx, by + 0.24f, 0.05f, if (lamp) 0.18f else 0.06f, 0xFF3030, if (lamp) 1f else 0.4f, Gl3Fx.SPARK)
            if (lamp) gb.blob(cx, by + 0.3f, 0.05f, 0.5f, 0xFF2828, 0.45f, Gl3Fx.BLOB)
            if (armed) {
                val k = 1f - tt / Diff.mineFuse(sim.diff).toFloat()
                val r0 = Diff.mineRadius(sim.diff)
                gb.flat(cx, by + 0.03f, 0f, r0, r0 * 0.8f, 0xFF3C28, 0.3f + 0.5f * k, Gl3Fx.RING, 0.6f)
            }
        }
        // drones: a red halo and burning thrusters
        if (sim.dronesActive) lv.drones.forEachIndexed { i, _ ->
            val cx = sim.droneX(i, t); val cy = -sim.droneY(i, t) + sin(time * 3.1f + i) * 0.05f
            if (!vis(cx, cy, 1f)) return@forEachIndexed
            gb.blob(cx, cy, 0f, 0.95f, 0xFF3C3C, 0.35f, Gl3Fx.BLOB)
            gb.blob(cx, cy, 0.25f, 0.2f, 0xFF4632, 0.9f, Gl3Fx.BLOB)
            for (sd in floatArrayOf(-1f, 1f)) gb.beam(cx + sd * 0.3f, cy - 0.2f, 0f, cx + sd * 0.3f, cy - 0.5f - 0.06f * sin(time * 40f + sd), 0f, 0.14f, 0xFFAA5A, 0.8f, Gl3Fx.BEAM)
        }
        // shields and the light of (re)appearing
        for (p in 0..1) {
            val a = view.anim[p]
            if (a.rx.isNaN() || (sim.phase == Sim.DEAD && sim.deadWho == p)) continue
            val cx = a.rx + Phys.PW / 2; val cy = -(a.ry + Phys.PH * 0.5f)
            val sp = (a.spawnT / 0.45f).coerceIn(0f, 1f)
            if (sp < 1f) gb.blob(cx, cy, 0.2f, 0.4f + sp * 1.1f, 0xE6FAFF, 0.9f * (1f - sp), Gl3Fx.BLOB)
            if (sim.shieldOn[p] > 0) {
                val ending = sim.shieldOn[p] < 60 && (sim.shieldOn[p] / 6) % 2 == 0
                val k = (if (ending) 0.4f else 0.85f) + 0.15f * sin(time * 5f) + (if (sim.invuln[p] > 0) 0.4f else 0f)
                gb.blob(cx, cy, 0.1f, 0.78f, 0x96DCFF, 0.55f * k, Gl3Fx.HALO)
                gb.blob(cx, cy, 0.1f, 0.8f, 0xD2F5FF, 0.5f * k, Gl3Fx.RING)
                for (qn in 0 until 6) { val an = time * 0.8f + qn * 1.047f; gb.blob(cx + cos(an) * 0.45f, cy + sin(an) * 0.5f, 0.35f, 0.09f, 0xC8F0FF, 0.5f * k, Gl3Fx.RING) }
            }
            if (dark) gb.blob(cx, cy, 0.3f, 1.6f, if (p == ION) 0x7FEBFF else 0xD8FF7A, if (local < 0 || p == local) 0.1f else 0.06f, Gl3Fx.BLOB, 0.3f)
        }
        // the energy tether of chained levels without a rope
        if (lv.tether > 0f && !lv.rope && !(sim.phase == Sim.DEAD && sim.cause == Cause.TETHER)) {
            val ax = view.ipx(sim, 0) + Phys.PW / 2; val ay = view.ipy(sim, 0) + Phys.PH * 0.5f
            val bx = view.ipx(sim, 1) + Phys.PW / 2; val by = view.ipy(sim, 1) + Phys.PH * 0.5f
            val k = sim.tetherTension()
            val sag = (1f - k) * 1.2f
            val c = if (k > 0.8f) 0xFF7050 else 0xACF6C6
            var px0 = ax; var py0 = ay
            for (i in 1..16) {
                val tt = i / 16f
                val wob = if (k > 0.85f) sin(time * 40f + tt * 20f) * 0.05f else sin(time * 3f + tt * 6f) * 0.04f
                val x = ax + (bx - ax) * tt; val y = ay + (by - ay) * tt + sag * 4 * tt * (1 - tt) + wob
                gb.beam(px0, -py0, 0f, x, -y, 0f, 0.16f, c, 0.8f, Gl3Fx.HARD_BEAM)
                px0 = x; py0 = y
            }
        }
        // dust in the air near the focus, catching the light
        if (q.glowHalos && view.particles.rnd() < 0.25f) {
            val pt = view.particles
            pt.add(cam.tx + (pt.rnd() - 0.5f) * 16f, -(cam.ty + (pt.rnd() - 0.5f) * 8f), (pt.rnd() - 0.4f) * 2f, (pt.rnd() - 0.5f) * 0.1f, -0.05f - pt.rnd() * 0.06f, 0f, 4f, 0.025f, world?.style?.accent ?: 0xFFFFFF, 0f, 0, 0.35f)
        }
        // marks the players tapped: rings spreading on the spot and a bobbing arrow above it
        for (pg in view.pings) {
            val c = if (pg.who == ION) 0x7FEBFF else 0xD8FF7A
            val fade = (1f - pg.t / 2.5f).coerceIn(0f, 1f)
            val x = pg.x; val y = -pg.y
            for (k in 0 until 3) {
                val ph = (pg.t * 1.2f + k / 3f) % 1f
                gb.blob(x, y, 0.3f, 0.2f + ph * 1.2f, c, (1f - ph) * fade * 0.9f, Gl3Fx.RING, 0.8f)
            }
            val bob = sin(pg.t * 8f) * 0.1f
            gb.beam(x, y + 0.35f, 0.3f, x, y + 1.05f + bob, 0.3f, 0.12f, c, fade * 0.8f, Gl3Fx.HARD_BEAM)
            gb.blob(x, y + 1.15f + bob, 0.3f, 0.26f, c, fade, Gl3Fx.BLOB)
            gb.blob(x, y + 1.15f + bob, 0.32f, 0.08f, 0xFFFFFF, fade, Gl3Fx.SPARK)
        }
        // rhythm hints: the stretch of floor a hazard sweeps, red while it is dangerous, green while it is clear
        for (st in hintStrips) {
            val a = st[4]; if (a <= 0f) continue
            val c = if (st[3] > 0.5f) 0xFF5A4A else 0x52F08A
            val hw = ((st[1] - st[0]) / 2f).coerceAtLeast(0.25f)
            val cx = (st[0] + st[1]) / 2f; val y = -st[2] + 0.04f
            gb.flat(cx, y, 0f, hw, 0.8f, c, 0.35f * a, Gl3Fx.BEAM, 0.5f)
            gb.beam(cx - hw, y + 0.02f, 0.86f, cx + hw, y + 0.02f, 0.86f, 0.08f, c, 0.8f * a, Gl3Fx.HARD_BEAM, 0.7f)
        }
    }

    /** A laser beam: a wide red glow, a white-hot core and sparks where it hits the rock. */
    private fun laserBeam(pt: Particles3, sx: Float, sy: Float, ex: Float, ey: Float, time: Float, i: Int) {
        val w = 0.22f + 0.05f * sin(time * 30f + i)
        glows.beam(sx, -sy, 0f, ex, -ey, 0f, w * 1.6f, 0xFF3B5C, 0.45f, Gl3Fx.BEAM)
        glows.beam(sx, -sy, 0f, ex, -ey, 0f, w * 0.5f, 0xFFB0C0, 1f, Gl3Fx.HARD_BEAM)
        glows.blob(ex, -ey, 0f, 0.3f, 0xFFFFFF, 0.9f, Gl3Fx.BLOB)
        if (pt.rnd() < 0.33f) pt.add(ex, ey, 0f, (pt.rnd() - 0.5f) * 3f, (pt.rnd() - 0.5f) * 3f, (pt.rnd() - 0.5f) * 2f, 0.3f, 0.05f, 0xFF3B5C)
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
