float safeS(float a, float b, float x) { float d = b - a; d = abs(d) < 1e-5 ? (d < 0.0 ? -1e-5 : 1e-5) : d; float t = clamp((x - a) / d, 0.0, 1.0); return t * t * (3.0 - 2.0 * t); }

vec3 fx(vec2 uv) {
    vec2 p = uv * vec2(2.5, 2.0); p.y -= uTime * 0.12;
    float s = fbm(p + fbm(p + uTime * 0.1) * 1.5);
    float m = safeS(0.35, 0.85, s) * safeS(1.0, 0.1, uv.y);
    return mix(tex(uv), vec3(0.92), m * 0.8 * uK);
}
