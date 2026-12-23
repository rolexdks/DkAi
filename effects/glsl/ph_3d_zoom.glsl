vec3 fx(vec2 uv) {
    vec2 p = toC(uv);
    float z = 1.0 + 0.2 * uK * uProg;
    float tilt = sin(uProg * PI) * 0.05 * uK;
    p.x *= 1.0 + p.y * tilt; p.y *= 1.0 - p.x * tilt * 0.5;
    return tex(fromC(p / z));
}
