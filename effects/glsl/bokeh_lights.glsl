vec3 fx(vec2 uv) {
    vec3 c = tex(uv);
    vec2 p = toC(uv);
    vec3 acc = vec3(0.0);
    for (int i = 0; i < 20; i++) {
        float fi = float(i);
        vec2 pos = vec2((hash1(fi * 1.3) - 0.5) * asp(), fract(hash1(fi + 4.0) + uTime * 0.03 * (1.0 + hash1(fi))) - 0.5);
        float r = 0.02 + hash1(fi + 8.0) * 0.05;
        acc += vec3(1.0, 0.85, 0.6) * smoothstep(r, r * 0.6, length(p - pos)) * 0.3;
    }
    return c + acc * uK;
}
