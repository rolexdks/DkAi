vec3 fx(vec2 uv) {
    float b = step(0.85, fract(uTime * 2.0));
    vec3 c = tex(uv);
    return mix(c, vec3(1.0) - c * 0.2, 0.0) * (1.0 - b * uK);
}
