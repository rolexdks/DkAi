vec3 fx(vec2 uv) {
    vec3 c = tex(uv);
    float zone = clamp(bodyDil(uv, 40.0) - body(uv), 0.0, 1.0);
    vec2 p = uv * vec2(asp(), 1.0) * 14.0; p.y -= uTime * 1.2;
    vec2 id = floor(p); vec2 f = fract(p) - 0.5;
    float m = step(0.65, hash(id)) * smoothstep(0.05, -0.05, sdHeart(f * 3.2 + vec2(0.0, 0.5)));
    return mix(c, vec3(1.0, 0.3, 0.5), m * zone * uK);
}
