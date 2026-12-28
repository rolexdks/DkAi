float safeS(float a, float b, float x) { float d = b - a; d = abs(d) < 1e-5 ? (d < 0.0 ? -1e-5 : 1e-5) : d; float t = clamp((x - a) / d, 0.0, 1.0); return t * t * (3.0 - 2.0 * t); }

vec3 fx(vec2 uv) {
    float ph = fract(uTime * 0.7);
    float a = sin(ph * 18.0) * exp(-ph * 5.0) * 0.18 * uK;
    vec2 piv = vec2(0.5, 1.0);
    vec2 p = (uv - piv) * vec2(asp(), 1.0);
    vec2 q = rot2(p, a) / vec2(asp(), 1.0) + piv;
    return texMir(zoomUv(q, 1.06));
}
