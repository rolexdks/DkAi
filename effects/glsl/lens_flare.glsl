vec3 fx(vec2 uv) {
    vec3 c = tex(uv);
    vec2 p = toC(uv);
    vec2 s = vec2(0.6 * asp() * cos(uTime * 0.3), 0.35);
    float d = length(p - s);
    vec3 f = vec3(1.0, 0.9, 0.7) * (0.04 / (d + 0.02));
    f += vec3(1.0, 0.6, 0.3) * pow(max(0.0, 1.0 - abs((p - s).y) * 40.0), 3.0) * 0.4;
    for (int i = 1; i < 5; i++) { vec2 g = s * (1.0 - float(i) * 0.5); f += hue(float(i) * 0.2) * smoothstep(0.06, 0.04, length(p - g)) * 0.15; }
    return c + f * uK;
}
