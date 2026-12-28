vec3 fx(vec2 uv) {
    vec3 c = floor(blur(uv, 2.0) * 6.0) / 6.0;
    float paper = 0.85 + 0.15 * fbm(uv * uRes / 6.0);
    float strokes = noise(rot2(uv * uRes, 0.7) * vec2(0.6, 0.05));
    float e = smoothstep(0.2, 0.6, edges(uv, 1.2));
    vec3 col = mix(vec3(0.97, 0.95, 0.9), c * 1.1, mix(0.75, 1.0, step(0.25, strokes + luma(c) * 0.4))) * paper;
    return mix(tex(uv), col * (1.0 - e * 0.7), uK);
}
