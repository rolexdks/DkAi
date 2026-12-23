vec3 fx(vec2 uv) {
    float t = floor(uTime * 20.0);
    vec3 c = tex(uv + vec2((noise(vec2(uv.y * 80.0, t)) - 0.5) * 0.02 * uK, 0.0));
    float n = hash(uv * uRes + t);
    float burst = step(0.85, hash(vec2(t, 2.0)));
    return mix(c, vec3(n), burst * 0.5 * uK);
}
