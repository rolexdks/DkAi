vec3 fx(vec2 uv) {
    float n = fbm(vec2(uv.x * 14.0, uv.y * 7.0 - uTime * 3.0));
    float g = clamp(bodyDil(uv + vec2(0.0, -n * 0.03), 30.0) - body(uv), 0.0, 1.0);
    vec3 a = mix(vec3(0.1, 0.5, 1.0), vec3(0.7, 0.95, 1.0), n) * g * (0.5 + n);
    return screenB(tex(uv), a * 1.3 * uK);
}
