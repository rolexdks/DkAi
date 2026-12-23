package com.dk.videoeditor.engine.opengl

/**
 * GLSL ES 1.00 shader that blends two already-composited frames (uFrom = outgoing clip,
 * uTo = incoming clip) for the 2D cut transitions. [uP] runs 0..1, the cut is at 0.5.
 * Type ids match [com.dk.videoeditor.model.TransitionType.id].
 */
object TransitionShader {
    const val FRAGMENT = """
precision highp float;
varying vec2 vUv;
uniform sampler2D uFrom;
uniform sampler2D uTo;
uniform float uP;
uniform float uType;
uniform float uRatio;

bool outside(vec2 uv) { return uv.x < 0.0 || uv.x > 1.0 || uv.y < 0.0 || uv.y > 1.0; }
vec4 getFrom(vec2 uv) { return outside(uv) ? vec4(0.0, 0.0, 0.0, 1.0) : texture2D(uFrom, uv); }
vec4 getTo(vec2 uv) { return outside(uv) ? vec4(0.0, 0.0, 0.0, 1.0) : texture2D(uTo, uv); }
vec4 fromC(vec2 uv) { return texture2D(uFrom, clamp(uv, vec2(0.0), vec2(1.0))); }
vec4 toC(vec2 uv) { return texture2D(uTo, clamp(uv, vec2(0.0), vec2(1.0))); }
float hash(vec2 p) { return fract(sin(dot(p, vec2(12.9898, 78.233))) * 43758.5453); }
float ease(float t) { return t * t * (3.0 - 2.0 * t); }
vec2 rot(vec2 v, float a) { float c = cos(a); float s = sin(a); return vec2(c * v.x - s * v.y, s * v.x + c * v.y); }

void main() {
    vec2 uv = vUv;
    float p = clamp(uP, 0.0, 1.0);
    float q = p;                             // easing is applied per cut on the CPU
    float r = 1.0 - abs(p * 2.0 - 1.0);      // 0 -> 1 (at the cut) -> 0
    vec2 c = vec2(0.5);
    vec2 asp = vec2(uRatio, 1.0);
    int t = int(uType + 0.5);
    vec4 col;
    if (t == 1) {                              // dissolve
        col = mix(fromC(uv), toC(uv), q);
    } else if (t == 2) {                       // fade through black
        col = p < 0.5 ? mix(fromC(uv), vec4(0.0, 0.0, 0.0, 1.0), ease(p * 2.0))
                      : mix(vec4(0.0, 0.0, 0.0, 1.0), toC(uv), ease(p * 2.0 - 1.0));
    } else if (t == 3) {                       // white flash
        vec4 base = mix(fromC(uv), toC(uv), smoothstep(0.45, 0.55, p));
        col = mix(base, vec4(1.0), pow(r, 1.6));
    } else if (t == 4) {                       // slide left (push)
        vec2 a = uv + vec2(q, 0.0);
        col = a.x < 1.0 ? fromC(a) : toC(a - vec2(1.0, 0.0));
    } else if (t == 5) {                       // slide right
        vec2 a = uv - vec2(q, 0.0);
        col = a.x >= 0.0 ? fromC(a) : toC(a + vec2(1.0, 0.0));
    } else if (t == 6) {                       // slide up
        vec2 a = uv - vec2(0.0, q);
        col = a.y >= 0.0 ? fromC(a) : toC(a + vec2(0.0, 1.0));
    } else if (t == 7) {                       // slide down
        vec2 a = uv + vec2(0.0, q);
        col = a.y < 1.0 ? fromC(a) : toC(a - vec2(0.0, 1.0));
    } else if (t == 8) {                       // soft wipe left -> right
        float e = 0.08;
        float m = 1.0 - smoothstep(q * (1.0 + e) - e, q * (1.0 + e), uv.x);
        col = mix(fromC(uv), toC(uv), m);
    } else if (t == 9) {                       // circle (iris) open
        float d = length((uv - c) * asp);
        float R = q * length(asp) * 0.5 * 1.02;
        float m = 1.0 - smoothstep(R - 0.015, R + 0.015, d);
        col = mix(fromC(uv), toC(uv), m);
    } else if (t == 10) {                      // zoom in
        vec4 a = fromC(c + (uv - c) / (1.0 + q * 2.0));
        vec4 b = toC(c + (uv - c) / (1.0 + (1.0 - q) * 0.6));
        col = mix(a, b, smoothstep(0.35, 0.65, p));
    } else if (t == 11) {                      // zoom out
        vec4 a = getFrom(c + (uv - c) * (1.0 + q * 1.5));
        vec4 b = toC(c + (uv - c) * (0.45 + 0.55 * q));
        col = mix(a, b, smoothstep(0.35, 0.65, p));
    } else if (t == 12) {                      // spin
        float k = p < 0.5 ? ease(p * 2.0) : ease(2.0 - p * 2.0);
        vec2 d = (uv - c) * asp;
        d = rot(d, (p < 0.5 ? 1.0 : -1.0) * k * 3.14159) * (1.0 + k * 1.5);
        vec2 s = d / asp + c;
        col = mix(getFrom(s), getTo(s), smoothstep(0.47, 0.53, p));
    } else if (t == 13) {                      // blur
        float amt = r * 0.03;
        vec4 a = vec4(0.0);
        vec4 b = vec4(0.0);
        for (int i = -2; i <= 2; i++) {
            for (int j = -2; j <= 2; j++) {
                vec2 o = vec2(float(i) / uRatio, float(j)) * amt * 0.5;
                a += fromC(uv + o);
                b += toC(uv + o);
            }
        }
        col = mix(a / 25.0, b / 25.0, smoothstep(0.3, 0.7, p));
    } else if (t == 14) {                      // glitch
        float seed = floor(p * 24.0);
        float band = floor(uv.y * 18.0);
        float sh = (hash(vec2(band, seed)) - 0.5) * 0.3 * r * step(0.45, hash(vec2(seed, band * 1.7)));
        vec2 a = vec2(uv.x + sh, uv.y);
        float sp = 0.025 * r;
        vec4 A = vec4(fromC(a + vec2(sp, 0.0)).r, fromC(a).g, fromC(a - vec2(sp, 0.0)).b, 1.0);
        vec4 B = vec4(toC(a + vec2(sp, 0.0)).r, toC(a).g, toC(a - vec2(sp, 0.0)).b, 1.0);
        col = p < 0.5 ? A : B;
    } else if (t == 15) {                      // pixelate
        float sq = max(r * 0.07, 0.0008);
        vec2 cs = vec2(sq / uRatio, sq);
        vec2 g = (floor(uv / cs) + 0.5) * cs;
        col = mix(fromC(g), toC(g), smoothstep(0.45, 0.55, p));
    } else if (t == 16) {                      // doorway
        float h = q * 0.5;
        vec4 b = getTo(c + (uv - c) / (0.75 + 0.25 * q));
        if (uv.x < 0.5 - h) col = fromC(uv + vec2(h, 0.0));
        else if (uv.x > 0.5 + h) col = fromC(uv - vec2(h, 0.0));
        else col = b;
    } else if (t == 17) {                      // swirl
        vec2 d = (uv - c) * asp;
        float R = 0.5 * length(asp);
        float l = length(d);
        if (l < R) { float k = (R - l) / R; d = rot(d, k * k * r * 9.0); }
        vec2 s = d / asp + c;
        col = mix(fromC(s), toC(s), smoothstep(0.4, 0.6, p));
    } else {
        col = p < 0.5 ? fromC(uv) : toC(uv);
    }
    gl_FragColor = vec4(col.rgb, 1.0);
}
"""
}
