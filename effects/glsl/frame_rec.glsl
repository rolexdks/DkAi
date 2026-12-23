vec3 fx(vec2 uv) {
    vec3 c = tex(uv);
    vec2 p = uv * uRes; float m = 0.06 * uRes.y; float L = 0.12 * uRes.y; float w = 0.006 * uRes.y;
    vec2 a = min(p, uRes - p);
    float corner = step(a.x, m + w) * step(m, a.x) * step(a.y, m + L) * step(m, a.y) + step(a.y, m + w) * step(m, a.y) * step(a.x, m + L) * step(m, a.x);
    float dd = step(length(p - vec2(m * 1.8, uRes.y - m * 1.8)), 0.012 * uRes.y) * step(0.5, fract(uTime));
    c = mix(c, vec3(1.0), min(corner, 1.0) * uK);
    return mix(c, vec3(1.0, 0.1, 0.1), dd * uK);
}
