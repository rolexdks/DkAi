vec3 fx(vec2 uv) {
    float e = edges(uv, 1.0);
    float l = luma(tex(uv));
    float hatch = step(0.5, fract((uv.x + uv.y) * uRes.y / 6.0)) * step(l, 0.45) * 0.25;
    vec3 s = vec3(1.0 - smoothstep(0.05, 0.5, e) - hatch) * vec3(0.98, 0.96, 0.92);
    return mix(tex(uv), s, uK);
}
