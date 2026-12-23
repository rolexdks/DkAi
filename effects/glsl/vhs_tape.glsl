vec3 fx(vec2 uv) {
    vec2 u = uv;
    u.x += (noise(vec2(uv.y * 8.0, uTime * 3.0)) - 0.5) * 0.006 * uK;
    float tr = smoothstep(0.03, 0.0, abs(fract(uv.y - uTime * 0.15) - 0.5) - 0.45);
    u.x += tr * 0.02 * uK;
    vec3 c = vec3(tex(u + vec2(0.003 * uK, 0.0)).r, tex(u).g, tex(u - vec2(0.003 * uK, 0.0)).b);
    c *= 0.92 + 0.08 * sin(uv.y * uRes.y * 1.4);
    c += (hash(uv * uRes + uTime) - 0.5) * 0.1 * uK;
    c = mix(c, c * vec3(1.05, 0.98, 0.9), uK);
    return mix(tex(uv), c, uK);
}
