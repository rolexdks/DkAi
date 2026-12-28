vec3 fx(vec2 uv) {
    vec2 g = uv * vec2(asp() * 30.0, 30.0); vec2 id = floor(g);
    float sp = 0.5 + hash1(id.x) * 1.5;
    float head = fract(-uTime * sp * 0.3 + hash1(id.x * 3.0));
    float y = fract(1.0 - uv.y);
    float trail = smoothstep(0.35, 0.0, fract(y - head + 1.0)) ;
    float glyph = step(0.5, hash(id + floor(uTime * 8.0 * hash1(id.y))));
    vec2 f = fract(g); float cellOn = step(0.15, f.x) * step(f.x, 0.85) * step(0.1, f.y) * step(f.y, 0.9);
    vec3 c = tex(uv); vec3 base = vec3(0.0, luma(c) * 0.6, 0.0);
    return mix(c, base, 0.7 * uK) + vec3(0.2, 1.0, 0.35) * trail * glyph * cellOn * uK;
}
