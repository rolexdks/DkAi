vec3 fx(vec2 uv) {
    vec3 c = tex(uv); float l = luma(c);
    vec3 g = vec3(0.1, 1.0, 0.45) * l * 1.2;
    float scan = smoothstep(0.02, 0.0, abs(fract(uv.y - uTime * 0.3) - 0.5));
    float gr = grid(uv * vec2(asp(), 1.0), 12.0, 0.03) * 0.15;
    return mix(c, g, uK) + vec3(0.2, 1.0, 0.5) * (scan * 0.5 + gr) * uK + (hash1(floor(uTime * 20.0)) - 0.5) * 0.06;
}
