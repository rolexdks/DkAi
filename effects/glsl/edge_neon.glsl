vec3 fx(vec2 uv) {
    float e = edges(uv, 1.5);
    vec3 n = hue(uv.y * 0.5 + uTime * 0.3) * smoothstep(0.15, 0.6, e) * 1.6;
    return mix(tex(uv), n + tex(uv) * 0.15, uK);
}
