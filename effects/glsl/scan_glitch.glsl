vec3 fx(vec2 uv) {
    float y = fract(uTime * 0.7);
    float band = smoothstep(0.06, 0.0, abs(uv.y - y));
    vec2 u = uv + vec2((hash(vec2(floor(uv.y * 200.0), uTime)) - 0.5) * 0.08 * band * uK, 0.0);
    vec3 c = tex(u);
    return c + band * 0.15 * uK;
}
