vec3 fx(vec2 uv) {
    float b = body(uv); vec2 d = (uv - 0.5); vec3 s = vec3(0.0);
    for (int i = 0; i < 12; i++) s += tex(uv - d * float(i) * 0.012 * uK);
    return mix(s / 12.0, tex(uv), b);
}
