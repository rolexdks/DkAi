vec3 fx(vec2 uv) {
    vec3 c = blur(uv, 2.0); c = floor(c * 5.0 + 0.5) / 5.0;
    float e = smoothstep(0.25, 0.55, edges(uv, 1.5));
    return mix(tex(uv), c * (1.0 - e), uK);
}
