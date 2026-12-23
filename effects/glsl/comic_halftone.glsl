vec3 fx(vec2 uv) {
    vec3 c = tex(uv);
    vec2 p = rot2(uv * uRes, 0.785) / 7.0;
    float l = luma(c);
    float d = length(fract(p) - 0.5);
    float dd = smoothstep(0.02, -0.02, d - (1.0 - l) * 0.55);
    vec3 col = mix(floor(c * 3.0 + 0.5) / 3.0 * 1.1, vec3(0.05), dd * 0.8);
    float e = smoothstep(0.3, 0.6, edges(uv, 1.0));
    return mix(c, col * (1.0 - e), uK);
}
