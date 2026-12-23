vec3 fx(vec2 uv) {
    vec3 c = tex(uv);
    vec3 b = bigBlur(uv, 14.0);
    vec3 g = screenB(c, max(b - 0.45, 0.0) * 1.8);
    g = mix(vec3(luma(g)), g, 1.15) * 1.04;
    return mix(c, g, uK);
}
