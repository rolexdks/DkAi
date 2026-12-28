vec3 fx(vec2 uv) {
    vec2 blk = floor(uv * uRes / 16.0); float t = floor(uTime * 6.0);
    float on = step(0.82, hash(blk * 0.37 + t));
    vec2 q = (blk + 0.5) * 16.0 / uRes;
    vec3 c = mix(tex(uv), tex(q + vec2(hash(blk + t) - 0.5, 0.0) * 0.1), on * uK);
    c = mix(c, floor(c * 4.0) / 4.0 * vec3(1.2, 0.8, 1.3), on * 0.6 * uK);
    return c;
}
