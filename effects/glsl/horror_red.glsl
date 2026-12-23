vec3 fx(vec2 uv) {
    vec3 c = tex(uv + vec2((noise(vec2(uTime * 30.0, 0.0)) - 0.5) * 0.004 * uK, 0.0));
    float l = luma(c);
    vec3 h = vec3(l * 1.3, l * 0.35, l * 0.35);
    h *= 1.0 - smoothstep(0.2, 0.9, length(toC(uv))) * 0.8;
    h *= 0.8 + 0.2 * step(0.2, noise(vec2(uTime * 10.0, 3.0)));
    return mix(c, h, uK);
}
