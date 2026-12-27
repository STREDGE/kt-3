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
layout(location=5) in vec2 aLm;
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
out highp vec2 vLm;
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
    vLm = aLm;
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
uniform int uSkipL;
uniform vec4 uFog;
uniform highp vec4 uFade;
/** Small dressing dissolves between these distances from the camera (y 0: off). */
uniform highp vec2 uFar;
uniform vec4 uTint;
uniform vec4 uShadowP;
uniform float uExposure;
uniform float uBump;
uniform float uDetail;
uniform float uDetK[16];
uniform highp float uTime;
uniform mediump sampler2D uLmap;
uniform mediump sampler2D uProbe;
uniform float uLM;
uniform highp vec4 uPrb;
in highp vec3 vPos;
in vec3 vNor;
in highp vec2 vUv;
in vec4 vCol;
in vec4 vMat;
in highp vec4 vSh;
in highp vec2 vLm;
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
    // Rotated PCF footprint, four bilinear comparisons covering both axes.
    highp vec2 a = uShadowP.y * vec2(0.96, 0.36);
    highp vec2 b = vec2(-a.y, a.x);
    float r = texture(uShadow, vec3(s.xy + a, z));
    r += texture(uShadow, vec3(s.xy - a, z));
    r += texture(uShadow, vec3(s.xy + b, z));
    r += texture(uShadow, vec3(s.xy - b, z));
    return r * 0.25;
}

// GGX with Schlick-Smith visibility. The view term is shared by every light.
// At grazing angles a rough surface has a wide, dim reflection rather than a white edge.
float specular(vec3 n, vec3 v, vec3 l, float nl, float a2, float k, float viewVis) {
    vec3 h = v + l;
    float nh = max(dot(n, h), 0.0) * inversesqrt(max(dot(h, h), 0.0001));
    float d = 1.0 - nh * nh * (1.0 - a2);
    return min(12.0, a2 * viewVis / max(d * d * mix(nl, 1.0, k), 0.0001));
}

void main() {
    // Capture gradients before any non-uniform discard or material branch.
    highp vec2 ux = dFdx(vUv), uy = dFdy(vUv);
    highp vec3 px = dFdx(vPos), py = dFdy(vPos);
    // whatever stands between the camera and the hero dissolves in a fine dither
    // (floors below the hero's middle never hide it from a camera above)
    if (uFade.w > 0.0 && vPos.z > -3.85 && !(vNor.y > 0.6 && vPos.y < uFade.y)) {
        highp vec3 ct = uFade.xyz - uCam;
        highp float l2 = dot(ct, ct);
        highp float t = dot(vPos - uCam, ct) / l2;
        if (t > 0.0 && t < 1.0) {
            float d = length(vPos - (uCam + ct * t));
            // all the way from the eye; only what touches the hero (a body's depth in front of it) stays
            float near = (1.0 - t) * sqrt(l2);
            float keep = max(smoothstep(uFade.w * 0.45, uFade.w, d), 1.0 - smoothstep(0.35, 0.9, near));
            if (bayer(mod(floor(gl_FragCoord.xy), 4.0)) > keep + 0.02) discard;
        }
    } else if (uFade.w < 0.0) {
        // a hero stays solid; it only thins out when the camera is right inside it
        float keep = smoothstep(0.3, 0.75, length(vPos - uCam));
        if (keep < 1.0 && bayer(mod(floor(gl_FragCoord.xy), 4.0)) > keep) discard;
    }
    if (uFar.y > 0.0) {
        float keep = 1.0 - smoothstep(uFar.x, uFar.y, length(vPos - uCam));
        if (keep < 1.0 && bayer(mod(floor(gl_FragCoord.xy), 4.0)) > keep) discard;
    }
    float fl = floor(vMat.a * 255.0 + 0.5);
    float mode = floor(fl / 16.0);
    float metal = (fl - mode * 16.0) / 15.0;
    float lay = floor(vMat.r * 255.0 + 0.5);
    highp vec3 Vh = uCam - vPos;
    highp float dist = length(Vh);
    vec3 V = Vh / max(dist, 0.001);
    vec3 N = normalize(vNor) * (gl_FrontFacing ? 1.0 : -1.0);
    vec3 T = abs(N.y) > 0.9 ? vec3(1.0, 0.0, 0.0) : normalize(cross(vec3(0.0, 1.0, 0.0), N));
    vec3 B = cross(N, T);
    bool fine = uDetail > 1.0;
    float detail = uDetail * uDetK[int(lay)] * (1.0 - smoothstep(5.5, fine ? 20.0 : 14.0, dist));
    highp vec2 uv = vUv;
    if (fine && uDetK[int(lay)] > 0.0) {
        // Follow each triangle's UV axes, including mirrored sides, rotated machines
        // and curved stone. Flat-colour meshes may have a degenerate UV chart.
        highp vec3 a = cross(py, N), b = cross(N, px);
        highp vec3 tu = a * ux.x + b * uy.x;
        highp vec3 tv = a * ux.y + b * uy.y;
        if (min(dot(tu, tu), dot(tv, tv)) > 1e-14) {
            T = normalize(tu);
            B = cross(N, T);
            if (dot(B, tv) < 0.0) B = -B;
            // One bounded height lookup, in texture units. The silhouette stays fixed.
            if (detail > 0.005 && lay != 5.0 && lay != 9.0 && mode != 2.0 && mode < 7.0) {
                float height = textureGrad(uAlb, vec3(uv, lay), ux, uy).a - 0.5;
                vec2 slope = vec2(dot(V, T), dot(V, B)) / max(dot(N, V), 0.4);
                uv += slope * (height * 0.016 * detail);
            }
        }
    }
    highp vec3 tc = vec3(uv, lay);
    vec4 al = textureGrad(uAlb, tc, ux, uy);
    vec4 sf = textureGrad(uSurf, tc, ux, uy);
    vec2 nxy = (sf.xy * 2.0 - 1.0) * uBump;
    if (detail > 0.01) {
        // A lower frequency on distant shelves keeps the grain above pixel size.
        highp vec3 dc = vec3(uv * 3.17 + vec2(0.37, 0.71), 13.0);
        vec4 ds = textureGrad(uSurf, dc, ux * 3.17, uy * 3.17);
        float grit = textureGrad(uAlb, dc, ux * 3.17, uy * 3.17).r * 2.0 - 1.0;
        nxy += (ds.xy * 2.0 - 1.0) * detail * 0.53;
        al.rgb *= 1.0 + grit * detail * 0.33;
        sf.w *= 1.0 - (1.0 - ds.w) * detail * 0.55;
    }
    vec3 n = normalize(N + T * nxy.x + B * nxy.y);
    // Mip-filtered normal maps have smaller slopes. Widen distant highlights to
    // prevent glitter when the camera or a light moves.
    float footprint = clamp(max(dot(ux, ux), dot(uy, uy)) * 2048.0, 0.0, 1.0);
    float rough = clamp(vMat.g * (0.50 + 0.64 * sf.z), 0.18 + footprint * 0.16, 1.0);
    vec3 base = al.rgb * vCol.rgb * uTint.rgb;
    float ao = vCol.a * mix(1.0, sf.w, 0.85);
    float NdV = clamp(dot(n, V), 0.0, 1.0);
    vec3 F0 = mix(vec3(0.04), base, metal);
    vec3 dif = base * (1.0 - metal);
    float alpha = max(0.09, rough * rough);
    float a2 = alpha * alpha;
    float kVis = (rough + 1.0) * (rough + 1.0) * 0.125;
    float viewVis = 0.07958 / mix(NdV, 1.0, kVis);
    float rim = 1.0 - NdV;
    float fr = rim * rim * rim * rim * rim;
    vec3 Fr = F0 + (1.0 - F0) * fr * (1.0 - rough * 0.7);
    float ndl = max(dot(n, uSunDir), 0.0);
    float sh = ndl > 0.0 ? shadowAt(max(dot(N, uSunDir), 0.0)) : 0.0;
    float spec = specular(n, V, uSunDir, ndl, a2, kVis, viewVis);
    vec3 col = (dif + Fr * spec) * ndl * uSunCol * sh;
    // sky and bounce light
    float occ = 1.0;
    if (uLM > 0.5) {
        // baked in Blender: the sky with everything that hides it, the sun's bounce, lamps and
        // glowing pools; the bumped normal tilts it a little towards the sky or the ground
        vec3 lm = texture(uLmap, vLm).rgb;
        vec3 E = lm * lm * 4.0 * clamp(1.0 + (n.y - N.y) * 0.6, 0.6, 1.4);
        float cav = mix(1.0, sf.w, 0.85) * mix(1.0, vCol.a, 0.3);
        col += dif * E * cav;
        vec3 hg = mix(uGround, uSky, N.y * 0.5 + 0.5);
        occ = clamp(dot(E, vec3(0.3, 0.5, 0.2)) / max(dot(hg, vec3(0.3, 0.5, 0.2)), 0.02), 0.15, 1.0);
        ao = cav * occ;
    } else {
        vec3 pr = vec3(1.0);
        if (uPrb.z > 0.0) {
            // the baked light nearby, for whatever moves: dimmer in caves, warmer by lava
            pr = texture(uProbe, vec2((vPos.x - uPrb.x) * uPrb.z, (-vPos.y - uPrb.y) * uPrb.w)).rgb * 2.0;
            occ = clamp(dot(pr, vec3(0.3, 0.5, 0.2)), 0.2, 1.0);
        }
        col += dif * mix(uGround, uSky, n.y * 0.5 + 0.5) * pr * ao;
        ao *= occ;
    }
    vec3 R = reflect(-V, n);
    vec3 env = mix(uGround, uSky * 1.6, R.y * 0.5 + 0.5);
    if (fine && rough < 0.84 && uPrb.z > 0.0) {
        // Sample the baked radiance in the reflected direction. This keeps polished
        // metal and ice in the palette of their surroundings without a cube-map pass.
        highp vec2 probeUV = (vec2(vPos.x, -vPos.y) - uPrb.xy) * uPrb.zw;
        probeUV += vec2(R.x, -R.y) * uPrb.zw * (2.8 - 1.8 * rough);
        vec3 local = textureLod(uProbe, probeUV, 0.0).rgb * 2.0;
        env *= mix(vec3(1.0), local, (1.0 - rough) * 0.85);
    }
    // A broad sky reflection and a narrow horizon band give hard edges definition.
    float band = max(0.0, 1.0 - abs(R.y - 0.22) * 3.2);
    env += uSunCol * (band * band * (1.0 - rough) * (0.13 + metal * 0.4));
    col += Fr * env * ao * (1.0 - rough * 0.8);
    // point lights
    for (int i = 0; i < 8; i++) {
        if (i >= uLN) break;
        if (i == uSkipL) continue; // a hero's own glow lights the world around it, not itself
        highp vec3 d = uLPos[i].xyz - vPos;
        highp float d2 = dot(d, d);
        float r = uLPos[i].w;
        float f = 1.0 - d2 / (r * r);
        if (f <= 0.0) continue;
        f = f * f / (1.0 + d2 * 0.3);
        vec3 l = vec3(d * inversesqrt(max(d2, 0.0001)));
        float nl = dot(n, l);
        if (nl <= 0.0) continue;
        float sp = specular(n, V, l, nl, a2, kVis, viewVis);
        // (w = 0: a lamp already in the baked light, only its highlight is added)
        col += (dif * nl * uLCol[i].w + Fr * sp * nl) * uLCol[i].rgb * f;
    }
    if (fine && mode < 7.0 && mode != 3.0) {
        // Deep crevices absorb more indirect light. Keep glowing surfaces legible.
        col *= mix(1.0, sf.w * sf.w, min(0.34, detail * 0.32));
        if (uFade.w < 0.0) {
            // Soft wrap on character silhouettes. Preserve facial markings.
            float wrap = max(0.0, 0.45 - dot(N, uSunDir));
            col += base * (uSky + uGround) * (0.22 * wrap + 0.52 * rim * rim);
        }
    }
    float em = vMat.b * 4.0;
    if (mode == 1.0) {
        // light from inside: a bright heart, a deeper rim — kept short of white, so the colour
        // and the shape (eyes, face) stay readable instead of burning out into a blob
        float k = NdV * NdV;
        col += base * (0.12 + 0.55 * k) * (0.45 + em) + base * pow(1.0 - NdV, 2.0) * 0.35;
    } else if (mode == 3.0) {
        col = base * (0.5 + em);
    } else if (mode == 5.0) {
        col += base * (0.07 + 0.28 * (1.0 - NdV)) + env * fr * 0.45;
    } else if (mode == 7.0) {
        // far water: crossing ripples (calmer with distance), the horizon mirrored, the sun's path
        highp vec2 q = vPos.xz;
        highp float t = uTime;
        vec2 g = vec2(cos(q.x * 0.45 + q.y * 0.21 + t * 0.9) + 0.6 * cos(q.x * 1.3 - q.y * 0.7 + t * 1.7),
                      cos(q.y * 0.52 - q.x * 0.17 + t * 0.8) + 0.6 * cos(q.y * 1.1 + q.x * 0.9 - t * 1.4));
        g *= 0.07 / (1.0 + dist * 0.025);
        vec3 wn = normalize(vec3(g.x, 1.0, g.y));
        vec3 wr = reflect(-V, wn);
        float wf = 0.04 + 0.96 * pow(1.0 - max(dot(wn, V), 0.0), 5.0);
        vec3 mirror = mix(uFog.rgb * 1.25, uSky * 0.9, smoothstep(0.02, 0.45, wr.y));
        float sd = max(dot(wr, uSunDir), 0.0);
        col = base * (0.3 + em) + mirror * wf * 0.85 + uSunCol * (pow(sd, 400.0) * 3.0 + pow(sd, 24.0) * 0.18 * wf);
    } else if (mode == 8.0) {
        // lava: plates of dark crust drifting on the melt at two scales; the cracks between
        // them glow, wider and hotter (towards yellow) where the crust has thinned, and the
        // lake breathes slowly
        highp vec2 q = vPos.xz;
        highp vec2 l1 = q * 0.045 + fract(vec2(0.0021, 0.0013) * uTime);
        highp vec2 l2 = mat2(0.8, 0.6, -0.6, 0.8) * q * 0.115 + fract(vec2(-0.0017, 0.0029) * uTime);
        float eA = 1.0 - texture(uSurf, vec3(l1, 14.0)).w;
        float eB = 1.0 - texture(uSurf, vec3(l2, 14.0)).w;
        float hA = texture(uAlb, vec3(l1 * 0.37 + 0.21, 14.0)).a;
        float hB = texture(uAlb, vec3(l2, 14.0)).a;
        // where the crust has thinned the cracks open wide, and in the hottest spots it is gone
        float thin = smoothstep(0.3, 0.62, hA);
        float open = smoothstep(0.52, 0.7, hA);
        float melt = max(open, max(smoothstep(0.72 - 0.5 * thin, 1.0, eA), smoothstep(0.9 - 0.45 * thin, 1.0, eB) * 0.85));
        float pulse = 0.82 + 0.18 * sin(uTime * 0.6 + q.x * 0.21 + q.y * 0.13);
        vec3 hot = base * (1.15 + em * 0.5) * pulse + vec3(0.6, 0.32, 0.05) * (melt * thin) * pulse;
        // the crust: dark slag, plate by plate a little different, glowing red near the cracks
        vec3 crust = vec3(0.07, 0.052, 0.046) * (0.7 + 0.6 * hB) * (mix(uGround, uSky, 0.6) + uSunCol * max(ndl, 0.0) * sh) * ao;
        crust += base * (0.05 + 0.3 * max(eA, eB) * (0.3 + thin)) * pulse;
        col = mix(crust, hot, smoothstep(0.2, 0.7, melt));
    }
    if (mode >= 7.0) {
        // (water and lava are finished above)
    } else if (mode == 6.0) {
        // the cut face of the rock sinks into shadow near the camera and frames the view
        col *= mix(0.3, 1.0, smoothstep(1.5, 8.0, dist));
    } else if (mode != 3.0) {
        // a soft rim of sky light keeps shapes readable against the dark
        col += (uSky * 1.4 + uSunCol * 0.15) * pow(1.0 - NdV, 4.0) * ao * 0.4 * (1.0 - rough * 0.5);
    }
    if (mode != 3.0 && mode != 1.0 && mode < 7.0) col += base * em;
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
    else if (shape < 1.5) { a = exp(-p.y * p.y * 7.0) * (1.0 - smoothstep(0.75, 1.0, abs(p.x))); }
    else if (shape < 2.5) { float d = length(p); float q = (d - 0.72) * 7.0; a = exp(-q * q); }
    else if (shape < 3.5) { a = max(1.0 - dot(p, p), 0.0); a *= a; }
    else if (shape < 4.5) { float y2 = p.y * p.y; a = (exp(-y2 * 60.0) * 1.6 + 0.4 * exp(-y2 * 5.0)) * (1.0 - smoothstep(0.9, 1.0, abs(p.x))); }
    else if (shape < 5.5) { float d = dot(p, p); a = (1.0 - smoothstep(0.1, 1.0, d)); a *= 0.75 + 0.25 * sin(p.x * 7.0 + p.y * 5.0 + vExt.b * 40.0); }
    else if (shape < 6.5) { float d = length(p); a = (1.0 - smoothstep(0.6, 1.0, d)) * (0.35 + 0.65 * smoothstep(0.45, 0.95, d)); }
    else if (shape < 7.5) { float d = dot(p, p); a = max(1.0 - d, 0.0); a = a * a * a; }
    else if (shape < 8.5) { a = (1.0 - smoothstep(0.8, 1.0, abs(p.x))) * (1.0 - smoothstep(0.7, 1.0, abs(p.y))); }
    else {
        // laser wall: 18 beams across the band over an even glow, pulses running along them;
        // where the beams get finer than the pixels they blend into the glow instead of shimmering
        float q = vUv.y * 18.0;
        float c = fract(q) - 0.5;
        float line = exp(-c * c * 70.0);
        line = mix(line, 0.3, smoothstep(0.3, 0.7, fwidth(q)));
        float run = 0.5 + 0.5 * sin(vUv.x * 14.0 - vExt.b * 6.2831853);
        float edge = smoothstep(0.0, 0.025, vUv.y) * (1.0 - smoothstep(0.975, 1.0, vUv.y)) * smoothstep(0.0, 0.02, vUv.x) * (1.0 - smoothstep(0.98, 1.0, vUv.x));
        a = (0.3 + 0.75 * line + 0.25 * run * (0.4 + line)) * edge;
    }
    a *= vCol.a * vFog;
    o = vec4(vCol.rgb * a, a * vExt.g);
}
"""

    /**
     * Frame generation: the static world again, with its colour taken from the last real frame.
     * The geometry (and so the depth) is that of this frame; leaves and pools move as on a real
     * frame, each point sampled where it was then.
     */
    const val REPRO_VS = """#version 300 es
precision highp float;
layout(location=0) in vec3 aPos;
layout(location=1) in vec3 aNor;
layout(location=2) in vec2 aUv;
layout(location=4) in vec4 aMat;
uniform mat4 uVP;
uniform mat4 uVP0;
uniform float uTime;
uniform float uTime0;
uniform float uLiq;
out vec3 vPos;
out mediump vec3 vNor;
out vec4 vSrc;
float wave(vec2 q, float t, float amp) {
    return (sin(q.x * 2.3 + q.y * 1.1 - t * 1.7) * 0.035 + sin(q.x * 3.7 - q.y * 2.3 + t * 1.3) * 0.025 + sin((q.x + q.y) * 6.1 - t * 2.9) * 0.012) * amp;
}
vec3 at(float time) {
    vec3 p = aPos;
    if (uLiq > 0.5) {
        float kind = floor(aMat.r * 255.0 + 0.5);
        float spd = kind == 1.0 ? 0.45 : (kind == 2.0 ? 0.35 : 1.0);
        float amp = kind == 1.0 ? 0.6 : 1.0;
        if (aNor.y > 0.5 || aUv.y < 0.001) p.y += wave(p.xz, time * spd, amp);
    } else {
        float fl = floor(aMat.a * 255.0 + 0.5);
        if (floor(fl / 16.0) == 2.0) {
            float k = clamp(aUv.y, 0.0, 1.0);
            float w = sin(time * 1.9 + p.x * 1.3 + p.y * 0.9) * 0.05 + sin(time * 3.7 + p.x * 3.1) * 0.02;
            p.x += w * k; p.z += w * 0.6 * k;
        }
    }
    return p;
}
void main() {
    vec3 p = at(uTime);
    vPos = p;
    vNor = aNor;
    vSrc = uVP0 * vec4(at(uTime0), 1.0);
    gl_Position = uVP * vec4(p, 1.0);
}
"""

    const val REPRO_FS = """#version 300 es
precision mediump float;
uniform highp sampler2D uStatic;
uniform highp vec2 uExactOffset;
uniform highp vec2 uSize;
uniform highp vec3 uCam;
uniform highp vec4 uFade;
/** Small dressing dissolves between these distances from the camera (y 0: off). */
uniform highp vec2 uFar;
in highp vec3 vPos;
in vec3 vNor;
in highp vec4 vSrc;
layout(location=0) out vec4 o;
float bayer(vec2 q) {
    float a = mod(q.x, 2.0), b = mod(q.y, 2.0), c = floor(q.x * 0.5), d = floor(q.y * 0.5);
    float lo = a * 2.0 + b * 3.0 - 4.0 * a * b;
    float hi = c * 2.0 + d * 3.0 - 4.0 * c * d;
    return (lo * 4.0 + hi + 0.5) / 16.0;
}
void main() {
    // the same dissolve as the lit pass
    if (uFade.w > 0.0 && vPos.z > -3.85 && !(vNor.y > 0.6 && vPos.y < uFade.y)) {
        highp vec3 ct = uFade.xyz - uCam;
        highp float l2 = dot(ct, ct);
        highp float t = dot(vPos - uCam, ct) / l2;
        if (t > 0.0 && t < 1.0) {
            float d = length(vPos - (uCam + ct * t));
            // all the way from the eye; only what touches the hero (a body's depth in front of it) stays
            float near = (1.0 - t) * sqrt(l2);
            float keep = max(smoothstep(uFade.w * 0.45, uFade.w, d), 1.0 - smoothstep(0.35, 0.9, near));
            if (bayer(mod(floor(gl_FragCoord.xy), 4.0)) > keep + 0.02) discard;
        }
    }
    if (uFar.y > 0.0) {
        float keep = 1.0 - smoothstep(uFar.x, uFar.y, length(vPos - uCam));
        if (keep < 1.0 && bayer(mod(floor(gl_FragCoord.xy), 4.0)) > keep) discard;
    }
    // A real frame already lines up with the cached centre, including the MSAA
    // resolve. Preserve it exactly; only interpolated frames need reconstruction.
    if (uExactOffset.x >= 0.0) {
        o = texelFetch(uStatic, ivec2(gl_FragCoord.xy + uExactOffset), 0);
        return;
    }
    // Catmull-Rom from five bilinear taps for the intermediate frame.
    highp vec2 sp = (vSrc.xy / vSrc.w * 0.5 + 0.5) * uSize;
    highp vec2 t1 = floor(sp - 0.5) + 0.5;
    highp vec2 f = sp - t1;
    highp vec2 w0 = f * (-0.5 + f * (1.0 - 0.5 * f));
    highp vec2 w1 = 1.0 + f * f * (-2.5 + 1.5 * f);
    highp vec2 w2 = f * (0.5 + f * (2.0 - 1.5 * f));
    highp vec2 w3 = f * f * (-0.5 + 0.5 * f);
    highp vec2 w12 = w1 + w2;
    highp vec2 inv = 1.0 / uSize;
    highp vec2 p0 = (t1 - 1.0) * inv, p3 = (t1 + 2.0) * inv, p12 = (t1 + w2 / w12) * inv;
    highp float ka = w12.x * w0.y, kb = w0.x * w12.y, kc = w12.x * w12.y, kd = w3.x * w12.y, ke = w12.x * w3.y;
    vec4 c = texture(uStatic, vec2(p12.x, p0.y)) * ka + texture(uStatic, vec2(p0.x, p12.y)) * kb
           + texture(uStatic, p12) * kc + texture(uStatic, vec2(p3.x, p12.y)) * kd + texture(uStatic, vec2(p12.x, p3.y)) * ke;
    o = clamp(c / (ka + kb + kc + kd + ke), 0.0, 1.0);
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
uniform mat4 uShadowVP;
uniform float uTime;
out vec3 vPos;
out vec3 vShadow;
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
    // The light projection is orthographic. Keep the wave identical to REPRO_VS.
    vShadow = (uShadowVP * vec4(p, 1.0)).xyz * 0.5 + 0.5;
    gl_Position = uVP * vec4(p, 1.0);
}
"""

    const val LIQ_FS = """#version 300 es
precision mediump float;
uniform mediump sampler2DArray uAlb;
uniform mediump sampler2DArray uSurf;
uniform highp sampler2DShadow uShadow;
uniform mediump sampler2D uProbe;
uniform highp vec4 uPrb;
uniform vec4 uCliff;
uniform float uShadows;
uniform float uDetail;
in highp vec3 vShadow;
uniform highp vec3 uCam;
uniform highp float uTime;
uniform vec3 uSunDir;
uniform vec3 uSunCol;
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
const float WL = 14.0; // Lay.WAVES

// One filtered shadow comparison, using the same light-space coordinates as the rock.
float sunlight() {
    if (uShadows < 0.5 || any(lessThanEqual(vShadow, vec3(0.001))) ||
        any(greaterThanEqual(vShadow, vec3(0.999)))) return 1.0;
    return texture(uShadow, vShadow - vec3(0.0, 0.0, 0.0016));
}

// The back wall spans the entire band. Intersect the reflected ray with its mean
// plane and use backCell's material coordinates and the level's baked light grid.
vec3 reflectedRoom(vec3 r, float gloss) {
    vec3 env = mix(uGround * 0.7, uSky * 1.7, smoothstep(-0.15, 0.55, r.y));
    if (uDetail < 0.5) return env;
    float back = smoothstep(0.25, 0.65, -r.z) * smoothstep(-0.12, 0.1, r.y);
    highp vec2 hit = vPos.xy + r.xy * (max(vPos.z + 4.1, 0.0) / max(-r.z, 0.25));
    // A rough surface scatters the reflected texture over a wider patch.
    vec3 albedo = textureLod(uAlb, vec3(hit * 0.3, uCliff.w), 4.5 - 2.5 * gloss).rgb;
    vec3 light = uSky;
    if (uPrb.z > 0.0) {
        highp vec2 uv = (vec2(hit.x, -hit.y) - uPrb.xy) * uPrb.zw;
        light *= texture(uProbe, uv).rgb * 2.0;
    }
    vec3 wall = uCliff.rgb * albedo * (light + 0.5 * uSunCol);
    return mix(env, wall, back);
}

/** Stars seen [depth] under the surface (they shift with the view: the pool looks bottomless). */
float stars(highp vec2 q, vec3 V, float depth, float dens, highp float t) {
    highp vec2 sp = (q + V.xz / max(V.y, 0.2) * depth) * dens;
    highp vec2 g = floor(sp);
    float h = hsh(g);
    vec2 c = vec2(hsh(g + 7.13), hsh(g + 3.71)) * 0.6 + 0.2;
    float d = length(vec2(fract(sp)) - c);
    return step(0.8, h) * (1.0 - smoothstep(0.0, 0.09, d)) * (0.55 + 0.45 * sin(t * 3.0 + h * 60.0));
}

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
    highp float dist = length(Vh);
    vec3 V = vec3(Vh / max(dist, 0.001));
    vec3 col;
    float glow = vMat.b * 4.0;
    vec3 sun = uSunCol * sunlight();
    if (vNor.y > 0.5) {
        highp vec2 q = vPos.xz;
        // the swell: the same travelling waves that lift the vertices
        float c1 = cos(q.x * 2.3 + q.y * 1.1 - t * 1.7), c2 = cos(q.x * 3.7 - q.y * 2.3 + t * 1.3);
        float c3 = cos((q.x + q.y) * 6.1 - t * 2.9);
        float gx = (0.0805 * c1 + 0.0925 * c2 + 0.0732 * c3) * amp;
        float gz = (0.0385 * c1 - 0.0575 * c2 + 0.0732 * c3) * amp;
        // ripples: two layers of the wave map drifting across each other at two scales and
        // angles (no tiling, no lattice), calmer far away so they never shimmer
        vec2 footprint = fwidth(q);
        float resolved = 1.0 - smoothstep(0.035, 0.18, max(footprint.x, footprint.y));
        float calm = (0.35 + resolved * 0.65) * (1.0 - smoothstep(12.0, 45.0, dist) * 0.75);
        highp vec2 u1 = q * 0.21 + fract(vec2(0.031, 0.017) * t);
        vec4 s1 = texture(uSurf, vec3(u1, WL));
        vec2 rg = (s1.xy * 2.0 - 1.0) * 0.65;
        if (uDetail > 0.5) {
            highp vec2 u2 = mat2(0.8, 0.6, -0.6, 0.8) * q * 0.43 + fract(vec2(-0.022, 0.035) * t);
            vec2 fine = texture(uSurf, vec3(u2, WL)).xy * 2.0 - 1.0;
            rg += (mat2(0.8, -0.6, 0.6, 0.8) * fine) * 0.42;
        }
        rg *= (kind == 1.0 ? 0.2 : (kind == 2.0 ? 0.28 : 0.38)) * calm;
        vec3 n = normalize(vec3(-gx + rg.x, 1.0, -gz + rg.y));
        // goo: bubbles swell into glossy domes and pop into spreading rings
        float ring = 0.0;
        if (kind == 1.0) {
            highp vec2 bq = q * 1.25;
            highp vec2 bc = floor(bq);
            float bh = hsh(bc);
            if (bh > 0.62) {
                float ph = fract(float(t) * 0.3 + bh * 7.0);
                vec2 bo = vec2(hsh(bc + 1.7), hsh(bc + 4.1)) * 0.5 + 0.25;
                vec2 dv = vec2(fract(bq)) - bo;
                float d = length(dv);
                if (ph < 0.75) {
                    float rad = 0.05 + ph * 0.2;
                    float dome = 1.0 - smoothstep(rad * 0.6, rad, d);
                    n = normalize(n + vec3(dv.x, 0.0, dv.y) / rad * dome * 1.6);
                } else {
                    float k = (ph - 0.75) / 0.25;
                    float rr = 0.2 + k * 0.25;
                    ring = exp(-(d - rr) * (d - rr) * 900.0) * (1.0 - k);
                }
            }
        }
        // A viscous film broadens the highlights. Filter subpixel glints at grazing angles.
        float gloss = (kind == 1.0 ? 0.48 : (kind == 2.0 ? 1.0 : 0.82)) * calm;
        float ndv = clamp(dot(n, V), 0.0, 1.0);
        float fres = 0.025 + 0.975 * pow(1.0 - ndv, 5.0);
        vec3 r = reflect(-V, n);
        vec3 env = reflectedRoom(r, gloss);
        float sd = clamp(dot(r, uSunDir), 0.0, 1.0);
        float glint = 1.0 / (1.0 + (1.0 - sd) * (24.0 + 240.0 * gloss));
        vec3 spec = sun * glint * (0.32 + glint * (0.5 + 4.5 * gloss));
        vec3 irradiance = sun * max(dot(n, uSunDir), 0.0);
        for (int i = 0; i < 8; i++) {
            if (i >= uLN) break;
            highp vec3 d = uLPos[i].xyz - vPos;
            float d2 = dot(d, d); float rr = uLPos[i].w;
            float f = 1.0 - d2 / (rr * rr);
            if (f <= 0.0) continue;
            vec3 l = vec3(d * inversesqrt(max(d2, 0.0001)));
            float nl = max(dot(n, l), 0.0);
            vec3 incident = uLCol[i].rgb * (f * f * nl);
            irradiance += incident / (1.0 + 0.3 * d2);
            float rl = clamp(dot(r, l), 0.0, 1.0);
            float spot = 1.0 / (1.0 + (1.0 - rl) * (14.0 + 88.0 * gloss));
            spec += incident * spot * (0.4 + spot * (0.5 + 3.2 * gloss));
        }
        // the body: looking down you see into it, at a glance you see the mirror
        float far = clamp(-vPos.z * 0.12 + 0.5, 0.0, 1.0);
        vec3 body = mix(mid * 0.8, deep * 1.8, far * 0.6);
        // slow currents warped by the ripples: darker eddies, thin veins of the bright colour
        highp vec2 wq = q * 0.16 + rg * 0.32 + (n.xz - V.xz) * 0.08 + fract(vec2(0.011, -0.019) * t);
        vec4 a1 = texture(uAlb, vec3(wq, WL));
        float vein = a1.r * a1.r;
        body = mix(body, deep * 1.2, smoothstep(0.35, 0.8, a1.a) * 0.5);
        if (kind == 0.0) {
            // plasma: charge runs along the veins and flickers
            float fl = 0.55 + 0.45 * sin(float(t) * 6.0 + q.x * 1.7 - q.y * 1.3);
            body = mix(body, top * 0.5, 0.25);
            body += top * vein * (0.5 + glow * 0.8) * fl;
        } else if (kind == 1.0) {
            // goo: a scum of cells, greasy veins, the rings of popped bubbles
            body = mix(body, mid * 1.15, (1.0 - s1.w) * 0.55);
            body += top * (vein * 0.18 + ring * 0.5);
        } else {
            // the void: dark and glassy, stars far down inside it at two depths
            body *= 0.55;
            float st = stars(q, V, 2.5, 2.2, t) + stars(q + 17.3, V, 6.0, 1.4, t * 0.7) * 0.7;
            body += vec3(0.85, 0.72, 1.0) * st * 1.4;
            body += top * vein * 0.12;
        }
        // Preserve the identifying colour even in shadow. Light gathers under the crests.
        float crest = smoothstep(0.45, 0.78, a1.a);
        body *= 0.80 + 0.18 * uSky + irradiance * (0.28 + 0.32 * crest);
        col = mix(body, env, fres * 0.9) + spec * (0.6 + 0.4 * fres);
        col += top * glow * (0.25 + 0.2 * c1);
        // the bright line where the surface meets the glass front and the rock
        col += top * (smoothstep(3.86, 3.99, vPos.z) * 0.55 + (1.0 - smoothstep(-4.15, -3.7, vPos.z)) * 0.3);
    } else {
        // the volume seen through its glassy front: absorbs light with depth
        float d = vUv.y;
        float k = 1.0 - exp(-d * (kind == 1.0 ? 3.2 : 2.0));
        col = mix(mid * 0.85, deep, k);
        col += top * exp(-d * 14.0) * 0.75;
        highp float x = vPos.x;
        // Continue the ripple across the lip and bend the caustics below it.
        vec2 film = vec2(0.0);
        if (uDetail > 0.5) {
            highp vec2 uv = (vPos.xz + vec2(0.0, d * 0.65)) * 0.21 + fract(vec2(0.031, 0.017) * t);
            film = (texture(uSurf, vec3(uv, WL)).xy * 2.0 - 1.0) * amp;
            col += top * max(film.y, 0.0) * (1.0 - k) * (0.18 * uSky + 0.25 * sun);
        }
        float ca1 = sin(x * 7.1 + t * 1.3 + 1.8 * sin(x * 2.9 - t * 0.9 + d * 4.0) + film.x * 0.55);
        float ca2 = sin(x * 5.3 - t * 1.1 + d * 7.0 + 1.4 * sin(x * 3.7 + t * 0.7) + film.y * 0.55);
        float beam = ca1 * ca2;
        beam *= beam;
        float caus = beam * beam * exp(-d * 3.0);
        col += top * caus * (0.44 + 0.85 * sun);
        float shaft = pow(0.5 + 0.5 * sin(x * 2.2 + d * 1.6 + t * 0.35), 3.0) * exp(-d * 1.8) * 0.2;
        col += top * shaft;
        if (kind == 0.0) {
            // plasma: threads of charge
            float fil = 0.0;
            for (int q = 0; q < 3; q++) {
                float fq = float(q);
                highp float ph = x * (7.0 + fq * 2.3) + sin(d * (11.0 + fq * 3.0) + t * (3.0 + fq)) * 1.8 + t * (2.0 + fq * 0.7) + fq * 2.1;
                float v = abs(sin(ph));
                fil += max(1.0 - v / 0.06, 0.0) * (0.5 + 0.5 * sin(t * 9.0 + fq * 4.0 + x * 3.0));
            }
            col += vec3(0.7, 0.85, 1.0) * fil * (1.0 - k * 0.6);
        } else if (kind == 2.0) {
            // stars turning in the dark
            highp vec2 g = floor(vec2(x * 9.0 + sin(t * 0.3 + d * 2.0) * 0.6, d * 9.0 + t * 0.15));
            float h = hsh(g);
            if (h > 0.93) col += vec3(0.8, 0.6, 1.0) * (0.5 + 0.5 * sin(t * 4.0 + h * 40.0));
        } else {
            float cell = sin(x * 4.3 + t * 0.5) * sin(d * 9.0 - t * 0.6 + x * 1.3);
            col += top * cell * cell * 0.12;
        }
        col += top * glow * 0.35 * exp(-d * 2.0);
    }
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
uniform vec3 uSunDir;
uniform vec3 uSunCol;
uniform highp float uTime;
uniform float uKind;
in highp vec3 vDir;
layout(location=0) out vec4 o;
highp float h1(highp float x) { return fract(sin(x * 127.1 + 31.7) * 43758.5453); }
highp float h2(highp vec2 p) { return fract(sin(dot(p, vec2(127.1, 311.7))) * 43758.5453); }
float n1(highp float x) { highp float i = floor(x); float f = fract(x); f = f * f * (3.0 - 2.0 * f); return mix(h1(i), h1(i + 1.0), f); }
float n2(highp vec2 p) {
    highp vec2 i = floor(p); vec2 f = fract(p); f = f * f * (3.0 - 2.0 * f);
    return mix(mix(h2(i), h2(i + vec2(1.0, 0.0)), f.x), mix(h2(i + vec2(0.0, 1.0)), h2(i + vec2(1.0, 1.0)), f.x), f.y);
}
float fbm(highp vec2 p) { return n2(p) * 0.55 + n2(p * 2.1 + 3.7) * 0.3 + n2(p * 4.3 + 9.1) * 0.15; }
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
    vec3 col = y > 0.0 ? mix(uHor, uTop, smoothstep(0.0, 0.62, y)) : mix(uHor, uLow, (1.0 - smoothstep(-0.5, 0.0, y)));
    float bloom = 0.0;
    float sd = max(dot(d, uSunDir), 0.0);
    // the sky brightens towards the sun
    col += uSunCol * (pow(sd, 6.0) * 0.12 + pow(sd, 40.0) * 0.18) * (uKind > 3.5 ? 0.3 : 1.0);
    if (uKind < 0.5) {
        // caves: the vault of a giant cavern — crystal glints, stalactites hanging far up, a crack of daylight
        for (int L = 0; L < 2; L++) {
            float fl = float(L);
            highp float a = az * (9.0 + fl * 7.0) + fl * 17.0;
            float spike = pow(abs(sin(a)), 10.0) * (0.35 + 0.65 * n1(a * 0.37));
            float ceil0 = 0.62 - fl * 0.08 + n1(a * 0.21) * 0.1;
            float sil = smoothstep(-0.01, 0.01, y - (ceil0 - spike * 0.32));
            col = mix(col, uHor * (0.5 - fl * 0.18), sil);
        }
        float s = specks(vec2(az * 30.0, y * 30.0), 0.06, 0.15, 2.3) * smoothstep(0.05, 0.3, y);
        col += uAcc * s * 1.1; bloom += s;
        float crack = pow(sd, 260.0) * 2.2 + pow(sd, 24.0) * 0.25;
        col += mix(uSunCol, vec3(1.0), 0.4) * crack; bloom += min(crack, 1.0) * 0.8;
        float shaft = pow(max(sin(az * 3.0 + y * 1.8 + 1.3), 0.0), 28.0) * smoothstep(-0.1, 0.5, y);
        col += mix(uAcc, vec3(1.0), 0.6) * shaft * 0.06;
    } else if (uKind < 1.5) {
        // forge: a red sun through drifting smoke, embers rising from the lava below
        float sm = fbm(vec2(az * 2.2 + uTime * 0.01, y * 6.0 - uTime * 0.02));
        col = mix(col, uHor * 0.55, smoothstep(0.45, 0.85, sm) * smoothstep(-0.05, 0.25, y) * 0.75);
        float disc = smoothstep(0.9975, 0.9988, sd);
        col += vec3(1.0, 0.45, 0.18) * disc * 1.6 * (1.0 - smoothstep(0.5, 0.9, sm) * 0.6); bloom += disc;
        col += vec3(1.0, 0.35, 0.1) * pow(sd, 18.0) * 0.4;
        float e = specks(vec2(az * 30.0, y * 30.0 - uTime * 1.5), 0.04, 0.12, 9.0) * (1.0 - smoothstep(-0.2, 0.45, y));
        col += vec3(1.0, 0.55, 0.2) * e * 1.4; bloom += e;
        col += uLow * (1.0 - smoothstep(-0.3, 0.02, y)) * 0.6; bloom += (1.0 - smoothstep(-0.4, 0.0, y)) * 0.3;
    } else if (uKind < 2.5) {
        // lab: a clear night over the city — stars, a pale moon, a glow along the horizon
        float st = specks(vec2(az * 80.0, y * 80.0), 0.05, 0.12, 2.0) * smoothstep(0.03, 0.3, y);
        col += vec3(0.75, 0.9, 1.0) * st * 0.9; bloom += st * 0.6;
        float moon = smoothstep(0.9982, 0.9990, sd);
        float mare = n2(vec2(az, y) * 220.0) * 0.25;
        col = mix(col, vec3(0.85, 0.95, 1.0) * (1.0 - mare), moon); bloom += moon;
        col += vec3(0.6, 0.8, 1.0) * pow(sd, 120.0) * 0.4;
        highp float a = az * 14.0;
        float hgt = 0.01 + floor(n1(floor(a) * 0.73) * 4.0) * 0.018;
        float tower = step(y, hgt) * step(-0.1, y);
        col = mix(col, uHor * 0.45, tower);
        float win = step(0.75, h2(floor(vec2(az * 160.0, y * 140.0)))) * tower;
        col += uAcc * win * 0.35; bloom += win * 0.3;
        col += uAcc * exp(-abs(y - 0.01) * 30.0) * 0.16;
    } else if (uKind < 3.5) {
        // garden: sunset — a big warm sun, clouds lit from below, lanterns drifting high
        float cl = fbm(vec2(az * 3.0 + uTime * 0.006, y * 9.0));
        float band = smoothstep(0.06, 0.18, y) * (1.0 - smoothstep(0.25, 0.55, y));
        float cloud = smoothstep(0.5, 0.78, cl) * band;
        vec3 lit = mix(vec3(1.0, 0.62, 0.5), vec3(1.0, 0.85, 0.65), pow(sd, 4.0));
        col = mix(col, mix(uHor * 0.9, lit, 0.35 + 0.5 * pow(sd, 3.0)), cloud * 0.8);
        float disc = smoothstep(0.9965, 0.9982, sd);
        col += vec3(1.0, 0.82, 0.55) * disc * 1.5 * (1.0 - cloud * 0.7); bloom += disc;
        col += vec3(1.0, 0.6, 0.4) * pow(sd, 10.0) * 0.35;
        float b = specks(vec2(az * 6.0, y * 6.0 + uTime * 0.05), 0.3, 0.42, 0.7) * smoothstep(0.15, 0.4, y);
        col += uAcc * b * 0.25; bloom += b * 0.25;
    } else {
        // darkness: violet stars, a slow nebula and an eclipsed sun
        float st = specks(vec2(az * 70.0, y * 70.0), 0.04, 0.12, 3.0);
        col += vec3(0.8, 0.7, 1.0) * st; bloom += st;
        float neb = fbm(vec2(az * 2.5 + y * 2.0, y * 4.0 - az));
        col += uAcc * neb * neb * neb * 0.35;
        float ring = smoothstep(0.9978, 0.9984, sd) * (1.0 - smoothstep(0.9986, 0.9992, sd));
        float core = smoothstep(0.9984, 0.9988, sd);
        col = mix(col, vec3(0.02, 0.0, 0.04), core);
        col += mix(uAcc, vec3(1.0), 0.5) * (ring * 2.0 + pow(sd, 200.0) * 0.5); bloom += ring;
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

    /**
     * Final image: contrast-adaptive sharpening of the scene, + bloom, colour grade, vignette and a
     * touch of film grain against banding.
     */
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
uniform highp vec2 uSrc;
uniform float uSharp;
in highp vec2 vUv;
layout(location=0) out vec4 o;
void main() {
    vec3 c = texture(uScene, vUv).rgb;
    if (uSharp > 0.0) {
        // AMD-style CAS: a cross of neighbours, sharpened less where there is already contrast
        vec3 n = texture(uScene, vUv + vec2(0.0, uSrc.y)).rgb;
        vec3 s = texture(uScene, vUv - vec2(0.0, uSrc.y)).rgb;
        vec3 e = texture(uScene, vUv + vec2(uSrc.x, 0.0)).rgb;
        vec3 w = texture(uScene, vUv - vec2(uSrc.x, 0.0)).rgb;
        vec3 mn = min(c, min(min(n, s), min(e, w)));
        vec3 mx = max(c, max(max(n, s), max(e, w)));
        vec3 amp = sqrt(clamp(min(mn, 1.0 - mx) / max(mx, vec3(0.004)), 0.0, 1.0));
        vec3 wt = -amp * mix(0.125, 0.2, uSharp);
        c = clamp((c + (n + s + e + w) * wt) / (1.0 + 4.0 * wt), 0.0, 1.0);
    }
    vec3 b = texture(uBloom, vUv).rgb * 0.7 + texture(uBloom2, vUv).rgb * 0.8;
    // Roll bloom off bright materials instead of clipping the hue to white.
    c += b * uBloomK * (1.0 - 0.54 * c);
    // grade: lift the shadows a little towards the world's tint, keep highlights clean
    float l = dot(c, vec3(0.2126, 0.7152, 0.0722));
    c = mix(c, c * uGrade * 1.15, (1.0 - l) * 0.35);
    c = mix(vec3(l), c, 1.08);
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
