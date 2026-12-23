vec3 fx(vec2 uv) {
    float b = pow(abs(sin(uTime * PI * 2.0)), 4.0);
    vec2 o = vec2(noise(vec2(uTime * 18.0, 1.0)) - 0.5, noise(vec2(3.0, uTime * 18.0)) - 0.5) * 0.05 * uK * b;
    return tex(zoomUv(uv + o, 1.0 + 0.12 * uK * b));
}
