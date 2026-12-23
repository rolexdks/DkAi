vec3 fx(vec2 uv) {
    float b = exp(-fract(uTime * 2.0) * 6.0);
    vec3 c = tex(zoomUv(uv, 1.0 + 0.1 * b * uK));
    return c * (1.0 + 0.25 * b * uK);
}
