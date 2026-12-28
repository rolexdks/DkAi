vec3 fx(vec2 uv) {
    vec3 o = tex(uv); float b = body(uv);
    for (int i = 6; i >= 1; i--) {
        vec2 off = vec2(float(i) * 0.025 * uK, float(i) * 0.004 * sin(uTime * 3.0));
        float m = body(uv - off) * (1.0 - b);
        o = mix(o, hue(float(i) / 6.0 + uTime * 0.2), m * 0.55);
    }
    return o;
}
