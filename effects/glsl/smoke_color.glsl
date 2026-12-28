float safeS(float a, float b, float x) { float d = b - a; d = abs(d) < 1e-5 ? (d < 0.0 ? -1e-5 : 1e-5) : d; float t = clamp((x - a) / d, 0.0, 1.0); return t * t * (3.0 - 2.0 * t); }

vec3 fx(vec2 uv) {
    vec2 p = uv * vec2(2.5, 2.0); p.y -= uTime * 0.14;
    float s = fbm(p + fbm(p * 1.3 - uTime * 0.1) * 1.6);
    float m = safeS(0.35, 0.85, s);
    vec3 sc = mix(vec3(1.0, 0.25, 0.6), vec3(0.3, 0.5, 1.0), fbm(uv * 2.0 + 3.0));
    return mix(tex(uv), sc, m * 0.75 * uK);
}
