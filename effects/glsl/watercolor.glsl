float safeS(float a, float b, float x) { float d = b - a; d = abs(d) < 1e-5 ? (d < 0.0 ? -1e-5 : 1e-5) : d; float t = clamp((x - a) / d, 0.0, 1.0); return t * t * (3.0 - 2.0 * t); }

vec3 fx(vec2 uv) {
    vec2 w = uv + (vec2(noise(uv * 30.0), noise(uv * 30.0 + 5.0)) - 0.5) * 0.008;
    vec3 c = blur(w, 3.0);
    c = floor(c * 6.0 + 0.5) / 6.0;
    float e = safeS(0.2, 0.6, edges(uv, 1.0));
    float paper = 0.92 + 0.08 * fbm(uv * 60.0);
    vec3 o = mix(c * 1.08 + 0.06, c * 0.6, e * 0.6) * paper;
    return mix(tex(uv), o, uK);
}
