vec3 fx(vec2 uv) {
    float t = floor(uTime * 8.0);
    float row = floor(uv.y * (6.0 + 10.0 * hash1(t)));
    float on = step(0.55, hash1(row * 7.1 + t));
    return tex(uv + vec2((hash1(row + t * 3.3) - 0.5) * 0.25 * uK * on, 0.0));
}
