vec3 fx(vec2 uv) {
    vec3 c = tex(uv);
    vec2 p = toC(uv); vec3 acc = vec3(0.0);
    for (int i = 0; i < 16; i++) {
        float fi = float(i);
        vec2 pos = vec2(sin(uTime * 0.3 * (1.0 + hash1(fi)) + fi * 3.0) * 0.5 * asp(), cos(uTime * 0.25 * (1.0 + hash1(fi + 1.0)) + fi) * 0.45);
        acc += vec3(0.8, 1.0, 0.3) * 0.004 / (dot(p - pos, p - pos) + 0.0015) * (0.5 + 0.5 * sin(uTime * 3.0 + fi));
    }
    return c + acc * 0.05 * uK;
}
