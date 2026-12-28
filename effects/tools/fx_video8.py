# Pro cartoon looks for the Cartoon Story templates.
# The older cartoon shaders use a Sobel edge on the raw frame, which draws thick black blotches on eyes,
# lips and noisy areas. These use: edge-aware (bilateral) smoothing first, soft colour steps that keep skin
# tones, and thin XDoG ink lines that only appear on real shapes.
from fx_video7 import add

T = ("Trending",)

TOON = """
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
"""

add("toon_2d_clean", "2D Cartoon Clean", "Cartoon", TOON + """
vec3 fx(vec2 uv) {
    vec3 c = smoothB(uv, 1.1, 0.02);
    c = smoothB(uv, 0.6, 0.012) * 0.5 + c * 0.5;
    vec3 t = steps(sat(c, 1.3), 6.0, 0.18);
    t = mix(t, t * vec3(1.03, 1.0, 0.96), 0.5);
    float l = ink(boilUv(uv, 0.35), 0.9, 0.018);
    vec3 r = mix(t, t * vec3(0.12, 0.1, 0.14), l * 0.85);
    return mix(tex(uv), r, uK);
}""", also=T)

add("toon_3d_soft", "3D Toon (Pixar look)", "Cartoon", TOON + """
vec3 fx(vec2 uv) {
    vec3 c = smoothB(uv, 2.2, 0.05);
    c = smoothB(uv, 1.0, 0.03) * 0.3 + c * 0.7;
    c = steps(c, 10.0, 0.45);
    // soft 3D shading from the smoothed brightness (light from the top left)
    vec2 e = 1.5 / uRes;
    float gx = luma(blur(uv + vec2(e.x, 0.0), 2.0)) - luma(blur(uv - vec2(e.x, 0.0), 2.0));
    float gy = luma(blur(uv + vec2(0.0, e.y), 2.0)) - luma(blur(uv - vec2(0.0, e.y), 2.0));
    float shade = clamp(0.5 + (-gx * 0.7 + gy * 0.7) * 6.0, 0.0, 1.0);
    vec3 col = sat(c, 1.5) * (0.8 + 0.4 * shade);
    col += blur(uv, 6.0) * 0.12 * safeS(0.5, 0.9, luma(c));
    // big soft highlights + warm bounce light
    col += vec3(1.0, 0.95, 0.85) * pow(safeS(0.62, 0.95, luma(c)), 2.0) * 0.18;
    col = mix(col, col * vec3(1.06, 1.0, 0.92), 0.6);
    // gentle contrast curve
    col = col * col * (3.0 - 2.0 * col) * 0.35 + col * 0.65;
    return mix(tex(uv), clamp(col, 0.0, 1.0), uK);
}""", also=T)

add("anime_clean", "Anime Clean", "Cartoon", TOON + """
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
}""", also=T)

add("storybook_paint", "Storybook Watercolor", "Cartoon", TOON + """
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
}""", also=T)

add("comic_ink_clean", "Comic Ink Clean", "Cartoon", TOON + """
vec3 fx(vec2 uv) {
    vec3 c = smoothB(uv, 1.2, 0.02);
    vec3 col = steps(sat(c, 1.45), 4.0, 0.08);
    // halftone dots only inside the shadows
    vec2 p = rot2(uv * vec2(asp(), 1.0) * 90.0, 0.785);
    float dotm = length(fract(p) - 0.5);
    float sh = safeS(0.45, 0.2, luma(c));
    col *= 1.0 - (1.0 - safeS(0.18, 0.24, dotm - (1.0 - sh) * 0.3)) * sh * 0.45;
    float l = ink(uv, 0.9, 0.014);
    col = mix(col, vec3(0.05), l * 0.92);
    return mix(tex(uv), clamp(col, 0.0, 1.0), uK);
}""", also=T)

add("crayon_kids", "Crayon Kids", "Cartoon", TOON + """
vec3 fx(vec2 uv) {
    vec3 c = smoothB(uv, 1.3, 0.025);
    vec3 col = steps(sat(c, 1.4), 5.0, 0.25);
    // wax strokes: directional noise, a little brighter paper between strokes
    vec2 q = rot2(uv * vec2(asp(), 1.0), 0.5);
    float s = noise(vec2(q.x * 220.0, q.y * 18.0) + boil() * 3.0);
    col = mix(col, vec3(1.0, 0.98, 0.93), safeS(0.62, 0.95, s) * 0.32);
    float l = ink(boilUv(uv, 0.6), 1.0, 0.02);
    col = mix(col, col * 0.35, l * 0.8);
    return mix(tex(uv), clamp(col, 0.0, 1.0), uK);
}""", also=T)

add("clay_soft", "Clay Soft", "Cartoon", TOON + """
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
}""", also=T)

add("paper_cut_clean", "Paper Cut-out", "Cartoon", TOON + """
vec3 layer(vec2 uv) { return steps(sat(smoothB(uv, 1.4, 0.03), 1.3), 4.0, 0.03); }
vec3 fx(vec2 uv) {
    vec3 c = layer(uv);
    // drop shadow: a darker layer under this one shows the paper sheets
    vec3 up = layer(uv + vec2(-1.6, 1.6) / uRes);
    float under = clamp((luma(up) - luma(c)) * 6.0, 0.0, 1.0);
    vec3 col = c * (1.0 - under * 0.35);
    col *= 0.94 + 0.08 * fbm(uv * vec2(asp(), 1.0) * 45.0);
    return mix(tex(uv), clamp(col, 0.0, 1.0), uK);
}""", also=T)
