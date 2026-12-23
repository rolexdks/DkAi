vec3 fx(vec2 uv) {
    vec3 c = tex(uv);
    vec2 p = toC(uv);
    vec3 acc = vec3(0.0);
    for (int i = 0; i < 18; i++) {
        float fi = float(i);
        vec2 pos = vec2((hash1(fi) - 0.5) * asp() + sin(uTime * 0.3 + fi) * 0.05, hash1(fi + 9.0) - 0.5 + cos(uTime * 0.4 + fi) * 0.05);
        float r = 0.03 + hash1(fi + 4.0) * 0.06;
        acc += hue(hash1(fi + 2.0)) * smoothstep(r, r * 0.7, length(p - pos)) * 0.35;
    }
    return c + acc * uK;
}
