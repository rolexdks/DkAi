vec3 fx(vec2 uv) {
    float h = 0.12 * uK * smoothstep(0.0, 0.15, uProg);
    float bar = step(uv.y, h) + step(1.0 - h, uv.y);
    return tex(uv) * (1.0 - bar);
}
