vec3 fx(vec2 uv) {
    vec3 c = tex(uv);
    vec2 p = toC(uv);
    float a = atan(p.y, p.x);
    float rays = step(0.5, fract(a * 8.0 / PI + uTime * 0.5));
    float r = length(p);
    float pulse = exp(-fract(uTime) * 4.0);
    vec3 bg = mix(vec3(1.0, 0.85, 0.1), vec3(1.0, 0.3, 0.1), rays);
    float m = smoothstep(0.25, 0.8, r) * pulse;
    return mix(c, bg, m * uK);
}
