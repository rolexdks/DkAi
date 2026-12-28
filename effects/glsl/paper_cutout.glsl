vec3 fx(vec2 uv) {
    float l = luma(blur(uv, 4.0)); float lv = floor(l * 4.0) / 4.0;
    float ls = floor(luma(blur(uv + vec2(4.0, -4.0) / uRes, 4.0)) * 4.0) / 4.0;
    vec3 base = mix(vec3(0.15, 0.25, 0.5), vec3(1.0, 0.85, 0.6), lv) * mix(vec3(1.0), tex(uv) * 1.6, 0.35);
    float shadow = step(lv, ls - 0.01) * 0.3;
    float paper = 0.92 + 0.08 * noise(uv * uRes / 3.0);
    return mix(tex(uv), base * paper * (1.0 - shadow), uK);
}
