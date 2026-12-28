float safeS(float a, float b, float x) { float d = b - a; d = abs(d) < 1e-5 ? (d < 0.0 ? -1e-5 : 1e-5) : d; float t = clamp((x - a) / d, 0.0, 1.0); return t * t * (3.0 - 2.0 * t); }

vec3 fx(vec2 uv) {
    vec2 p = toC(uv); float a = asp();
    float r = min(a * 0.27, 0.36);
    float d = min(length(p - vec2(-r * 0.78, 0.0)), length(p - vec2(r * 0.78, 0.0)));
    float m = safeS(r + 0.01, r - 0.01, d);
    vec3 c = tex(zoomUv(uv, 1.0 + 0.4 * uK));
    return mix(tex(uv) * (1.0 - uK), c, m);
}
