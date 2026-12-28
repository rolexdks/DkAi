vec3 fx(vec2 uv) {
    vec3 c = tex(uv); vec2 p = toC(uv) - vec2(0.0, 0.32);
    for (int i = 0; i < 5; i++) {
        float a = uTime * 3.0 + float(i) * TAU / 5.0;
        vec2 o = vec2(cos(a) * 0.22, sin(a) * 0.06);
        vec2 q = rot2(p - o, uTime * 4.0); float qa = atan(q.y, q.x);
        float s = length(q) - 0.045 * (0.62 + 0.38 * cos(qa * 5.0));
        float sc = 0.8 + 0.4 * sin(a);
        c = mix(c, vec3(1.0, 0.85, 0.1), smoothstep(0.006, 0.0, s) * uK * sc);
        c = mix(c, vec3(0.2, 0.1, 0.0), smoothstep(0.012, 0.006, abs(s)) * uK);
    }
    return c;
}
