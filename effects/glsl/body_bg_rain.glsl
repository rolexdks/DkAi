vec3 fx(vec2 uv) {
    float b = body(uv); vec3 bg = tex(uv) * vec3(0.75, 0.82, 0.95);
    vec2 p = vec2(uv.x * 80.0, uv.y * 6.0 + uTime * 6.0 + hash(vec2(floor(uv.x * 80.0), 1.0)) * 10.0);
    float drop = step(0.75, hash(vec2(floor(p.x), 2.0))) * smoothstep(0.0, 0.2, fract(p.y)) * (1.0 - smoothstep(0.2, 0.5, fract(p.y)));
    bg += vec3(0.7, 0.8, 0.95) * drop * 0.9;
    return mix(mix(tex(uv), bg, uK), tex(uv), b);
}
