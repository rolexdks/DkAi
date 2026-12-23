vec3 fx(vec2 uv) {
    vec2 w = (vec2(fbm(uv * 10.0), fbm(uv * 10.0 + 3.0)) - 0.5) * 0.01;
    vec3 c = blur(uv + w, 3.0);
    c = floor(c * 6.0 + 0.5) / 6.0;
    c = mix(c, vec3(1.0), 0.12) * (0.92 + 0.08 * fbm(uv * 60.0));
    float e = smoothstep(0.3, 0.7, edges(uv, 2.0));
    return mix(tex(uv), c * (1.0 - e * 0.3), uK);
}
