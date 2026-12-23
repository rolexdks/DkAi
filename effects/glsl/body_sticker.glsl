vec3 fx(vec2 uv) {
    float b = body(uv); float d = bodyDil(uv, 14.0);
    float sh = bodyDil(uv + vec2(-0.012, 0.012), 14.0);
    vec3 bg = tex(uv) * (1.0 - sh * 0.4 * uK);
    vec3 c = mix(bg, vec3(1.0), clamp(d - b, 0.0, 1.0) * uK);
    return mix(c, tex(uv), b);
}
