vec3 fx(vec2 uv) {
    vec2 d = (uv - 0.5);
    vec3 c = vec3(0.0);
    for (int i = 0; i < 10; i++) c += tex(uv - d * float(i) * 0.012 * uK);
    c /= 10.0;
    return mix(tex(uv), c * vec3(1.03, 1.0, 0.97), 0.9);
}
