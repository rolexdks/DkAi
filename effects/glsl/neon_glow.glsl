vec3 fx(vec2 uv) {
    vec3 c = tex(uv);
    vec3 b = bigBlur(uv, 12.0);
    vec3 n = pow(b, vec3(1.5)) * vec3(1.0, 0.3, 1.2) * 1.6;
    return mix(c, screenB(c * 0.8, n), uK);
}
