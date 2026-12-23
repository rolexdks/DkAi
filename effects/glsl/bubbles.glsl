vec3 fx(vec2 uv) {
    vec3 c = tex(uv);
    vec2 p = uv * vec2(asp(), 1.0) * 7.0; p.y -= uTime * 0.8; p.x += sin(p.y * 0.8) * 0.2;
    vec2 id = floor(p); vec2 f = fract(p) - 0.5;
    float r = hash(id); float s = 0.15 + r * 0.2;
    float ring = smoothstep(0.03, 0.0, abs(length(f) - s)) * step(0.6, r);
    float hl = smoothstep(0.05, 0.0, length(f - vec2(-s * 0.4, s * 0.4))) * step(0.6, r);
    return c + (ring * 0.6 + hl) * uK;
}
