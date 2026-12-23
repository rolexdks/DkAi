vec3 fx(vec2 uv) {
    vec2 p = abs(uv - 0.5) * uRes; vec2 h = uRes * (0.5 - 0.04 * uK);
    float r = 0.08 * uRes.y * uK; vec2 q = p - h + r;
    float d = length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - r;
    return mix(tex(uv), vec3(0.0), smoothstep(-1.0, 1.0, d));
}
