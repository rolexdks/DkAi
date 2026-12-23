vec3 fx(vec2 uv) {
    vec3 c = tex(uv);
    float x = floor(uv.x * 40.0) / 40.0;
    float h = 0.05 + 0.18 * noise(vec2(x * 20.0, uTime * 4.0));
    float bar = step(uv.y, h) * step(0.2, fract(uv.x * 40.0));
    return mix(c, hue(x + uTime * 0.2), bar * uK);
}
