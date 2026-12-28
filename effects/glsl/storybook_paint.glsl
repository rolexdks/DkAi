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
    vec2 w = uv + (vec2(fbm(uv * 9.0), fbm(uv * 9.0 + 3.1)) - 0.5) * 2.2 / uRes;
    vec3 c = smoothB(w, 1.5, 0.03);
    c = steps(sat(c, 1.1), 7.0, 0.35);
    // pigment pools at the shape borders, paper shows through in the light
    float edge = clamp(abs(luma(c) - lumB(w, 3.0)) * 5.0, 0.0, 1.0);
    vec3 col = c * (1.0 - edge * 0.22);
    float paper = fbm(uv * vec2(asp(), 1.0) * 60.0);
    col = mix(col, vec3(0.98, 0.96, 0.9), safeS(0.7, 1.0, luma(c)) * 0.35);
    col *= 0.95 + 0.07 * paper;
    float l = ink(uv, 1.0, 0.03);
    col = mix(col, col * vec3(0.45, 0.38, 0.32), l * 0.45);
    return mix(tex(uv), clamp(col, 0.0, 1.0), uK);
}
