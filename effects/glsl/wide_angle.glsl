float safeS(float a, float b, float x) { float d = b - a; d = abs(d) < 1e-5 ? (d < 0.0 ? -1e-5 : 1e-5) : d; float t = clamp((x - a) / d, 0.0, 1.0); return t * t * (3.0 - 2.0 * t); }

vec3 fx(vec2 uv) {
    vec2 p = toC(uv); float r2 = dot(p, p);
    vec2 q = p * (1.0 - 0.35 * uK * r2) / (1.0 - 0.08 * uK);
    return texMir(fromC(q)) * (1.0 - 0.25 * uK * r2);
}
