package com.dk.videoeditor.engine.opengl

/**
 * GLSL shaders for the DK compositor pass.
 * One full-screen pass does: transform / crop / mirror / keyframes (inverse mapping),
 * video effects, pro colour grading (Adjust, WB, HSL, Style, Wheels, Curves LUT),
 * shape mask, chroma key (green screen) and opacity.
 * Written in GLSL ES 1.00 so it runs on every GL ES 2.0 / 3.0 context Media3 creates.
 */
object Shaders {

    const val VERTEX = """
attribute vec4 aFramePosition;
varying vec2 vUv;
void main() {
    gl_Position = aFramePosition;
    vUv = aFramePosition.xy * 0.5 + 0.5;
}
"""

    const val FRAGMENT = """
precision highp float;
varying vec2 vUv;
uniform sampler2D uTex;
uniform sampler2D uLut;
uniform sampler2D uLut3;  // cinematic 3D LUT as a strip: width n*n, height n, x = b*n + r, y = g
uniform vec4 uL3;         // n, strength, on, 0
uniform vec2 uOut;        // output size (px)
uniform vec2 uIn;         // input size (px)
uniform vec2 uT;          // translation (px, GL y-up)
uniform vec2 uRot;        // cos, sin
uniform float uScale;
uniform float uMirror;
uniform vec2 uCropSize;   // cropped source size in px
uniform vec4 uCropTex;    // x0, y0, w, h in texture coords
uniform float uOpacity;
uniform vec4 uAdj1;       // exposure, brightness, contrast, saturation   (-1..1)
uniform vec4 uAdj2;       // highlights, shadows, whites, blacks          (-1..1)
uniform vec4 uAdj3;       // clarity(-1..1), sharpen, noiseReduction, fade (0..1)
uniform vec4 uAdj4;       // vignette(-1..1), temperature, tint, useLut
uniform vec3 uWG;
uniform vec3 uWM;
uniform vec3 uWS;
uniform vec3 uWH;
uniform vec3 uH0; uniform vec3 uH1; uniform vec3 uH2; uniform vec3 uH3;
uniform vec3 uH4; uniform vec3 uH5; uniform vec3 uH6; uniform vec3 uH7;
uniform float uHslOn;
uniform vec4 uFx;         // id, intensity, time(s), 0
uniform vec4 uMask;       // shape, cx, cy (y-up), size
uniform vec4 uMask2;      // feather, rotation(rad), invert, aspect
uniform vec4 uKey;        // key r,g,b, enabled
uniform vec2 uKey2;       // strength, smoothness
uniform vec4 uEa0; uniform vec4 uEb0; uniform vec4 uEc0;   // eye contact, eye 1 (see eyeShift)
uniform vec4 uEa1; uniform vec4 uEb1; uniform vec4 uEc1;   // eye 2

vec3 lut3(vec3 c) {
    float n = uL3.x;
    c = clamp(c, 0.0, 1.0);
    float b = c.b * (n - 1.0);
    float b0 = floor(b);
    float b1 = min(b0 + 1.0, n - 1.0);
    float x = c.r * (n - 1.0) + 0.5;
    float y = (c.g * (n - 1.0) + 0.5) / n;
    vec3 s0 = texture2D(uLut3, vec2((b0 * n + x) / (n * n), y)).rgb;
    vec3 s1 = texture2D(uLut3, vec2((b1 * n + x) / (n * n), y)).rgb;
    return mix(s0, s1, b - b0);
}

float luma(vec3 c) { return dot(c, vec3(0.2126, 0.7152, 0.0722)); }
float hash(vec2 p) { return fract(sin(dot(p, vec2(12.9898, 78.233))) * 43758.5453); }

vec3 rgb2hsv(vec3 c) {
    vec4 K = vec4(0.0, -1.0 / 3.0, 2.0 / 3.0, -1.0);
    vec4 p = mix(vec4(c.bg, K.wz), vec4(c.gb, K.xy), step(c.b, c.g));
    vec4 q = mix(vec4(p.xyw, c.r), vec4(c.r, p.yzx), step(p.x, c.r));
    float d = q.x - min(q.w, q.y);
    float e = 1.0e-10;
    return vec3(abs(q.z + (q.w - q.y) / (6.0 * d + e)), d / (q.x + e), q.x);
}
vec3 hsv2rgb(vec3 c) {
    vec4 K = vec4(1.0, 2.0 / 3.0, 1.0 / 3.0, 3.0);
    vec3 p = abs(fract(c.xxx + K.xyz) * 6.0 - K.www);
    return c.z * mix(K.xxx, clamp(p - K.xxx, 0.0, 1.0), c.y);
}

vec3 src(vec2 tc) { return texture2D(uTex, clamp(tc, vec2(0.0), vec2(1.0))).rgb; }

vec3 blur9(vec2 tc, vec2 d) {
    vec3 s = src(tc) * 4.0;
    s += src(tc + vec2(d.x, 0.0)) * 2.0 + src(tc - vec2(d.x, 0.0)) * 2.0;
    s += src(tc + vec2(0.0, d.y)) * 2.0 + src(tc - vec2(0.0, d.y)) * 2.0;
    s += src(tc + d) + src(tc - d) + src(tc + vec2(d.x, -d.y)) + src(tc + vec2(-d.x, d.y));
    return s / 16.0;
}

// Edge-preserving noise reduction: averages only neighbours that look like the centre pixel,
// so grain / sensor noise goes away but edges, hair, text and fine detail stay sharp.
vec3 denoise(vec2 tc, vec2 d, vec3 c0, float sigma) {
    vec3 acc = c0;
    float wsum = 1.0;
    float k = 1.0 / (2.0 * sigma * sigma);
    for (int y = -1; y <= 1; y++) {
        for (int x = -1; x <= 1; x++) {
            if (x == 0 && y == 0) continue;
            vec3 s = src(tc + vec2(float(x), float(y)) * d);
            vec3 df = s - c0;
            float w = exp(-dot(df, df) * k);
            acc += s * w;
            wsum += w;
        }
    }
    return acc / wsum;
}

float hueDist(float a, float b) { float d = abs(a - b); return min(d, 1.0 - d); }

void band(float h, float w0, vec3 adj, float center, inout vec3 acc) {
    float w = max(0.0, 1.0 - hueDist(h, center) / 0.11) * w0;
    acc += adj * w;
}

vec3 applyHsl(vec3 c) {
    vec3 hsv = rgb2hsv(c);
    float w0 = smoothstep(0.02, 0.2, hsv.y);
    vec3 acc = vec3(0.0);
    band(hsv.x, w0, uH0, 0.0, acc);
    band(hsv.x, w0, uH1, 30.0 / 360.0, acc);
    band(hsv.x, w0, uH2, 60.0 / 360.0, acc);
    band(hsv.x, w0, uH3, 120.0 / 360.0, acc);
    band(hsv.x, w0, uH4, 180.0 / 360.0, acc);
    band(hsv.x, w0, uH5, 230.0 / 360.0, acc);
    band(hsv.x, w0, uH6, 275.0 / 360.0, acc);
    band(hsv.x, w0, uH7, 315.0 / 360.0, acc);
    hsv.x = fract(hsv.x + acc.x * (30.0 / 360.0) + 1.0);
    hsv.y = clamp(hsv.y * (1.0 + acc.y), 0.0, 1.0);
    hsv.z = clamp(hsv.z * (1.0 + acc.z * 0.6), 0.0, 1.0);
    return hsv2rgb(hsv);
}

// Eye contact: moves the iris to the middle of the eye opening (lids and skin stay).
// a = centre xy, cos, sin; b = half width, half height, iris radius, on; c = moved iris xy, shift xy (px, y down)
vec2 eyeShift(vec2 p, vec4 a, vec4 b, vec4 c) {
    if (b.w < 0.5) return vec2(0.0);
    vec2 d = p - a.xy;
    float u = (d.x * a.z + d.y * a.w) / (b.x * 1.05);
    float v = (-d.x * a.w + d.y * a.z) / (b.y * 1.35);
    float e = clamp((1.0 - sqrt(u * u + v * v)) / 0.35, 0.0, 1.0);
    e = e * e * (3.0 - 2.0 * e);
    float r = length(p - c.xy);
    float R = b.z * 1.15;
    float R2 = R + b.x * 0.8;
    float w = clamp((R2 - r) / (R2 - R), 0.0, 1.0);
    w = w * w * (3.0 - 2.0 * w);
    return c.zw * (w * e);
}

float maskAlpha(vec2 uv) {
    float shape = uMask.x;
    if (shape < 0.5) return 1.0;
    vec2 p = uv - uMask.yz;
    p.x *= uMask2.w;
    float cs = cos(uMask2.y); float sn = sin(uMask2.y);
    p = vec2(p.x * cs - p.y * sn, p.x * sn + p.y * cs);
    float f = max(uMask2.x * 0.5, 0.001);
    float r = uMask.w * 0.5;
    float m = 1.0;
    if (shape < 1.5) {                 // linear
        m = smoothstep(-f, f, p.y);
    } else if (shape < 2.5) {          // mirror (band)
        m = 1.0 - smoothstep(r - f, r + f, abs(p.y));
    } else if (shape < 3.5) {          // circle
        m = 1.0 - smoothstep(r - f, r + f, length(p));
    } else if (shape < 4.5) {          // rectangle
        float d = max(abs(p.x), abs(p.y));
        m = 1.0 - smoothstep(r - f, r + f, d);
    } else if (shape < 5.5) {          // heart
        vec2 q = p / max(r, 0.001);
        q.y = -q.y + 0.25;
        float a = q.x * q.x + q.y * q.y - 0.5;
        float hd = a * a * a - q.x * q.x * q.y * q.y * q.y * 0.6;
        m = 1.0 - smoothstep(-f, f, hd);
    } else {                           // star (5 points)
        float seg = 1.2566371;         // 2 pi / 5
        float ang = atan(p.x, p.y);
        float k = abs(fract(ang / seg + 0.5) - 0.5) * 2.0; // 0 at a point, 1 between points
        float rs = mix(r, r * 0.45, k);
        m = 1.0 - smoothstep(rs - f, rs + f, length(p));
    }
    if (uMask2.z > 0.5) m = 1.0 - m;
    return m;
}

void main() {
    float fxId = uFx.x;
    float fxK = uFx.y;
    float time = uFx.z;

    // ---- inverse transform: output pixel -> cropped source uv
    vec2 o = vUv * uOut;
    if (fxId > 8.5 && fxId < 9.5) {      // shake
        o += vec2(sin(time * 43.0), cos(time * 37.0)) * 0.012 * fxK * uOut.y;
    }
    vec2 q = o - uT;
    q = vec2(q.x * uRot.x - q.y * uRot.y, q.x * uRot.y + q.y * uRot.x);
    q /= uScale;
    if (uMirror > 0.5) q.x = -q.x;
    vec2 uv = q / uCropSize + 0.5;

    if (fxId > 7.5 && fxId < 8.5) {      // zoom pulse
        float z = 1.0 - 0.12 * fxK * abs(sin(time * 3.14159));
        uv = (uv - 0.5) * z + 0.5;
    }
    if (fxId > 3.5 && fxId < 4.5) {      // glitch slices
        float line = floor(uv.y * 24.0);
        float t = floor(time * 12.0);
        float n = hash(vec2(line, t));
        if (n > 0.78) uv.x += (hash(vec2(t, line)) - 0.5) * 0.15 * fxK;
    }
    if (fxId > 10.5 && fxId < 11.5) {    // pixelate
        float cells = mix(160.0, 24.0, fxK);
        uv = (floor(uv * cells) + 0.5) / cells;
    }

    if (uv.x < 0.0 || uv.x > 1.0 || uv.y < 0.0 || uv.y > 1.0) {
        gl_FragColor = vec4(0.0, 0.0, 0.0, 1.0);
        return;
    }
    vec2 tc = uCropTex.xy + uv * uCropTex.zw;
    if (uEb0.w > 0.5 || uEb1.w > 0.5) {
        vec2 pp = vec2(tc.x, 1.0 - tc.y) * uIn;
        vec2 sh = eyeShift(pp, uEa0, uEb0, uEc0) + eyeShift(pp, uEa1, uEb1, uEc1);
        pp -= sh;
        tc = vec2(pp.x / uIn.x, 1.0 - pp.y / uIn.y);
    }
    vec2 texel = 1.0 / uIn;
    vec3 c = src(tc);

    // ---- effects that sample
    if (fxId > 2.5 && fxId < 3.5) {      // RGB split
        vec2 off = vec2(0.006 * fxK, 0.0);
        c = vec3(src(tc + off).r, c.g, src(tc - off).b);
    } else if (fxId > 3.5 && fxId < 4.5) {
        vec2 off = vec2(0.004 * fxK, 0.0);
        c = vec3(src(tc + off).r, c.g, src(tc - off).b);
    } else if (fxId > 5.5 && fxId < 6.5) { // blur
        c = blur9(tc, texel * (1.0 + 6.0 * fxK));
        c = (c + blur9(tc, texel * (3.0 + 10.0 * fxK))) * 0.5;
    } else if (fxId > 11.5 && fxId < 12.5) { // dreamy glow
        vec3 b = blur9(tc, texel * 8.0);
        c = mix(c, max(c, b * 1.15), 0.6 * fxK);
    }

    // ---- Style: noise reduction / sharpen / clarity
    float clarity = uAdj3.x;
    float sharpen = uAdj3.y;
    float nr = uAdj3.z;
    // detail filters work on output pixels (a 4K clip in a 720p frame is sharpened at 720p scale)
    vec2 dpx = texel * max(1.0, 1.0 / max(uScale, 1e-4));
    vec3 c0 = c;
    if (nr > 0.001) {
        c = mix(c, denoise(tc, dpx, c, 0.02 + 0.045 * nr), min(1.0, nr * 1.2));
    }
    if (sharpen > 0.001) {
        vec3 b1 = blur9(tc, dpx);
        c += (c0 - b1) * sharpen * 2.0;
    }
    if (abs(clarity) > 0.001) {
        // mid-frequency (local contrast) band only: fine detail / edges are never smeared,
        // negative clarity gives a soft dreamy look but the picture stays sharp
        float bs = luma(blur9(tc, dpx * 1.5));
        float bl = luma((blur9(tc, dpx * 4.0) + blur9(tc, dpx * 8.0)) * 0.5);
        float l = luma(c);
        float mid = 1.0 - abs(l - 0.5) * 2.0;
        c += vec3((bs - bl) * clarity * 2.0 * mid);
    }

    // ---- Adjust
    c *= exp2(uAdj1.x * 2.0);                       // exposure (+-2 stops)
    c.r += uAdj4.y * 0.12; c.b -= uAdj4.y * 0.12;   // temperature
    c.g -= uAdj4.z * 0.10; c.r += uAdj4.z * 0.04; c.b += uAdj4.z * 0.04; // tint
    c += uAdj1.y * 0.25;                            // brightness
    c = (c - 0.5) * (1.0 + uAdj1.z) + 0.5;          // contrast
    float L = clamp(luma(c), 0.0, 1.0);
    c += uAdj2.y * 0.3 * (1.0 - smoothstep(0.0, 0.55, L));   // shadows
    c += uAdj2.x * 0.3 * smoothstep(0.45, 1.0, L);           // highlights
    c += uAdj2.z * 0.2 * smoothstep(0.7, 1.0, L);            // whites
    c += uAdj2.w * 0.2 * (1.0 - smoothstep(0.0, 0.3, L));    // blacks

    // ---- Wheels (global offset, lift, gamma, gain)
    c += uWG;
    c += uWS * (1.0 - smoothstep(0.0, 0.5, L));
    c += uWM * (1.0 - abs(L - 0.5) * 2.0);
    c += uWH * smoothstep(0.5, 1.0, L);
    c = clamp(c, 0.0, 1.0);

    // ---- Saturation
    c = clamp(mix(vec3(luma(c)), c, 1.0 + uAdj1.w), 0.0, 1.0);

    // ---- HSL
    if (uHslOn > 0.5) c = applyHsl(c);

    // ---- Curves (RGB LUT)
    if (uAdj4.w > 0.5) {
        float s = 255.0 / 256.0; float h = 0.5 / 256.0;
        c = vec3(texture2D(uLut, vec2(c.r * s + h, 0.5)).r,
                 texture2D(uLut, vec2(c.g * s + h, 0.5)).g,
                 texture2D(uLut, vec2(c.b * s + h, 0.5)).b);
    }

    // ---- Cinematic colour grade (3D LUT)
    if (uL3.z > 0.5) c = mix(c, lut3(c), uL3.y);

    // ---- Fade
    float fade = uAdj3.w;
    c = c * (1.0 - fade * 0.35) + fade * 0.12;

    // ---- colour effects
    if (fxId > 0.5 && fxId < 1.5) {
        c = mix(c, vec3(luma(c)), fxK);
    } else if (fxId > 1.5 && fxId < 2.5) {
        float l = luma(c);
        c = mix(c, vec3(l * 1.07, l * 0.74, l * 0.43) + vec3(0.08, 0.05, 0.0), fxK);
    } else if (fxId > 4.5 && fxId < 5.5) {   // VHS
        float scan = 0.9 + 0.1 * sin(vUv.y * uOut.y * 1.5);
        float n = hash(vUv * uOut + vec2(time * 60.0)) - 0.5;
        c = c * mix(1.0, scan, fxK) + n * 0.12 * fxK;
        c.r += 0.03 * fxK; c.b += 0.02 * fxK;
    } else if (fxId > 6.5 && fxId < 7.5) {   // grain
        float n = hash(vUv * uOut + vec2(fract(time * 7.3) * 100.0)) - 0.5;
        c += n * 0.18 * fxK;
    } else if (fxId > 9.5 && fxId < 10.5) {  // invert
        c = mix(c, 1.0 - c, fxK);
    }

    // ---- Vignette (on output frame)
    vec2 dv = vUv - 0.5;
    dv.x *= uOut.x / uOut.y;
    float vig = smoothstep(0.3, 0.95, length(dv) * 1.35);
    float vg = uAdj4.x;
    if (vg > 0.0) c *= 1.0 - vg * vig; else c = mix(c, vec3(1.0), -vg * vig);

    c = clamp(c, 0.0, 1.0);

    // ---- Mask, Chroma key, Opacity
    float a = maskAlpha(uv);
    if (uKey.w > 0.5) {
        vec3 src0 = src(tc);
        vec2 ck = vec2(dot(uKey.rgb, vec3(-0.169, -0.331, 0.5)), dot(uKey.rgb, vec3(0.5, -0.419, -0.081)));
        vec2 cc = vec2(dot(src0, vec3(-0.169, -0.331, 0.5)), dot(src0, vec3(0.5, -0.419, -0.081)));
        float d = distance(cc, ck);
        a *= smoothstep(uKey2.x * 0.5, uKey2.x * 0.5 + uKey2.y * 0.5 + 0.001, d);
    }
    a *= uOpacity;
    gl_FragColor = vec4(c * a, 1.0);
}
"""
}
