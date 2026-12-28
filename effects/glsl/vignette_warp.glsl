float safeS(float a, float b, float x) { float d = b - a; d = abs(d) < 1e-5 ? (d < 0.0 ? -1e-5 : 1e-5) : d; float t = clamp((x - a) / d, 0.0, 1.0); return t * t * (3.0 - 2.0 * t); }

vec3 fx(vec2 uv) {
    vec2 p = toC(uv); float d = length(p);
    vec2 q = fromC(p * (1.0 + 0.25 * uK * safeS(0.3, 0.8, d)));
    return blur(q, 8.0 * uK * safeS(0.35, 0.8, d)) * mix(1.0, safeS(0.95, 0.35, d), 0.8 * uK);
}
