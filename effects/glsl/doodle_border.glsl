vec3 fx(vec2 uv) {
    float t = floor(uTime * 8.0);
    float j = (noise(uv * 30.0 + t * 3.1) - 0.5) * 0.02;
    float d = min(min(uv.x, 1.0 - uv.x), min(uv.y, 1.0 - uv.y)) + j;
    vec3 c = tex(uv);
    vec3 col = hue(floor((uv.x + uv.y) * 6.0) / 6.0 + t * 0.05);
    c = mix(c, col, smoothstep(0.045, 0.035, d) * smoothstep(0.015, 0.025, d) * uK);
    float dots = step(length(fract(uv * vec2(asp(), 1.0) * 8.0) - 0.5), 0.12) * smoothstep(0.03, 0.0, d);
    return mix(c, vec3(1.0), dots * uK);
}
