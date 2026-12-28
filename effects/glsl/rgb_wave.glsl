vec3 fx(vec2 uv) {
    float a = 0.012 * uK;
    return vec3(tex(uv + vec2(sin(uv.y * 12.0 + uTime * 5.0) * a, 0.0)).r, tex(uv + vec2(sin(uv.y * 12.0 + uTime * 5.0 + 2.0) * a, 0.0)).g, tex(uv + vec2(sin(uv.y * 12.0 + uTime * 5.0 + 4.0) * a, 0.0)).b);
}
