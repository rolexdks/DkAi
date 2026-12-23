vec3 fx(vec2 uv) {
    vec2 p = toC(uv);
    float depth = smoothstep(0.7, 0.0, length(p));
    vec2 off = vec2(sin(uTime * 0.8), cos(uTime * 0.6) * 0.5) * 0.03 * uK * depth;
    return tex(zoomUv(uv, 1.08) + off);
}
