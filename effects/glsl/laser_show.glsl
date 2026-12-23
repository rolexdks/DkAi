vec3 fx(vec2 uv) {
    vec3 c = tex(uv) * mix(1.0, 0.6, uK);
    vec2 o = vec2(0.5, 1.05);
    vec2 d = uv - o; float a = atan(d.x, -d.y);
    float beams = pow(abs(sin(a * 9.0 + uTime * 2.0)), 80.0);
    vec3 col = hue(a * 0.3 + uTime * 0.2) * beams * (1.2 - length(d));
    return c + col * uK * 1.4;
}
