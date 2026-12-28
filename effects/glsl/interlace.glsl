vec3 fx(vec2 uv) {
    float line = mod(floor(uv.y * uRes.y / 2.0), 2.0);
    float sh = (line - 0.5) * 0.012 * uK * (0.6 + 0.4 * sin(uTime * 13.0));
    vec3 c = tex(uv + vec2(sh, 0.0));
    return c * (0.9 + 0.1 * line);
}
