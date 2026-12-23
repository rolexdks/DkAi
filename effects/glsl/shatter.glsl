vec3 fx(vec2 uv) {
    vec2 g = uv * vec2(6.0 * asp(), 6.0);
    vec2 id = floor(g + vec2(noise(g * 0.7) * 0.8, 0.0));
    vec2 off = (vec2(hash(id), hash(id + 3.0)) - 0.5) * 0.06 * uK * (0.5 + 0.5 * sin(uTime * 2.0));
    vec3 c = tex(uv + off);
    float crack = smoothstep(0.03, 0.0, abs(fract(g.x + noise(g * 0.7) * 0.8) - 0.0)) + smoothstep(0.03, 0.0, abs(fract(g.y)));
    return c + crack * 0.25 * uK;
}
