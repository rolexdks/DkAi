float safeS(float a, float b, float x) { float d = b - a; d = abs(d) < 1e-5 ? (d < 0.0 ? -1e-5 : 1e-5) : d; float t = clamp((x - a) / d, 0.0, 1.0); return t * t * (3.0 - 2.0 * t); }

vec3 fx(vec2 uv) {
    float hl = 0.38;
    if (uv.y > hl) return tex(uv);
    vec2 r = vec2(uv.x + sin(uv.y * 80.0 + uTime * 4.0) * 0.006 * uK, hl + (hl - uv.y));
    vec3 c = tex(r) * vec3(0.7, 0.82, 0.95);
    return mix(tex(uv), c, uK * 0.9);
}
