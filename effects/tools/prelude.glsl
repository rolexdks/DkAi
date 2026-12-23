precision highp float;
varying vec2 vUv;
uniform sampler2D uTex;
uniform sampler2D uMask;
uniform vec2 uRes;
uniform float uTime;
uniform float uK;
uniform float uProg;
uniform float uHasMask;
uniform vec2 uOut;
uniform vec2 uT;
uniform vec2 uRot;
uniform float uScale;
uniform float uMirror;
uniform vec2 uCropSize;
uniform vec4 uCropTex;
#define PI 3.14159265
#define TAU 6.2831853
float hash(vec2 p) { p = fract(p * vec2(123.34, 456.21)); p += dot(p, p + 45.32); return fract(p.x * p.y); }
float hash1(float n) { return fract(sin(n * 12.9898) * 43758.5453); }
float noise(vec2 p) {
    vec2 i = floor(p); vec2 f = fract(p); f = f * f * (3.0 - 2.0 * f);
    return mix(mix(hash(i), hash(i + vec2(1.0, 0.0)), f.x), mix(hash(i + vec2(0.0, 1.0)), hash(i + vec2(1.0, 1.0)), f.x), f.y);
}
float fbm(vec2 p) { float v = 0.0; float a = 0.5; for (int i = 0; i < 4; i++) { v += a * noise(p); p *= 2.03; a *= 0.5; } return v; }
float luma(vec3 c) { return dot(c, vec3(0.299, 0.587, 0.114)); }
vec3 rgb2hsv(vec3 c) {
    vec4 K = vec4(0.0, -1.0 / 3.0, 2.0 / 3.0, -1.0);
    vec4 p = mix(vec4(c.bg, K.wz), vec4(c.gb, K.xy), step(c.b, c.g));
    vec4 q = mix(vec4(p.xyw, c.r), vec4(c.r, p.yzx), step(p.x, c.r));
    float d = q.x - min(q.w, q.y);
    return vec3(abs(q.z + (q.w - q.y) / (6.0 * d + 1.0e-10)), d / (q.x + 1.0e-10), q.x);
}
vec3 hsv2rgb(vec3 c) { vec3 p = abs(fract(c.xxx + vec3(1.0, 2.0 / 3.0, 1.0 / 3.0)) * 6.0 - 3.0); return c.z * mix(vec3(1.0), clamp(p - 1.0, 0.0, 1.0), c.y); }
vec3 hue(float h) { return hsv2rgb(vec3(fract(h), 1.0, 1.0)); }
vec3 tex(vec2 uv) { return texture2D(uTex, clamp(uv, 0.0, 1.0)).rgb; }
vec3 texMir(vec2 uv) { return texture2D(uTex, 1.0 - abs(mod(uv, 2.0) - 1.0)).rgb; }
float asp() { return uRes.x / uRes.y; }
vec2 toC(vec2 uv) { return (uv - 0.5) * vec2(asp(), 1.0); }
vec2 fromC(vec2 p) { return p / vec2(asp(), 1.0) + 0.5; }
vec2 rot2(vec2 p, float a) { float c = cos(a); float s = sin(a); return vec2(p.x * c - p.y * s, p.x * s + p.y * c); }
vec2 zoomUv(vec2 uv, float z) { return (uv - 0.5) / z + 0.5; }
vec3 blur(vec2 uv, float r) {
    vec2 d = r / uRes;
    vec3 s = tex(uv) * 0.16;
    s += (tex(uv + vec2(d.x, 0.0)) + tex(uv - vec2(d.x, 0.0)) + tex(uv + vec2(0.0, d.y)) + tex(uv - vec2(0.0, d.y))) * 0.1;
    s += (tex(uv + d * 0.7) + tex(uv - d * 0.7) + tex(uv + vec2(d.x, -d.y) * 0.7) + tex(uv + vec2(-d.x, d.y) * 0.7)) * 0.08;
    s += (tex(uv + vec2(d.x, 0.0) * 0.5) + tex(uv - vec2(d.x, 0.0) * 0.5) + tex(uv + vec2(0.0, d.y) * 0.5) + tex(uv - vec2(0.0, d.y) * 0.5)) * 0.05;
    return s;
}
vec3 bigBlur(vec2 uv, float r) { return (blur(uv, r) + blur(uv, r * 0.45) + blur(uv + vec2(0.37, 0.71) * r / uRes, r * 0.8)) / 3.0; }
vec3 screenB(vec3 a, vec3 b) { return 1.0 - (1.0 - a) * (1.0 - b); }
vec3 overlayB(vec3 a, vec3 b) { return mix(2.0 * a * b, 1.0 - 2.0 * (1.0 - a) * (1.0 - b), step(0.5, a)); }
float edges(vec2 uv, float w) {
    vec2 d = w / uRes;
    float tl = luma(tex(uv + vec2(-d.x, d.y))); float t = luma(tex(uv + vec2(0.0, d.y))); float tr = luma(tex(uv + d));
    float l = luma(tex(uv - vec2(d.x, 0.0))); float r = luma(tex(uv + vec2(d.x, 0.0)));
    float bl = luma(tex(uv - d)); float b = luma(tex(uv - vec2(0.0, d.y))); float br = luma(tex(uv + vec2(d.x, -d.y)));
    float gx = tl + 2.0 * l + bl - tr - 2.0 * r - br;
    float gy = tl + 2.0 * t + tr - bl - 2.0 * b - br;
    return sqrt(gx * gx + gy * gy);
}
float body(vec2 uv) {
    if (uHasMask < 0.5) return 0.0;
    vec2 o = uv * uOut - uT;
    vec2 q = vec2(o.x * uRot.x - o.y * uRot.y, o.x * uRot.y + o.y * uRot.x) / uScale;
    if (uMirror > 0.5) q.x = -q.x;
    vec2 u = q / uCropSize + 0.5;
    if (u.x < 0.0 || u.x > 1.0 || u.y < 0.0 || u.y > 1.0) return 0.0;
    vec2 tc = uCropTex.xy + u * uCropTex.zw;
    return smoothstep(0.3, 0.7, texture2D(uMask, vec2(tc.x, 1.0 - tc.y)).r);
}
float bodyDil(vec2 uv, float w) {
    vec2 d = w / uRes; float m = body(uv);
    for (int i = 0; i < 12; i++) { float a = float(i) * TAU / 12.0; vec2 o = vec2(cos(a), sin(a)) * d; m = max(m, max(body(uv + o), body(uv + o * 0.5))); }
    return m;
}
float bodyEdge(vec2 uv, float w) { return clamp(bodyDil(uv, w) - body(uv), 0.0, 1.0); }
float sdHeart(vec2 p) { p.x = abs(p.x); if (p.y + p.x > 1.0) return sqrt(dot(p - vec2(0.25, 0.75), p - vec2(0.25, 0.75))) - sqrt(2.0) / 4.0; return sqrt(min(dot(p - vec2(0.0, 1.0), p - vec2(0.0, 1.0)), dot(p - 0.5 * max(p.x + p.y, 0.0), p - 0.5 * max(p.x + p.y, 0.0)))) * sign(p.x - p.y); }
float sdStar(vec2 p, float r) {
    float an = PI / 5.0; float bn = mod(atan(p.x, p.y), 2.0 * an) - an;
    p = length(p) * vec2(cos(bn), abs(sin(bn)));
    vec2 k = vec2(0.809, 0.588); p -= r * k; vec2 m = vec2(-k.y, k.x) * 0.45;
    p -= m * clamp(dot(p, m) / dot(m, m), -r, r * 0.0 + 1.0);
    return length(p) * sign(p.x);
}
float sparkle(vec2 p, float s) { p = abs(p) / s; return max(0.0, 1.0 - (p.x * p.y * 60.0 + length(p) * 0.9)); }
float grid(vec2 uv, float n, float w) { vec2 g = abs(fract(uv * n) - 0.5); return 1.0 - smoothstep(0.0, w, min(g.x, g.y)); }
