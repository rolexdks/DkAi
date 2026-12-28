vec3 fx(vec2 uv) {
    vec3 c = floor(blur(uv, 2.0) * 4.0 + 0.5) / 4.0; float l = luma(c);
    vec3 r = hue(l * 1.5 + uTime * 0.2) * (0.5 + l);
    float e = smoothstep(0.25, 0.55, edges(uv, 1.5));
    return mix(tex(uv), mix(c, r, 0.55) * (1.0 - e), uK);
}
