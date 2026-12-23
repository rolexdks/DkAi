vec3 fx(vec2 uv) {
    vec3 c = tex(uv);
    vec3 r = c * vec3(1.05, 1.0, 0.85) + vec3(0.04, 0.03, 0.0);
    r = (r - 0.5) * 0.9 + 0.52;
    r *= 1.0 - smoothstep(0.5, 1.1, length(toC(uv))) * 0.4;
    return mix(c, r, uK);
}
