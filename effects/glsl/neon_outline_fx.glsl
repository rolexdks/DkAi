float safeS(float a, float b, float x) { float d = b - a; d = abs(d) < 1e-5 ? (d < 0.0 ? -1e-5 : 1e-5) : d; float t = clamp((x - a) / d, 0.0, 1.0); return t * t * (3.0 - 2.0 * t); }

vec3 fx(vec2 uv) {
    float e = clamp(edges(uv, 1.2) * 2.5, 0.0, 1.0);
    vec3 n = hue(uv.x * 0.6 + uTime * 0.15) * e * 1.6;
    return mix(tex(uv), n + tex(uv) * 0.08, uK);
}
