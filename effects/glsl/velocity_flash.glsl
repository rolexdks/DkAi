vec3 fx(vec2 uv) {
    float b = pow(abs(sin(uTime * PI * 1.0)), 6.0);
    float z = 1.0 + 0.08 * uK * b;
    vec2 c = zoomUv(uv, z);
    vec3 col = vec3(0.0);
    for (int i = 0; i < 6; i++) { float f = float(i) / 6.0; col += tex(mix(c, vec2(0.5), f * 0.06 * b * uK)); }
    col /= 6.0;
    col += vec3(1.0) * b * 0.35 * uK;
    return col;
}
