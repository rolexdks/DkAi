vec3 fx(vec2 uv) {
    vec2 q = floor(uv * 2.0);
    vec2 u = fract(uv * 2.0);
    float l = luma(tex(u));
    float id = q.x + q.y * 2.0;
    vec3 a = hue(id * 0.25 + 0.05); vec3 b = hue(id * 0.25 + 0.55);
    vec3 p = mix(a, b, step(0.5, l));
    return mix(tex(uv), p, uK);
}
