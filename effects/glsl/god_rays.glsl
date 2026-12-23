vec3 fx(vec2 uv) {
    vec3 c = tex(uv);
    vec2 s = vec2(0.75, 1.0);
    vec2 d = (uv - s) / 24.0;
    vec2 u = uv; float acc = 0.0; float w = 1.0;
    for (int i = 0; i < 24; i++) { u -= d; acc += smoothstep(0.6, 0.95, luma(tex(u))) * w; w *= 0.95; }
    float rays = acc / 12.0 * (0.8 + 0.2 * sin(atan(uv.x - s.x, uv.y - s.y) * 30.0 + uTime));
    return c + vec3(1.0, 0.9, 0.7) * rays * uK;
}
