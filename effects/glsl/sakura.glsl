vec3 fx(vec2 uv) {
    vec3 c = tex(uv);
    vec2 p = uv * vec2(asp(), 1.0) * 8.0; p.y += uTime * 0.8; p.x += uTime * 0.4 + sin(p.y + uTime) * 0.3;
    vec2 id = floor(p); vec2 f = fract(p) - 0.5;
    float r = hash(id);
    f = rot2(f, uTime + r * 6.0);
    float m = step(0.75, r) * smoothstep(0.02, 0.0, length(f * vec2(1.0, 1.8)) - 0.14);
    return mix(c, vec3(1.0, 0.7, 0.8), m * uK);
}
