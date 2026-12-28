# Phase 2: every blur style once (Blur), more Glitch, Lighting, Cartoon, 2D / 3D animation.
# Each effect has its own look (checked on a contact sheet: tools/sheet.py). "also" = extra sections (Trending).
from fx_video1 import fx, E
from fx_video5 import LB
from fx_video4 import P3

def add(id, name, group, code, ms=3000, also=()):
    # same id as an older effect = that effect gets this new, distinct look (old projects keep working)
    E[:] = [e for e in E if e["id"] != id]
    fx(id, name, group, code, ms)
    if also: E[-1]["also"] = list(also)

T = ("Trending",)
def fb(id, name, code, ms=3000, also=()): add(id, name, "Blur", LB + code, ms, also)
def fg(id, name, code, ms=3000, also=()): add(id, name, "Glitch", code, ms, also)
def fl(id, name, code, ms=3000, also=()): add(id, name, "Lighting", LB + code, ms, also)
def fc(id, name, code, ms=3000, also=()): add(id, name, "Cartoon", code, ms, also)
def f2(id, name, code, ms=2000, also=()): add(id, name, "2D Animation", code, ms, also)
def f3(id, name, code, ms=3000, also=()): add(id, name, "3D Animation", P3 + code, ms, also)

# ============================================================ BLUR
fb("box_blur", "Box Blur", """
vec3 fx(vec2 uv) {
    float r = 14.0 * uK; vec3 acc = vec3(0.0);
    for (int y = 0; y < 7; y++) for (int x = 0; x < 7; x++) acc += tex(uv + (vec2(float(x), float(y)) / 6.0 - 0.5) * 2.0 * r / uRes);
    return acc / 49.0;
}""")
fb("mosaic_blur", "Mosaic Censor", """
vec3 fx(vec2 uv) {
    vec2 cell = vec2(10.0 + 30.0 * uK) / uRes;
    vec2 c = (floor(uv / cell) + 0.5) * cell;
    return blur(c, 3.0);
}""")
fb("channel_blur", "Channel Blur (Red Haze)", """
vec3 fx(vec2 uv) { vec3 s = tex(uv); vec3 b = bigBlur(uv, 26.0 * uK); return vec3(max(b.r, s.r * 0.6) * 1.05, s.g, mix(s.b, b.b, 0.35)); }""")
fb("radial_slices", "Radial Slices Blur", """
vec3 fx(vec2 uv) {
    vec2 p = toC(uv); float a = atan(p.y, p.x);
    float sl = floor((a + PI) / TAU * 12.0);
    float amt = (0.04 + 0.12 * hash1(sl + floor(uTime * 3.0))) * uK;
    return spinBlurC(uv, amt * smoothstep(0.0, 0.5, length(p)));
}""", also=T)
fb("heart_bokeh", "Heart Bokeh", """
vec3 fx(vec2 uv) {
    vec3 acc = vec3(0.0); float ws = 0.0; float r = 26.0 * uK;
    for (int y = 0; y < 8; y++) for (int x = 0; x < 8; x++) {
        vec2 o = vec2(float(x), float(y)) / 7.0 * 2.0 - 1.0;
        if (sdHeart(vec2(o.x, -o.y) * 0.7 + vec2(0.0, 0.55)) > 0.0) continue;
        vec3 s = tex(uv + o * r / uRes); float w = 1.0 + pow(luma(s), 4.0) * 30.0;
        acc += s * w; ws += w;
    }
    return mix(tex(uv), acc / max(ws, 1.0), smoothstep(0.1, 0.4, length(toC(uv))) * 0.6 + 0.4);
}""", also=T)
fb("star_bokeh", "Star Bokeh", """
vec3 fx(vec2 uv) {
    vec3 acc = vec3(0.0); float ws = 0.0; float r = 26.0 * uK;
    for (int y = 0; y < 8; y++) for (int x = 0; x < 8; x++) {
        vec2 o = vec2(float(x), float(y)) / 7.0 * 2.0 - 1.0;
        if (sdStar(o, 0.8) > 0.0) continue;
        vec3 s = tex(uv + o * r / uRes); float w = 1.0 + pow(luma(s), 4.0) * 30.0;
        acc += s * w; ws += w;
    }
    return acc / max(ws, 1.0);
}""")
fb("swirly_bokeh", "Swirly Bokeh (Vintage Lens)", """
vec3 fx(vec2 uv) {
    vec2 p = toC(uv); float d = length(p);
    vec2 tang = d > 0.001 ? vec2(-p.y, p.x) / d : vec2(0.0);
    vec3 acc = vec3(0.0); float ws = 0.0; float r = 34.0 * uK * smoothstep(0.08, 0.6, d);
    for (int i = 0; i < 20; i++) { float f = float(i) / 19.0 - 0.5; vec3 s = tex(uv + tang * f * r / uRes * vec2(1.0 / asp(), 1.0)); float w = 1.0 + pow(luma(s), 4.0) * 12.0; acc += s * w; ws += w; }
    return acc / ws;
}""", also=T)
fb("fluted_glass", "Fluted Glass", """
vec3 fx(vec2 uv) {
    float n = 14.0; float x = uv.x * n; float f = fract(x) - 0.5;
    vec2 u = vec2((floor(x) + 0.5) / n + f * 0.6 / n + f * 0.06 * uK, uv.y);
    vec3 c = blur(u, 4.0 * uK);
    float shade = 1.0 + f * 0.25 * uK - pow(abs(f) * 2.0, 8.0) * 0.25 * uK;
    return c * shade;
}""", also=T)
fb("glass_tiles", "Glass Tiles Blur", """
vec3 fx(vec2 uv) {
    vec2 g = uv * vec2(asp(), 1.0) * 6.0; vec2 id = floor(g); vec2 f = fract(g) - 0.5;
    vec2 off = (vec2(hash(id), hash(id + 5.0)) - 0.5) * 0.05 * uK + f * 0.05 * uK;
    vec3 c = blur(uv + off, 6.0 * uK);
    float edge = smoothstep(0.47, 0.5, max(abs(f.x), abs(f.y)));
    return c * (1.0 - edge * 0.25) + vec3(0.06) * (0.5 - f.y) * uK;
}""")
fb("wave_blur", "Wave Blur", """
vec3 fx(vec2 uv) { float w = 0.5 + 0.5 * sin(uv.y * 18.0 - uTime * 3.0); return mix(tex(uv), bigBlur(uv + vec2(sin(uv.y * 30.0 + uTime * 4.0) * 0.006 * uK, 0.0), 16.0 * uK), w); }""")
fb("half_blur", "Split Blur (Half)", """
vec3 fx(vec2 uv) { float edge = 0.5 + sin(uTime * 0.8) * 0.12; float m = smoothstep(edge - 0.03, edge + 0.03, uv.x); return mix(tex(uv), lensBlur(uv, 26.0 * uK, 8.0), m); }""")
fb("stripe_blur", "Stripe Blur", """
vec3 fx(vec2 uv) { float s = step(0.5, fract(uv.y * 7.0 + uTime * 0.4)); return mix(tex(uv), dirBlur(uv, vec2(1.0, 0.0), 70.0 * uK), s); }""")
fb("long_exposure", "Long Exposure Trails", """
vec3 fx(vec2 uv) {
    vec3 c = tex(uv); vec3 m = c;
    for (int i = 1; i < 18; i++) { vec3 s = tex(uv - vec2(float(i) * 3.0 * uK, float(i) * 0.6 * uK) / uRes * 2.0); m = max(m, s * (1.0 - float(i) / 22.0) * step(0.55, luma(s))); }
    return max(c, m);
}""")
fb("mirror_blur", "Mirror Reflection Blur", """
vec3 fx(vec2 uv) {
    float h = 0.42;
    if (uv.y > h) return tex(uv);
    vec2 m = vec2(uv.x + sin(uv.y * 60.0 + uTime * 3.0) * 0.003, min(1.0, h + (h - uv.y)));
    return bigBlur(m, 10.0 * uK + (h - uv.y) * 30.0) * 0.75;
}""")
fb("moving_focus", "Moving Focus Spot", """
vec3 fx(vec2 uv) {
    vec2 c = vec2(0.5 + sin(uTime * 0.9) * 0.25, 0.5 + cos(uTime * 0.7) * 0.2);
    float m = smoothstep(0.12, 0.3, length(toC(uv) - toC(c)));
    return mix(tex(uv), lensBlur(uv, 24.0 * uK, 8.0), m);
}""")
fb("sad_bw_blur", "Sad B&W Blur", """
vec3 fx(vec2 uv) {
    float pulse = 0.6 + 0.4 * sin(uTime * 1.2);
    vec3 c = mix(tex(uv), bigBlur(uv, 12.0 * uK), pulse * uK);
    float l = luma(c); l = pow(l, 1.1) * 0.95;
    return vec3(l) * (1.0 - 0.45 * smoothstep(0.35, 0.85, length(toC(uv))));
}""", also=T)
fb("memory_blur", "Memory Blur", """
vec3 fx(vec2 uv) {
    vec3 b = bigBlur(uv, 9.0 * uK); vec3 c = mix(tex(uv), b, 0.7);
    c = c * vec3(1.08, 0.98, 0.85) + vec3(0.05, 0.03, 0.0);
    c = screenB(c, bigBlur(uv, 20.0) * 0.35 * uK);
    c += (hash(uv * uRes + uTime) - 0.5) * 0.05;
    return c * (0.92 + 0.08 * noise(vec2(uTime * 6.0, 0.0))) * (1.0 - 0.35 * smoothstep(0.3, 0.9, length(toC(uv))));
}""", also=T)
fb("lens_wipe", "Lens Wipe Reveal", """
vec3 fx(vec2 uv) {
    float p = clamp(uProg * 1.6 - 0.2, 0.0, 1.0);
    float d = (uv.x + uv.y) * 0.5;
    float m = smoothstep(p - 0.08, p + 0.08, d + noise(uv * 8.0) * 0.06);
    vec3 smudge = mix(bigBlur(uv, 22.0 * uK), vec3(0.85), 0.15);
    return mix(tex(uv), smudge, m);
}""", 2500, also=T)
fb("breath_fog", "Breath Fog", """
vec3 fx(vec2 uv) {
    float r = length(toC(uv)); float p = uProg * 1.3;
    float m = smoothstep(p - 0.15, p + 0.25, r + fbm(uv * 5.0) * 0.2) * uK;
    return mix(tex(uv), bigBlur(uv, 24.0) * 0.85 + vec3(0.18), m);
}""", 3000)
fb("smudge_blur", "Smudge Blur", """
vec3 fx(vec2 uv) {
    float a = fbm(uv * 3.0 + uTime * 0.1) * TAU * 2.0; vec2 dir = vec2(cos(a), sin(a));
    return mix(tex(uv), dirBlur(uv, dir, 24.0 * uK), 0.85);
}""")
fb("prism_blur", "Prism Edge Blur", """
vec3 fx(vec2 uv) {
    vec2 d = (uv - 0.5); float e = smoothstep(0.1, 0.7, length(toC(uv)));
    float r = 14.0 * uK * e;
    return vec3(blur(uv + d * 0.03 * uK * e, r).r, blur(uv, r).g, blur(uv - d * 0.03 * uK * e, r).b);
}""")
fb("blur_flash_hit", "Blur Flash Hit", """
vec3 fx(vec2 uv) {
    float t = fract(uTime * 1.0); float hit = exp(-t * 9.0);
    vec3 c = mix(tex(uv), zoomBlurC(uv, 0.18 * uK), hit);
    return mix(c, vec3(1.0), step(t, 0.07) * 0.85 * uK);
}""", also=T)
fb("beat_defocus", "Beat Defocus", """
vec3 fx(vec2 uv) { float t = fract(uTime * 1.2); float b = exp(-t * 6.0); return mix(tex(uv), lensBlur(uv, 30.0 * uK, 10.0), b); }""")
fb("spiral_blur", "Spiral Blur", """
vec3 fx(vec2 uv) {
    vec2 p = toC(uv); vec3 acc = vec3(0.0);
    for (int i = 0; i < 16; i++) { float f = float(i) / 15.0; acc += tex(fromC(rot2(p, f * 0.25 * uK) * (1.0 - f * 0.12 * uK))); }
    return acc / 16.0;
}""")
fb("pulse_blur_in", "Blur To Sharp Pulse", """
vec3 fx(vec2 uv) { float b = 1.0 - smoothstep(0.0, 0.6, fract(uTime * 0.5) * 2.0); vec3 c = bigBlur(zoomUv(uv, 1.0 + 0.06 * b), 24.0 * b * uK); return c * (1.0 + 0.15 * b); }""")
# repurposed duplicates (same ids, now their own look)
fb("motion_blur", "Shutter Drag Blur", """
vec3 fx(vec2 uv) {
    vec3 c = vec3(0.0); float ws = 0.0;
    for (int i = 0; i < 16; i++) { float f = float(i) / 15.0; vec3 s = tex(uv - vec2(f * 0.06 * uK, 0.0)); float w = (1.0 - f) * (1.0 + luma(s) * 3.0); c += s * w; ws += w; }
    return c / ws;
}""")
fb("radial_blur", "Spin Wobble Blur", """
vec3 fx(vec2 uv) { vec2 p = toC(uv); float a = sin(uTime * 3.0) * 0.12 * uK; vec3 c = vec3(0.0); for (int i = -5; i <= 5; i++) c += tex(fromC(rot2(p, a + float(i) * 0.01 * uK))); return c / 11.0; }""")
fb("lens_focus", "Blur Breathing", """
vec3 fx(vec2 uv) { float f = abs(sin(uTime * 1.2)); return bigBlur(uv, f * 16.0 * uK); }""")
fb("bg_blur_edges", "Glow Edge Blur", """
vec3 fx(vec2 uv) { float d = smoothstep(0.2, 0.7, length(toC(uv))); vec3 b = bigBlur(uv, d * 22.0 * uK); return screenB(mix(tex(uv), b, d), b * d * 0.45 * uK); }""")
fb("zoom_blur", "Zoom Blur", """
vec3 fx(vec2 uv) { vec3 c = vec3(0.0); vec2 d = uv - 0.5; for (int i = 0; i < 12; i++) c += tex(uv - d * float(i) * 0.015 * uK); return c / 12.0; }""")
fb("tilt_shift", "Miniature (Tilt Shift)", """
vec3 fx(vec2 uv) { float d = smoothstep(0.1, 0.4, abs(uv.y - 0.5)); vec3 c = bigBlur(uv, 12.0 * d * uK); return mix(vec3(luma(c)), c, 1.0 + 0.3 * uK); }""")

# ============================================================ GLITCH
fg("signal_lost", "Signal Lost", """
vec3 fx(vec2 uv) {
    float t = floor(uTime * 12.0); float burst = step(0.62, hash1(t));
    float roll = fract(uv.y + uTime * 0.7);
    vec3 c = tex(uv + vec2((hash1(floor(uv.y * 40.0) + t) - 0.5) * 0.05 * burst * uK, 0.0));
    float n = hash(uv * uRes + t);
    c = mix(c, vec3(n), burst * 0.7 * uK);
    c *= 1.0 - (1.0 - smoothstep(0.0, 0.04, abs(roll - 0.5))) * 0.4;
    vec3 bars = hue(floor(uv.x * 7.0) / 7.0);
    return mix(c, bars, step(0.93, hash1(t + 3.0)) * uK);
}""", also=T)
fg("bad_tv", "Bad TV", """
vec3 fx(vec2 uv) {
    float w = sin(uv.y * 8.0 + uTime * 4.0) * 0.008 * uK + (noise(vec2(uv.y * 50.0, uTime * 20.0)) - 0.5) * 0.01 * uK;
    vec2 u = vec2(uv.x + w, fract(uv.y + floor(uTime * 0.5) * 0.0));
    vec3 c = vec3(tex(u + vec2(0.006 * uK, 0.0)).r, tex(u).g, tex(u - vec2(0.006 * uK, 0.0)).b);
    c *= 0.85 + 0.15 * sin(uv.y * uRes.y * 1.5);
    return c + (hash(uv * uRes + uTime) - 0.5) * 0.12 * uK;
}""")
fg("slice_shift", "Slice Shift", """
vec3 fx(vec2 uv) {
    float t = floor(uTime * 8.0);
    float row = floor(uv.y * (6.0 + 10.0 * hash1(t)));
    float on = step(0.55, hash1(row * 7.1 + t));
    return tex(uv + vec2((hash1(row + t * 3.3) - 0.5) * 0.25 * uK * on, 0.0));
}""", also=T)
fg("wave_glitch", "Wave Glitch", """
vec3 fx(vec2 uv) {
    float b = step(0.5, fract(uTime * 1.3));
    float o = sin(uv.y * 40.0 + uTime * 25.0) * 0.02 * uK * b;
    return vec3(tex(uv + vec2(o * 1.5, 0.0)).r, tex(uv + vec2(o, 0.0)).g, tex(uv - vec2(o, 0.0)).b);
}""")
fg("jpeg_glitch", "JPEG Glitch", """
vec3 fx(vec2 uv) {
    vec2 blk = floor(uv * uRes / 16.0); float t = floor(uTime * 6.0);
    float on = step(0.82, hash(blk * 0.37 + t));
    vec2 q = (blk + 0.5) * 16.0 / uRes;
    vec3 c = mix(tex(uv), tex(q + vec2(hash(blk + t) - 0.5, 0.0) * 0.1), on * uK);
    c = mix(c, floor(c * 4.0) / 4.0 * vec3(1.2, 0.8, 1.3), on * 0.6 * uK);
    return c;
}""")
fg("matrix_code", "Matrix Code", """
vec3 fx(vec2 uv) {
    vec2 g = uv * vec2(asp() * 30.0, 30.0); vec2 id = floor(g);
    float sp = 0.5 + hash1(id.x) * 1.5;
    float head = fract(-uTime * sp * 0.3 + hash1(id.x * 3.0));
    float y = fract(1.0 - uv.y);
    float trail = smoothstep(0.35, 0.0, fract(y - head + 1.0)) ;
    float glyph = step(0.5, hash(id + floor(uTime * 8.0 * hash1(id.y))));
    vec2 f = fract(g); float cellOn = step(0.15, f.x) * step(f.x, 0.85) * step(0.1, f.y) * step(f.y, 0.9);
    vec3 c = tex(uv); vec3 base = vec3(0.0, luma(c) * 0.6, 0.0);
    return mix(c, base, 0.7 * uK) + vec3(0.2, 1.0, 0.35) * trail * glyph * cellOn * uK;
}""", 4000)
fg("pixel_melt", "Pixel Melt", """
vec3 fx(vec2 uv) {
    float col = floor(uv.x * 80.0);
    float d = hash1(col) * 0.25 * uK * clamp(uProg * 1.5, 0.0, 1.0);
    return tex(vec2(uv.x, min(1.0, uv.y + d)));
}""")
fg("interlace", "Interlace", """
vec3 fx(vec2 uv) {
    float line = mod(floor(uv.y * uRes.y / 2.0), 2.0);
    float sh = (line - 0.5) * 0.012 * uK * (0.6 + 0.4 * sin(uTime * 13.0));
    vec3 c = tex(uv + vec2(sh, 0.0));
    return c * (0.9 + 0.1 * line);
}""")
fg("mirror_glitch", "Mirror Glitch", """
vec3 fx(vec2 uv) {
    float t = floor(uTime * 6.0); float band = floor(uv.y * 5.0);
    float on = step(0.5, hash1(band + t * 1.7)) * step(0.4, uK);
    vec2 u = vec2(mix(uv.x, 1.0 - uv.x, on), uv.y);
    return tex(u) * (1.0 + on * 0.08);
}""")
fg("rgb_wave", "RGB Wave", """
vec3 fx(vec2 uv) {
    float a = 0.012 * uK;
    return vec3(tex(uv + vec2(sin(uv.y * 12.0 + uTime * 5.0) * a, 0.0)).r, tex(uv + vec2(sin(uv.y * 12.0 + uTime * 5.0 + 2.0) * a, 0.0)).g, tex(uv + vec2(sin(uv.y * 12.0 + uTime * 5.0 + 4.0) * a, 0.0)).b);
}""")
fg("glitch_zoom_hit", "Glitch Zoom Hit", """
vec3 fx(vec2 uv) {
    float t = fract(uTime); float b = exp(-t * 8.0);
    vec2 u = zoomUv(uv, 1.0 + 0.15 * b * uK);
    float s = 0.03 * b * uK;
    vec3 c = vec3(tex(u + vec2(s, 0.0)).r, tex(u).g, tex(u - vec2(s, s * 0.5)).b);
    float bar = step(0.9, hash1(floor(uv.y * 20.0) + floor(uTime * 15.0))) * b;
    return mix(c, tex(u + vec2(0.1, 0.0)), bar);
}""", also=T)
fg("cracked_screen", "Cracked Screen", """
vec3 fx(vec2 uv) {
    vec2 p = uv * vec2(asp(), 1.0) * 5.0; vec2 ip = floor(p); vec2 fp = fract(p);
    float d1 = 9.0; float d2 = 9.0; vec2 best = vec2(0.0);
    for (int y = -1; y <= 1; y++) for (int x = -1; x <= 1; x++) {
        vec2 g = vec2(float(x), float(y)); vec2 o = vec2(hash(ip + g), hash(ip + g + 9.0));
        float d = length(g + o - fp);
        if (d < d1) { d2 = d1; d1 = d; best = ip + g; } else if (d < d2) d2 = d;
    }
    float crack = 1.0 - smoothstep(0.0, 0.04, d2 - d1);
    vec2 sh = (vec2(hash(best), hash(best + 3.0)) - 0.5) * 0.02 * uK;
    vec3 c = tex(uv + sh) * (0.92 + 0.16 * hash(best));
    return mix(c, vec3(0.95), crack * uK);
}""")
fg("hacker_scan", "Hacker Scan", """
vec3 fx(vec2 uv) {
    vec3 c = tex(uv); float l = luma(c);
    vec3 g = vec3(0.1, 1.0, 0.45) * l * 1.2;
    float scan = smoothstep(0.02, 0.0, abs(fract(uv.y - uTime * 0.3) - 0.5));
    float gr = grid(uv * vec2(asp(), 1.0), 12.0, 0.03) * 0.15;
    return mix(c, g, uK) + vec3(0.2, 1.0, 0.5) * (scan * 0.5 + gr) * uK + (hash1(floor(uTime * 20.0)) - 0.5) * 0.06;
}""")
fg("vhs_tracking", "VHS Tracking", """
vec3 fx(vec2 uv) {
    float band = fract(uTime * 0.25); float d = abs(uv.y - (1.0 - band));
    float tr = smoothstep(0.08, 0.0, d) * uK;
    vec2 u = uv + vec2((noise(vec2(uv.y * 200.0, uTime * 30.0)) - 0.5) * 0.06 * tr, 0.0);
    vec3 c = vec3(tex(u + vec2(0.004, 0.0)).r, tex(u).g, tex(u - vec2(0.004, 0.0)).b);
    return mix(c, vec3(hash(uv * uRes + uTime)), tr * 0.6);
}""")
fg("lens_chromatic", "Lens Chromatic", """
vec3 fx(vec2 uv) {
    vec2 d = uv - 0.5; float k = 0.05 * uK * dot(d, d) * 4.0;
    return vec3(tex(uv + d * k).r, tex(uv).g, tex(uv - d * k).b);
}""", also=T)
fg("bit_crush", "Bit Crush", """
vec3 fx(vec2 uv) {
    float lv = mix(16.0, 3.0, uK);
    float dth = (hash(floor(uv * uRes / 2.0) + floor(uTime * 10.0)) - 0.5) * 0.5 / lv;
    return floor((tex(uv) + dth) * lv + 0.5) / lv;
}""")
fg("glitch_flash", "Glitch Flash", """
vec3 fx(vec2 uv) {
    float t = fract(uTime * 1.5); float on = step(t, 0.12);
    float s = 0.04 * on * uK;
    vec3 c = vec3(tex(uv + vec2(s, 0.0)).r, tex(uv).g, tex(uv - vec2(s, 0.0)).b);
    return mix(c, vec3(1.0) - c * 0.3, on * 0.6 * uK);
}""", also=T)

# ============================================================ LIGHTING
fl("police_lights", "Police Lights", """
vec3 fx(vec2 uv) {
    vec3 c = tex(uv) * (1.0 - 0.35 * uK);
    float t = fract(uTime * 2.0); float a = step(t, 0.5); float f = step(0.5, fract(uTime * 8.0));
    float l = exp(-pow(uv.x * 2.2, 2.0)); float r = exp(-pow((1.0 - uv.x) * 2.2, 2.0));
    return c + (vec3(1.0, 0.08, 0.1) * l * a + vec3(0.1, 0.3, 1.0) * r * (1.0 - a)) * f * 0.9 * uK;
}""")
fl("blinds_light", "Window Blinds Light", """
vec3 fx(vec2 uv) {
    vec2 p = rot2(toC(uv), -0.6);
    float s = smoothstep(0.35, 0.5, fract(p.y * 9.0 + uTime * 0.05)) * smoothstep(0.95, 0.8, fract(p.y * 9.0 + uTime * 0.05));
    float fall = smoothstep(0.9, 0.0, length(toC(uv) - vec2(-0.3, 0.3)));
    vec3 c = tex(uv) * (1.0 - 0.35 * uK);
    return c + tex(uv) * vec3(1.0, 0.75, 0.45) * s * fall * 1.3 * uK;
}""", also=T)
fl("stage_beams", "Stage Beams", """
vec3 fx(vec2 uv) {
    vec3 c = tex(uv) * (1.0 - 0.4 * uK); vec3 add = vec3(0.0);
    for (int i = 0; i < 3; i++) {
        float fi = float(i); vec2 o = vec2(0.2 + fi * 0.3, 1.05);
        float ang = sin(uTime * (0.8 + fi * 0.3) + fi) * 0.5;
        vec2 d = uv - o; float a = atan(d.x, -d.y) - ang;
        float beam = smoothstep(0.12, 0.0, abs(a)) * smoothstep(1.4, 0.2, length(d));
        add += hue(fi * 0.33 + uTime * 0.05) * beam;
    }
    return c + add * 0.6 * uK;
}""")
fl("anamorphic_streak", "Anamorphic Streak", """
vec3 fx(vec2 uv) {
    vec3 c = tex(uv); vec3 s = vec3(0.0);
    for (int i = -12; i <= 12; i++) { vec3 t = tex(uv + vec2(float(i) * 0.03, 0.0)); s += max(t - 0.7, 0.0) * (1.0 - abs(float(i)) / 13.0); }
    return c + s * vec3(0.3, 0.6, 1.4) * 0.5 * uK;
}""")
fl("halation", "Halation", """
vec3 fx(vec2 uv) { vec3 c = tex(uv); vec3 h = max(bigBlur(uv, 16.0) - 0.55, 0.0); return c + h * vec3(1.4, 0.35, 0.1) * 1.6 * uK; }""")
fl("candle_light", "Candle Light", """
vec3 fx(vec2 uv) {
    float f = 0.85 + 0.15 * noise(vec2(uTime * 7.0, 0.0));
    float v = smoothstep(1.0, 0.2, length(toC(uv) - vec2(0.0, -0.2)));
    vec3 c = tex(uv) * vec3(1.1, 0.85, 0.6);
    return mix(tex(uv), c * (0.35 + 0.85 * v * f), uK);
}""")
fl("backlight_haze", "Backlight Haze", """
vec3 fx(vec2 uv) {
    float g = smoothstep(1.2, 0.0, length(uv - vec2(0.85, 1.0)));
    vec3 c = mix(tex(uv), vec3(0.5), 0.12 * uK);
    return screenB(c, vec3(1.0, 0.8, 0.55) * g * 0.85 * uK);
}""")
fl("dual_neon", "Dual Neon Light", """
vec3 fx(vec2 uv) {
    vec3 c = tex(uv); float l = luma(c);
    vec3 tint = mix(vec3(1.0, 0.1, 0.7), vec3(0.1, 0.8, 1.0), smoothstep(0.2, 0.8, uv.x + sin(uTime) * 0.1));
    return mix(c, l * tint * 1.6 + c * 0.2, 0.75 * uK);
}""", also=T)
fl("moonlight", "Moonlight", """
vec3 fx(vec2 uv) {
    vec3 c = tex(uv); float l = luma(c);
    vec3 n = mix(c, vec3(l) * vec3(0.55, 0.7, 1.1), 0.7) * 0.7;
    n += max(bigBlur(uv, 14.0) - 0.5, 0.0) * vec3(0.6, 0.8, 1.2);
    return mix(c, n, uK);
}""")
fl("mirror_ball", "Mirror Ball", """
vec3 fx(vec2 uv) {
    vec3 c = tex(uv) * (1.0 - 0.3 * uK);
    vec2 p = rot2(toC(uv), uTime * 0.4) * 9.0; vec2 f = fract(p) - 0.5; vec2 id = floor(p);
    float on = step(0.6, hash(id)); float d = length(f);
    vec3 dot = hue(hash(id + 4.0)) * 0.5 + 0.5;
    return c + dot * smoothstep(0.18, 0.05, d) * on * 0.8 * uK;
}""")
fl("prism_leak", "Rainbow Prism Leak", """
vec3 fx(vec2 uv) {
    float x = uv.x * 0.8 + uv.y * 0.6 - fract(uTime * 0.25) * 2.0 + 0.5;
    float band = exp(-pow(x * 4.0, 2.0));
    return screenB(tex(uv), hue(x * 1.5 + 0.2) * band * 0.75 * uK);
}""")
fl("volumetric_light", "Volumetric Light", """
vec3 fx(vec2 uv) {
    vec2 o = vec2(0.1, 1.05); vec2 d = uv - o; float a = atan(d.y, d.x);
    float shafts = pow(noise(vec2(a * 12.0, uTime * 0.3)), 2.0);
    float fall = smoothstep(1.4, 0.0, length(d));
    float fog = fbm(uv * 3.0 + vec2(uTime * 0.05, 0.0));
    return screenB(tex(uv) * 0.9, vec3(1.0, 0.92, 0.75) * shafts * fall * (0.4 + fog) * 0.9 * uK);
}""")
fl("fairy_lights", "Fairy Lights", """
vec3 fx(vec2 uv) {
    vec3 c = tex(uv); vec3 add = vec3(0.0);
    for (int i = 0; i < 14; i++) {
        float fi = float(i); float x = (fi + 0.5) / 14.0;
        float y = 0.9 - 0.06 * sin(x * PI) + 0.01 * sin(uTime + fi);
        float tw = 0.6 + 0.4 * sin(uTime * 3.0 + fi * 1.7);
        float d = length((uv - vec2(x, y)) * vec2(asp(), 1.0));
        add += vec3(1.0, 0.8, 0.45) * (smoothstep(0.03, 0.0, d) + 0.02 / (d * 40.0 + 0.2)) * tw;
    }
    return c + add * 0.6 * uK;
}""", also=T)
fl("paparazzi_flash", "Paparazzi Flash", """
vec3 fx(vec2 uv) {
    float t = floor(uTime * 6.0); float on = step(0.75, hash1(t)) * (1.0 - fract(uTime * 6.0));
    vec2 pos = vec2(hash1(t + 1.0), hash1(t + 2.0));
    float g = exp(-length(toC(uv) - toC(pos)) * 3.0);
    return mix(tex(uv), vec3(1.0), clamp(on * (0.3 + g) * uK, 0.0, 1.0));
}""", also=T)
fl("wedding_glow", "Wedding Glow", """
vec3 fx(vec2 uv) {
    vec3 c = tex(uv) * vec3(1.04, 1.0, 0.97);
    vec3 g = bigBlur(uv, 14.0);
    c = screenB(c, g * vec3(1.0, 0.85, 0.8) * 0.4 * uK);
    return mix(c, c * (1.0 - 0.2 * smoothstep(0.4, 0.9, length(toC(uv)))), uK) + vec3(0.03, 0.01, 0.02) * uK;
}""")
fl("ring_light", "Ring Light", """
vec3 fx(vec2 uv) {
    vec2 p = toC(uv); float r = length(p - vec2(0.0, 0.05));
    float face = smoothstep(0.55, 0.1, r);
    vec3 c = tex(uv);
    c = c + (1.0 - c) * face * 0.22 * uK;
    float ring = smoothstep(0.02, 0.0, abs(r - 0.47)) * 0.0;
    return c * (1.0 - 0.2 * smoothstep(0.5, 0.9, r) * uK) + ring;
}""")

# ============================================================ CARTOON
fc("toon_outline", "Toon Outline", """
vec3 fx(vec2 uv) {
    vec3 c = blur(uv, 2.0); c = floor(c * 5.0 + 0.5) / 5.0;
    float e = smoothstep(0.25, 0.55, edges(uv, 1.5));
    return mix(tex(uv), c * (1.0 - e), uK);
}""", also=T)
fc("crayon", "Crayon Drawing", """
vec3 fx(vec2 uv) {
    vec3 c = floor(blur(uv, 2.0) * 6.0) / 6.0;
    float paper = 0.85 + 0.15 * fbm(uv * uRes / 6.0);
    float strokes = noise(rot2(uv * uRes, 0.7) * vec2(0.6, 0.05));
    float e = smoothstep(0.2, 0.6, edges(uv, 1.2));
    vec3 col = mix(vec3(0.97, 0.95, 0.9), c * 1.1, mix(0.75, 1.0, step(0.25, strokes + luma(c) * 0.4))) * paper;
    return mix(tex(uv), col * (1.0 - e * 0.7), uK);
}""")
fc("cmyk_halftone", "CMYK Halftone", """
vec3 fx(vec2 uv) {
    vec3 c = tex(uv); vec3 k = 1.0 - c; float s = 70.0;
    float dc = length(fract(rot2(uv * vec2(asp(), 1.0), 0.26) * s) - 0.5);
    float dm = length(fract(rot2(uv * vec2(asp(), 1.0), 1.31) * s) - 0.5);
    float dy = length(fract(uv * vec2(asp(), 1.0) * s) - 0.5);
    vec3 o = vec3(1.0);
    o -= vec3(1.0, 0.0, 0.0) * step(dc, sqrt(k.r) * 0.55);
    o -= vec3(0.0, 1.0, 0.0) * step(dm, sqrt(k.g) * 0.55);
    o -= vec3(0.0, 0.0, 1.0) * step(dy, sqrt(k.b) * 0.55);
    return mix(c, clamp(o, 0.0, 1.0), uK);
}""")
fc("comic_panel", "Comic Panels", """
vec3 fx(vec2 uv) {
    float a = 0.36; float b = 0.62; float bw = 0.012;
    float line = step(abs(uv.y - (a + (uv.x - 0.5) * 0.1)), bw) + step(abs(uv.y - (b - (uv.x - 0.5) * 0.08)), bw) + step(abs(uv.x - 0.55), bw) * step(b, uv.y);
    float frame = step(min(min(uv.x, 1.0 - uv.x), min(uv.y, 1.0 - uv.y)), bw * 1.5);
    vec3 c = floor(tex(uv) * 5.0) / 5.0;
    float dots = step(length(fract(uv * uRes / 6.0) - 0.5), 0.3 * (1.0 - luma(c))) * 0.25;
    vec3 o = c - dots - smoothstep(0.3, 0.6, edges(uv, 1.0)) * 0.8;
    o = mix(o, vec3(1.0), clamp(line + frame, 0.0, 1.0));
    return mix(tex(uv), o, uK);
}""")
fc("paper_cutout", "Paper Cutout", """
vec3 fx(vec2 uv) {
    float l = luma(blur(uv, 4.0)); float lv = floor(l * 4.0) / 4.0;
    float ls = floor(luma(blur(uv + vec2(4.0, -4.0) / uRes, 4.0)) * 4.0) / 4.0;
    vec3 base = mix(vec3(0.15, 0.25, 0.5), vec3(1.0, 0.85, 0.6), lv) * mix(vec3(1.0), tex(uv) * 1.6, 0.35);
    float shadow = step(lv, ls - 0.01) * 0.3;
    float paper = 0.92 + 0.08 * noise(uv * uRes / 3.0);
    return mix(tex(uv), base * paper * (1.0 - shadow), uK);
}""")
fc("dreamy_anime", "Dreamy Anime", """
vec3 fx(vec2 uv) {
    vec3 s = blur(uv, 3.0); vec3 c = floor(s * 8.0 + 0.5) / 8.0;
    vec3 hsv = rgb2hsv(c); hsv.y = min(1.0, hsv.y * 1.35); hsv.z = min(1.0, hsv.z * 1.08);
    c = hsv2rgb(hsv);
    float sky = smoothstep(0.5, 1.0, uv.y) * step(0.5, s.b - s.r + 0.5);
    c = mix(c, c + vec3(0.05, 0.1, 0.2), sky * 0.5);
    c = screenB(c, bigBlur(uv, 18.0) * 0.25);
    return mix(tex(uv), c * (1.0 - smoothstep(0.3, 0.6, edges(uv, 1.0)) * 0.5), uK);
}""", also=T)
fc("clay_look", "Clay Look", """
vec3 fx(vec2 uv) {
    vec3 c = bigBlur(uv, 4.0); c = floor(c * 7.0 + 0.5) / 7.0;
    float h = luma(blur(uv, 3.0)); float hx = luma(blur(uv + vec2(2.0, 0.0) / uRes, 3.0)); float hy = luma(blur(uv + vec2(0.0, 2.0) / uRes, 3.0));
    vec3 n = normalize(vec3((h - hx) * 6.0, (h - hy) * 6.0, 1.0));
    float light = 0.75 + 0.35 * dot(n, normalize(vec3(-0.5, 0.6, 0.8)));
    vec3 hsv = rgb2hsv(c); hsv.y *= 1.2;
    return mix(tex(uv), hsv2rgb(hsv) * light, uK);
}""")
fc("dizzy_stars", "Dizzy Stars", """
vec3 fx(vec2 uv) {
    vec3 c = tex(uv); vec2 p = toC(uv) - vec2(0.0, 0.32);
    for (int i = 0; i < 5; i++) {
        float a = uTime * 3.0 + float(i) * TAU / 5.0;
        vec2 o = vec2(cos(a) * 0.22, sin(a) * 0.06);
        vec2 q = rot2(p - o, uTime * 4.0); float qa = atan(q.y, q.x);
        float s = length(q) - 0.045 * (0.62 + 0.38 * cos(qa * 5.0));
        float sc = 0.8 + 0.4 * sin(a);
        c = mix(c, vec3(1.0, 0.85, 0.1), smoothstep(0.006, 0.0, s) * uK * sc);
        c = mix(c, vec3(0.2, 0.1, 0.0), smoothstep(0.012, 0.006, abs(s)) * uK);
    }
    return c;
}""")
fc("doodle_border", "Doodle Border", """
vec3 fx(vec2 uv) {
    float t = floor(uTime * 8.0);
    float j = (noise(uv * 30.0 + t * 3.1) - 0.5) * 0.02;
    float d = min(min(uv.x, 1.0 - uv.x), min(uv.y, 1.0 - uv.y)) + j;
    vec3 c = tex(uv);
    vec3 col = hue(floor((uv.x + uv.y) * 6.0) / 6.0 + t * 0.05);
    c = mix(c, col, smoothstep(0.045, 0.035, d) * smoothstep(0.015, 0.025, d) * uK);
    float dots = step(length(fract(uv * vec2(asp(), 1.0) * 8.0) - 0.5), 0.12) * smoothstep(0.03, 0.0, d);
    return mix(c, vec3(1.0), dots * uK);
}""")
fc("sketch_to_color", "Sketch To Color", """
vec3 fx(vec2 uv) {
    float e = edges(uv, 1.2); vec3 sketch = vec3(1.0 - smoothstep(0.08, 0.4, e)) * vec3(0.98, 0.96, 0.9);
    float p = smoothstep(0.0, 1.0, uProg * 1.4 - 0.2);
    float m = smoothstep(p - 0.1, p + 0.1, 1.0 - uv.y + (noise(uv * 10.0) - 0.5) * 0.15);
    return mix(tex(uv), sketch, m * uK);
}""", 3000)
fc("rainbow_toon", "Rainbow Toon", """
vec3 fx(vec2 uv) {
    vec3 c = floor(blur(uv, 2.0) * 4.0 + 0.5) / 4.0; float l = luma(c);
    vec3 r = hue(l * 1.5 + uTime * 0.2) * (0.5 + l);
    float e = smoothstep(0.25, 0.55, edges(uv, 1.5));
    return mix(tex(uv), mix(c, r, 0.55) * (1.0 - e), uK);
}""")

# ============================================================ 2D ANIMATION (cartoon-style motion)
ANIM = """
vec3 bg2(vec2 uv) { return bigBlur(uv, 26.0) * 0.35; }
bool in01(vec2 u) { return u.x >= 0.0 && u.x <= 1.0 && u.y >= 0.0 && u.y <= 1.0; }
float backOut(float t) { float s = 1.70158; t -= 1.0; return t * t * ((s + 1.0) * t + s) + 1.0; }
float elasticOut(float t) { return t <= 0.0 ? 0.0 : (t >= 1.0 ? 1.0 : pow(2.0, -10.0 * t) * sin((t * 10.0 - 0.75) * TAU / 3.0) + 1.0); }
float bounceO(float t) {
    if (t < 1.0 / 2.75) return 7.5625 * t * t;
    if (t < 2.0 / 2.75) { t -= 1.5 / 2.75; return 7.5625 * t * t + 0.75; }
    if (t < 2.5 / 2.75) { t -= 2.25 / 2.75; return 7.5625 * t * t + 0.9375; }
    t -= 2.625 / 2.75; return 7.5625 * t * t + 0.984375;
}
"""
def fa(id, name, code, ms=2000, also=()): f2(id, name, ANIM + code, ms, also)
fa("hand_drawn_boil", "Hand-drawn Boil", """
vec3 fx(vec2 uv) {
    float t = floor(uTime * 8.0);
    vec2 o = (vec2(noise(uv * 12.0 + t * 7.3), noise(uv * 12.0 + t * 3.1 + 5.0)) - 0.5) * 0.008 * uK;
    vec3 c = tex(uv + o);
    float e = smoothstep(0.3, 0.6, edges(uv + o, 1.3));
    return c * (1.0 - e * 0.6 * uK);
}""", 3000, also=T)
fa("squash_stretch", "Squash & Stretch", """
vec3 fx(vec2 uv) {
    float s = sin(uTime * 6.0) * 0.12 * uK;
    vec2 p = uv - vec2(0.5, 0.0);
    vec2 u = vec2(p.x * (1.0 + s), p.y / (1.0 - s * 0.8)) + vec2(0.5, 0.0);
    return in01(u) ? tex(u) : bg2(uv);
}""")
fa("pop_in", "Pop In", """
vec3 fx(vec2 uv) {
    float t = clamp(uTime / 0.45, 0.0, 1.0); float s = max(0.001, backOut(t));
    vec2 u = (uv - 0.5) / s + 0.5;
    return in01(u) ? tex(u) : bg2(uv) * t;
}""", 1500, also=T)
fa("pop_out", "Pop Out", """
vec3 fx(vec2 uv) {
    float t = clamp((uProg - 0.7) / 0.3, 0.0, 1.0); float s = max(0.001, 1.0 - backOut(t) * 1.0 + 0.0);
    s = t <= 0.0 ? 1.0 : max(0.001, 1.0 + 0.15 * sin(t * PI) - t);
    vec2 u = (uv - 0.5) / s + 0.5;
    return in01(u) ? tex(u) : bg2(uv) * (1.0 - t);
}""", 1500)
fa("slide_in_bounce", "Slide In Bounce", """
vec3 fx(vec2 uv) {
    float t = clamp(uTime / 0.6, 0.0, 1.0); float x = 1.0 - elasticOut(t);
    vec2 u = uv + vec2(x, 0.0);
    return in01(u) ? tex(u) : bg2(uv);
}""", 1500)
fa("drop_bounce", "Drop Bounce", """
vec3 fx(vec2 uv) {
    float t = clamp(uTime / 0.9, 0.0, 1.0); float y = 1.0 - bounceO(t);
    float sq = 1.0 + 0.1 * (1.0 - t) * abs(sin(t * 18.0)) * uK;
    vec2 u = vec2((uv.x - 0.5) * sq + 0.5, uv.y - y);
    return in01(u) ? tex(u) : bg2(uv);
}""", 1500)
fa("spin_in", "Spin In", """
vec3 fx(vec2 uv) {
    float t = clamp(uTime / 0.6, 0.0, 1.0); float e = backOut(t);
    vec2 p = rot2(toC(uv), (1.0 - e) * PI * 1.5) / max(0.001, e);
    vec2 u = fromC(p);
    return in01(u) ? tex(u) : bg2(uv);
}""", 1500)
fa("cartoon_shake", "Cartoon Shake", """
vec3 fx(vec2 uv) {
    float t = floor(uTime * 12.0);
    vec2 o = (vec2(hash1(t), hash1(t + 7.0)) - 0.5) * 0.04 * uK;
    float a = (hash1(t + 3.0) - 0.5) * 0.06 * uK;
    vec2 u = fromC(rot2(toC(zoomUv(uv, 1.06)), a)) + o;
    return tex(u);
}""")
fa("flip_2d", "Flip Over 2D", """
vec3 fx(vec2 uv) {
    float c = cos(uTime * PI * 1.0 * (0.5 + uK));
    float w = max(0.02, abs(c));
    vec2 u = vec2((uv.x - 0.5) / w + 0.5, uv.y);
    if (!in01(u)) return bg2(uv);
    vec3 col = tex(c < 0.0 ? vec2(1.0 - u.x, u.y) : u);
    return col * (0.7 + 0.3 * w);
}""")
fa("rubber_hose", "Rubber Hose Bend", """
vec3 fx(vec2 uv) {
    float bend = sin(uTime * 4.0) * 0.08 * uK;
    vec2 u = vec2(uv.x + bend * sin(uv.y * PI), uv.y + 0.02 * uK * sin(uTime * 8.0 + uv.x * 6.0));
    return in01(u) ? tex(u) : bg2(uv);
}""")
fa("wiggle_zoom", "Wiggle Zoom", """
vec3 fx(vec2 uv) {
    float t = uTime; float z = 1.0 + 0.08 * uK * (0.5 + 0.5 * sin(t * 9.0));
    vec2 u = fromC(rot2(toC(zoomUv(uv, z)), sin(t * 7.0) * 0.05 * uK));
    return tex(u);
}""")

# ============================================================ 3D ANIMATION
f3("d3_page_curl", "3D Page Curl", """
vec3 fx(vec2 uv) {
    vec2 dir = normalize(vec2(-1.0, 0.4));
    float e = dot(uv - vec2(1.0, 0.0), dir);
    float p = fract(uTime * 0.33) * 1.5;
    float R = 0.07 + 0.05 * uK;
    if (e > p) return tex(uv);
    float x = p - e;
    if (x > R) return tex(uv) * (0.55 + 0.45 * smoothstep(R, R * 4.0, x)); // page underneath, in the curl's shadow
    float s1 = R * asin(x / R); float s2 = R * (PI - asin(x / R));
    vec2 top = uv + dir * ((p - s2) - e);
    if (inside(top) && dot(top - vec2(1.0, 0.0), dir) >= 0.0) return mix(tex(top), vec3(0.95), 0.55) * (0.75 + 0.25 * x / R);
    vec2 und = uv + dir * ((p - s1) - e);
    return tex(und) * (0.55 + 0.45 * sqrt(1.0 - x / R));
}""", 3000)
f3("d3_flag_wave", "3D Flag Wave", """
vec3 fx(vec2 uv) {
    float w = sin(uv.x * 9.0 - uTime * 4.0) * 0.025 * uK * uv.x;
    vec2 u = vec2(uv.x, uv.y + w);
    float shade = 0.85 + 0.25 * cos(uv.x * 9.0 - uTime * 4.0) * uK;
    return inside(u) ? tex(zoomUv(u, 1.04)) * shade : back3d(uv);
}""")
f3("d3_fold", "3D Accordion Fold", """
vec3 fx(vec2 uv) {
    float f = (0.5 + 0.5 * sin(uTime * 2.0)) * 0.45 * uK;
    float n = 4.0; float x = uv.x * n; float seg = floor(x); float fr = fract(x);
    float sgn = mod(seg, 2.0) < 0.5 ? 1.0 : -1.0;
    float c = cos(f);
    vec2 u = vec2((uv.x - 0.5) / c + 0.5, (uv.y - 0.5) * (1.0 + sgn * (fr - 0.5) * sin(f) * 0.4) + 0.5);
    float shade = 1.0 - sgn * 0.25 * sin(f) * 2.0 * (0.5 + 0.0 * fr);
    return inside(u) ? tex(u) * shade : back3d(uv);
}""")
f3("d3_turntable", "3D Turntable", """
vec3 fx(vec2 uv) {
    float a = uTime * 1.5 * (0.4 + uK);
    float ca = cos(a);
    vec2 u = plane3d(uv, a, 0.12, 0.0, 1.25);
    if (!inside(u)) return back3d(uv);
    if (ca < 0.0) u.x = 1.0 - u.x;
    return tex(u) * (0.6 + 0.4 * abs(ca));
}""")
f3("d3_cylinder", "3D Cylinder Spin", """
vec3 fx(vec2 uv) {
    float x = (uv.x - 0.5) * 2.0 / 0.9;
    if (abs(x) > 1.0) return back3d(uv);
    float a = asin(x); float u = fract(a / PI + 0.5 + uTime * 0.15 * (0.3 + uK));
    float shade = 0.45 + 0.55 * cos(a);
    return tex(vec2(u, uv.y)) * shade;
}""")
f3("d3_ripple", "3D Water Ripple", """
vec3 fx(vec2 uv) {
    vec2 p = toC(uv); float r = length(p);
    float h = sin(r * 40.0 - uTime * 6.0) * exp(-r * 3.0) * uK;
    vec2 n = r > 0.0 ? p / r : vec2(0.0);
    vec2 u = uv + n * h * 0.012;
    float light = 1.0 + h * 0.25 * cos(r * 40.0 - uTime * 6.0);
    return tex(u) * light;
}""")
f3("d3_twist", "3D Twist", """
vec3 fx(vec2 uv) {
    float a = (uv.y - 0.5) * 2.2 * sin(uTime * 1.5) * uK;
    float c = cos(a);
    float w = max(0.05, abs(c));
    vec2 u = vec2((uv.x - 0.5) / w + 0.5, uv.y);
    if (!inside(u)) return back3d(uv);
    if (c < 0.0) u.x = 1.0 - u.x;
    return tex(u) * (0.55 + 0.45 * w);
}""")
