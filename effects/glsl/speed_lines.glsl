vec3 fx(vec2 uv) {
    vec3 c = tex(uv);
    vec2 p = toC(uv);
    float a = atan(p.y, p.x);
    float n = hash(vec2(floor(a * 60.0), floor(uTime * 12.0)));
    float line = step(0.6, n) * smoothstep(0.25, 0.7, length(p));
    return mix(c, vec3(1.0), line * uK * 0.9);
}
