vec3 fx(vec2 uv) {
    vec2 p = uv * 2.0 - 1.0;
    p *= 1.0 + dot(p, p) * 0.06 * uK;
    vec2 u = p * 0.5 + 0.5;
    if (u.x < 0.0 || u.x > 1.0 || u.y < 0.0 || u.y > 1.0) return vec3(0.0);
    vec3 c = tex(u);
    float m = mod(gl_FragCoord.x, 3.0);
    vec3 mask = vec3(step(m, 1.0), step(1.0, m) * step(m, 2.0), step(2.0, m)) * 0.5 + 0.6;
    c *= mix(vec3(1.0), mask, uK * 0.6);
    c *= 0.85 + 0.15 * sin(u.y * uRes.y * PI * 0.5);
    return c * (1.0 - smoothstep(0.7, 1.4, length(p)) * uK);
}
