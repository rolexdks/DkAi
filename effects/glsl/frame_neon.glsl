vec3 fx(vec2 uv) {
    vec2 p = abs(uv - 0.5) * uRes; vec2 h = uRes * 0.44;
    float d = abs(max(p.x - h.x, p.y - h.y));
    vec3 n = hue(uTime * 0.3 + uv.x) * (0.004 * uRes.y / (d + 1.0)) * 4.0;
    return tex(uv) + n * uK;
}
