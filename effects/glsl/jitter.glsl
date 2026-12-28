float safeS(float a, float b, float x) { float d = b - a; d = abs(d) < 1e-5 ? (d < 0.0 ? -1e-5 : 1e-5) : d; float t = clamp((x - a) / d, 0.0, 1.0); return t * t * (3.0 - 2.0 * t); }

vec3 fx(vec2 uv) {
    float t = floor(uTime * 12.0);
    vec2 o = (vec2(hash1(t), hash1(t + 3.0)) - 0.5) * 0.03 * uK * step(0.35, hash1(t + 7.0));
    return tex(zoomUv(uv + o, 1.04));
}
