vec3 fx(vec2 uv) {
    vec3 c = tex(uv); float zone = 1.0 - body(uv);
    vec2 p = uv * vec2(asp(), 1.0) * 8.0; p.y += uTime * 0.7; p.x += sin(p.y * 1.3 + uTime) * 0.3;
    vec2 id = floor(p); vec2 f = rot2(fract(p) - 0.5, hash(id) * 6.0 + uTime);
    float m = step(0.6, hash(id)) * smoothstep(0.02, -0.02, length(f * vec2(1.0, 1.8)) - 0.16);
    return mix(c, vec3(0.9, 0.15, 0.3) * (0.8 + 0.3 * f.y), m * zone * uK);
}
