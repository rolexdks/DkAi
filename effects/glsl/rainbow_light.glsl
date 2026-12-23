vec3 fx(vec2 uv) {
    vec3 c = tex(uv);
    float band = smoothstep(0.2, 0.0, abs(uv.x + uv.y * 0.6 - fract(uTime * 0.3) * 2.2 + 0.3));
    return mix(c, screenB(c, hue(uv.x * 2.0 + uTime * 0.2) * band * 0.7), uK);
}
