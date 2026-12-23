vec3 fx(vec2 uv) {
    vec3 c = blur(uv, 1.2);
    c = floor(c * 12.0) / 12.0;
    c = mix(c, c * vec3(0.95, 0.9, 1.05) + 0.05, 0.8);
    c += (hash(uv * uRes + uTime) - 0.5) * 0.08;
    return mix(tex(uv), c, uK);
}
