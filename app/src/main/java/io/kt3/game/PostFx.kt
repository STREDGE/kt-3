package io.kt3.game

import android.graphics.BlendMode
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.RenderEffect
import android.graphics.RenderNode
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import kotlin.math.max
import kotlin.math.min

/**
 * "Svyaz-SR": a small GPU post-processing pipeline.
 *
 * The frame is recorded into a hardware layer at an adaptive internal
 * resolution, then upscaled by the GPU and run through:
 *  bright pass -> blur -> screen blend (bloom) -> contrast-adaptive sharpening
 *  -> filmic S-curve + saturation + world tint -> chromatic aberration
 *  -> vignette -> film grain.
 *
 * Android 13+ uses AGSL runtime shaders; Android 12 falls back to colour
 * matrices for the bright pass and grading. If a shader fails to compile,
 * the game silently falls back to plain rendering.
 */
@android.annotation.TargetApi(31)
class PostFx {
    private val scene = RenderNode("kt3-scene").apply { setUseCompositingLayer(true, Paint(Paint.FILTER_BITMAP_FLAG)) }
    private val out = RenderNode("kt3-post")
    private val ui = RenderNode("kt3-ui")
    private var bright: RuntimeShader? = null
    private var grade: RuntimeShader? = null

    /** Internal render scale (0.6..1.0), adjusted automatically to hold the frame rate. */
    var scale = 1f
        private set
    var shaderMode = "GPU"
        private set

    // frame pacing for the adaptive resolution: decided on real FPS per second
    private var winFrames = 0
    private var winTime = 0f
    private var goodWindows = 0

    init {
        if (Build.VERSION.SDK_INT >= 33) {
            try {
                bright = RuntimeShader(BRIGHT_PASS)
                grade = RuntimeShader(GRADE)
                shaderMode = "AGSL"
            } catch (e: Throwable) {
                android.util.Log.w("kt3", "AGSL unavailable, using colour matrices", e)
                bright = null; grade = null
                shaderMode = "GPU"
            }
        }
    }

    /** Feed each frame interval; once per second the internal resolution is adjusted. */
    fun pace(frameMs: Float, refreshHz: Float) {
        // without AGSL there is no sharpening pass, so a lower resolution just looks blurry
        if (grade == null) { scale = 1f; return }
        winFrames++; winTime += frameMs
        if (winTime < 1000f) return
        val fps = winFrames * 1000f / winTime
        winFrames = 0; winTime = 0f
        if (fps < refreshHz * 0.85f && scale > 0.9f) { scale = max(0.9f, scale - 0.05f); goodWindows = 0 }
        else if (fps > refreshHz * 0.95f) { goodWindows++; if (goodWindows >= 2 && scale < 1f) { scale = min(1f, scale + 0.05f); goodWindows = 0 } }
        else goodWindows = 0
    }

    /** Records the world (processed) and the UI (crisp, native resolution) and composites them. */
    /** 0 = no bloom and gentle grade, 1 = soft, 2 = normal. */
    var glow = 2

    fun frame(target: Canvas, w: Int, h: Int, time: Float, tint: Int, draw: (world: Canvas, ui: Canvas) -> Unit) {
        val sw = max(1, (w * scale).toInt()); val sh = max(1, (h * scale).toInt())
        scene.setPosition(0, 0, sw, sh)
        ui.setPosition(0, 0, w, h)
        val rc = scene.beginRecording(sw, sh)
        val uc = ui.beginRecording(w, h)
        try {
            rc.scale(sw / w.toFloat(), sh / h.toFloat())
            draw(rc, uc)
        } finally {
            scene.endRecording()
            ui.endRecording()
        }
        out.setPosition(0, 0, w, h)
        out.setRenderEffect(effect(w, h, time, tint))
        val oc = out.beginRecording(w, h)
        try {
            oc.scale(w / sw.toFloat(), h / sh.toFloat())
            oc.drawRenderNode(scene)
        } finally {
            out.endRecording()
        }
        target.drawRenderNode(out)
        target.drawRenderNode(ui)
    }

    private fun effect(w: Int, h: Int, time: Float, tint: Int): RenderEffect {
        val source = RenderEffect.createOffsetEffect(0f, 0f)
        val strength = when (glow) { 0 -> 0f; 1 -> 0.4f; else -> 1f }
        val b = bright
        val brightPass = if (b != null) {
            b.setFloatUniform("threshold", if (glow == 1) 0.75f else 0.68f)
            b.setFloatUniform("strength", strength)
            RenderEffect.createRuntimeShaderEffect(b, "content")
        } else {
            // keep only bright parts (above ~62% / 70%), scaled by the chosen strength;
            // mirrors the AGSL threshold so Android 12 does not haze everything mid-bright
            val th = if (glow == 1) 0.7f else 0.62f
            val k = 2.2f * strength; val o = -th * 255f * k
            val m = ColorMatrix(floatArrayOf(
                k, 0f, 0f, 0f, o,
                0f, k, 0f, 0f, o,
                0f, 0f, k, 0f, o,
                0f, 0f, 0f, 1f, 0f,
            ))
            RenderEffect.createColorFilterEffect(ColorMatrixColorFilter(m))
        }
        val radius = h * (if (b == null) 0.016f else if (glow == 1) 0.016f else 0.022f)
        val bloom = if (strength <= 0f) source else
            RenderEffect.createBlendModeEffect(source, RenderEffect.createBlurEffect(radius, radius, brightPass, Shader.TileMode.CLAMP), BlendMode.SCREEN)
        val g = grade
        return if (g != null) {
            g.setFloatUniform("size", w.toFloat(), h.toFloat())
            g.setFloatUniform("time", time % 1000f)
            g.setFloatUniform("sharp", if (scale < 0.98f) 0.16f else 0.10f)
            g.setFloatUniform("exposure", 1.05f)
            g.setFloatUniform("intensity", if (glow == 2) 1f else 0.5f)
            g.setFloatUniform("tint", ((tint shr 16) and 255) / 255f, ((tint shr 8) and 255) / 255f, (tint and 255) / 255f)
            RenderEffect.createChainEffect(RenderEffect.createRuntimeShaderEffect(g, "content"), bloom)
        } else {
            val soft = glow < 2
            val cm = ColorMatrix().apply { setSaturation(if (soft) 1.04f else 1.1f) }
            val ct = if (soft) 1.02f else 1.05f; val co = if (soft) -2f else -5f
            val contrast = ColorMatrix(floatArrayOf(
                ct, 0f, 0f, 0f, co,
                0f, ct, 0f, 0f, co,
                0f, 0f, ct, 0f, co,
                0f, 0f, 0f, 1f, 0f,
            ))
            cm.postConcat(contrast)
            RenderEffect.createChainEffect(RenderEffect.createColorFilterEffect(ColorMatrixColorFilter(cm)), bloom)
        }
    }

    companion object {
        private const val BRIGHT_PASS = """
            uniform shader content;
            uniform float threshold;
            uniform float strength;
            half4 main(float2 p) {
                float4 c = content.eval(p);
                float l = max(c.r, max(c.g, c.b));
                float k = smoothstep(threshold, threshold + 0.27, l) * 0.75 * strength;
                return half4(c.rgb * k, 1.0);
            }
        """

        private const val GRADE = """
            uniform shader content;
            uniform float2 size;
            uniform float time;
            uniform float sharp;
            uniform float exposure;
            uniform float intensity;
            uniform float3 tint;

            float3 filmic(float3 x) {
                x = clamp(x, 0.0, 1.0);
                float3 s = x * x * (3.0 - 2.0 * x);
                return max(mix(x, s, 0.45) - 0.015, 0.0) * 1.015;
            }

            float hash(float2 q) {
                return fract(sin(dot(q, float2(12.9898, 78.233))) * 43758.5453);
            }

            half4 main(float2 p) {
                float2 uv = p / size;
                float2 d = uv - 0.5;
                float r2 = dot(d, d);
                float2 ca = d * r2 * 2.5 * intensity;
                float3 c = float3(content.eval(p + ca).r, content.eval(p).g, content.eval(p - ca).b);
                float3 n = content.eval(p + float2(0.0, -1.0)).rgb;
                float3 s = content.eval(p + float2(0.0, 1.0)).rgb;
                float3 e = content.eval(p + float2(1.0, 0.0)).rgb;
                float3 w = content.eval(p + float2(-1.0, 0.0)).rgb;
                float3 mn = min(c, min(min(n, s), min(e, w)));
                float3 mx = max(c, max(max(n, s), max(e, w)));
                float3 amp = sqrt(clamp(min(mn, 1.0 - mx) / max(mx, float3(0.0001)), 0.0, 1.0));
                float3 wt = -amp * sharp;
                c = (c + (n + s + e + w) * wt) / (1.0 + 4.0 * wt);
                float3 graded = filmic(c * exposure);
                c = mix(c, graded, intensity);
                float l = dot(c, float3(0.2126, 0.7152, 0.0722));
                c = mix(float3(l), c, 1.0 + 0.18 * intensity);
                c *= mix(float3(1.0), tint, 0.10 * intensity);
                c *= 1.0 - smoothstep(0.18, 0.75, r2) * 0.5 * intensity;
                c += (hash(floor(p * 0.5) + floor(time * 12.0) * 7.0) - 0.5) * 0.012;
                return half4(clamp(c, 0.0, 1.0), 1.0);
            }
        """
    }
}
