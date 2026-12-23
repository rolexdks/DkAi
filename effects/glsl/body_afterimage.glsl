vec3 fx(vec2 uv) {
    vec3 c = tex(uv); float b = body(uv); vec3 o = c;
    for (int i = 1; i < 5; i++) {
        vec2 off = vec2(-float(i) * 0.03, 0.0) * uK;
        float m = body(uv - off) * (1.0 - b);
        o = mix(o, hue(float(i) * 0.2 + uTime * 0.3) * luma(tex(uv - off)) * 1.4, m * 0.5);
    }
    return o;
}
