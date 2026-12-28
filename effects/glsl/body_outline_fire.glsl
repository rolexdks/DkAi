vec3 fx(vec2 uv) {
    float n = fbm(vec2(uv.x * 18.0, uv.y * 10.0 - uTime * 5.0));
    float e = bodyEdge(uv + vec2(0.0, -n * 0.012), 7.0 + 5.0 * n);
    vec3 f = mix(vec3(1.0, 0.2, 0.0), vec3(1.0, 0.9, 0.3), n);
    return mix(tex(uv), f, clamp(e * 1.4, 0.0, 1.0) * uK);
}
