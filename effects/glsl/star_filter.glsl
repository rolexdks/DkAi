vec3 fx(vec2 uv) {
    vec3 c = tex(uv);
    vec3 acc = vec3(0.0);
    for (int i = 1; i < 9; i++) {
        float f = float(i) * 4.0 / uRes.x;
        acc += max(tex(uv + vec2(f, f)) - 0.75, 0.0) + max(tex(uv - vec2(f, f)) - 0.75, 0.0);
        acc += max(tex(uv + vec2(f, -f)) - 0.75, 0.0) + max(tex(uv - vec2(f, -f)) - 0.75, 0.0);
    }
    return c + acc * 0.6 * uK;
}
