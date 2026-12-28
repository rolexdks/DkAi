float safeS(float a, float b, float x) { float d = b - a; d = abs(d) < 1e-5 ? (d < 0.0 ? -1e-5 : 1e-5) : d; float t = clamp((x - a) / d, 0.0, 1.0); return t * t * (3.0 - 2.0 * t); }

vec3 fx(vec2 uv) {
    float s = fbm(uv * vec2(2.0, 3.0) + vec2(uTime * 0.12, 0.0));
    float m = safeS(0.5, 0.8, s) * safeS(0.35, 0.8, uv.y);
    vec3 c = tex(uv) * (1.0 - 0.15 * uK * safeS(0.4, 0.7, fbm(uv * 2.0 + vec2(uTime * 0.12 + 0.3, 0.0))));
    return mix(c, vec3(0.97), m * 0.9 * uK);
}
