float safeS(float a, float b, float x) { float d = b - a; d = abs(d) < 1e-5 ? (d < 0.0 ? -1e-5 : 1e-5) : d; float t = clamp((x - a) / d, 0.0, 1.0); return t * t * (3.0 - 2.0 * t); }

vec3 fx(vec2 uv) {
    vec2 src = vec2(0.3 + 0.4 * (0.5 + 0.5 * sin(uTime * 0.6)), 0.62);
    vec2 d = (uv - src) * vec2(asp(), 1.0);
    float streak = exp(-abs(d.y) * 90.0) * exp(-abs(d.x) * 1.6);
    float core = exp(-length(d) * 18.0);
    vec2 g = (vec2(1.0) - uv - src) * vec2(asp(), 1.0);
    float ghost = safeS(0.05, 0.03, length(g * 0.6 + d * 0.4)) * 0.25;
    return screenB(tex(uv), (vec3(0.25, 0.55, 1.0) * (streak * 1.4 + ghost) + vec3(0.8, 0.9, 1.0) * core) * uK);
}
