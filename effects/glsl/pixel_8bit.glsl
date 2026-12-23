vec3 fx(vec2 uv) {
    float n = mix(220.0, 60.0, uK);
    vec2 cell = vec2(n * asp(), n);
    vec2 u = (floor(uv * cell) + 0.5) / cell;
    vec3 c = tex(u);
    c = floor(c * 5.0 + 0.5) / 5.0;
    return c;
}
