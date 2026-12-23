vec3 fx(vec2 uv) {
    float t = floor(uTime * 10.0);
    vec2 b = floor(uv * vec2(8.0, 14.0));
    float n = hash(b + t);
    vec2 u = uv;
    if (n > 1.0 - 0.25 * uK) u += (vec2(hash(b * 2.0 + t), hash(b * 3.0 + t)) - 0.5) * 0.15;
    vec3 c = tex(u);
    if (n > 1.0 - 0.08 * uK) c = c.gbr;
    return c;
}
