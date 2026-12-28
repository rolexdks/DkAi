vec3 fx(vec2 uv) {
    float t = floor(uTime * 6.0); float band = floor(uv.y * 5.0);
    float on = step(0.5, hash1(band + t * 1.7)) * step(0.4, uK);
    vec2 u = vec2(mix(uv.x, 1.0 - uv.x, on), uv.y);
    return tex(u) * (1.0 + on * 0.08);
}
