float safeS(float a, float b, float x) { float d = b - a; d = abs(d) < 1e-5 ? (d < 0.0 ? -1e-5 : 1e-5) : d; float t = clamp((x - a) / d, 0.0, 1.0); return t * t * (3.0 - 2.0 * t); }

vec3 fx(vec2 uv) {
    float m = fbm(uv * vec2(3.0, 2.0) + vec2(uTime * 0.08, 0.0));
    return mix(tex(uv), vec3(0.86, 0.88, 0.9), m * 0.55 * uK);
}
