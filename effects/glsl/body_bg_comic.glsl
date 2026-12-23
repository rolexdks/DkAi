vec3 fx(vec2 uv) {
    vec3 c = tex(uv); float b = body(uv);
    vec2 p = toC(uv); float a = atan(p.y, p.x);
    vec3 bg = mix(vec3(1.0, 0.85, 0.1), vec3(1.0, 0.4, 0.1), step(0.5, fract(a * 6.0 / PI + uTime * 0.3)));
    return mix(mix(c, bg, uK), c, b);
}
