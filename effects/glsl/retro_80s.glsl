vec3 fx(vec2 uv) {
    vec3 c = tex(uv);
    vec3 r = vec3(c.r * 1.1 + 0.05, c.g * 0.85 + 0.03, c.b * 1.2 + 0.08);
    r = mix(vec3(luma(r)), r, 1.3);
    r *= 0.95 + 0.05 * sin(uv.y * uRes.y);
    return mix(c, r, uK);
}
