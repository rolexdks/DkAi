vec3 fx(vec2 uv) {
    float band = fract(uTime * 0.25); float d = abs(uv.y - (1.0 - band));
    float tr = smoothstep(0.08, 0.0, d) * uK;
    vec2 u = uv + vec2((noise(vec2(uv.y * 200.0, uTime * 30.0)) - 0.5) * 0.06 * tr, 0.0);
    vec3 c = vec3(tex(u + vec2(0.004, 0.0)).r, tex(u).g, tex(u - vec2(0.004, 0.0)).b);
    return mix(c, vec3(hash(uv * uRes + uTime)), tr * 0.6);
}
