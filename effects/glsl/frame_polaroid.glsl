vec3 fx(vec2 uv) {
    vec2 m = vec2(0.06, 0.05) * uK; float bottom = 0.18 * uK;
    float inside = step(m.x, uv.x) * step(uv.x, 1.0 - m.x) * step(bottom, uv.y) * step(uv.y, 1.0 - m.y);
    vec2 u = vec2((uv.x - m.x) / (1.0 - 2.0 * m.x), (uv.y - bottom) / (1.0 - bottom - m.y));
    return mix(vec3(0.97, 0.96, 0.93), tex(u), inside);
}
