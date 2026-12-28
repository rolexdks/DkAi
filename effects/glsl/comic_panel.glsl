vec3 fx(vec2 uv) {
    float a = 0.36; float b = 0.62; float bw = 0.012;
    float line = step(abs(uv.y - (a + (uv.x - 0.5) * 0.1)), bw) + step(abs(uv.y - (b - (uv.x - 0.5) * 0.08)), bw) + step(abs(uv.x - 0.55), bw) * step(b, uv.y);
    float frame = step(min(min(uv.x, 1.0 - uv.x), min(uv.y, 1.0 - uv.y)), bw * 1.5);
    vec3 c = floor(tex(uv) * 5.0) / 5.0;
    float dots = step(length(fract(uv * uRes / 6.0) - 0.5), 0.3 * (1.0 - luma(c))) * 0.25;
    vec3 o = c - dots - smoothstep(0.3, 0.6, edges(uv, 1.0)) * 0.8;
    o = mix(o, vec3(1.0), clamp(line + frame, 0.0, 1.0));
    return mix(tex(uv), o, uK);
}
