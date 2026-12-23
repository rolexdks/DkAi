vec3 fx(vec2 uv) {
    vec3 c = tex(uv);
    vec2 p = uv * vec2(asp(), 1.0) * 30.0;
    p.y -= uTime * 1.5; p.x += sin(p.y * 0.2 + uTime) * 0.5;
    vec2 id = floor(p); vec2 f = fract(p) - 0.5;
    float r = hash(id);
    float s = step(0.92, r) * smoothstep(0.25, 0.0, length(f)) * (0.5 + 0.5 * sin(uTime * 6.0 + r * 30.0));
    return c + vec3(1.0, 0.9, 0.6) * s * 1.3 * uK;
}
