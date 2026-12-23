vec3 fx(vec2 uv) {
    vec3 c = tex(uv);
    float n = fbm(uv * 3.0 + vec2(uTime * 0.4, -uTime * 0.2));
    float burn = smoothstep(0.55, 0.85, n + uv.x * 0.3 - 0.1);
    vec3 col = mix(vec3(1.0, 0.4, 0.05), vec3(1.0, 0.95, 0.7), burn);
    return mix(c, screenB(c, col * burn), uK);
}
