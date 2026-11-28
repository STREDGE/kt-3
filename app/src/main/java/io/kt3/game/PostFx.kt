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
    private var bright: RuntimeShader? = null
    private var grade: RuntimeShader? = null

    /** Internal render scale (0.6..1.0), adjusted automatically to hold the frame rate. */
    var scale = 1f
        private set
    var shaderMode = "GPU"
        private set

    // frame pacing for the adaptive resolution
    private var ema = 0f
    private var goodFrames = 0
    private var cooldown = 0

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

    /** Feed the measured frame interval to adapt the internal resolution. */
    fun pace(frameMs: Float, targetMs: Float) {
        ema = if (ema == 0f) frameMs else ema * 0.9f + frameMs * 0.1f
        if (cooldown > 0) { cooldown--; return }
        if (ema > targetMs * 1.3f && scale > 0.6f) {
            scale = max(0.6f, scale - 0.05f); cooldown = 45; goodFrames = 0
        } else if (ema < targetMs * 1.08f) {
            goodFrames++
            if (goodFrames > 180 && scale < 1f) { scale = min(1f, scale + 0.05f); goodFrames = 0; cooldown = 45 }
        } else goodFrames = 0
    }

    fun frame(target: Canvas, w: Int, h: Int, time: Float, tint: Int, draw: (Canvas) -> Unit) {
        val sw = max(1, (w * scale).toInt()); val sh = max(1, (h * scale).toInt())
        scene.setPosition(0, 0, sw, sh)
        val rc = scene.beginRecording(sw, sh)
        try {
            rc.scale(sw / w.toFloat(), sh / h.toFloat())
            draw(rc)
        } finally {
            scene.endRecording()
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
    }

    private fun effect(w: Int, h: Int, time: Float, tint: Int): RenderEffect {
        val source = RenderEffect.createOffsetEffect(0f, 0f)
        val b = bright
        val brightPass = if (b != null) {
            b.setFloatUniform("threshold", 0.68f)
            RenderEffect.createRuntimeShaderEffect(b, "content")
        } else {
            // keep only bright parts: 2.2 * c - 0.55
            val m = ColorMatrix(floatArrayOf(
                2.4f, 0f, 0f, 0f, -175f,
                0f, 2.4f, 0f, 0f, -175f,
                0f, 0f, 2.4f, 0f, -175f,
                0f, 0f, 0f, 1f, 0f,
            ))
            RenderEffect.createColorFilterEffect(ColorMatrixColorFilter(m))
        }
        val radius = h * 0.022f
        val blur = RenderEffect.createBlurEffect(radius, radius, brightPass, Shader.TileMode.CLAMP)
        val bloom = RenderEffect.createBlendModeEffect(source, blur, BlendMode.SCREEN)
        val g = grade
        return if (g != null) {
            g.setFloatUniform("size", w.toFloat(), h.toFloat())
            g.setFloatUniform("time", time % 1000f)
            g.setFloatUniform("sharp", if (scale < 0.98f) 0.22f else 0.14f)
            g.setFloatUniform("exposure", 1.05f)
            g.setFloatUniform("tint", ((tint shr 16) and 255) / 255f, ((tint shr 8) and 255) / 255f, (tint and 255) / 255f)
            RenderEffect.createChainEffect(RenderEffect.createRuntimeShaderEffect(g, "content"), bloom)
        } else {
            val cm = ColorMatrix().apply { setSaturation(1.18f) }
            val contrast = ColorMatrix(floatArrayOf(
                1.12f, 0f, 0f, 0f, -12f,
                0f, 1.12f, 0f, 0f, -12f,
                0f, 0f, 1.12f, 0f, -12f,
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
            half4 main(float2 p) {
                float4 c = content.eval(p);
                float l = max(c.r, max(c.g, c.b));
                float k = smoothstep(threshold, threshold + 0.27, l) * 0.75;
                return half4(c.rgb * k, 1.0);
            }
        """

        private const val GRADE = """
            uniform shader content;
            uniform float2 size;
            uniform float time;
            uniform float sharp;
            uniform float exposure;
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
                float2 ca = d * r2 * 7.0;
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
                c = filmic(c * exposure);
                float l = dot(c, float3(0.2126, 0.7152, 0.0722));
                c = mix(float3(l), c, 1.18);
                c *= mix(float3(1.0), tint, 0.10);
                c *= 1.0 - smoothstep(0.18, 0.75, r2) * 0.5;
                c += (hash(p + fract(time) * 97.0) - 0.5) * 0.03;
                return half4(clamp(c, 0.0, 1.0), 1.0);
            }
        """
    }
}
