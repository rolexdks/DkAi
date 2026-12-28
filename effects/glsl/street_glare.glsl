float safeS(float a, float b, float x) { float d = b - a; d = abs(d) < 1e-5 ? (d < 0.0 ? -1e-5 : 1e-5) : d; float t = clamp((x - a) / d, 0.0, 1.0); return t * t * (3.0 - 2.0 * t); }

vec3 fx(vec2 uv) {
    vec3 c = tex(uv); vec3 g = vec3(0.0);
    for (int i = 0; i < 10; i++) {
        float a = float(i) * 0.6283; vec2 o = vec2(cos(a), sin(a)) * 18.0 / uRes;
        g += max(tex(uv + o) - 0.65, 0.0) + max(tex(uv + o * 2.2) - 0.65, 0.0) * 0.6;
    }
    vec3 h = vec3(0.0);
    for (int i = 1; i < 12; i++) { float fx2 = float(i) * 6.0 / uRes.x; h += max(tex(uv + vec2(fx2, 0.0)) - 0.75, 0.0) + max(tex(uv - vec2(fx2, 0.0)) - 0.75, 0.0); }
    return c + (g * 0.35 + h * 0.25) * vec3(1.0, 0.85, 0.6) * uK;
}
