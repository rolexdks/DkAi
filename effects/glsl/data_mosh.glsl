vec3 fx(vec2 uv) {
    vec2 b = floor(uv * 24.0) / 24.0;
    float n = noise(b * 6.0 + floor(uTime * 6.0));
    vec2 off = (vec2(noise(b * 9.0 + uTime), noise(b * 7.0 - uTime)) - 0.5) * 0.08 * uK * step(0.55, n);
    vec3 c = tex(uv + off);
    return mix(c, tex(b + off), 0.4 * uK * step(0.55, n));
}
