vec3 fx(vec2 uv) {
    vec3 c = tex(uv);
    vec2 p = toC(uv) * 5.0;
    vec3 acc = vec3(0.0);
    for (int i = 0; i < 14; i++) {
        float fi = float(i);
        vec2 pos = vec2((hash1(fi) - 0.5) * 5.0 * asp(), mod(hash1(fi + 7.0) * 6.0 + uTime * (0.6 + hash1(fi + 3.0)), 6.0) - 3.0);
        float s = 0.25 + hash1(fi + 11.0) * 0.3;
        float d = sdHeart((p - pos) / s + vec2(0.0, 0.5));
        acc += vec3(1.0, 0.25, 0.45) * smoothstep(0.05, -0.05, d);
    }
    return mix(c, max(c, acc), uK);
}
