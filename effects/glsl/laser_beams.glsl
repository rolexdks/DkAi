float safeS(float a, float b, float x) { float d = b - a; d = abs(d) < 1e-5 ? (d < 0.0 ? -1e-5 : 1e-5) : d; float t = clamp((x - a) / d, 0.0, 1.0); return t * t * (3.0 - 2.0 * t); }

vec3 fx(vec2 uv) {
    vec3 c = tex(uv) * (1.0 - 0.35 * uK);
    vec3 acc = vec3(0.0);
    for (int i = 0; i < 4; i++) {
        float fi = float(i);
        vec2 o = vec2(0.15 + 0.23 * fi, 1.05);
        float a = -1.5708 + sin(uTime * (0.9 + fi * 0.3) + fi * 2.0) * 0.7;
        vec2 dir = vec2(cos(a), sin(a));
        vec2 d = (uv - o) * vec2(asp(), 1.0);
        float dist = abs(d.x * dir.y - d.y * dir.x);
        float beam = (safeS(0.006, 0.0, dist) + exp(-dist * 60.0) * 0.4) * step(0.0, dot(d, dir));
        acc += mix(vec3(1.0, 0.1, 0.2), vec3(0.2, 1.0, 0.3), mod(fi, 2.0)) * beam;
    }
    return c + acc * uK;
}
