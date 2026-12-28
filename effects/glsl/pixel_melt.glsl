vec3 fx(vec2 uv) {
    float col = floor(uv.x * 80.0);
    float d = hash1(col) * 0.25 * uK * clamp(uProg * 1.5, 0.0, 1.0);
    return tex(vec2(uv.x, min(1.0, uv.y + d)));
}
