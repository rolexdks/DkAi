float safeS(float a, float b, float x) { float d = b - a; d = abs(d) < 1e-5 ? (d < 0.0 ? -1e-5 : 1e-5) : d; float t = clamp((x - a) / d, 0.0, 1.0); return t * t * (3.0 - 2.0 * t); }

vec3 fallLayer(vec2 uv, float sc, float sp, float seed, vec3 c1, vec3 c2, float shape) {
    vec2 p = uv * vec2(asp(), 1.0) * sc;
    p.y += uTime * sp; p.x += sin(uTime * 0.8 + p.y * 0.5 + seed) * 0.4;
    vec2 id = floor(p); vec2 f = fract(p) - 0.5;
    float h = hash(id + seed);
    vec2 o = (vec2(hash(id + seed + 1.0), hash(id + seed + 2.0)) - 0.5) * 0.5;
    vec2 q = rot2(f - o, uTime * (1.0 + h * 2.0) + h * 6.0);
    float d = shape < 0.5 ? length(q * vec2(1.0, 2.2)) : (shape < 1.5 ? length(q * vec2(1.6, 1.0)) - 0.02 * sin(atan(q.y, q.x) * 5.0) : length(q));
    float m = safeS(0.16, 0.12, d) * step(0.6, h);
    return vec3(m) * mix(c1, c2, hash(id + 7.0));
}

vec3 fx(vec2 uv) {
    vec3 a = fallLayer(uv, 5.0, 0.9, 1.0, vec3(0.95, 0.4, 0.05), vec3(0.85, 0.6, 0.1), 1.0) + fallLayer(uv, 8.0, 1.3, 9.0, vec3(0.8, 0.25, 0.05), vec3(0.95, 0.7, 0.2), 1.0);
    float m = clamp(max(a.r, max(a.g, a.b)) * 1.2, 0.0, 1.0);
    return mix(tex(uv), a / max(m, 0.01), m * uK);
}
