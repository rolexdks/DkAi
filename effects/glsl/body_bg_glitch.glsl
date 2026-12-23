vec3 fx(vec2 uv) {
    float t = floor(uTime * 12.0); float line = floor(uv.y * 30.0);
    vec2 u = uv; if (hash(vec2(line, t)) > 0.7) u.x += (hash(vec2(t, line)) - 0.5) * 0.15 * uK;
    vec3 g = vec3(tex(u + vec2(0.01, 0.0)).r, tex(u).g, tex(u - vec2(0.01, 0.0)).b);
    return mix(g, tex(uv), body(uv));
}
