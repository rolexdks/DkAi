float safeS(float a, float b, float x) { float d = b - a; d = abs(d) < 1e-5 ? (d < 0.0 ? -1e-5 : 1e-5) : d; float t = clamp((x - a) / d, 0.0, 1.0); return t * t * (3.0 - 2.0 * t); }

vec3 fx(vec2 uv) {
    float target = 9.0 / 21.0 * asp(); float h = min(target, 1.0);
    float bar = step(0.5 + h * 0.5, uv.y) + step(uv.y, 0.5 - h * 0.5);
    return mix(tex(uv), vec3(0.0), bar * uK);
}
