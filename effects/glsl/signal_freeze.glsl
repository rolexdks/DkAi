float safeS(float a, float b, float x) { float d = b - a; d = abs(d) < 1e-5 ? (d < 0.0 ? -1e-5 : 1e-5) : d; float t = clamp((x - a) / d, 0.0, 1.0); return t * t * (3.0 - 2.0 * t); }

vec3 fx(vec2 uv) {
    float t = floor(uTime * 4.0); float on = step(0.55, hash1(t));
    vec2 blk = floor(uv * vec2(6.0, 18.0));
    float sh = step(0.7, hash(blk + t)) * on;
    vec2 q = uv + vec2((hash(blk + t * 3.0) - 0.5) * 0.15 * sh * uK, 0.0);
    vec3 c = tex(q);
    c = mix(c, vec3(c.r, c.b, c.g), sh * 0.7);
    return c + on * 0.05 * uK * sin(uv.y * uRes.y * 2.0);
}
