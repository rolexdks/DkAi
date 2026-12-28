float safeS(float a, float b, float x) { float d = b - a; d = abs(d) < 1e-5 ? (d < 0.0 ? -1e-5 : 1e-5) : d; float t = clamp((x - a) / d, 0.0, 1.0); return t * t * (3.0 - 2.0 * t); }

float bolt(vec2 p, float seed) {
    float x = 0.0; float w = 1.0;
    for (int i = 1; i < 6; i++) { float fi = float(i); x += (noise(vec2(p.y * 3.0 * fi, seed + fi)) - 0.5) * 0.35 / fi; }
    return safeS(0.012, 0.0, abs(p.x - x)) + safeS(0.06, 0.0, abs(p.x - x)) * 0.35;
}
vec3 fx(vec2 uv) {
    float t = floor(uTime * 1.6); float ph = fract(uTime * 1.6);
    float on = step(ph, 0.22) * step(0.35, hash1(t));
    vec2 p = toC(uv) + vec2((hash1(t + 4.0) - 0.5) * 0.6, 0.0);
    float b = bolt(p, t) * step(-0.5, p.y);
    vec3 c = tex(uv) * mix(1.0, 0.55, uK);
    return c + (vec3(0.7, 0.8, 1.0) * b * 2.0 + vec3(0.45, 0.5, 0.7) * 0.6) * on * uK;
}
