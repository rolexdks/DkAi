vec3 fx(vec2 uv) {
    vec3 c = tex(uv);
    float n = fbm(vec2(uv.x * 3.0 + uTime * 0.2, uTime * 0.1));
    float band = smoothstep(0.15, 0.0, abs(uv.y - 0.7 - (n - 0.5) * 0.4));
    vec3 a = mix(vec3(0.1, 1.0, 0.6), vec3(0.6, 0.2, 1.0), uv.x) * band;
    return mix(c, screenB(c, a), uK);
}
