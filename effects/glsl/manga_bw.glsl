vec3 fx(vec2 uv) {
    float l = luma(tex(uv));
    float e = smoothstep(0.2, 0.5, edges(uv, 1.0));
    float s = step(0.55, l) + step(0.3, l) * step(l, 0.55) * step(0.5, fract((uv.x - uv.y) * uRes.y / 5.0));
    return mix(tex(uv), vec3(clamp(s, 0.0, 1.0) * (1.0 - e)), uK);
}
