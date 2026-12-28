vec3 fx(vec2 uv) {
    float b = body(uv); vec3 bg = bigBlur(uv, 16.0 * uK + 4.0);
    vec2 p = uv * vec2(asp(), 1.0) * 7.0; p.y += uTime * 0.05; vec2 id = floor(p); vec2 f = fract(p) - 0.5;
    float d = smoothstep(0.3, 0.25, length(f + (vec2(hash(id), hash(id + 3.0)) - 0.5) * 0.4)) * step(0.75, hash(id + 7.0));
    bg += hue(hash(id) * 0.2 + 0.05) * d * 0.35 * uK;
    return mix(bg, tex(uv), b);
}
