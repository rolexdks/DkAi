vec3 fx(vec2 uv) {
    vec3 c = blur(uv, 2.0);
    float paper = 0.9 + 0.1 * fbm(uv * 40.0);
    vec3 t = mix(c, vec3(1.0, 0.95, 0.85), 0.15) * paper;
    float e = smoothstep(0.3, 0.7, edges(uv, 1.5));
    t *= 1.0 - e * 0.6;
    t *= 1.0 - smoothstep(0.5, 1.1, length(toC(uv))) * 0.35;
    return mix(tex(uv), t, uK);
}
