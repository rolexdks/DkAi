vec3 fx(vec2 uv) {
    vec3 c = tex(uv);
    float w = 0.09 * uK;
    float side = step(uv.x, w) + step(1.0 - w, uv.x);
    float hole = step(0.4, fract(uv.y * 10.0 + uTime)) * step(fract(uv.y * 10.0 + uTime), 0.8) * step(abs(fract(uv.x / max(w, 0.001)) - 0.5), 0.25);
    vec3 s = mix(vec3(0.05), vec3(0.95), hole * side);
    return mix(c, s, min(side, 1.0));
}
