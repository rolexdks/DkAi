vec3 fx(vec2 uv) {
    vec3 c = tex(uv);
    vec2 p = toC(uv);
    vec3 l = vec3(0.0);
    for (int i = 0; i < 5; i++) {
        float fi = float(i);
        vec2 pos = vec2(sin(uTime * (0.7 + fi * 0.3) + fi * 2.0) * 0.6 * asp(), cos(uTime * (0.9 + fi * 0.2) + fi) * 0.4);
        l += hue(fi / 5.0 + uTime * 0.1) * exp(-length(p - pos) * 5.0);
    }
    return mix(c, c * 0.55 + c * l * 1.6 + l * 0.25, uK);
}
