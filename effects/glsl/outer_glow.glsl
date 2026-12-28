float safeS(float a, float b, float x) { float d = b - a; d = abs(d) < 1e-5 ? (d < 0.0 ? -1e-5 : 1e-5) : d; float t = clamp((x - a) / d, 0.0, 1.0); return t * t * (3.0 - 2.0 * t); }

vec3 fx(vec2 uv) {
    vec3 c = tex(uv); vec3 b = bigBlur(uv, 26.0);
    vec3 glow = max(b - 0.45, 0.0) * 2.2;
    return screenB(c, glow * vec3(1.0, 0.9, 0.8) * uK);
}
