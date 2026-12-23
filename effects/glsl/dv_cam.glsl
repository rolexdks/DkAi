vec3 fx(vec2 uv) {
    vec3 c = blur(uv, 0.8) * 0.6 + tex(uv) * 0.4;
    c = mix(vec3(luma(c)), c, 0.85) * vec3(1.0, 1.02, 1.05);
    float rec = step(length((uv - vec2(0.08, 0.92)) * vec2(asp(), 1.0)), 0.018) * step(0.5, fract(uTime));
    c = mix(c, vec3(1.0, 0.1, 0.1), rec * uK);
    float frame = step(abs(uv.x - 0.5), 0.45) * step(abs(uv.y - 0.5), 0.44);
    float corner = (1.0 - frame) * step(abs(uv.x - 0.5), 0.46) * step(abs(uv.y - 0.5), 0.45) * (step(0.4, abs(uv.x - 0.5)) * step(0.39, abs(uv.y - 0.5)));
    c = mix(c, vec3(1.0), corner * uK);
    return mix(tex(uv), c, uK);
}
