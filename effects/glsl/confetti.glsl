vec3 fx(vec2 uv) {
    vec3 c = tex(uv);
    vec2 p = uv * vec2(asp(), 1.0) * 12.0;
    p.y += uTime * 3.0;
    vec2 id = floor(p); vec2 f = fract(p) - 0.5;
    float r = hash(id);
    f = rot2(f + (vec2(hash(id + 1.0), hash(id + 2.0)) - 0.5) * 0.6, uTime * 3.0 + r * 6.0);
    float m = step(0.75, r) * step(abs(f.x), 0.12) * step(abs(f.y), 0.06);
    return mix(c, hue(r * 5.0), m * uK);
}
