float safeS(float a, float b, float x) { float d = b - a; d = abs(d) < 1e-5 ? (d < 0.0 ? -1e-5 : 1e-5) : d; float t = clamp((x - a) / d, 0.0, 1.0); return t * t * (3.0 - 2.0 * t); }

vec3 fx(vec2 uv) {
    vec3 c = tex(uv) * (1.0 - 0.15 * uK); vec3 acc = vec3(0.0);
    for (int L = 0; L < 3; L++) {
        float fl = float(L);
        vec2 p = uv * vec2(asp(), 1.0) * (10.0 + fl * 6.0);
        p.y -= uTime * (1.2 + fl * 0.5); p.x += sin(uTime + p.y * 0.7) * 0.4;
        vec2 id = floor(p); vec2 f = fract(p) - 0.5;
        float h = hash(id + fl * 11.0);
        vec2 o = (vec2(hash(id + 3.0), hash(id + 9.0)) - 0.5) * 0.6;
        float e = safeS(0.09, 0.0, length(f - o)) * step(0.7, h);
        acc += mix(vec3(1.0, 0.35, 0.05), vec3(1.0, 0.8, 0.3), h) * e * (0.7 + 0.3 * sin(uTime * 9.0 + h * 50.0));
    }
    acc += vec3(1.0, 0.35, 0.05) * safeS(0.45, 0.0, uv.y) * 0.18;
    return c + acc * 1.6 * uK;
}
