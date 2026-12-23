vec3 fx(vec2 uv) {
    float b = pow(max(0.0, 1.0 - fract(uTime * 1.5) * 3.0), 2.0);
    return mix(tex(uv), vec3(1.0), b * uK);
}
