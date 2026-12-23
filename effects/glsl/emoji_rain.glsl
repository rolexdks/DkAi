vec3 fx(vec2 uv) {
    vec3 c = tex(uv);
    vec2 p = uv * vec2(asp(), 1.0) * 6.0; p.y += uTime * 1.5;
    vec2 id = floor(p); vec2 f = fract(p) - 0.5;
    float r = hash(id);
    f = rot2(f, uTime * 2.0 + r * 6.0);
    float d = sdStar(f, 0.22);
    float m = step(0.6, r) * smoothstep(0.02, -0.02, d);
    return mix(c, vec3(1.0, 0.85, 0.1), m * uK);
}
