vec3 fx(vec2 uv) {
    vec3 c = tex(uv);
    vec3 g = c * vec3(1.12, 1.0, 0.8) + vec3(0.06, 0.03, 0.0);
    g = screenB(g, vec3(1.0, 0.6, 0.2) * smoothstep(1.0, 0.0, length(uv - vec2(0.9, 1.0))) * 0.5);
    return mix(c, g, uK);
}
