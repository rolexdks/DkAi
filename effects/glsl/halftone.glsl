float safeS(float a, float b, float x) { float d = b - a; d = abs(d) < 1e-5 ? (d < 0.0 ? -1e-5 : 1e-5) : d; float t = clamp((x - a) / d, 0.0, 1.0); return t * t * (3.0 - 2.0 * t); }

vec3 fx(vec2 uv) {
    vec3 c = tex(uv); float l = luma(c);
    vec2 p = rot2(uv * uRes, 0.4) / 7.0; vec2 f = fract(p) - 0.5;
    float d = step(length(f), sqrt(1.0 - l) * 0.6);
    return mix(c, mix(c * 1.15 + 0.1, c * 0.25, d), uK);
}
