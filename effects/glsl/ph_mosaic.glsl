vec3 fx(vec2 uv) {
    vec2 g = uv * vec2(asp(), 1.0) * mix(80.0, 25.0, uK);
    vec2 id = floor(g); vec2 f = fract(g);
    vec3 c = tex((id + 0.5) / (vec2(asp(), 1.0) * mix(80.0, 25.0, uK)));
    float b = smoothstep(0.0, 0.08, min(min(f.x, f.y), min(1.0 - f.x, 1.0 - f.y)));
    return c * mix(0.6, 1.0, b);
}
