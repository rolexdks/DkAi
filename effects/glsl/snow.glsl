vec3 fx(vec2 uv) {
    vec3 c = tex(uv);
    float s = 0.0;
    for (int i = 0; i < 3; i++) {
        float fi = float(i); float sc = 10.0 + fi * 8.0;
        vec2 p = uv * vec2(asp(), 1.0) * sc; p.y += uTime * (1.0 + fi * 0.5); p.x += sin(p.y * 0.5 + uTime + fi) * 0.4;
        vec2 id = floor(p); vec2 f = fract(p) - 0.5;
        s += step(0.8, hash(id + fi)) * smoothstep(0.15, 0.0, length(f));
    }
    return mix(c, vec3(1.0), clamp(s, 0.0, 1.0) * uK);
}
