float safeS(float a, float b, float x) { float d = b - a; d = abs(d) < 1e-5 ? (d < 0.0 ? -1e-5 : 1e-5) : d; float t = clamp((x - a) / d, 0.0, 1.0); return t * t * (3.0 - 2.0 * t); }

vec3 fx(vec2 uv) {
    vec3 c = mix(tex(uv), vec3(0.85, 0.9, 1.0), 0.18 * uK);
    float acc = 0.0;
    for (int L = 0; L < 4; L++) {
        float fl = float(L);
        vec2 p = uv * vec2(asp(), 1.0) * (6.0 + fl * 5.0);
        p += vec2(uTime * (2.5 + fl), uTime * (1.5 + fl * 0.6));
        vec2 id = floor(p); vec2 f = fract(p) - 0.5;
        vec2 o = (vec2(hash(id + fl), hash(id + fl + 4.0)) - 0.5) * 0.6;
        acc += safeS(0.08 - fl * 0.012, 0.0, length(f - o)) * step(0.4, hash(id + 9.0 + fl));
    }
    float gust = fbm(uv * 3.0 + vec2(uTime * 1.5, 0.0)) * 0.25;
    return c + vec3(acc) * uK + gust * uK;
}
