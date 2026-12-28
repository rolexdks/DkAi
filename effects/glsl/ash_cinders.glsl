float safeS(float a, float b, float x) { float d = b - a; d = abs(d) < 1e-5 ? (d < 0.0 ? -1e-5 : 1e-5) : d; float t = clamp((x - a) / d, 0.0, 1.0); return t * t * (3.0 - 2.0 * t); }

vec3 fx(vec2 uv) {
    vec3 c = tex(uv) * mix(1.0, 0.8, uK); vec3 acc = vec3(0.0);
    for (int L = 0; L < 3; L++) {
        float fl = float(L);
        vec2 p = uv * vec2(asp(), 1.0) * (7.0 + fl * 5.0); p.y += uTime * (0.4 + fl * 0.2); p.x += sin(uTime * 0.7 + p.y + fl) * 0.5;
        vec2 id = floor(p); vec2 f = fract(p) - 0.5;
        float h = hash(id + fl * 5.0);
        float m = safeS(0.07, 0.0, length(f - (vec2(hash(id + 2.0), hash(id + 6.0)) - 0.5) * 0.6)) * step(0.6, h);
        acc += mix(vec3(0.6), vec3(1.0, 0.45, 0.1), step(0.85, h)) * m;
    }
    return c + acc * uK;
}
