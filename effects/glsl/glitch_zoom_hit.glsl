vec3 fx(vec2 uv) {
    float t = fract(uTime); float b = exp(-t * 8.0);
    vec2 u = zoomUv(uv, 1.0 + 0.15 * b * uK);
    float s = 0.03 * b * uK;
    vec3 c = vec3(tex(u + vec2(s, 0.0)).r, tex(u).g, tex(u - vec2(s, s * 0.5)).b);
    float bar = step(0.9, hash1(floor(uv.y * 20.0) + floor(uTime * 15.0))) * b;
    return mix(c, tex(u + vec2(0.1, 0.0)), bar);
}
