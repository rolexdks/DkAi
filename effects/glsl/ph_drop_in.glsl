vec3 fx(vec2 uv) {
    float t = smoothstep(0.0, 0.35, uProg);
    float y = (1.0 - t) * 1.2 - sin(t * PI) * 0.05;
    vec2 u = uv - vec2(0.0, y * uK);
    return (u.y < 0.0 || u.y > 1.0) ? vec3(0.0) : tex(u);
}
