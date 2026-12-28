float safeS(float a, float b, float x) { float d = b - a; d = abs(d) < 1e-5 ? (d < 0.0 ? -1e-5 : 1e-5) : d; float t = clamp((x - a) / d, 0.0, 1.0); return t * t * (3.0 - 2.0 * t); }

vec3 fx(vec2 uv) {
    vec3 c = tex(uv); float l = luma(c) * 1.6 + 0.08;
    float n = hash(uv * uRes + floor(uTime * 24.0)) * 0.18;
    vec3 g = vec3(0.15, 1.0, 0.25) * (l + n) * (0.92 + 0.08 * sin(uv.y * uRes.y * 1.5));
    float d = length(toC(uv)); float ring = safeS(0.5, 0.46, d);
    vec2 p = toC(uv); float cross = (safeS(0.003, 0.0, abs(p.x)) + safeS(0.003, 0.0, abs(p.y))) * step(d, 0.42) * step(0.04, d);
    return mix(c, g * ring + vec3(0.2, 1.0, 0.3) * cross * 0.6, uK);
}
