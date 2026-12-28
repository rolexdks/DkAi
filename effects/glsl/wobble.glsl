float safeS(float a, float b, float x) { float d = b - a; d = abs(d) < 1e-5 ? (d < 0.0 ? -1e-5 : 1e-5) : d; float t = clamp((x - a) / d, 0.0, 1.0); return t * t * (3.0 - 2.0 * t); }

vec3 fx(vec2 uv) {
    vec2 p = toC(uv);
    p *= vec2(1.0 + 0.05 * sin(uTime * 6.0) * uK, 1.0 + 0.05 * cos(uTime * 6.0) * uK);
    p = rot2(p, sin(uTime * 4.0) * 0.04 * uK);
    return texMir(fromC(p));
}
