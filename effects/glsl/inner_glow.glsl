float safeS(float a, float b, float x) { float d = b - a; d = abs(d) < 1e-5 ? (d < 0.0 ? -1e-5 : 1e-5) : d; float t = clamp((x - a) / d, 0.0, 1.0); return t * t * (3.0 - 2.0 * t); }

vec3 fx(vec2 uv) {
    vec2 p = abs(uv - 0.5) * 2.0; float d = max(p.x, p.y);
    float g = safeS(0.65, 1.0, d);
    return screenB(tex(uv), vec3(1.0, 0.75, 0.45) * g * 0.8 * uK);
}
