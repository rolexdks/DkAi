vec3 fx(vec2 uv) {
    vec2 p = toC(uv);
    vec2 cpos = vec2(sin(uTime * 0.8) * 0.3 * asp(), cos(uTime * 0.6) * 0.2);
    float r = 0.22;
    float d = length(p - cpos);
    if (d < r) { vec2 q = cpos + (p - cpos) * mix(1.0, 0.55, uK); return tex(fromC(q)) + smoothstep(r - 0.01, r, d) * 0.6; }
    return tex(uv);
}
