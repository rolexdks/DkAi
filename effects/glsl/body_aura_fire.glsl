vec3 fx(vec2 uv) {
    vec2 u = uv + vec2(0.0, -(fbm(vec2(uv.x * 10.0, uv.y * 6.0 - uTime * 3.0)) - 0.3) * 0.05);
    float g = clamp(bodyDil(u, 26.0) - body(uv), 0.0, 1.0);
    float n = fbm(vec2(uv.x * 12.0, uv.y * 8.0 - uTime * 4.0));
    vec3 fire = mix(vec3(1.0, 0.15, 0.0), vec3(1.0, 0.85, 0.2), n) * g * (0.6 + n);
    return screenB(tex(uv), fire * uK);
}
