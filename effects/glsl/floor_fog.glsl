float safeS(float a, float b, float x) { float d = b - a; d = abs(d) < 1e-5 ? (d < 0.0 ? -1e-5 : 1e-5) : d; float t = clamp((x - a) / d, 0.0, 1.0); return t * t * (3.0 - 2.0 * t); }

vec3 fx(vec2 uv) {
    float s = fbm(vec2(uv.x * 3.0 + uTime * 0.15, uv.y * 6.0));
    float m = safeS(0.42, 0.0, uv.y) * (0.5 + 0.7 * s);
    return mix(tex(uv), vec3(0.9, 0.92, 0.95), clamp(m, 0.0, 1.0) * 0.85 * uK);
}
