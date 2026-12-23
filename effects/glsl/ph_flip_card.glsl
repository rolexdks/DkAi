vec3 fx(vec2 uv) {
    float a = (1.0 - smoothstep(0.0, 0.4, uProg)) * PI * 0.5 * uK;
    float s = cos(a);
    vec2 p = uv - 0.5; p.x /= max(s, 0.01); p.y *= 1.0 + p.x * sin(a) * 0.3;
    vec2 u = p + 0.5;
    return (u.x < 0.0 || u.x > 1.0 || u.y < 0.0 || u.y > 1.0) ? vec3(0.0) : tex(u);
}
