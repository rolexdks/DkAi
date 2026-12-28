float safeS(float a, float b, float x) { float d = b - a; d = abs(d) < 1e-5 ? (d < 0.0 ? -1e-5 : 1e-5) : d; float t = clamp((x - a) / d, 0.0, 1.0); return t * t * (3.0 - 2.0 * t); }

vec3 fx(vec2 uv) {
    vec3 c = tex(uv); vec3 h = rgb2hsv(c);
    float d = abs(fract(h.x - 0.140 + 0.5) - 0.5);
    float keep = safeS(0.09, 0.04, d) * safeS(0.15, 0.35, h.y);
    return mix(c, mix(vec3(luma(c)), c, keep), uK);
}
