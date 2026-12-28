float safeS(float a, float b, float x) { float d = b - a; d = abs(d) < 1e-5 ? (d < 0.0 ? -1e-5 : 1e-5) : d; float t = clamp((x - a) / d, 0.0, 1.0); return t * t * (3.0 - 2.0 * t); }

vec3 fx(vec2 uv) {
    float t = uTime * 10.0;
    vec2 o = vec2(noise(vec2(t, 1.3)) - 0.5, noise(vec2(t, 7.9)) - 0.5) * 2.0 * 0.014 * uK;
    float a = (noise(vec2(t, 4.2)) - 0.5) * 0.021 * uK * 2.0;
    vec2 q = fromC(rot2(toC(uv), a)) + o;
    return tex(zoomUv(q, 1.0 + 0.014 * 2.2 * uK));
}
