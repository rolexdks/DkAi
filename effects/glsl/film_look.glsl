vec3 fx(vec2 uv) {
    vec3 c = tex(uv);
    vec3 f = (c - 0.5) * 1.12 + 0.5; f = f * vec3(1.02, 1.0, 0.95) + vec3(0.02, 0.01, 0.03);
    f = mix(vec3(luma(f)), f, 0.85);
    f += (hash(uv * uRes + uTime) - 0.5) * 0.04;
    float h = 0.1 * uK; float bar = step(uv.y, h) + step(1.0 - h, uv.y);
    return mix(c, f, uK) * (1.0 - bar);
}
