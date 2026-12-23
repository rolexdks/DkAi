vec3 fx(vec2 uv) {
    float p = fract(uTime * 1.0);
    float z = 1.0 + 0.35 * uK * exp(-p * 7.0);
    return tex(zoomUv(uv, z));
}
