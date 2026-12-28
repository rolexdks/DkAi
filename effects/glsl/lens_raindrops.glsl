float safeS(float a, float b, float x) { float d = b - a; d = abs(d) < 1e-5 ? (d < 0.0 ? -1e-5 : 1e-5) : d; float t = clamp((x - a) / d, 0.0, 1.0); return t * t * (3.0 - 2.0 * t); }

vec3 fx(vec2 uv) {
    vec2 g = uv * vec2(asp(), 1.0) * 6.0; vec2 id = floor(g); vec2 f = fract(g) - 0.5;
    float h = hash(id); vec2 o = (vec2(hash(id + 1.0), hash(id + 2.0)) - 0.5) * 0.28;
    float life = fract(uTime * 0.15 + h);
    float r = (0.1 + 0.16 * hash(id + 3.0)) * safeS(0.0, 0.1, life) * step(0.35, h);
    vec2 d = f - o; float m = (1.0 - safeS(r * 0.8, r + 0.001, length(d))) * step(0.01, r);
    vec2 q = uv - vec2(d.x / asp(), d.y) / 6.0 * 2.2 * m;
    vec3 back = blur(uv, 4.0 * uK);
    vec3 drop = tex(q) * 1.08 + safeS(r * 0.6, 0.0, length(d - vec2(-r * 0.3, r * 0.3))) * 0.25;
    return mix(tex(uv), mix(back, drop, m), uK);
}
