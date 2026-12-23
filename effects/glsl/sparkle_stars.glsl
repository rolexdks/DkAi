vec3 fx(vec2 uv) {
    vec3 c = tex(uv);
    vec2 p = toC(uv);
    float acc = 0.0;
    for (int i = 0; i < 24; i++) {
        float fi = float(i);
        vec2 pos = vec2((hash1(fi) - 0.5) * asp(), hash1(fi + 5.0) - 0.5);
        float tw = 0.5 + 0.5 * sin(uTime * (3.0 + hash1(fi + 2.0) * 4.0) + fi);
        acc += sparkle(p - pos, 0.03 + 0.03 * tw) * tw;
    }
    return c + vec3(1.0, 0.95, 0.8) * acc * uK * 1.5;
}
