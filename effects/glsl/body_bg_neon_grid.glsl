vec3 fx(vec2 uv) {
    vec3 c = tex(uv); float b = body(uv);
    vec2 g = uv * vec2(asp(), 1.0); g.y += uTime * 0.2;
    vec3 bg = vec3(0.05, 0.0, 0.12) + vec3(1.0, 0.2, 0.9) * grid(g, 10.0, 0.04);
    return mix(mix(c, bg, uK), c, b);
}
