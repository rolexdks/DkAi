vec3 fx(vec2 uv) {
    vec3 c = tex(uv + vec2(sin(uv.y * 60.0 + uTime * 10.0) * 0.002, 0.0));
    float l = luma(c);
    vec3 h = vec3(0.2, 0.9, 1.0) * l * 1.3;
    h *= 0.8 + 0.2 * sin(uv.y * uRes.y * 0.8 + uTime * 20.0);
    h += vec3(0.0, 0.3, 0.4) * step(0.97, fract(uv.y * 3.0 - uTime));
    return mix(c, h, uK);
}
