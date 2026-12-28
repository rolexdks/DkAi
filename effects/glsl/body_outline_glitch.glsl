vec3 fx(vec2 uv) {
    float j = (step(0.8, hash(vec2(floor(uv.y * 30.0), floor(uTime * 12.0)))) - 0.5) * 0.02;
    float r = bodyEdge(uv + vec2(j + 0.006, 0.0), 5.0); float b = bodyEdge(uv - vec2(j + 0.006, 0.0), 5.0);
    return tex(uv) + vec3(r, 0.0, b) * 1.3 * uK;
}
