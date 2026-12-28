float safeS(float a, float b, float x) { float d = b - a; d = abs(d) < 1e-5 ? (d < 0.0 ? -1e-5 : 1e-5) : d; float t = clamp((x - a) / d, 0.0, 1.0); return t * t * (3.0 - 2.0 * t); }

// edge-aware smoothing (bilateral, 5x5): flat colour areas, edges stay sharp
vec3 smoothB(vec2 uv, float sp, float tol) {
    vec3 c = tex(uv); vec3 acc = c; float ws = 1.0;
    for (int y = -2; y <= 2; y++) for (int x = -2; x <= 2; x++) {
        if (x == 0 && y == 0) continue;
        vec2 o = vec2(float(x), float(y));
        vec3 s = tex(uv + o * sp / uRes);
        vec3 d = s - c;
        float w = exp(-dot(o, o) / 4.0) * exp(-dot(d, d) / tol);
        acc += s * w; ws += w;
    }
    return acc / ws;
}
float lumB(vec2 uv, float r) { return luma(blur(uv, r)); }
// XDoG ink: 1 = line. Only where the centre is darker than its surround (real outlines), noise is ignored.
float ink(vec2 uv, float w, float th) {
    float g1 = lumB(uv, w);
    float g2 = lumB(uv, w * 2.6);
    float d = g2 - g1;
    return safeS(th, th * 2.4, d);
}
// soft colour steps on brightness only (hue + saturation kept, so skin stays skin)
vec3 steps(vec3 c, float n, float soft) {
    float L = max(luma(c), 1e-3);
    float x = L * n;
    float q = (floor(x) + safeS(0.5 - soft, 0.5 + soft, fract(x))) / n;
    return clamp(c * (q / L), 0.0, 1.0);
}
vec3 sat(vec3 c, float s) { return clamp(mix(vec3(luma(c)), c, s), 0.0, 1.0); }
float boil() { return floor(uTime * 8.0); }
vec2 boilUv(vec2 uv, float a) { float b = boil(); return uv + (vec2(hash1(b), hash1(b + 7.3)) - 0.5) * a / uRes; }

vec3 fx(vec2 uv) {
    vec3 c = smoothB(uv, 2.2, 0.05);
    c = steps(sat(c, 1.4), 6.0, 0.3);
    vec2 e = 1.2 / uRes;
    float gx = luma(blur(uv + vec2(e.x, 0.0), 1.5)) - luma(blur(uv - vec2(e.x, 0.0), 1.5));
    float gy = luma(blur(uv + vec2(0.0, e.y), 1.5)) - luma(blur(uv - vec2(0.0, e.y), 1.5));
    float relief = clamp(0.5 + (-gx + gy) * 5.0, 0.0, 1.0);
    vec3 col = c * (0.82 + 0.36 * relief);
    col += pow(relief, 6.0) * 0.12;
    // fingerprint texture of clay
    col *= 0.97 + 0.05 * noise(uv * vec2(asp(), 1.0) * 140.0);
    return mix(tex(uv), clamp(col, 0.0, 1.0), uK);
}
