vec3 fx(vec2 uv) {
    vec3 c = tex(uv) * mix(1.0, 0.8, uK);
    vec2 p = uv * vec2(80.0, 3.0); p.y += uTime * 6.0; p.x += p.y * 0.1;
    vec2 id = floor(p); float r = hash(id.xx + id.y * 0.1);
    float drop = step(0.92, r) * smoothstep(0.5, 0.0, abs(fract(p.x) - 0.5)) * fract(p.y + r);
    return c + drop * 0.5 * uK;
}
