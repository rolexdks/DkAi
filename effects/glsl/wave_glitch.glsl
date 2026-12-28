vec3 fx(vec2 uv) {
    float b = step(0.5, fract(uTime * 1.3));
    float o = sin(uv.y * 40.0 + uTime * 25.0) * 0.02 * uK * b;
    return vec3(tex(uv + vec2(o * 1.5, 0.0)).r, tex(uv + vec2(o, 0.0)).g, tex(uv - vec2(o, 0.0)).b);
}
