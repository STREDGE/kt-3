package kt3

/**
 * GLSL ES 3.00 programs of the 3D mode. Written for phone GPUs: mediump colour math,
 * highp only for positions, at most 8 point lights in one forward pass, cheap
 * analytic water, a quarter-resolution bloom.
 */
object Shaders3 {
    const val LIT_VS = """#version 300 es
precision highp float;
layout(location=0) in vec3 aPos;
layout(location=1) in vec3 aNor;
layout(location=2) in vec2 aUv;
layout(location=3) in vec4 aCol;
layout(location=4) in vec4 aMat;
uniform mat4 uVP;
uniform mat4 uModel;
uniform mat3 uNormal;
uniform mat4 uShadowVP;
uniform float uTime;
uniform float uScroll;
out vec3 vPos;
out mediump vec3 vNor;
out highp vec2 vUv; // world-scaled (x/2): fp16 would make textures blocky on big levels
out mediump vec4 vCol;
out mediump vec4 vMat;
out vec4 vSh;
void main() {
    vec3 p = aPos;
    float fl = floor(aMat.a * 255.0 + 0.5);
    float mode = floor(fl / 16.0);
    vec2 uv = aUv;
    vec4 wp = uModel * vec4(p, 1.0);
    if (mode == 2.0) {
        // leaves, cloth: sway more towards the tip (uv.y: 0 at the root, 1 at the tip)
        float k = clamp(aUv.y, 0.0, 1.0);
        float w = sin(uTime * 1.9 + wp.x * 1.3 + wp.y * 0.9) * 0.05 + sin(uTime * 3.7 + wp.x * 3.1) * 0.02;
        wp.x += w * k; wp.z += w * 0.6 * k;
    }
    if (mode == 4.0) uv.x += uScroll;
    vPos = wp.xyz;
    vNor = normalize(uNormal * aNor);
    vUv = uv;
    vCol = aCol;
    vMat = aMat;
    vSh = uShadowVP * wp;
    gl_Position = uVP * wp;
}
"""

    const val LIT_FS = """#version 300 es
precision mediump float;
uniform mediump sampler2DArray uAlb;
uniform mediump sampler2DArray uSurf;
uniform highp sampler2DShadow uShadow;
uniform highp vec3 uCam;
uniform vec3 uSunDir;
uniform vec3 uSunCol;
uniform vec3 uSky;
uniform vec3 uGround;
uniform highp vec4 uLPos[8];
uniform vec4 uLCol[8];
uniform int uLN;
uniform vec4 uFog;
uniform highp vec4 uFade;
uniform vec4 uTint;
uniform vec4 uShadowP;
uniform float uExposure;
uniform float uBump;
in highp vec3 vPos;
in vec3 vNor;
in highp vec2 vUv;
in vec4 vCol;
in vec4 vMat;
in highp vec4 vSh;
layout(location=0) out vec4 oCol;

vec3 aces(vec3 x) { return clamp((x * (2.51 * x + 0.03)) / (x * (2.43 * x + 0.59) + 0.14), 0.0, 1.0); }

float bayer(vec2 q) {
    // 4x4 ordered dither threshold in 0..1
    float a = mod(q.x, 2.0), b = mod(q.y, 2.0), c = floor(q.x * 0.5), d = floor(q.y * 0.5);
    float lo = a * 2.0 + b * 3.0 - 4.0 * a * b; // 0,2,3,1 pattern
    float hi = c * 2.0 + d * 3.0 - 4.0 * c * d;
    return (lo * 4.0 + hi + 0.5) / 16.0;
}

float shadowAt(float ndl) {
    if (uShadowP.x < 0.5) return 1.0;
    highp vec3 s = vSh.xyz / vSh.w * 0.5 + 0.5;
    if (s.x <= 0.001 || s.x >= 0.999 || s.y <= 0.001 || s.y >= 0.999 || s.z >= 1.0) return 1.0;
    highp float z = s.z - uShadowP.z * (1.0 + 3.0 * (1.0 - ndl));
    if (uShadowP.w < 2.0) return texture(uShadow, vec3(s.xy, z));
    highp float t = uShadowP.y * 0.75;
    float r = texture(uShadow, vec3(s.xy + vec2(-t, -t), z));
    r += texture(uShadow, vec3(s.xy + vec2(t, -t), z));
    r += texture(uShadow, vec3(s.xy + vec2(-t, t), z));
    r += texture(uShadow, vec3(s.xy + vec2(t, t), z));
    return r * 0.25;
}

void main() {
    // whatever stands between the camera and the hero dissolves in a fine dither
    // (floors below the hero's middle never hide it from a camera above)
    if (uFade.w > 0.0 && vPos.z > 0.25 && !(vNor.y > 0.6 && vPos.y < uFade.y)) {
        highp vec3 ct = uFade.xyz - uCam;
        highp float t = dot(vPos - uCam, ct) / dot(ct, ct);
        if (t > 0.05 && t < 0.9) {
            float d = length(vPos - (uCam + ct * t));
            float keep = max(smoothstep(uFade.w * 0.45, uFade.w, d), smoothstep(0.72, 0.9, t));
            if (bayer(mod(floor(gl_FragCoord.xy), 4.0)) > keep + 0.02) discard;
        }
    }
    float fl = floor(vMat.a * 255.0 + 0.5);
    float mode = floor(fl / 16.0);
    float metal = (fl - mode * 16.0) / 15.0;
    highp vec3 tc = vec3(vUv, floor(vMat.r * 255.0 + 0.5));
    vec4 al = texture(uAlb, tc);
    vec4 sf = texture(uSurf, tc);
    vec3 N = normalize(vNor);
    if (!gl_FrontFacing) N = -N;
    vec3 T = abs(N.y) > 0.9 ? vec3(1.0, 0.0, 0.0) : normalize(cross(vec3(0.0, 1.0, 0.0), N));
    vec3 B = cross(N, T);
    vec2 nxy = (sf.xy * 2.0 - 1.0) * uBump;
    vec3 n = normalize(N + T * nxy.x + B * nxy.y);
    float rough = clamp(vMat.g * (0.55 + 0.6 * sf.z), 0.04, 1.0);
    vec3 base = al.rgb * vCol.rgb * uTint.rgb;
    float ao = vCol.a * mix(1.0, sf.w, 0.85);
    highp vec3 Vh = uCam - vPos;
    vec3 V = normalize(Vh);
    float NdV = max(dot(n, V), 0.0);
    vec3 F0 = mix(vec3(0.04), base, metal);
    vec3 dif = base * (1.0 - metal);
    float shin = exp2(11.0 * (1.0 - rough) + 1.0);
    float sn = (shin + 8.0) * 0.0398;
    float fr = pow(1.0 - NdV, 5.0);
    vec3 Fr = F0 + (1.0 - F0) * fr * (1.0 - rough * 0.7);
    // key light
    float ndl = dot(n, uSunDir);
    float sh = ndl > 0.0 ? shadowAt(ndl) : 0.0;
    vec3 H = normalize(uSunDir + V);
    float spec = pow(max(dot(n, H), 0.0), shin) * sn;
    vec3 col = (dif * max(ndl, 0.0) + Fr * spec * max(ndl, 0.0)) * uSunCol * sh;
    // sky and bounce light
    col += dif * mix(uGround, uSky, n.y * 0.5 + 0.5) * ao;
    vec3 R = reflect(-V, n);
    vec3 env = mix(uGround, uSky * 1.6, R.y * 0.5 + 0.5);
    col += Fr * env * ao * (1.0 - rough * 0.8);
    // point lights
    for (int i = 0; i < 8; i++) {
        if (i >= uLN) break;
        highp vec3 d = uLPos[i].xyz - vPos;
        highp float d2 = dot(d, d);
        float r = uLPos[i].w;
        float f = 1.0 - d2 / (r * r);
        if (f <= 0.0) continue;
        f = f * f / (1.0 + d2 * 0.3);
        vec3 l = vec3(d * inversesqrt(d2));
        float nl = max(dot(n, l), 0.0);
        float sp = pow(max(dot(n, normalize(l + V)), 0.0), shin) * sn;
        col += (dif * nl + Fr * sp * nl) * uLCol[i].rgb * f;
    }
    float em = vMat.b * 4.0;
    highp float dist = length(Vh);
    if (mode == 1.0) {
        // light from inside: a bright heart, a coloured rim
        float k = NdV * NdV;
        col += base * (0.16 + 0.8 * k) * (0.5 + em) + base * pow(1.0 - NdV, 2.0) * 0.5;
    } else if (mode == 3.0) {
        col = base * (0.5 + em);
    } else if (mode == 5.0) {
        col += base * (0.12 + 0.5 * (1.0 - NdV)) + env * fr * 0.8;
    }
    if (mode == 6.0) {
        // the cut face of the rock sinks into shadow near the camera and frames the view
        col *= mix(0.3, 1.0, smoothstep(1.5, 8.0, dist));
    } else if (mode != 3.0) {
        // a soft rim of sky light keeps shapes readable against the dark
        col += (uSky * 1.4 + uSunCol * 0.15) * pow(1.0 - NdV, 4.0) * ao * 0.4 * (1.0 - rough * 0.5);
    }
    if (mode != 3.0) col += base * em;
    col += base * uTint.a;
    float fog = 1.0 - exp(-dist * uFog.a);
    col = mix(col, uFog.rgb, fog * fog * 0.35 + fog * 0.65);
    float lum = dot(col, vec3(0.2126, 0.7152, 0.0722));
    oCol = vec4(aces(col * uExposure), clamp((lum - 0.8) * 0.7, 0.0, 1.0));
}
"""

    const val DEPTH_VS = """#version 300 es
precision highp float;
layout(location=0) in vec3 aPos;
uniform mat4 uVP;
uniform mat4 uModel;
void main() { gl_Position = uVP * (uModel * vec4(aPos, 1.0)); }
"""

    const val DEPTH_FS = """#version 300 es
precision mediump float;
layout(location=0) out vec4 o;
void main() { o = vec4(1.0); }
"""

    /** Glows, beams, sparks and smoke: camera-facing quads built on the CPU each frame. */
    const val GLOW_VS = """#version 300 es
precision highp float;
layout(location=0) in vec3 aPos;
layout(location=1) in vec2 aUv;
layout(location=2) in vec4 aCol;
layout(location=3) in vec4 aExt;
uniform mat4 uVP;
uniform vec3 uCam;
uniform float uFogD;
out mediump vec2 vUv;
out mediump vec4 vCol;
out mediump vec4 vExt;
out mediump float vFog;
void main() {
    vUv = aUv; vCol = aCol; vExt = aExt;
    vFog = exp(-length(aPos - uCam) * uFogD);
    gl_Position = uVP * vec4(aPos, 1.0);
}
"""

    const val GLOW_FS = """#version 300 es
precision mediump float;
in vec2 vUv;
in vec4 vCol;
in vec4 vExt;
in float vFog;
layout(location=0) out vec4 o;
void main() {
    float shape = floor(vExt.r * 255.0 + 0.5);
    vec2 p = vUv * 2.0 - 1.0;
    float a;
    if (shape < 0.5) { float d = dot(p, p); a = max(exp(-d * 4.0) - 0.018, 0.0); }
    else if (shape < 1.5) { a = exp(-p.y * p.y * 7.0) * smoothstep(1.0, 0.75, abs(p.x)); }
    else if (shape < 2.5) { float d = length(p); float q = (d - 0.72) * 7.0; a = exp(-q * q); }
    else if (shape < 3.5) { a = max(1.0 - dot(p, p), 0.0); a *= a; }
    else if (shape < 4.5) { float y2 = p.y * p.y; a = (exp(-y2 * 60.0) * 1.6 + 0.4 * exp(-y2 * 5.0)) * smoothstep(1.0, 0.9, abs(p.x)); }
    else if (shape < 5.5) { float d = dot(p, p); a = smoothstep(1.0, 0.1, d); a *= 0.75 + 0.25 * sin(p.x * 7.0 + p.y * 5.0 + vExt.b * 40.0); }
    else if (shape < 6.5) { float d = length(p); a = smoothstep(1.0, 0.6, d) * (0.35 + 0.65 * smoothstep(0.45, 0.95, d)); }
    else { float d = dot(p, p); a = max(1.0 - d, 0.0); a = a * a * a; }
    a *= vCol.a * vFog;
    o = vec4(vCol.rgb * a, a * vExt.g);
}
"""

    /** Pools: a moving surface seen from above (2.5D water in real 3D) and the glassy front of the volume. */
    const val LIQ_VS = """#version 300 es
precision highp float;
layout(location=0) in vec3 aPos;
layout(location=1) in vec3 aNor;
layout(location=2) in vec2 aUv;
layout(location=3) in vec4 aCol;
layout(location=4) in vec4 aMat;
uniform mat4 uVP;
uniform float uTime;
out vec3 vPos;
out mediump vec3 vNor;
out mediump vec2 vUv;
out mediump vec4 vCol;
out mediump vec4 vMat;
float wave(vec2 q, float t, float amp) {
    return (sin(q.x * 2.3 + q.y * 1.1 - t * 1.7) * 0.035 + sin(q.x * 3.7 - q.y * 2.3 + t * 1.3) * 0.025 + sin((q.x + q.y) * 6.1 - t * 2.9) * 0.012) * amp;
}
void main() {
    vec3 p = aPos;
    float kind = floor(aMat.r * 255.0 + 0.5);
    float spd = kind == 1.0 ? 0.45 : (kind == 2.0 ? 0.35 : 1.0);
    float amp = kind == 1.0 ? 0.6 : 1.0;
    float t = uTime * spd;
    // the surface (and the top edge of the front face) moves with the waves
    if (aNor.y > 0.5 || aUv.y < 0.001) p.y += wave(p.xz, t, amp);
    vPos = p; vNor = aNor; vUv = aUv; vCol = aCol; vMat = aMat;
    gl_Position = uVP * vec4(p, 1.0);
}
"""

    const val LIQ_FS = """#version 300 es
precision mediump float;
uniform highp vec3 uCam;
uniform highp float uTime;
uniform vec3 uSunDir;
uniform vec3 uSky;
uniform vec3 uGround;
uniform vec4 uFog;
uniform highp vec4 uLPos[8];
uniform vec4 uLCol[8];
uniform int uLN;
uniform float uExposure;
in highp vec3 vPos;
in vec3 vNor;
in vec2 vUv;
in vec4 vCol;
in vec4 vMat;
layout(location=0) out vec4 o;
vec3 aces(vec3 x) { return clamp((x * (2.51 * x + 0.03)) / (x * (2.43 * x + 0.59) + 0.14), 0.0, 1.0); }
highp float hsh(highp vec2 p) { return fract(sin(dot(p, vec2(127.1, 311.7))) * 43758.5453); }
void main() {
    float kind = floor(vMat.r * 255.0 + 0.5);
    float spd = kind == 1.0 ? 0.45 : (kind == 2.0 ? 0.35 : 1.0);
    float amp = kind == 1.0 ? 0.6 : 1.0;
    highp float t = uTime * spd;
    // colours: rgb of the vertex is the bright top colour, the deep colour is derived
    vec3 top = vCol.rgb;
    vec3 mid = top * vec3(0.32, 0.45, 0.62) + vec3(0.0, 0.03, 0.08);
    if (kind == 1.0) mid = top * vec3(0.35, 0.5, 0.2);
    if (kind == 2.0) mid = top * vec3(0.35, 0.12, 0.5);
    vec3 deep = mid * 0.18;
    highp vec3 Vh = uCam - vPos;
    vec3 V = normalize(Vh);
    vec3 col;
    float glow = vMat.b * 4.0;
    if (vNor.y > 0.5) {
        highp vec2 q = vPos.xz;
        // analytic normal of the travelling waves
        float c1 = cos(q.x * 2.3 + q.y * 1.1 - t * 1.7), c2 = cos(q.x * 3.7 - q.y * 2.3 + t * 1.3);
        float c3 = cos((q.x + q.y) * 6.1 - t * 2.9), c4 = cos(q.x * 13.0 + q.y * 9.0 - t * 4.7);
        float gx = (0.0805 * c1 + 0.0925 * c2 + 0.0732 * c3 + 0.03 * c4) * amp;
        float gz = (0.0385 * c1 - 0.0575 * c2 + 0.0732 * c3 + 0.022 * c4) * amp;
        vec3 n = normalize(vec3(-gx, 1.0, -gz));
        float ndv = max(dot(n, V), 0.0);
        float fres = 0.03 + 0.97 * pow(1.0 - ndv, 5.0);
        vec3 r = reflect(-V, n);
        vec3 env = mix(uGround, uSky * 1.8, clamp(r.y, 0.0, 1.0));
        float sun = pow(max(dot(r, uSunDir), 0.0), 180.0) * 3.0;
        vec3 spec = vec3(sun);
        for (int i = 0; i < 8; i++) {
            if (i >= uLN) break;
            highp vec3 d = uLPos[i].xyz - vPos;
            float d2 = dot(d, d); float rr = uLPos[i].w;
            float f = 1.0 - d2 / (rr * rr);
            if (f <= 0.0) continue;
            vec3 l = vec3(d * inversesqrt(d2));
            spec += uLCol[i].rgb * pow(max(dot(r, l), 0.0), 90.0) * f * f * 2.0;
        }
        float far = clamp((0.0 - vPos.z) * 0.25 + 0.5, 0.0, 1.0);
        vec3 body = mix(mid * 0.75, deep * 2.0, far * 0.7);
        // slow currents: darker eddies and thin bright veins drifting across
        highp vec2 w = q * vec2(1.3, 2.2);
        float sw = sin(w.x * 2.0 + sin(w.y * 3.0 + t * 0.8) * 1.6 + t * 0.5) * sin(w.y * 2.5 - t * 0.4 + sin(w.x * 1.7) * 1.2);
        body = mix(body, deep * 1.3, smoothstep(-0.2, 0.6, sw) * 0.55);
        col = body * (1.0 - fres) + env * fres * 1.1 + spec;
        col += top * smoothstep(0.8, 0.97, abs(sw)) * (0.22 + glow * 0.7);
        // little sparks of light dancing on the surface
        float sp = c4 * c2;
        col += top * max(sp - 0.7, 0.0) * 1.6;
        col += top * glow * (0.3 + 0.3 * c1);
        // the bright line where the surface meets the glass front and the rock
        col += top * (smoothstep(0.72, 0.9, vPos.z) * 0.55 + smoothstep(-0.95, -1.2, vPos.z) * 0.3);
    } else {
        // the volume seen through its glassy front: absorbs light with depth
        float d = vUv.y;
        float k = 1.0 - exp(-d * (kind == 1.0 ? 3.2 : 2.0));
        col = mix(mid * 0.85, deep, k);
        col += top * exp(-d * 14.0) * 0.75;
        highp float x = vPos.x;
        float ca1 = sin(x * 7.1 + t * 1.3 + 1.8 * sin(x * 2.9 - t * 0.9 + d * 4.0));
        float ca2 = sin(x * 5.3 - t * 1.1 + d * 7.0 + 1.4 * sin(x * 3.7 + t * 0.7));
        float caus = pow(ca1 * ca2, 4.0) * exp(-d * 3.0);
        col += top * caus * 1.1;
        float shaft = pow(0.5 + 0.5 * sin(x * 2.2 + d * 1.6 + t * 0.35), 3.0) * exp(-d * 1.8) * 0.2;
        col += top * shaft;
        if (kind == 0.0) {
            // plasma: threads of charge
            float fil = 0.0;
            for (int q = 0; q < 3; q++) {
                float fq = float(q);
                float ph = x * (7.0 + fq * 2.3) + sin(d * (11.0 + fq * 3.0) + t * (3.0 + fq)) * 1.8 + t * (2.0 + fq * 0.7) + fq * 2.1;
                float v = abs(sin(ph));
                fil += max(1.0 - v / 0.06, 0.0) * (0.5 + 0.5 * sin(t * 9.0 + fq * 4.0 + x * 3.0));
            }
            col += vec3(0.7, 0.85, 1.0) * fil * (1.0 - k * 0.6);
        } else if (kind == 2.0) {
            // stars turning in the dark
            vec2 g = floor(vec2(x * 9.0 + sin(t * 0.3 + d * 2.0) * 0.6, d * 9.0 + t * 0.15));
            float h = hsh(g);
            if (h > 0.93) col += vec3(0.8, 0.6, 1.0) * (0.5 + 0.5 * sin(t * 4.0 + h * 40.0));
        } else {
            float cell = sin(x * 4.3 + t * 0.5) * sin(d * 9.0 - t * 0.6 + x * 1.3);
            col += top * cell * cell * 0.12;
        }
        col += top * glow * 0.35 * exp(-d * 2.0);
    }
    highp float dist = length(Vh);
    float fog = 1.0 - exp(-dist * uFog.a);
    col = mix(col, uFog.rgb, fog);
    float lum = dot(col, vec3(0.2126, 0.7152, 0.0722));
    // drawn opaque: the alpha channel only tells the bloom what glows
    o = vec4(aces(col * uExposure), clamp(lum - 0.5 + glow * 0.15, 0.0, 1.0) * 0.8);
}
"""

    /** The backdrop beyond the cavern: a full-screen triangle at the far plane, only where nothing was drawn. */
    const val SKY_VS = """#version 300 es
precision highp float;
uniform vec3 uR;
uniform vec3 uU;
uniform vec3 uF;
uniform vec2 uTan;
out vec3 vDir;
void main() {
    vec2 p = vec2(gl_VertexID == 1 ? 3.0 : -1.0, gl_VertexID == 2 ? 3.0 : -1.0);
    vDir = uF + p.x * uTan.x * uR + p.y * uTan.y * uU;
    gl_Position = vec4(p, 1.0, 1.0);
}
"""

    const val SKY_FS = """#version 300 es
precision mediump float;
uniform vec3 uHor;
uniform vec3 uTop;
uniform vec3 uLow;
uniform vec3 uAcc;
uniform highp float uTime;
uniform float uKind;
in highp vec3 vDir;
layout(location=0) out vec4 o;
highp float h1(highp float x) { return fract(sin(x * 127.1 + 31.7) * 43758.5453); }
highp float h2(highp vec2 p) { return fract(sin(dot(p, vec2(127.1, 311.7))) * 43758.5453); }
float n1(highp float x) { highp float i = floor(x); float f = fract(x); f = f * f * (3.0 - 2.0 * f); return mix(h1(i), h1(i + 1.0), f); }
/** Sparse points of light on a grid over (azimuth, height): returns brightness. */
float specks(highp vec2 q, float density, float size, float tw) {
    highp vec2 c = floor(q);
    float h = h2(c);
    if (h < 1.0 - density) return 0.0;
    vec2 f = fract(q) - 0.5 - (vec2(h2(c + 7.1), h2(c + 3.3)) - 0.5) * 0.6;
    float d = dot(f, f) / (size * size);
    return max(1.0 - d, 0.0) * (0.55 + 0.45 * sin(uTime * tw + h * 60.0));
}
void main() {
    highp vec3 d = normalize(vDir);
    float y = d.y;
    highp float az = atan(d.x, d.z);
    vec3 col = y > 0.0 ? mix(uHor, uTop, smoothstep(0.0, 0.75, y)) : mix(uHor, uLow, smoothstep(0.0, -0.6, y));
    float bloom = 0.0;
    if (uKind < 0.5) {
        // caves: far rows of stalactites and stalagmites in the haze, shafts of light, glinting crystals
        for (int L = 0; L < 2; L++) {
            float fl = float(L);
            highp float a = az * (9.0 + fl * 7.0) + fl * 17.0;
            float spike = pow(abs(sin(a)), 10.0) * (0.35 + 0.65 * n1(a * 0.37));
            float ceil0 = 0.42 - fl * 0.1 + n1(a * 0.21) * 0.1;
            float floor0 = -0.3 + fl * 0.06 - n1(a * 0.23 + 5.0) * 0.08;
            float sil = max(smoothstep(-0.01, 0.01, y - (ceil0 - spike * 0.3)), smoothstep(0.01, -0.01, y - (floor0 + spike * 0.25)));
            col = mix(col, uHor * (0.62 - fl * 0.22), sil);
        }
        float shaft = pow(max(sin(az * 3.0 + y * 1.8 + 1.3), 0.0), 28.0) * smoothstep(-0.35, 0.45, y);
        col += mix(uAcc, vec3(1.0), 0.6) * shaft * 0.07;
        float s = specks(vec2(az * 26.0, y * 26.0), 0.05, 0.16, 2.3);
        col += uAcc * s * 0.9; bloom += s;
    } else if (uKind < 1.5) {
        // forge: a sea of molten metal far below, chimneys and embers rising
        float p = smoothstep(0.78, 0.86, n1(az * 11.0)) * smoothstep(0.32, 0.28, y - n1(az * 3.0) * 0.1);
        col = mix(col, uHor * 0.45, p);
        float e = specks(vec2(az * 30.0, y * 30.0 - uTime * 1.5), 0.04, 0.12, 9.0) * smoothstep(0.35, -0.5, y);
        col += vec3(1.0, 0.55, 0.2) * e * 1.4; bloom += e;
        col += uLow * smoothstep(-0.05, -0.6, y) * 0.5; bloom += smoothstep(-0.2, -0.7, y) * 0.35;
    } else if (uKind < 2.5) {
        // lab: a far skyline of towers with lit windows, a band of light along the horizon
        highp float a = az * 14.0;
        float hgt = 0.04 + floor(n1(floor(a) * 0.73) * 5.0) * 0.06;
        float tower = step(y, hgt) * step(-0.25, y);
        col = mix(col, uHor * 0.4, tower);
        float win = step(0.72, h2(floor(vec2(az * 160.0, y * 120.0)))) * tower;
        col += uAcc * win * 0.35; bloom += win * 0.3;
        col += uAcc * exp(-abs(y + 0.25) * 40.0) * 0.18;
    } else if (uKind < 3.5) {
        // garden: an evening haze with soft orbs of light and the shapes of giant leaves
        float b = specks(vec2(az * 6.0, y * 6.0 + uTime * 0.05), 0.35, 0.42, 0.7);
        col += uAcc * b * 0.22; bloom += b * 0.25;
        float leaf = smoothstep(0.01, -0.01, 0.38 + 0.12 * sin(az * 5.0 + sin(az * 11.0) * 0.8) - y);
        col = mix(col, uHor * 0.35, leaf);
        float f = specks(vec2(az * 40.0 + uTime * 0.2, y * 40.0), 0.03, 0.14, 4.0);
        col += vec3(1.0, 0.95, 0.6) * f; bloom += f;
    } else {
        // darkness: violet stars and a slow nebula
        float st = specks(vec2(az * 70.0, y * 70.0), 0.03, 0.12, 3.0);
        col += vec3(0.8, 0.7, 1.0) * st; bloom += st;
        float neb = n1(az * 4.0 + y * 3.0) * n1(az * 9.0 - y * 5.0 + 3.0);
        col += uAcc * neb * neb * 0.12;
    }
    o = vec4(col, clamp(bloom, 0.0, 1.0));
}
"""

    const val POST_VS = """#version 300 es
precision highp float;
out vec2 vUv;
void main() {
    vec2 p = vec2(gl_VertexID == 1 ? 3.0 : -1.0, gl_VertexID == 2 ? 3.0 : -1.0);
    vUv = p * 0.5 + 0.5;
    gl_Position = vec4(p, 0.0, 1.0);
}
"""

    /** Bright pass + 4x downsample: only what is marked to glow (alpha) feeds the bloom. */
    const val DOWN_FS = """#version 300 es
precision mediump float;
uniform sampler2D uTex;
uniform vec2 uTexel;
in highp vec2 vUv;
layout(location=0) out vec4 o;
void main() {
    vec4 a = texture(uTex, vUv + uTexel * vec2(-1.0, -1.0));
    vec4 b = texture(uTex, vUv + uTexel * vec2(1.0, -1.0));
    vec4 c = texture(uTex, vUv + uTexel * vec2(-1.0, 1.0));
    vec4 d = texture(uTex, vUv + uTexel * vec2(1.0, 1.0));
    vec3 s = a.rgb * a.a + b.rgb * b.a + c.rgb * c.a + d.rgb * d.a;
    o = vec4(s * 0.25, 1.0);
}
"""

    /** Separable Gaussian, 9 taps in 5 fetches (linear sampling). */
    const val BLUR_FS = """#version 300 es
precision mediump float;
uniform sampler2D uTex;
uniform vec2 uDir;
in highp vec2 vUv;
layout(location=0) out vec4 o;
void main() {
    vec3 c = texture(uTex, vUv).rgb * 0.2270270270;
    c += texture(uTex, vUv + uDir * 1.3846153846).rgb * 0.3162162162;
    c += texture(uTex, vUv - uDir * 1.3846153846).rgb * 0.3162162162;
    c += texture(uTex, vUv + uDir * 3.2307692308).rgb * 0.0702702703;
    c += texture(uTex, vUv - uDir * 3.2307692308).rgb * 0.0702702703;
    o = vec4(c, 1.0);
}
"""

    /** Final image: scene + bloom, colour grade, vignette and a touch of film grain against banding. */
    const val COMP_FS = """#version 300 es
precision mediump float;
uniform sampler2D uScene;
uniform sampler2D uBloom;
uniform sampler2D uBloom2;
uniform float uBloomK;
uniform vec3 uGrade;
uniform highp float uTime;
uniform float uVignette;
uniform vec4 uFlash;
in highp vec2 vUv;
layout(location=0) out vec4 o;
void main() {
    vec3 c = texture(uScene, vUv).rgb;
    vec3 b = texture(uBloom, vUv).rgb * 0.7 + texture(uBloom2, vUv).rgb * 0.8;
    c += b * uBloomK;
    // grade: lift the shadows a little towards the world's tint, keep highlights clean
    float l = dot(c, vec3(0.2126, 0.7152, 0.0722));
    c = mix(c, c * uGrade * 1.15, (1.0 - l) * 0.35);
    c = mix(vec3(l), c, 1.12);
    vec2 q = vUv - 0.5;
    c *= 1.0 - dot(q, q) * uVignette;
    c = mix(c, uFlash.rgb, uFlash.a);
    highp vec2 fc = gl_FragCoord.xy + vec2(uTime * 61.0, uTime * 37.0);
    highp float n = fract(52.9829189 * fract(dot(mod(fc, 512.0), vec2(0.06711056, 0.00583715))));
    c += (n - 0.5) / 255.0;
    o = vec4(clamp(c, 0.0, 1.0), 1.0);
}
"""
}
