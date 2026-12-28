vec3 fx(vec2 uv) {
    float w = sin(uv.y * 8.0 + uTime * 4.0) * 0.008 * uK + (noise(vec2(uv.y * 50.0, uTime * 20.0)) - 0.5) * 0.01 * uK;
    vec2 u = vec2(uv.x + w, fract(uv.y + floor(uTime * 0.5) * 0.0));
    vec3 c = vec3(tex(u + vec2(0.006 * uK, 0.0)).r, tex(u).g, tex(u - vec2(0.006 * uK, 0.0)).b);
    c *= 0.85 + 0.15 * sin(uv.y * uRes.y * 1.5);
    return c + (hash(uv * uRes + uTime) - 0.5) * 0.12 * uK;
}
