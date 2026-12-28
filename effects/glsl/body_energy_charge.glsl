vec3 fx(vec2 uv) {
    float n = noise(uv * 30.0 + vec2(0.0, -uTime * 8.0));
    float zone = clamp(bodyDil(uv, 30.0) - body(uv), 0.0, 1.0);
    float bolt = smoothstep(0.08, 0.0, abs(n - 0.5)) * step(0.4, noise(vec2(uTime * 9.0, 2.0)));
    return tex(uv) + vec3(0.5, 0.7, 1.0) * (bolt * zone * 2.0 + bodyEdge(uv, 6.0)) * uK;
}
