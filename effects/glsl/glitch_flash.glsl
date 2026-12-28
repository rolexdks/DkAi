vec3 fx(vec2 uv) {
    float t = fract(uTime * 1.5); float on = step(t, 0.12);
    float s = 0.04 * on * uK;
    vec3 c = vec3(tex(uv + vec2(s, 0.0)).r, tex(uv).g, tex(uv - vec2(s, 0.0)).b);
    return mix(c, vec3(1.0) - c * 0.3, on * 0.6 * uK);
}
