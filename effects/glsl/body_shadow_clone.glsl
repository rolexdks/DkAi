vec3 fx(vec2 uv) {
    vec3 c = tex(uv);
    float b = body(uv);
    vec3 o = c;
    for (int i = 1; i < 4; i++) {
        vec2 off = vec2(float(i) * 0.06 * sin(uTime * 2.0), 0.0) * uK;
        float m = body(uv - off) * (1.0 - b);
        o = mix(o, tex(uv - off) * vec3(0.6, 0.7, 1.0), m * (0.6 - float(i) * 0.15));
    }
    return o;
}
