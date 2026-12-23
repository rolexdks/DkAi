vec3 fx(vec2 uv) {
    vec3 c = tex(uv);
    float t = floor(uTime * 3.0);
    float on = step(0.6, hash1(t)) * step(fract(uTime * 3.0), 0.3);
    float x = 0.3 + 0.4 * hash1(t + 1.0) + (fbm(vec2(uv.y * 8.0, t)) - 0.5) * 0.25;
    float bolt = smoothstep(0.008, 0.0, abs(uv.x - x)) * step(0.3, uv.y);
    vec3 col = c * (1.0 + on * 0.8) + vec3(0.8, 0.85, 1.0) * bolt * on * 2.0;
    return mix(c, col, uK);
}
