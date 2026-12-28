# Phase 3: everything from the big Premiere / CapCut list that was still missing, one look per name.
# New sections: Shake (camera shake family), Stylize (art / colour tools), Pro (clean-up tools).
from fx_video1 import fx, E
from fx_video5 import LB

# GLSL smoothstep is undefined when edge0 >= edge1 (some mobile GPUs return garbage),
# so every shader in this file uses a safe version that works in both directions.
SAFE_SS = """float safeS(float a, float b, float x) { float d = b - a; d = abs(d) < 1e-5 ? (d < 0.0 ? -1e-5 : 1e-5) : d; float t = clamp((x - a) / d, 0.0, 1.0); return t * t * (3.0 - 2.0 * t); }
"""

def add(id, name, group, code, ms=3000, also=()):
    E[:] = [e for e in E if e["id"] != id]
    fx(id, name, group, SAFE_SS + code.replace("smoothstep(", "safeS("), ms)
    if also: E[-1]["also"] = list(also)

T = ("Trending",)

# ============================================================ BLUR & FOCUS
add("gaussian_blur", "Gaussian Blur", "Blur", """
vec3 fx(vec2 uv) {
    float r = 22.0 * uK; vec3 acc = vec3(0.0); float ws = 0.0;
    for (int y = -3; y <= 3; y++) for (int x = -3; x <= 3; x++) {
        vec2 o = vec2(float(x), float(y)); float w = exp(-dot(o, o) / 4.5);
        acc += tex(uv + o / 3.0 * r / uRes) * w; ws += w;
    }
    return acc / ws;
}""")
add("fast_blur", "Fast Blur", "Blur", """
vec3 fx(vec2 uv) { return blur(uv, 9.0 * uK); }""")
add("directional_blur", "Directional Blur", "Blur", LB + """
vec3 fx(vec2 uv) { return dirBlur(uv, normalize(vec2(1.0, 0.55)), 60.0 * uK); }""")
add("halo_blur", "Halo Blur", "Blur", LB + """
vec3 fx(vec2 uv) {
    float d = length(toC(uv));
    float k = smoothstep(0.18, 0.6, d);
    vec3 b = lensBlur(uv, 26.0 * uK * k + 0.5, 2.0);
    return b + vec3(1.0, 0.95, 0.85) * k * 0.12 * uK;
}""")
add("diamond_blur", "Diamond Blur", "Blur", LB + """
vec3 fx(vec2 uv) {
    vec2 p = toC(uv); float d = abs(p.x) + abs(p.y);
    return lensBlur(uv, 28.0 * uK * smoothstep(0.22, 0.6, d) + 0.5, 1.0);
}""")
add("oblique_blur", "Oblique Blur", "Blur", LB + """
vec3 fx(vec2 uv) {
    float d = abs(dot(toC(uv), normalize(vec2(0.6, 1.0))));
    return lensBlur(uv, 26.0 * uK * smoothstep(0.08, 0.35, d) + 0.5, 1.5);
}""")
add("chrome_blur", "Chrome Blur", "Blur", """
vec3 fx(vec2 uv) {
    vec3 b = bigBlur(uv, 14.0 * uK);
    float l = luma(b);
    vec3 chrome = vec3(0.55 + 0.45 * sin(l * 9.0 + 0.6)) * vec3(0.92, 0.97, 1.05);
    return mix(tex(uv), chrome, 0.85 * uK);
}""")
add("compound_blur", "Compound Blur", "Blur", LB + """
vec3 fx(vec2 uv) {
    float l = luma(blur(uv, 6.0));
    return lensBlur(uv, 24.0 * uK * (1.0 - smoothstep(0.15, 0.7, l)) + 0.5, 1.0);
}""")
add("pixelate", "Pixelate", "Blur", """
vec3 fx(vec2 uv) {
    vec2 cell = vec2(4.0 + 20.0 * uK) / uRes;
    return tex((floor(uv / cell) + 0.5) * cell);
}""")
add("vertical_blur", "Vertical Blur", "Blur", LB + """
vec3 fx(vec2 uv) { return dirBlur(uv, vec2(0.0, 1.0), 55.0 * uK); }""")
add("camera_lens_blur", "Camera Lens Blur", "Blur", LB + """
vec3 fx(vec2 uv) { return lensBlur(uv, 22.0 * uK, 6.0); }""")
add("dof_blur", "Depth of Field", "Blur", LB + """
vec3 fx(vec2 uv) {
    float focus = 0.45 + 0.12 * sin(uTime * 0.8);
    float k = smoothstep(0.06, 0.4, abs(uv.y - focus));
    return lensBlur(uv, 24.0 * uK * k + 0.5, 3.0);
}""")

# ============================================================ BOKEH & LENS
add("soft_bokeh", "Soft Bokeh", "Lens", LB + """
vec3 fx(vec2 uv) {
    vec3 b = lensBlur(uv, 16.0 * uK, 4.0);
    vec2 p = uv * vec2(asp(), 1.0) * 6.0; vec2 id = floor(p); vec2 f = fract(p) - 0.5;
    float h = hash(id); vec2 o = vec2(hash(id + 3.1), hash(id + 7.7)) - 0.5;
    float disc = smoothstep(0.32, 0.26, length(f - o * 0.3)) * step(0.6, h) * (0.5 + 0.5 * sin(uTime * 1.5 + h * 20.0));
    return screenB(b, hue(h * 0.2 + 0.05) * disc * 0.35 * uK);
}""")
add("chromatic_bokeh", "Chromatic Bokeh", "Lens", LB + """
vec3 fx(vec2 uv) {
    float r = 20.0 * uK;
    vec3 a = lensBlur(uv, r * 1.15, 6.0); vec3 g = lensBlur(uv, r, 6.0); vec3 b = lensBlur(uv, r * 0.85, 6.0);
    return vec3(a.r, g.g, b.b);
}""")
add("wide_angle", "Wide Angle Lens", "Lens", """
vec3 fx(vec2 uv) {
    vec2 p = toC(uv); float r2 = dot(p, p);
    vec2 q = p * (1.0 - 0.35 * uK * r2) / (1.0 - 0.08 * uK);
    return texMir(fromC(q)) * (1.0 - 0.25 * uK * r2);
}""")
add("vignette_soft", "Soft Vignette", "Lens", """
vec3 fx(vec2 uv) { float d = length(toC(uv)); return tex(uv) * mix(1.0, smoothstep(0.95, 0.2, d), 0.7 * uK); }""")
add("vignette_hard", "Hard Vignette", "Lens", """
vec3 fx(vec2 uv) { float d = length(toC(uv)); return tex(uv) * mix(1.0, smoothstep(0.56, 0.48, d), uK); }""")
add("vignette_oval", "Oval Vignette", "Lens", """
vec3 fx(vec2 uv) { vec2 p = (uv - 0.5) * vec2(1.0, 0.85); float d = length(p) * 1.9; return tex(uv) * mix(1.0, smoothstep(1.0, 0.55, d), uK); }""")
add("vignette_warp", "Warp Vignette", "Lens", """
vec3 fx(vec2 uv) {
    vec2 p = toC(uv); float d = length(p);
    vec2 q = fromC(p * (1.0 + 0.25 * uK * smoothstep(0.3, 0.8, d)));
    return blur(q, 8.0 * uK * smoothstep(0.35, 0.8, d)) * mix(1.0, smoothstep(0.95, 0.35, d), 0.8 * uK);
}""")
add("binoculars", "Binoculars", "Lens", """
vec3 fx(vec2 uv) {
    vec2 p = toC(uv); float a = asp();
    float r = min(a * 0.27, 0.36);
    float d = min(length(p - vec2(-r * 0.78, 0.0)), length(p - vec2(r * 0.78, 0.0)));
    float m = smoothstep(r + 0.01, r - 0.01, d);
    vec3 c = tex(zoomUv(uv, 1.0 + 0.4 * uK));
    return mix(tex(uv) * (1.0 - uK), c, m);
}""")
add("night_scope", "Night Vision Scope", "Lens", """
vec3 fx(vec2 uv) {
    vec3 c = tex(uv); float l = luma(c) * 1.6 + 0.08;
    float n = hash(uv * uRes + floor(uTime * 24.0)) * 0.18;
    vec3 g = vec3(0.15, 1.0, 0.25) * (l + n) * (0.92 + 0.08 * sin(uv.y * uRes.y * 1.5));
    float d = length(toC(uv)); float ring = smoothstep(0.5, 0.46, d);
    vec2 p = toC(uv); float cross = (smoothstep(0.003, 0.0, abs(p.x)) + smoothstep(0.003, 0.0, abs(p.y))) * step(d, 0.42) * step(0.04, d);
    return mix(c, g * ring + vec3(0.2, 1.0, 0.3) * cross * 0.6, uK);
}""")

# ============================================================ GLITCH / CYBER
add("rgb_split_v", "RGB Split Vertical", "Glitch", """
vec3 fx(vec2 uv) {
    float o = (0.006 + 0.012 * abs(sin(uTime * 3.0))) * uK;
    return vec3(tex(uv + vec2(0.0, o)).r, tex(uv).g, tex(uv - vec2(0.0, o)).b);
}""")
add("static_noise", "Static Noise", "Glitch", """
vec3 fx(vec2 uv) {
    float n = hash(floor(uv * uRes * 0.5) + floor(uTime * 30.0) * 13.0);
    return mix(tex(uv), vec3(n), 0.55 * uK);
}""")
add("signal_interference", "Signal Interference", "Glitch", """
vec3 fx(vec2 uv) {
    float band = smoothstep(0.08, 0.0, abs(fract(uv.y * 0.7 - uTime * 0.35) - 0.5));
    float off = (hash(vec2(floor(uv.y * 120.0), floor(uTime * 20.0))) - 0.5) * 0.06 * band * uK;
    vec3 c = tex(uv + vec2(off, 0.0));
    float n = hash(uv * uRes + uTime) * band;
    return mix(c, vec3(n), 0.45 * band * uK) * (1.0 - 0.15 * band * uK);
}""")
add("scanlines", "Scanlines", "Glitch", """
vec3 fx(vec2 uv) {
    float s = 0.5 + 0.5 * sin(uv.y * uRes.y * 1.6);
    float roll = 0.06 * smoothstep(0.02, 0.0, abs(fract(uv.y - uTime * 0.2) - 0.5));
    return tex(uv) * mix(1.0, 0.65 + 0.35 * s, uK) + roll * uK;
}""")
add("binary_glitch", "Binary Glitch", "Glitch", """
float digit(vec2 f, float one) {
    vec2 p = f - 0.5;
    float zero = abs(length(p * vec2(1.6, 1.0)) - 0.32) < 0.07 ? 1.0 : 0.0;
    float on = abs(p.x) < 0.07 && abs(p.y) < 0.36 ? 1.0 : 0.0;
    return mix(zero, on, one);
}
vec3 fx(vec2 uv) {
    vec2 g = uv * vec2(asp(), 1.0) * 34.0; vec2 id = floor(g);
    float one = step(0.5, hash(id + floor(uTime * 8.0 + hash(id) * 4.0)));
    float d = digit(fract(g), one);
    vec3 c = tex(uv); float l = luma(c);
    vec3 code = vec3(0.1, 1.0, 0.45) * d * (0.3 + l);
    return mix(c, c * 0.25 + code, 0.8 * uK);
}""")
add("xray_film", "X-Ray Film", "Glitch", """
vec3 fx(vec2 uv) {
    float l = 1.0 - luma(tex(uv));
    float e = edges(uv, 1.5);
    vec3 x = vec3(0.55, 0.8, 1.0) * pow(l, 1.4) + vec3(0.7, 0.9, 1.0) * e * 0.8;
    return mix(tex(uv), x, uK);
}""")
add("thermal_vision", "Thermal Vision", "Glitch", """
vec3 fx(vec2 uv) {
    float l = luma(blur(uv, 2.0));
    vec3 t = l < 0.33 ? mix(vec3(0.05, 0.0, 0.35), vec3(0.75, 0.0, 0.6), l * 3.0)
          : (l < 0.66 ? mix(vec3(0.75, 0.0, 0.6), vec3(1.0, 0.55, 0.0), l * 3.0 - 1.0) : mix(vec3(1.0, 0.55, 0.0), vec3(1.0, 1.0, 0.75), l * 3.0 - 2.0));
    return mix(tex(uv), t, uK);
}""")
add("signal_freeze", "Freeze Glitch", "Glitch", """
vec3 fx(vec2 uv) {
    float t = floor(uTime * 4.0); float on = step(0.55, hash1(t));
    vec2 blk = floor(uv * vec2(6.0, 18.0));
    float sh = step(0.7, hash(blk + t)) * on;
    vec2 q = uv + vec2((hash(blk + t * 3.0) - 0.5) * 0.15 * sh * uK, 0.0);
    vec3 c = tex(q);
    c = mix(c, vec3(c.r, c.b, c.g), sh * 0.7);
    return c + on * 0.05 * uK * sin(uv.y * uRes.y * 2.0);
}""")

# ============================================================ LIGHT / GLOW / SPARKS
add("thunder_strike", "Thunder Strike", "Lighting", """
float bolt(vec2 p, float seed) {
    float x = 0.0; float w = 1.0;
    for (int i = 1; i < 6; i++) { float fi = float(i); x += (noise(vec2(p.y * 3.0 * fi, seed + fi)) - 0.5) * 0.35 / fi; }
    return smoothstep(0.012, 0.0, abs(p.x - x)) + smoothstep(0.06, 0.0, abs(p.x - x)) * 0.35;
}
vec3 fx(vec2 uv) {
    float t = floor(uTime * 1.6); float ph = fract(uTime * 1.6);
    float on = step(ph, 0.22) * step(0.35, hash1(t));
    vec2 p = toC(uv) + vec2((hash1(t + 4.0) - 0.5) * 0.6, 0.0);
    float b = bolt(p, t) * step(-0.5, p.y);
    vec3 c = tex(uv) * mix(1.0, 0.55, uK);
    return c + (vec3(0.7, 0.8, 1.0) * b * 2.0 + vec3(0.45, 0.5, 0.7) * 0.6) * on * uK;
}""")
add("plasma_arc", "Plasma Arc", "Lighting", """
vec3 fx(vec2 uv) {
    vec2 p = toC(uv); float a = asp();
    float y = sin(p.x * 9.0 + uTime * 7.0) * 0.06 + (noise(vec2(p.x * 14.0, uTime * 9.0)) - 0.5) * 0.12;
    float d = abs(p.y - y + 0.25);
    float arc = smoothstep(0.012, 0.0, d) * 1.5 + exp(-d * 40.0) * 0.6;
    float y2 = sin(p.x * 7.0 - uTime * 6.0) * 0.08 + (noise(vec2(p.x * 11.0, uTime * 8.0 + 9.0)) - 0.5) * 0.12;
    float d2 = abs(p.y - y2 - 0.22);
    arc += smoothstep(0.01, 0.0, d2) * 1.2 + exp(-d2 * 40.0) * 0.5;
    return tex(uv) * (1.0 - 0.3 * uK) + vec3(0.55, 0.35, 1.0) * arc * uK;
}""")
add("laser_beams", "Laser Beams", "Lighting", """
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
        float beam = (smoothstep(0.006, 0.0, dist) + exp(-dist * 60.0) * 0.4) * step(0.0, dot(d, dir));
        acc += mix(vec3(1.0, 0.1, 0.2), vec3(0.2, 1.0, 0.3), mod(fi, 2.0)) * beam;
    }
    return c + acc * uK;
}""")
for lid, lname, col_a, col_b in [("leak_warm", "Warm Light Leak", "vec3(1.0, 0.55, 0.15)", "vec3(1.0, 0.25, 0.1)"),
                                  ("leak_cold", "Cold Light Leak", "vec3(0.2, 0.55, 1.0)", "vec3(0.5, 0.3, 1.0)"),
                                  ("leak_vintage", "Vintage Light Leak", "vec3(1.0, 0.75, 0.4)", "vec3(0.85, 0.35, 0.45)")]:
    add(lid, lname, "Lighting", """
vec3 fx(vec2 uv) {
    vec2 p = toC(uv);
    float m1 = exp(-length(p - vec2(-0.45 + 0.25 * sin(uTime * 0.7), 0.3)) * 2.6);
    float m2 = exp(-length(p - vec2(0.4, -0.25 + 0.2 * cos(uTime * 0.5))) * 3.2);
    vec3 l = %s * m1 * (0.8 + 0.2 * sin(uTime * 2.0)) + %s * m2 * 0.7;
    return screenB(tex(uv), l * uK);
}""" % (col_a, col_b))
add("leak_flash", "Flash Light Leak", "Lighting", """
vec3 fx(vec2 uv) {
    float ph = fract(uTime * 0.6); float k = exp(-ph * 6.0);
    vec2 p = toC(uv);
    vec3 l = mix(vec3(1.0, 0.6, 0.2), vec3(1.0, 0.95, 0.8), k) * exp(-length(p - vec2(-0.3 + ph, 0.2)) * (2.0 - k));
    return screenB(tex(uv), l * (0.4 + k) * uK);
}""", also=T)
add("flare_blue", "Anamorphic Blue Flare", "Lighting", """
vec3 fx(vec2 uv) {
    vec2 src = vec2(0.3 + 0.4 * (0.5 + 0.5 * sin(uTime * 0.6)), 0.62);
    vec2 d = (uv - src) * vec2(asp(), 1.0);
    float streak = exp(-abs(d.y) * 90.0) * exp(-abs(d.x) * 1.6);
    float core = exp(-length(d) * 18.0);
    vec2 g = (vec2(1.0) - uv - src) * vec2(asp(), 1.0);
    float ghost = smoothstep(0.05, 0.03, length(g * 0.6 + d * 0.4)) * 0.25;
    return screenB(tex(uv), (vec3(0.25, 0.55, 1.0) * (streak * 1.4 + ghost) + vec3(0.8, 0.9, 1.0) * core) * uK);
}""")
add("flare_sun", "Sun Flare", "Lighting", """
vec3 fx(vec2 uv) {
    vec2 src = vec2(0.78, 0.82); vec2 d = (uv - src) * vec2(asp(), 1.0);
    float r = length(d); float a = atan(d.y, d.x);
    float rays = pow(0.5 + 0.5 * sin(a * 14.0 + uTime * 0.5), 8.0) * exp(-r * 3.0);
    vec3 f = vec3(1.0, 0.85, 0.55) * (exp(-r * 6.0) * 1.2 + rays * 0.5);
    vec2 axis = (vec2(0.5) - src);
    for (int i = 1; i < 4; i++) { float fi = float(i); vec2 gp = src + axis * fi * 0.7; f += hue(0.08 * fi) * smoothstep(0.05, 0.0, length((uv - gp) * vec2(asp(), 1.0)) - 0.02 * fi) * 0.18; }
    return screenB(tex(uv), f * uK);
}""")
add("flare_star", "Star Flare", "Lighting", """
vec3 fx(vec2 uv) {
    vec3 c = tex(uv); vec3 acc = vec3(0.0);
    for (int i = 1; i < 9; i++) {
        float fi = float(i) * 3.0 / uRes.x * 2.5;
        acc += pow(max(tex(uv + vec2(fi, fi)) - 0.7, 0.0), vec3(1.0)) + pow(max(tex(uv - vec2(fi, fi)) - 0.7, 0.0), vec3(1.0));
        acc += pow(max(tex(uv + vec2(fi, -fi)) - 0.7, 0.0), vec3(1.0)) + pow(max(tex(uv - vec2(fi, -fi)) - 0.7, 0.0), vec3(1.0));
    }
    return c + acc * 0.9 * uK * (0.8 + 0.2 * sin(uTime * 3.0));
}""")
add("street_glare", "Streetlight Glare", "Lighting", """
vec3 fx(vec2 uv) {
    vec3 c = tex(uv); vec3 g = vec3(0.0);
    for (int i = 0; i < 10; i++) {
        float a = float(i) * 0.6283; vec2 o = vec2(cos(a), sin(a)) * 18.0 / uRes;
        g += max(tex(uv + o) - 0.65, 0.0) + max(tex(uv + o * 2.2) - 0.65, 0.0) * 0.6;
    }
    vec3 h = vec3(0.0);
    for (int i = 1; i < 12; i++) { float fx2 = float(i) * 6.0 / uRes.x; h += max(tex(uv + vec2(fx2, 0.0)) - 0.75, 0.0) + max(tex(uv - vec2(fx2, 0.0)) - 0.75, 0.0); }
    return c + (g * 0.35 + h * 0.25) * vec3(1.0, 0.85, 0.6) * uK;
}""")
add("edge_glow", "Edge Glow", "Lighting", """
vec3 fx(vec2 uv) {
    float e = smoothstep(0.15, 0.7, edges(uv, 1.5)) + smoothstep(0.2, 0.8, edges(uv, 4.0)) * 0.5;
    vec3 gc = hue(uv.y * 0.3 + uTime * 0.1 + 0.5);
    return tex(uv) * (1.0 - 0.3 * uK) + gc * e * uK;
}""")
add("inner_glow", "Inner Glow", "Lighting", """
vec3 fx(vec2 uv) {
    vec2 p = abs(uv - 0.5) * 2.0; float d = max(p.x, p.y);
    float g = smoothstep(0.65, 1.0, d);
    return screenB(tex(uv), vec3(1.0, 0.75, 0.45) * g * 0.8 * uK);
}""")
add("outer_glow", "Outer Glow", "Lighting", """
vec3 fx(vec2 uv) {
    vec3 c = tex(uv); vec3 b = bigBlur(uv, 26.0);
    vec3 glow = max(b - 0.45, 0.0) * 2.2;
    return screenB(c, glow * vec3(1.0, 0.9, 0.8) * uK);
}""")
add("exposure_flash", "Exposure Flash", "Lighting", """
vec3 fx(vec2 uv) {
    float ph = fract(uTime * 0.8); float k = exp(-ph * 5.0) * uK;
    vec3 c = tex(uv);
    return min(c * (1.0 + k * 2.5) + k * 0.25, vec3(1.0));
}""", also=T)
add("color_flash", "Color Flash", "Lighting", """
vec3 fx(vec2 uv) {
    float t = floor(uTime * 2.0); float ph = fract(uTime * 2.0);
    float k = exp(-ph * 7.0) * uK;
    return mix(tex(uv), hue(hash1(t) * 0.9), k * 0.75);
}""", also=T)
add("glitter", "Glitter Kirakira", "Lighting", """
vec3 fx(vec2 uv) {
    vec3 c = tex(uv); float l = luma(c);
    vec2 p = uv * vec2(asp(), 1.0) * 46.0; vec2 id = floor(p); vec2 f = fract(p) - 0.5;
    float h = hash(id);
    float tw = pow(max(0.0, sin(uTime * 5.0 + h * 40.0)), 8.0);
    float s = sparkle(f, 0.55 * tw) * step(0.55, h) * smoothstep(0.35, 0.8, l);
    return c + vec3(1.0, 0.97, 0.9) * s * 2.2 * uK;
}""", also=T)
add("star_twinkle", "Star Twinkle", "Lighting", """
vec3 fx(vec2 uv) {
    vec3 c = tex(uv);
    vec2 p = uv * vec2(asp(), 1.0) * 9.0; vec2 id = floor(p); vec2 f = fract(p) - 0.5;
    float h = hash(id); vec2 o = (vec2(hash(id + 2.0), hash(id + 5.0)) - 0.5) * 0.6;
    float tw = pow(0.5 + 0.5 * sin(uTime * 3.0 + h * 30.0), 3.0);
    float s = sparkle(f - o, 0.5 * tw) * step(0.45, h);
    return c + vec3(1.0, 0.95, 0.8) * s * 2.0 * uK;
}""")
add("fire_embers", "Fire Embers", "Lighting", """
vec3 fx(vec2 uv) {
    vec3 c = tex(uv) * (1.0 - 0.15 * uK); vec3 acc = vec3(0.0);
    for (int L = 0; L < 3; L++) {
        float fl = float(L);
        vec2 p = uv * vec2(asp(), 1.0) * (10.0 + fl * 6.0);
        p.y -= uTime * (1.2 + fl * 0.5); p.x += sin(uTime + p.y * 0.7) * 0.4;
        vec2 id = floor(p); vec2 f = fract(p) - 0.5;
        float h = hash(id + fl * 11.0);
        vec2 o = (vec2(hash(id + 3.0), hash(id + 9.0)) - 0.5) * 0.6;
        float e = smoothstep(0.09, 0.0, length(f - o)) * step(0.7, h);
        acc += mix(vec3(1.0, 0.35, 0.05), vec3(1.0, 0.8, 0.3), h) * e * (0.7 + 0.3 * sin(uTime * 9.0 + h * 50.0));
    }
    acc += vec3(1.0, 0.35, 0.05) * smoothstep(0.45, 0.0, uv.y) * 0.18;
    return c + acc * 1.6 * uK;
}""")

# ============================================================ SHAKE (camera shake family)
for sid, sname, amp, freq in [("shake_mild", "Camera Shake Mild", 0.006, 7.0), ("shake_medium", "Camera Shake Medium", 0.014, 10.0),
                              ("shake_heavy", "Camera Shake Heavy", 0.028, 14.0), ("shake_extreme", "Camera Shake Extreme", 0.05, 19.0)]:
    add(sid, sname, "Shake", """
vec3 fx(vec2 uv) {
    float t = uTime * %.1f;
    vec2 o = vec2(noise(vec2(t, 1.3)) - 0.5, noise(vec2(t, 7.9)) - 0.5) * 2.0 * %.3f * uK;
    float a = (noise(vec2(t, 4.2)) - 0.5) * %.3f * uK * 2.0;
    vec2 q = fromC(rot2(toC(uv), a)) + o;
    return tex(zoomUv(q, 1.0 + %.3f * 2.2 * uK));
}""" % (freq, amp, amp * 1.5, amp), also=T if sid == "shake_heavy" else ())
add("shake_vertical", "Vertical Shake", "Shake", """
vec3 fx(vec2 uv) { float o = sin(uTime * 38.0) * 0.02 * uK * (0.6 + 0.4 * sin(uTime * 3.0)); return tex(zoomUv(uv + vec2(0.0, o), 1.05)); }""")
add("shake_horizontal", "Horizontal Shake", "Shake", """
vec3 fx(vec2 uv) { float o = sin(uTime * 38.0) * 0.02 * uK * (0.6 + 0.4 * sin(uTime * 3.0)); return tex(zoomUv(uv + vec2(o, 0.0), 1.05)); }""")
add("shake_circular", "Circular Shake", "Shake", """
vec3 fx(vec2 uv) { vec2 o = vec2(cos(uTime * 22.0), sin(uTime * 22.0)) * 0.016 * uK; return tex(zoomUv(uv + o, 1.05)); }""")
add("rebound_swing", "Rebound Swing", "Shake", """
vec3 fx(vec2 uv) {
    float ph = fract(uTime * 0.7);
    float a = sin(ph * 18.0) * exp(-ph * 5.0) * 0.18 * uK;
    vec2 piv = vec2(0.5, 1.0);
    vec2 p = (uv - piv) * vec2(asp(), 1.0);
    vec2 q = rot2(p, a) / vec2(asp(), 1.0) + piv;
    return texMir(zoomUv(q, 1.06));
}""")
add("pendulum", "Pendulum", "Shake", """
vec3 fx(vec2 uv) {
    float a = sin(uTime * 2.4) * 0.12 * uK;
    vec2 piv = vec2(0.5, 1.2);
    vec2 q = rot2((uv - piv) * vec2(asp(), 1.0), a) / vec2(asp(), 1.0) + piv;
    return texMir(zoomUv(q, 1.08));
}""")
add("wobble", "Wobble", "Shake", """
vec3 fx(vec2 uv) {
    vec2 p = toC(uv);
    p *= vec2(1.0 + 0.05 * sin(uTime * 6.0) * uK, 1.0 + 0.05 * cos(uTime * 6.0) * uK);
    p = rot2(p, sin(uTime * 4.0) * 0.04 * uK);
    return texMir(fromC(p));
}""")
add("jitter", "Jitter", "Shake", """
vec3 fx(vec2 uv) {
    float t = floor(uTime * 12.0);
    vec2 o = (vec2(hash1(t), hash1(t + 3.0)) - 0.5) * 0.03 * uK * step(0.35, hash1(t + 7.0));
    return tex(zoomUv(uv + o, 1.04));
}""")
add("shake_rgb_hit", "Shake Hit RGB", "Shake", """
vec3 fx(vec2 uv) {
    float ph = fract(uTime); float k = exp(-ph * 6.0) * uK;
    vec2 o = vec2(sin(uTime * 70.0), cos(uTime * 53.0)) * 0.03 * k;
    vec2 q = zoomUv(uv, 1.0 + 0.1 * k) + o;
    return vec3(tex(q + vec2(0.01 * k, 0.0)).r, tex(q).g, tex(q - vec2(0.01 * k, 0.0)).b);
}""", also=T)

# ============================================================ DISTORTION
add("wave_warp", "Wave Warp", "Distort", """
vec3 fx(vec2 uv) { return texMir(uv + vec2(sin(uv.y * 14.0 + uTime * 3.0), 0.0) * 0.025 * uK); }""")
add("water_reflection", "Water Reflection", "Distort", """
vec3 fx(vec2 uv) {
    float hl = 0.38;
    if (uv.y > hl) return tex(uv);
    vec2 r = vec2(uv.x + sin(uv.y * 80.0 + uTime * 4.0) * 0.006 * uK, hl + (hl - uv.y));
    vec3 c = tex(r) * vec3(0.7, 0.82, 0.95);
    return mix(tex(uv), c, uK * 0.9);
}""")
add("turbulent", "Turbulent Displace", "Distort", """
vec3 fx(vec2 uv) {
    vec2 o = vec2(fbm(uv * 4.0 + uTime * 0.4), fbm(uv * 4.0 + 7.3 - uTime * 0.3)) - 0.5;
    return texMir(uv + o * 0.07 * uK);
}""")
add("spherize", "Spherize", "Distort", """
vec3 fx(vec2 uv) {
    vec2 p = toC(uv); float r = length(p); float R = 0.5;
    if (r > R) return tex(uv) * (1.0 - 0.2 * uK);
    float z = sqrt(R * R - r * r) / R;
    vec2 q = mix(p, p * (1.0 - z * 0.5), uK);
    return tex(fromC(q)) * (0.85 + 0.15 * z);
}""")
add("rolling_shutter", "Rolling Shutter", "Distort", """
vec3 fx(vec2 uv) { float s = sin(uTime * 9.0) * 0.04 * uK; return texMir(vec2(uv.x + (uv.y - 0.5) * s, uv.y)); }""")
add("glass_distort", "Glass Distortion", "Distort", """
vec3 fx(vec2 uv) {
    vec2 g = uv * vec2(asp(), 1.0) * 7.0;
    vec2 n = vec2(noise(g + 1.7), noise(g + 9.1)) - 0.5;
    vec2 q = uv + n * 0.05 * uK;
    return tex(q) + pow(max(0.0, n.x + n.y), 3.0) * 0.6 * uK;
}""")
add("perspective_tilt", "Corner Pin Tilt", "Distort", """
vec3 fx(vec2 uv) {
    float k = 0.3 * uK * (0.5 + 0.5 * sin(uTime * 0.8));
    float w = 1.0 - k * uv.y;
    vec2 q = vec2(0.5 + (uv.x - 0.5) / w, uv.y);
    if (q.x < 0.0 || q.x > 1.0) return vec3(0.05);
    return tex(q);
}""")

# ============================================================ RETRO / FILM
FILM = """
vec3 filmBase(vec2 uv, float grain, float jitter, float vig) {
    float t = floor(uTime * 18.0);
    vec2 q = uv + vec2(0.0, (hash1(t) - 0.5) * jitter);
    vec3 c = tex(q);
    c += (hash(uv * uRes + t) - 0.5) * grain;
    c *= mix(1.0, smoothstep(0.95, 0.25, length(toC(uv))), vig);
    c *= 0.94 + 0.06 * hash1(t + 5.0);
    return c;
}
float scratches(vec2 uv) {
    float t = floor(uTime * 18.0);
    float x = hash1(t * 1.3); float s = smoothstep(0.0025, 0.0, abs(uv.x - x)) * step(0.6, hash1(t + 2.0));
    vec2 d = uv * vec2(asp(), 1.0) * 30.0; float dust = step(0.995, hash(floor(d) + t));
    return s * 0.6 + dust;
}
"""
add("film_8mm", "8mm Film", "Retro", FILM + """
vec3 fx(vec2 uv) {
    vec3 c = filmBase(uv, 0.22, 0.008, 0.9);
    c = mix(c, vec3(luma(c)) * vec3(1.1, 0.95, 0.7), 0.45);
    vec2 p = abs(toC(uv)) * vec2(1.0 / asp(), 1.0) * 2.0; float frame = smoothstep(0.92, 0.98, max(p.x * 1.02, p.y));
    return mix(tex(uv), mix(c + scratches(uv) * 0.5, vec3(0.03), frame), uK);
}""")
add("film_16mm", "16mm Film", "Retro", FILM + """
vec3 fx(vec2 uv) {
    vec3 c = filmBase(uv, 0.13, 0.004, 0.6);
    c = pow(c, vec3(0.95, 1.0, 1.08)) * vec3(1.04, 1.0, 0.93);
    return mix(tex(uv), c + scratches(uv) * 0.25, uK);
}""")
add("super8", "Super 8", "Retro", FILM + """
vec3 fx(vec2 uv) {
    vec3 c = filmBase(uv, 0.18, 0.006, 0.8);
    c = vec3(c.r * 1.12 + 0.04, c.g * 1.0 + 0.02, c.b * 0.8);
    c = mix(c, vec3(1.0, 0.6, 0.3), 0.08 * (0.5 + 0.5 * sin(uTime * 2.0)));
    return mix(tex(uv), c + scratches(uv) * 0.35, uK);
}""", also=T)
add("silent_movie", "Silent Movie", "Retro", FILM + """
vec3 fx(vec2 uv) {
    vec3 c = filmBase(uv, 0.2, 0.01, 1.0);
    float l = luma(c); l = smoothstep(0.05, 0.95, l);
    float fl = 0.88 + 0.12 * hash1(floor(uTime * 12.0));
    return mix(tex(uv), vec3(l * fl) * vec3(1.0, 0.97, 0.9) + scratches(uv) * 0.6, uK);
}""")
add("dust_scratches", "Dust & Scratches", "Retro", FILM + """
vec3 fx(vec2 uv) { return tex(uv) + vec3(scratches(uv)) * 0.7 * uK - vec3(step(0.997, hash(floor(uv * uRes * 0.25) + floor(uTime * 18.0)))) * 0.5 * uK; }""")
add("vignette_flicker", "Vignette Flicker", "Retro", """
vec3 fx(vec2 uv) {
    float f = 0.7 + 0.3 * hash1(floor(uTime * 14.0));
    return tex(uv) * mix(1.0, smoothstep(0.95 * f + 0.1, 0.2, length(toC(uv))), 0.8 * uK) * (0.92 + 0.08 * f);
}""")
add("kodak_look", "Kodak Look", "Retro", """
vec3 fx(vec2 uv) {
    vec3 c = tex(uv);
    vec3 k = vec3(pow(c.r, 0.92) * 1.04, pow(c.g, 0.98) * 1.0, pow(c.b, 1.08) * 0.9);
    k = mix(vec3(luma(k)), k, 1.12) + vec3(0.03, 0.015, -0.01);
    return mix(c, k, uK);
}""")
add("fuji_look", "Fuji Look", "Retro", """
vec3 fx(vec2 uv) {
    vec3 c = tex(uv);
    vec3 f = vec3(c.r * 0.97, pow(c.g, 0.95) * 1.03, pow(c.b, 0.95) * 1.02);
    f = mix(vec3(luma(f)), f, 1.15); f = f * 0.96 + vec3(0.0, 0.02, 0.025);
    return mix(c, f, uK);
}""")
add("newspaper", "Newspaper Print", "Retro", """
vec3 fx(vec2 uv) {
    float l = luma(tex(uv));
    vec2 p = rot2(uv * uRes, 0.785) / 5.0; vec2 f = fract(p) - 0.5;
    float dot1 = step(length(f), sqrt(1.0 - l) * 0.62);
    vec3 paper = vec3(0.93, 0.9, 0.82) - hash(uv * uRes) * 0.05;
    return mix(tex(uv), mix(paper, vec3(0.12), dot1), uK);
}""")
add("halftone", "Halftone", "Retro", """
vec3 fx(vec2 uv) {
    vec3 c = tex(uv); float l = luma(c);
    vec2 p = rot2(uv * uRes, 0.4) / 7.0; vec2 f = fract(p) - 0.5;
    float d = step(length(f), sqrt(1.0 - l) * 0.6);
    return mix(c, mix(c * 1.15 + 0.1, c * 0.25, d), uK);
}""")

# ============================================================ NATURE / WEATHER / PARTICLES
RAIN = """
float rainL(vec2 uv, float sc, float sp, float len, float seed) {
    vec2 p = uv * vec2(asp(), 1.0) * sc; p.x += p.y * 0.12; p.y += uTime * sp;
    vec2 id = floor(p); vec2 f = fract(p);
    float h = hash(vec2(id.x, seed)); float y = fract(h * 13.0 + id.y * 0.0);
    float x = smoothstep(0.06, 0.0, abs(f.x - h));
    float l = smoothstep(len, 0.0, abs(f.y - fract(h * 7.0)));
    return x * l * step(0.55, hash(id + seed));
}
"""
add("rain_heavy", "Heavy Rain", "Nature", RAIN + """
vec3 fx(vec2 uv) {
    float r = rainL(uv, 40.0, 14.0, 0.5, 1.0) + rainL(uv, 24.0, 10.0, 0.45, 2.0) * 0.8 + rainL(uv, 60.0, 18.0, 0.5, 3.0) * 0.6;
    vec3 c = tex(uv) * mix(1.0, 0.7, uK) * vec3(0.92, 0.96, 1.05);
    return c + vec3(0.8, 0.85, 0.95) * r * 0.6 * uK + vec3(0.04, 0.05, 0.07) * uK;
}""")
add("rain_light", "Light Rain", "Nature", RAIN + """
vec3 fx(vec2 uv) { float r = rainL(uv, 18.0, 6.0, 0.3, 5.0) + rainL(uv, 30.0, 8.0, 0.3, 6.0) * 0.6; return tex(uv) + vec3(0.85, 0.9, 1.0) * r * 0.45 * uK; }""")
add("lens_raindrops", "Raindrops On Lens", "Nature", """
vec3 fx(vec2 uv) {
    vec2 g = uv * vec2(asp(), 1.0) * 6.0; vec2 id = floor(g); vec2 f = fract(g) - 0.5;
    float h = hash(id); vec2 o = (vec2(hash(id + 1.0), hash(id + 2.0)) - 0.5) * 0.28;
    float life = fract(uTime * 0.15 + h);
    float r = (0.1 + 0.16 * hash(id + 3.0)) * smoothstep(0.0, 0.1, life) * step(0.35, h);
    vec2 d = f - o; float m = (1.0 - smoothstep(r * 0.8, r + 0.001, length(d))) * step(0.01, r);
    vec2 q = uv - vec2(d.x / asp(), d.y) / 6.0 * 2.2 * m;
    vec3 back = blur(uv, 4.0 * uK);
    vec3 drop = tex(q) * 1.08 + smoothstep(r * 0.6, 0.0, length(d - vec2(-r * 0.3, r * 0.3))) * 0.25;
    return mix(tex(uv), mix(back, drop, m), uK);
}""")
add("blizzard", "Blizzard", "Nature", """
vec3 fx(vec2 uv) {
    vec3 c = mix(tex(uv), vec3(0.85, 0.9, 1.0), 0.18 * uK);
    float acc = 0.0;
    for (int L = 0; L < 4; L++) {
        float fl = float(L);
        vec2 p = uv * vec2(asp(), 1.0) * (6.0 + fl * 5.0);
        p += vec2(uTime * (2.5 + fl), uTime * (1.5 + fl * 0.6));
        vec2 id = floor(p); vec2 f = fract(p) - 0.5;
        vec2 o = (vec2(hash(id + fl), hash(id + fl + 4.0)) - 0.5) * 0.6;
        acc += smoothstep(0.08 - fl * 0.012, 0.0, length(f - o)) * step(0.4, hash(id + 9.0 + fl));
    }
    float gust = fbm(uv * 3.0 + vec2(uTime * 1.5, 0.0)) * 0.25;
    return c + vec3(acc) * uK + gust * uK;
}""")
add("mist", "Mist", "Nature", """
vec3 fx(vec2 uv) {
    float m = fbm(uv * vec2(3.0, 2.0) + vec2(uTime * 0.08, 0.0));
    return mix(tex(uv), vec3(0.86, 0.88, 0.9), m * 0.55 * uK);
}""")
add("smoke_white", "White Smoke", "Nature", """
vec3 fx(vec2 uv) {
    vec2 p = uv * vec2(2.5, 2.0); p.y -= uTime * 0.12;
    float s = fbm(p + fbm(p + uTime * 0.1) * 1.5);
    float m = smoothstep(0.35, 0.85, s) * smoothstep(1.0, 0.1, uv.y);
    return mix(tex(uv), vec3(0.92), m * 0.8 * uK);
}""")
add("smoke_color", "Colored Smoke", "Nature", """
vec3 fx(vec2 uv) {
    vec2 p = uv * vec2(2.5, 2.0); p.y -= uTime * 0.14;
    float s = fbm(p + fbm(p * 1.3 - uTime * 0.1) * 1.6);
    float m = smoothstep(0.35, 0.85, s);
    vec3 sc = mix(vec3(1.0, 0.25, 0.6), vec3(0.3, 0.5, 1.0), fbm(uv * 2.0 + 3.0));
    return mix(tex(uv), sc, m * 0.75 * uK);
}""", also=T)
add("floor_fog", "Floor Fog", "Nature", """
vec3 fx(vec2 uv) {
    float s = fbm(vec2(uv.x * 3.0 + uTime * 0.15, uv.y * 6.0));
    float m = smoothstep(0.42, 0.0, uv.y) * (0.5 + 0.7 * s);
    return mix(tex(uv), vec3(0.9, 0.92, 0.95), clamp(m, 0.0, 1.0) * 0.85 * uK);
}""")
add("clouds_passing", "Clouds Passing", "Nature", """
vec3 fx(vec2 uv) {
    float s = fbm(uv * vec2(2.0, 3.0) + vec2(uTime * 0.12, 0.0));
    float m = smoothstep(0.5, 0.8, s) * smoothstep(0.35, 0.8, uv.y);
    vec3 c = tex(uv) * (1.0 - 0.15 * uK * smoothstep(0.4, 0.7, fbm(uv * 2.0 + vec2(uTime * 0.12 + 0.3, 0.0))));
    return mix(c, vec3(0.97), m * 0.9 * uK);
}""")
add("explosion", "Explosion Flash", "Nature", """
vec3 fx(vec2 uv) {
    float ph = fract(uTime * 0.5); vec2 p = toC(uv) - vec2(0.0, -0.1);
    float R = ph * 1.2; float d = length(p);
    float n = fbm(p * 6.0 - ph * 3.0);
    float fire = smoothstep(R, R * 0.4, d + (n - 0.5) * 0.25) * (1.0 - ph);
    vec3 fc = mix(vec3(1.0, 0.95, 0.6), vec3(1.0, 0.3, 0.02), smoothstep(0.0, R + 0.01, d));
    float flash = exp(-ph * 12.0);
    vec3 c = tex(uv + p * 0.03 * exp(-ph * 6.0)) ;
    return c + fc * fire * 1.6 * uK + vec3(1.0, 0.9, 0.7) * flash * 0.8 * uK;
}""")
FALL = """
vec3 fallLayer(vec2 uv, float sc, float sp, float seed, vec3 c1, vec3 c2, float shape) {
    vec2 p = uv * vec2(asp(), 1.0) * sc;
    p.y += uTime * sp; p.x += sin(uTime * 0.8 + p.y * 0.5 + seed) * 0.4;
    vec2 id = floor(p); vec2 f = fract(p) - 0.5;
    float h = hash(id + seed);
    vec2 o = (vec2(hash(id + seed + 1.0), hash(id + seed + 2.0)) - 0.5) * 0.5;
    vec2 q = rot2(f - o, uTime * (1.0 + h * 2.0) + h * 6.0);
    float d = shape < 0.5 ? length(q * vec2(1.0, 2.2)) : (shape < 1.5 ? length(q * vec2(1.6, 1.0)) - 0.02 * sin(atan(q.y, q.x) * 5.0) : length(q));
    float m = smoothstep(0.16, 0.12, d) * step(0.6, h);
    return vec3(m) * mix(c1, c2, hash(id + 7.0));
}
"""
add("autumn_leaves", "Autumn Leaves", "Nature", FALL + """
vec3 fx(vec2 uv) {
    vec3 a = fallLayer(uv, 5.0, 0.9, 1.0, vec3(0.95, 0.4, 0.05), vec3(0.85, 0.6, 0.1), 1.0) + fallLayer(uv, 8.0, 1.3, 9.0, vec3(0.8, 0.25, 0.05), vec3(0.95, 0.7, 0.2), 1.0);
    float m = clamp(max(a.r, max(a.g, a.b)) * 1.2, 0.0, 1.0);
    return mix(tex(uv), a / max(m, 0.01), m * uK);
}""")
add("rose_petals_fall", "Rose Petals Falling", "Nature", FALL + """
vec3 fx(vec2 uv) {
    vec3 a = fallLayer(uv, 5.0, 0.8, 3.0, vec3(0.85, 0.05, 0.15), vec3(1.0, 0.3, 0.4), 0.0) + fallLayer(uv, 8.0, 1.1, 5.0, vec3(0.7, 0.02, 0.1), vec3(1.0, 0.4, 0.5), 0.0);
    float m = clamp(max(a.r, max(a.g, a.b)) * 1.1, 0.0, 1.0);
    return mix(tex(uv), a / max(m, 0.01), m * uK);
}""")
add("floating_dust", "Floating Dust", "Nature", """
vec3 fx(vec2 uv) {
    vec3 c = tex(uv); float acc = 0.0;
    for (int L = 0; L < 3; L++) {
        float fl = float(L);
        vec2 p = uv * vec2(asp(), 1.0) * (8.0 + fl * 7.0) + vec2(uTime * 0.1 * (fl + 1.0), uTime * 0.06);
        p += vec2(sin(uTime * 0.5 + fl), cos(uTime * 0.4 + fl)) * 0.3;
        vec2 id = floor(p); vec2 f = fract(p) - 0.5;
        vec2 o = (vec2(hash(id + fl), hash(id + fl + 3.0)) - 0.5) * 0.7;
        acc += smoothstep(0.07, 0.0, length(f - o)) * step(0.65, hash(id + fl + 8.0)) * (0.5 + 0.5 * sin(uTime * 2.0 + hash(id) * 30.0));
    }
    return c + vec3(1.0, 0.95, 0.85) * acc * 0.8 * uK * (0.4 + luma(blur(uv, 10.0)));
}""")
add("underwater_bubbles", "Underwater Bubbles", "Nature", """
vec3 fx(vec2 uv) {
    vec2 w = uv + vec2(sin(uv.y * 12.0 + uTime * 2.0), cos(uv.x * 10.0 + uTime * 1.6)) * 0.006 * uK;
    vec3 c = mix(tex(w), tex(w) * vec3(0.4, 0.8, 1.0) + vec3(0.0, 0.08, 0.15), 0.65 * uK);
    vec2 p = uv * vec2(asp(), 1.0) * 7.0; p.y -= uTime * 1.2; p.x += sin(p.y * 2.0 + uTime) * 0.15;
    vec2 id = floor(p); vec2 f = fract(p) - 0.5;
    float r = 0.08 + 0.12 * hash(id + 4.0);
    float d = length(f - (vec2(hash(id), 0.5) - 0.5) * 0.5);
    float b = (smoothstep(r, r - 0.03, d) - smoothstep(r - 0.03, r - 0.06, d)) * step(0.55, hash(id + 1.0));
    float caust = pow(abs(sin(uv.x * 30.0 + sin(uv.y * 20.0 + uTime) * 2.0 + uTime)), 12.0) * 0.15;
    return c + (vec3(0.8, 0.95, 1.0) * b * 0.9 + caust) * uK;
}""")
add("ash_cinders", "Ash & Cinders", "Nature", """
vec3 fx(vec2 uv) {
    vec3 c = tex(uv) * mix(1.0, 0.8, uK); vec3 acc = vec3(0.0);
    for (int L = 0; L < 3; L++) {
        float fl = float(L);
        vec2 p = uv * vec2(asp(), 1.0) * (7.0 + fl * 5.0); p.y += uTime * (0.4 + fl * 0.2); p.x += sin(uTime * 0.7 + p.y + fl) * 0.5;
        vec2 id = floor(p); vec2 f = fract(p) - 0.5;
        float h = hash(id + fl * 5.0);
        float m = smoothstep(0.07, 0.0, length(f - (vec2(hash(id + 2.0), hash(id + 6.0)) - 0.5) * 0.6)) * step(0.6, h);
        acc += mix(vec3(0.6), vec3(1.0, 0.45, 0.1), step(0.85, h)) * m;
    }
    return c + acc * uK;
}""")

# ============================================================ STYLIZE / ART / COLOUR TOOLS
add("oil_painting", "Oil Painting", "Stylize", """
vec3 fx(vec2 uv) {
    vec3 m0 = vec3(0.0); vec3 m1 = vec3(0.0); vec3 s0 = vec3(0.0); vec3 s1 = vec3(0.0);
    for (int y = -3; y <= 0; y++) for (int x = -3; x <= 3; x++) {
        vec3 c = tex(uv + vec2(float(x), float(y)) * 1.5 / uRes); m0 += c; s0 += c * c;
        vec3 d = tex(uv + vec2(float(x), float(-y)) * 1.5 / uRes); m1 += d; s1 += d * d;
    }
    m0 /= 28.0; m1 /= 28.0; s0 = abs(s0 / 28.0 - m0 * m0); s1 = abs(s1 / 28.0 - m1 * m1);
    vec3 o = (s0.r + s0.g + s0.b) < (s1.r + s1.g + s1.b) ? m0 : m1;
    o = mix(vec3(luma(o)), o, 1.2);
    return mix(tex(uv), o, uK);
}""")
add("watercolor", "Watercolor", "Stylize", """
vec3 fx(vec2 uv) {
    vec2 w = uv + (vec2(noise(uv * 30.0), noise(uv * 30.0 + 5.0)) - 0.5) * 0.008;
    vec3 c = blur(w, 3.0);
    c = floor(c * 6.0 + 0.5) / 6.0;
    float e = smoothstep(0.2, 0.6, edges(uv, 1.0));
    float paper = 0.92 + 0.08 * fbm(uv * 60.0);
    vec3 o = mix(c * 1.08 + 0.06, c * 0.6, e * 0.6) * paper;
    return mix(tex(uv), o, uK);
}""")
add("charcoal", "Charcoal Sketch", "Stylize", """
vec3 fx(vec2 uv) {
    float e = edges(uv, 1.2); float l = luma(tex(uv));
    float hatch = 0.5 + 0.5 * sin((uv.x + uv.y) * uRes.y * 0.9);
    float dark = smoothstep(0.6, 0.1, l) * hatch * 0.5;
    float v = 1.0 - clamp(e * 2.2 + dark, 0.0, 1.0);
    vec3 o = vec3(v) * vec3(0.97, 0.95, 0.9) * (0.92 + 0.08 * noise(uv * uRes * 0.3));
    return mix(tex(uv), o, uK);
}""")
add("find_edges", "Find Edges", "Stylize", """
vec3 fx(vec2 uv) { float e = clamp(edges(uv, 1.0) * 2.0, 0.0, 1.0); return mix(tex(uv), vec3(1.0 - e) * (1.0 - tex(uv) * 0.2 * e), uK); }""")
add("neon_outline_fx", "Neon Outline", "Stylize", """
vec3 fx(vec2 uv) {
    float e = clamp(edges(uv, 1.2) * 2.5, 0.0, 1.0);
    vec3 n = hue(uv.x * 0.6 + uTime * 0.15) * e * 1.6;
    return mix(tex(uv), n + tex(uv) * 0.08, uK);
}""")
add("emboss_fx", "Emboss", "Stylize", """
vec3 fx(vec2 uv) {
    vec2 d = 1.5 / uRes;
    float e = luma(tex(uv - d)) - luma(tex(uv + d));
    vec3 o = vec3(0.5 + e * 2.5);
    return mix(tex(uv), o, uK);
}""")
add("solarize", "Solarize", "Stylize", """
vec3 fx(vec2 uv) { vec3 c = tex(uv); vec3 s = mix(c, 1.0 - c, step(0.5, c)) * 2.0; return mix(c, clamp(s, 0.0, 1.0), uK); }""")
add("invert", "Invert", "Stylize", """
vec3 fx(vec2 uv) { vec3 c = tex(uv); return mix(c, 1.0 - c, uK); }""")
add("duotone_fx", "Duotone", "Stylize", """
vec3 fx(vec2 uv) { float l = luma(tex(uv)); return mix(tex(uv), mix(vec3(0.12, 0.05, 0.45), vec3(1.0, 0.55, 0.3), smoothstep(0.05, 0.95, l)), uK); }""")
add("tritone", "Tritone", "Stylize", """
vec3 fx(vec2 uv) {
    float l = smoothstep(0.03, 0.97, luma(tex(uv)));
    vec3 o = l < 0.5 ? mix(vec3(0.05, 0.1, 0.3), vec3(0.85, 0.3, 0.4), l * 2.0) : mix(vec3(0.85, 0.3, 0.4), vec3(1.0, 0.92, 0.65), l * 2.0 - 1.0);
    return mix(tex(uv), o, uK);
}""")
add("colorama", "Colorama", "Stylize", """
vec3 fx(vec2 uv) { float l = luma(tex(uv)); return mix(tex(uv), hue(l * 1.2 + uTime * 0.1), uK * 0.9); }""")
add("posterize", "Posterize", "Stylize", """
vec3 fx(vec2 uv) { vec3 c = tex(uv); float n = 4.0; return mix(c, floor(c * n + 0.5) / n, uK); }""")
add("threshold", "Threshold", "Stylize", """
vec3 fx(vec2 uv) { float l = luma(tex(uv)); return mix(tex(uv), vec3(smoothstep(0.47, 0.53, l)), uK); }""")
for cid, cname, h0 in [("leave_red", "Leave Color Red", 0.0), ("leave_blue", "Leave Color Blue", 0.6), ("leave_yellow", "Leave Color Yellow", 0.14)]:
    add(cid, cname, "Stylize", """
vec3 fx(vec2 uv) {
    vec3 c = tex(uv); vec3 h = rgb2hsv(c);
    float d = abs(fract(h.x - %.3f + 0.5) - 0.5);
    float keep = smoothstep(0.09, 0.04, d) * smoothstep(0.15, 0.35, h.y);
    return mix(c, mix(vec3(luma(c)), c, keep), uK);
}""" % h0, also=T if cid == "leave_red" else ())
add("channel_mixer", "Channel Mixer Swap", "Stylize", """
vec3 fx(vec2 uv) { vec3 c = tex(uv); return mix(c, vec3(c.b, c.r, c.g), uK); }""")
add("tint_fx", "Tint", "Stylize", """
vec3 fx(vec2 uv) { vec3 c = tex(uv); return mix(c, vec3(luma(c)) * vec3(1.0, 0.85, 0.65) * 1.1, uK); }""")

# ============================================================ SPLIT & FRAMES
add("split_2h", "Split 2 Horizontal", "Split", """
vec3 fx(vec2 uv) { vec2 q = vec2(uv.x, fract(uv.y * 2.0) * 0.5 + 0.25); float line = smoothstep(0.004, 0.0, abs(uv.y - 0.5)); return mix(tex(uv), tex(q), uK) + line * uK; }""")
add("split_6", "Split 6", "Split", """
vec3 fx(vec2 uv) { vec2 g = vec2(2.0, 3.0); vec2 f = fract(uv * g); vec2 q = (f - 0.5) * 0.85 + 0.5;
    vec2 e = abs(f - 0.5); float line = step(0.485, max(e.x * 1.0, e.y)); return mix(tex(uv), mix(tex(q), vec3(1.0), line), uK); }""")
add("split_diagonal", "Diagonal Split", "Split", """
vec3 fx(vec2 uv) {
    float s = uv.x + uv.y - 1.0;
    vec2 q = s < 0.0 ? uv + vec2(0.18, 0.0) : uv - vec2(0.18, 0.0);
    vec3 o = s < 0.0 ? tex(q) : vec3(luma(tex(q))) * vec3(1.0, 0.9, 0.8);
    float line = smoothstep(0.006, 0.0, abs(s) / 1.414);
    return mix(tex(uv), o + line, uK);
}""")
add("cinemascope", "CinemaScope 21:9", "Frame", """
vec3 fx(vec2 uv) {
    float target = 9.0 / 21.0 * asp(); float h = min(target, 1.0);
    float bar = step(0.5 + h * 0.5, uv.y) + step(uv.y, 0.5 - h * 0.5);
    return mix(tex(uv), vec3(0.0), bar * uK);
}""", also=("Cinematic",))
add("phone_frame", "Phone Frame", "Frame", """
vec3 fx(vec2 uv) {
    vec2 p = (uv - 0.5) * vec2(asp(), 1.0);
    vec2 hs = vec2(0.42 * min(asp(), 0.62), 0.44);
    vec2 d = abs(p) - hs + 0.05; float sd = length(max(d, 0.0)) + min(max(d.x, d.y), 0.0) - 0.05;
    vec2 inner = (p / hs) * 0.5 + 0.5;
    vec3 bg = bigBlur(uv, 26.0) * 0.5;
    vec3 scr = tex(inner);
    vec3 body2 = vec3(0.08);
    float notch = step(abs(p.x), 0.06) * step(abs(p.y - hs.y + 0.02), 0.012);
    vec3 o = sd < 0.0 ? mix(scr, vec3(0.02), notch) : (sd < 0.018 ? body2 : bg);
    return mix(tex(uv), o, uK);
}""")
add("tv_frame", "TV Frame", "Frame", """
vec3 fx(vec2 uv) {
    vec2 p = (uv - 0.5) * 2.0; vec2 hs = vec2(0.82, 0.62);
    vec2 d = abs(p) - hs + 0.1; float sd = length(max(d, 0.0)) + min(max(d.x, d.y), 0.0) - 0.1;
    vec2 q = p / hs; q *= 1.0 + 0.06 * dot(q, q); vec2 inner = q * 0.5 + 0.5;
    vec3 scr = tex(inner) * (0.9 + 0.1 * sin(uv.y * uRes.y * 1.8)) * smoothstep(1.4, 0.5, length(q));
    vec3 wood = vec3(0.32, 0.18, 0.08) * (0.8 + 0.2 * sin(uv.x * 80.0 + noise(uv * 20.0) * 4.0));
    vec3 o = sd < 0.0 ? scr : (sd < 0.12 ? vec3(0.06) : wood);
    return mix(tex(uv), o, uK);
}""")
add("collage_frame", "Collage Frame", "Frame", """
vec3 fx(vec2 uv) {
    vec3 bg = vec3(0.96, 0.94, 0.9);
    vec3 o = bg;
    for (int i = 0; i < 3; i++) {
        float fi = float(i);
        vec2 ctr = vec2(0.3 + 0.2 * fi, 0.72 - 0.22 * fi);
        float a = (fi - 1.0) * 0.12;
        vec2 p = rot2((uv - ctr) * vec2(asp(), 1.0), a);
        vec2 hs = vec2(0.26, 0.2);
        vec2 l = p / hs * 0.5 + 0.5;
        if (abs(p.x) < hs.x + 0.015 && abs(p.y) < hs.y + 0.015) o = vec3(1.0);
        if (abs(p.x) < hs.x && abs(p.y) < hs.y) o = tex(mix(vec2(0.5) - hs * 1.3, vec2(0.5) + hs * 1.3, l));
    }
    return mix(tex(uv), o, uK);
}""")

# ============================================================ PRO (clean-up tools)
add("denoise", "DeNoise", "Pro", """
vec3 fx(vec2 uv) {
    vec3 c = tex(uv); vec3 acc = vec3(0.0); float ws = 0.0;
    for (int y = -2; y <= 2; y++) for (int x = -2; x <= 2; x++) {
        vec3 s = tex(uv + vec2(float(x), float(y)) * 1.2 / uRes);
        float w = exp(-dot(s - c, s - c) * 60.0) * exp(-float(x * x + y * y) / 6.0);
        acc += s * w; ws += w;
    }
    return mix(c, acc / ws, uK);
}""")
add("unsharp_mask", "Unsharp Mask", "Pro", """
vec3 fx(vec2 uv) { vec3 c = tex(uv); return c + (c - blur(uv, 2.5)) * 1.8 * uK; }""")
add("spill_suppress", "Spill Suppressor", "Pro", """
vec3 fx(vec2 uv) { vec3 c = tex(uv); float lim = (c.r + c.b) * 0.5; vec3 o = vec3(c.r, min(c.g, lim + 0.02), c.b); return mix(c, o, uK); }""")
add("clarity_boost", "Clarity Boost", "Pro", """
vec3 fx(vec2 uv) { vec3 c = tex(uv); vec3 b = blur(uv, 10.0); vec3 o = c + (c - b) * 0.9; o = mix(vec3(luma(o)), o, 1.08); return mix(c, o, uK); }""")
add("low_light_fix", "Low Light Fix", "Pro", """
vec3 fx(vec2 uv) {
    vec3 c = tex(uv); vec3 acc = vec3(0.0); float ws = 0.0;
    for (int y = -1; y <= 1; y++) for (int x = -1; x <= 1; x++) { vec3 s = tex(uv + vec2(float(x), float(y)) / uRes); float w = exp(-dot(s - c, s - c) * 80.0); acc += s * w; ws += w; }
    vec3 d = acc / ws; vec3 o = 1.0 - exp(-d * 2.2); o = o / (1.0 - exp(-2.2));
    return mix(c, o, uK);
}""")

# ============================================================ FACE RETOUCH (pro templates: portrait / vlog / talking head)
# Skin is found by colour (YCbCr skin range, works without face tracking), then an edge-aware blur smooths
# only the skin, keeps eyes / lips / hair / edges sharp, and lifts skin brightness a little (+0.08 at full).
add("face_retouch", "Face Retouch", "Pro", """
float skinMask(vec3 c) {
    float y = dot(c, vec3(0.299, 0.587, 0.114));
    float cb = 0.5 + dot(c, vec3(-0.1687, -0.3313, 0.5));
    float cr = 0.5 + dot(c, vec3(0.5, -0.4187, -0.0813));
    float m = safeS(0.035, 0.0, abs(cb - 0.43) - 0.045) * safeS(0.035, 0.0, abs(cr - 0.6) - 0.055);
    return m * safeS(0.12, 0.25, y) * safeS(0.98, 0.88, y);
}
vec3 fx(vec2 uv) {
    vec3 c = tex(uv);
    float m = skinMask(c);
    if (m < 0.01) return c;
    vec3 acc = c; float ws = 1.0;
    for (int y = -2; y <= 2; y++) for (int x = -2; x <= 2; x++) {
        if (x == 0 && y == 0) continue;
        vec2 o = vec2(float(x), float(y));
        vec3 s = tex(uv + o * 1.6 / uRes);
        float d = length(s - c);
        float w = exp(-dot(o, o) / 5.0) * exp(-d * d / 0.012);
        acc += s * w; ws += w;
    }
    vec3 sm = acc / ws;
    vec3 r = mix(c, sm, m * clamp(uK, 0.0, 1.0) * 0.95);
    r += m * uK * 0.08;
    return clamp(r, 0.0, 1.0);
}""", ms=4000, also=T)
