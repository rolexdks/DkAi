vec3 fx(vec2 uv) {
    float s = step(0.5, fract(uTime * 8.0));
    vec3 c = tex(uv);
    return mix(c, mix(c * 0.15, vec3(1.0) - c, 0.0), s * uK);
}
