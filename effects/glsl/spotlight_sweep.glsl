vec3 fx(vec2 uv) {
    vec3 c = tex(uv);
    vec2 p = toC(uv);
    vec2 s = vec2(sin(uTime * 1.2) * 0.4 * asp(), sin(uTime * 0.8) * 0.2);
    float l = smoothstep(0.45, 0.1, length(p - s));
    return mix(c, c * (0.25 + 1.2 * l), uK);
}
