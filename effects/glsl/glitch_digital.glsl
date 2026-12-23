vec3 fx(vec2 uv) {
    float t = floor(uTime * 15.0);
    float line = floor(uv.y * 30.0);
    float n = hash(vec2(line, t));
    vec2 u = uv;
    if (n > 0.8 - 0.2 * uK) u.x += (hash(vec2(t, line)) - 0.5) * 0.2 * uK;
    float s = 0.01 * uK * step(0.6, hash(vec2(t, 5.0)));
    return vec3(tex(u + vec2(s, 0.0)).r, tex(u).g, tex(u - vec2(s, 0.0)).b);
}
