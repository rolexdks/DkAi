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
    vec3 c = smoothB(uv, 1.2, 0.018);
    float L = luma(c);
    // cel shading: light / shadow with a crisp edge, cool violet shadows, warm light
    float lit = safeS(0.36, 0.42, L);
    vec3 base = sat(c, 1.25);
    vec3 shadow = base * vec3(0.72, 0.74, 0.92);
    vec3 light = base * vec3(1.06, 1.03, 0.98) + 0.04;
    vec3 col = mix(shadow, light, lit);
    // bright anime sky: blue areas get cleaner and lighter
    vec3 h = rgb2hsv(c);
    float sky = safeS(0.08, 0.0, abs(h.x - 0.6)) * safeS(0.25, 0.5, h.y);
    col = mix(col, hsv2rgb(vec3(h.x, min(1.0, h.y * 1.2), min(1.0, h.z * 1.15))), sky * 0.6);
    float l = ink(uv, 0.8, 0.02);
    col = mix(col, col * vec3(0.18, 0.12, 0.22), l * 0.75);
    return mix(tex(uv), clamp(col, 0.0, 1.0), uK);
}
