vec3 fx(vec2 uv) {
    vec3 c = tex(uv);
    vec3 g = vec3(c.r * 1.2 + c.b * 0.3, c.g * 0.6, c.b * 1.3 + c.r * 0.2);
    float s = step(0.92, hash(vec2(floor(uv.y * 40.0), floor(uTime * 8.0))));
    g = mix(g, vec3(1.0, 0.1, 0.8), s * 0.5);
    return mix(c, g, uK);
}
