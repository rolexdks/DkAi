vec3 fx(vec2 uv) {
    float e = edges(uv, 1.2); vec3 sketch = vec3(1.0 - smoothstep(0.08, 0.4, e)) * vec3(0.98, 0.96, 0.9);
    float p = smoothstep(0.0, 1.0, uProg * 1.4 - 0.2);
    float m = smoothstep(p - 0.1, p + 0.1, 1.0 - uv.y + (noise(uv * 10.0) - 0.5) * 0.15);
    return mix(tex(uv), sketch, m * uK);
}
