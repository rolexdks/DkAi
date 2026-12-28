float safeS(float a, float b, float x) { float d = b - a; d = abs(d) < 1e-5 ? (d < 0.0 ? -1e-5 : 1e-5) : d; float t = clamp((x - a) / d, 0.0, 1.0); return t * t * (3.0 - 2.0 * t); }

vec3 fx(vec2 uv) {
    vec3 c = tex(uv); float acc = 0.0;
    for (int L = 0; L < 3; L++) {
        float fl = float(L);
        vec2 p = uv * vec2(asp(), 1.0) * (8.0 + fl * 7.0) + vec2(uTime * 0.1 * (fl + 1.0), uTime * 0.06);
        p += vec2(sin(uTime * 0.5 + fl), cos(uTime * 0.4 + fl)) * 0.3;
        vec2 id = floor(p); vec2 f = fract(p) - 0.5;
        vec2 o = (vec2(hash(id + fl), hash(id + fl + 3.0)) - 0.5) * 0.7;
        acc += safeS(0.07, 0.0, length(f - o)) * step(0.65, hash(id + fl + 8.0)) * (0.5 + 0.5 * sin(uTime * 2.0 + hash(id) * 30.0));
    }
    return c + vec3(1.0, 0.95, 0.85) * acc * 0.8 * uK * (0.4 + luma(blur(uv, 10.0)));
}
