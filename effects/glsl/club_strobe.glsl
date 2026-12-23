vec3 fx(vec2 uv) {
    vec3 c = tex(uv);
    float s = step(0.7, hash(vec2(floor(uTime * 10.0), 1.0)));
    vec3 col = hue(hash(vec2(floor(uTime * 5.0), 3.0)));
    return mix(c, c * col * 1.5 + s * 0.4, uK);
}
