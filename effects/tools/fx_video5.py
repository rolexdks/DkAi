# Blur / DSLR / Bokeh family + more trending looks (own GLSL, inspired by popular editing-app effect names)
from fx_video1 import fx
from fx_body import bx

# lens blur: golden-angle disc with bright-spot weighting -> round bokeh balls like a DSLR lens
LB = """
vec3 lensBlur(vec2 uv, float r, float boost) {
    vec3 acc = vec3(0.0); float ws = 0.0;
    for (int i = 0; i < 32; i++) {
        float fi = float(i);
        float a = fi * 2.39996;
        float rr = sqrt((fi + 0.5) / 32.0) * r;
        vec3 s = tex(uv + vec2(cos(a), sin(a)) * rr / uRes);
        float w = 1.0 + pow(luma(s), 5.0) * boost;
        acc += s * w; ws += w;
    }
    return acc / ws;
}
vec3 lensBlurOval(vec2 uv, float r, float boost, vec2 squash) {
    vec3 acc = vec3(0.0); float ws = 0.0;
    for (int i = 0; i < 32; i++) {
        float fi = float(i);
        float a = fi * 2.39996;
        float rr = sqrt((fi + 0.5) / 32.0) * r;
        vec3 s = tex(uv + vec2(cos(a), sin(a)) * squash * rr / uRes);
        float w = 1.0 + pow(luma(s), 5.0) * boost;
        acc += s * w; ws += w;
    }
    return acc / ws;
}
vec3 dirBlur(vec2 uv, vec2 dir, float r) {
    vec3 acc = vec3(0.0);
    for (int i = 0; i < 16; i++) { float f = float(i) / 15.0 - 0.5; acc += tex(uv + dir * f * r / uRes); }
    return acc / 16.0;
}
vec3 spinBlurC(vec2 uv, float ang) {
    vec2 p = toC(uv); vec3 acc = vec3(0.0);
    for (int i = 0; i < 16; i++) { float f = float(i) / 15.0 - 0.5; acc += tex(fromC(rot2(p, f * ang))); }
    return acc / 16.0;
}
vec3 zoomBlurC(vec2 uv, float s) {
    vec3 acc = vec3(0.0);
    for (int i = 0; i < 16; i++) { float f = float(i) / 15.0; acc += tex(mix(uv, vec2(0.5), f * s)); }
    return acc / 16.0;
}
vec3 unsharp(vec2 uv, float amt) { vec3 c = tex(uv); return c + (c - blur(uv, 2.0)) * amt; }
"""

def fb(id, name, code, ms=3000, group="Blur / DSLR"):
    fx(id, name, group, LB + code, ms)

def ft(id, name, code, ms=3000):
    fx(id, name, "Trending", LB + code, ms)

# ---------------- Blur / DSLR
fb("dslr_portrait", "DSLR Portrait", """
vec3 fx(vec2 uv) {
    vec2 p = toC(uv) * vec2(1.0, 0.75);
    float m = smoothstep(0.22, 0.42, length(p - vec2(0.0, 0.03)));
    return mix(tex(uv), lensBlur(uv, 22.0 * uK, 8.0), m);
}""")
fb("dslr_bokeh", "DSLR Bokeh", """
vec3 fx(vec2 uv) {
    vec2 p = toC(uv) * vec2(1.0, 0.7);
    float m = smoothstep(0.18, 0.4, length(p));
    vec3 b = lensBlur(uv, 34.0 * uK, 18.0);
    return mix(tex(uv), b * 1.05, m);
}""")
fb("lens_blur", "Lens Blur", """
vec3 fx(vec2 uv) { return lensBlur(uv, 26.0 * uK, 10.0); }""")
fb("bokeh_night", "Night Bokeh", """
vec3 fx(vec2 uv) {
    vec3 b = lensBlur(uv, 30.0 * uK, 26.0);
    return mix(tex(uv), b * vec3(1.05, 1.0, 1.08) * 1.1, clamp(uK * 1.2, 0.0, 1.0));
}""")
fb("bokeh_hex", "Hex Bokeh", """
vec3 fx(vec2 uv) {
    vec3 acc = vec3(0.0); float ws = 0.0;
    for (int k = 0; k < 6; k++) {
        float a = float(k) * PI / 3.0;
        for (int j = 1; j < 6; j++) {
            float r = float(j) / 5.0 * 26.0 * uK;
            vec3 s = tex(uv + vec2(cos(a), sin(a)) * r / uRes);
            float w = 1.0 + pow(luma(s), 5.0) * 14.0; acc += s * w; ws += w;
        }
    }
    return mix(tex(uv), acc / ws, clamp(uK * 1.3, 0.0, 1.0));
}""")
fb("anamorphic_bokeh", "Anamorphic Bokeh", """
vec3 fx(vec2 uv) {
    vec3 b = lensBlurOval(uv, 28.0 * uK, 14.0, vec2(0.55, 1.0));
    float l = 0.0;
    for (int i = 0; i < 12; i++) { float f = (float(i) / 11.0 - 0.5) * 0.5; l += pow(luma(tex(uv + vec2(f, 0.0))), 6.0); }
    return b + vec3(0.35, 0.55, 1.0) * l * 0.09 * uK;
}""")
fb("rack_focus", "Rack Focus", """
vec3 fx(vec2 uv) {
    float f = 0.5 + 0.5 * sin(uTime * 1.6);
    return lensBlur(uv, 22.0 * uK * f, 8.0);
}""")
fb("focus_in", "Focus In", """
vec3 fx(vec2 uv) { float f = 1.0 - smoothstep(0.0, 0.6, uProg); return lensBlur(uv, 30.0 * uK * f, 10.0); }""", 2000)
fb("focus_out", "Focus Out", """
vec3 fx(vec2 uv) { float f = smoothstep(0.4, 1.0, uProg); return lensBlur(uv, 30.0 * uK * f, 10.0); }""", 2000)
fb("focus_pull_lr", "Focus Pull Sweep", """
vec3 fx(vec2 uv) {
    float x = 0.5 + 0.45 * sin(uTime * 1.2);
    float m = smoothstep(0.08, 0.35, abs(uv.x - x));
    return mix(tex(uv), lensBlur(uv, 20.0 * uK, 8.0), m);
}""")
fb("tilt_shift_dslr", "Tilt Shift DSLR", """
vec3 fx(vec2 uv) {
    float m = smoothstep(0.08, 0.32, abs(uv.y - 0.45));
    vec3 c = mix(tex(uv), lensBlur(uv, 18.0 * uK, 6.0), m);
    float l = luma(c); c = mix(vec3(l), c, 1.0 + 0.35 * uK);
    return c;
}""")
fb("tilt_shift_v", "Tilt Shift Vertical", """
vec3 fx(vec2 uv) {
    float m = smoothstep(0.06, 0.3, abs(uv.x - 0.5));
    return mix(tex(uv), lensBlur(uv, 18.0 * uK, 6.0), m);
}""")
fb("iris_blur", "Iris Blur", """
vec3 fx(vec2 uv) {
    float m = smoothstep(0.16, 0.38, length(toC(uv)));
    return mix(tex(uv), lensBlur(uv, 20.0 * uK, 6.0), m);
}""")
fb("macro_focus", "Macro Focus", """
vec3 fx(vec2 uv) {
    float m = smoothstep(0.06, 0.24, length(toC(uv)));
    return mix(unsharp(uv, 0.6 * uK), lensBlur(uv, 32.0 * uK, 10.0), m);
}""")
fb("depth_top", "Depth Blur Top", """
vec3 fx(vec2 uv) { float m = smoothstep(0.45, 0.95, uv.y); return mix(tex(uv), lensBlur(uv, 22.0 * uK, 8.0), m); }""")
fb("depth_bottom", "Depth Blur Bottom", """
vec3 fx(vec2 uv) { float m = smoothstep(0.55, 0.05, uv.y); return mix(tex(uv), lensBlur(uv, 22.0 * uK, 8.0), m); }""")
fb("edge_blur", "Edge Blur", """
vec3 fx(vec2 uv) {
    float m = smoothstep(0.3, 0.75, length(toC(uv)) * 1.1);
    return mix(tex(uv), bigBlur(uv, 18.0 * uK), m);
}""")
fb("soft_blur", "Soft Blur", """
vec3 fx(vec2 uv) { return mix(tex(uv), bigBlur(uv, 10.0), clamp(uK, 0.0, 1.0)); }""")
fb("heavy_blur", "Heavy Blur", """
vec3 fx(vec2 uv) { return lensBlur(uv, 48.0 * uK, 2.0); }""")
fb("frosted_glass", "Frosted Glass", """
vec3 fx(vec2 uv) {
    vec2 j = (vec2(hash(uv * uRes), hash(uv * uRes + 7.0)) - 0.5) * 18.0 * uK / uRes;
    vec3 c = bigBlur(uv + j, 6.0 * uK);
    return mix(c, vec3(1.0), 0.08 * uK);
}""")
fb("rain_glass", "Rain On Glass", """
vec3 fx(vec2 uv) {
    vec2 p = uv * vec2(asp(), 1.0) * 9.0; p.y += uTime * 0.25;
    vec2 id = floor(p); vec2 f = fract(p) - 0.5;
    float r = hash(id);
    vec2 o = vec2(hash(id + 3.0) - 0.5, fract(r * 7.0 - uTime * 0.3) - 0.5) * 0.6;
    float d = length((f - o) * vec2(1.0, 0.8));
    float drop = smoothstep(0.16, 0.1, d) * step(0.45, r);
    vec2 refr = (f - o) * drop * 0.06;
    vec3 back = lensBlur(uv, 14.0 * uK, 8.0);
    vec3 sharp = tex(uv - refr);
    return mix(back, sharp * 1.08, drop * uK + (1.0 - uK) * 1.0);
}""", 4000)
fb("motion_blur_h", "Motion Blur Horizontal", """
vec3 fx(vec2 uv) { return dirBlur(uv, vec2(1.0, 0.0), 60.0 * uK); }""")
fb("motion_blur_v", "Motion Blur Vertical", """
vec3 fx(vec2 uv) { return dirBlur(uv, vec2(0.0, 1.0), 60.0 * uK); }""")
fb("motion_blur_diag", "Motion Blur Diagonal", """
vec3 fx(vec2 uv) { return dirBlur(uv, vec2(0.707, 0.707), 60.0 * uK); }""")
fb("spin_blur_fx", "Spin Blur", """
vec3 fx(vec2 uv) { return spinBlurC(uv, 0.25 * uK); }""")
fb("zoom_blur_beat", "Zoom Blur Beat", """
vec3 fx(vec2 uv) { float b = pow(abs(sin(uTime * PI)), 6.0); return zoomBlurC(uv, (0.03 + 0.12 * b) * uK); }""")
fb("chroma_blur", "Chroma Blur", """
vec3 fx(vec2 uv) {
    float r = 8.0 * uK;
    return vec3(blur(uv + vec2(r, 0.0) / uRes, r).r, blur(uv, r).g, blur(uv - vec2(r, 0.0) / uRes, r).b);
}""")
fb("shake_blur", "Shake Blur", """
vec3 fx(vec2 uv) {
    vec2 o = vec2(noise(vec2(uTime * 12.0, 2.0)) - 0.5, noise(vec2(5.0, uTime * 12.0)) - 0.5);
    return dirBlur(uv + o * 0.03 * uK, normalize(o + 1e-4), 40.0 * uK * length(o) * 2.0);
}""")
fb("ghost_trail", "Ghost Trail", """
vec3 fx(vec2 uv) {
    vec3 c = tex(uv) * 0.5;
    for (int i = 1; i < 5; i++) { float f = float(i); c += tex(uv + vec2(0.012 * f * uK * sin(uTime * 2.0), 0.0)) * (0.5 / 4.0); }
    return c;
}""")
fb("swirl_blur", "Swirl Blur", """
vec3 fx(vec2 uv) {
    vec2 p = toC(uv); float d = length(p);
    return spinBlurC(uv, 0.4 * uK * smoothstep(0.05, 0.6, d));
}""")
fb("blur_reveal", "Blur Reveal", """
vec3 fx(vec2 uv) {
    float r = mix(0.0, 1.0, smoothstep(0.0, 0.8, uProg));
    float m = smoothstep(r, r + 0.15, length(toC(uv)));
    return mix(tex(uv), lensBlur(uv, 26.0 * uK, 6.0), m);
}""", 2000)
fb("lens_breathing", "Lens Breathing", """
vec3 fx(vec2 uv) {
    float s = 0.5 + 0.5 * sin(uTime * 1.4);
    return mix(tex(zoomUv(uv, 1.0 + 0.04 * s * uK)), bigBlur(zoomUv(uv, 1.0 + 0.04 * s * uK), 6.0), s * 0.6 * uK);
}""")
fb("cinema_dof", "Cinema Depth", """
vec3 fx(vec2 uv) {
    vec2 p = toC(uv) * vec2(1.0, 0.7);
    float m = smoothstep(0.2, 0.42, length(p));
    vec3 c = mix(tex(uv), lensBlur(uv, 22.0 * uK, 10.0), m);
    float bar = step(abs(uv.y - 0.5), 0.5 - 0.11 * uK);
    return c * bar;
}""")

# ---------------- Diffusion / glow (Pro-Mist type filters)
fb("pro_mist", "Pro Mist", """
vec3 fx(vec2 uv) {
    vec3 c = tex(uv); vec3 b = bigBlur(uv, 22.0);
    vec3 h = max(b - 0.45, 0.0) * 1.8;
    return mix(c, screenB(c, h * 0.8 + b * 0.15), uK);
}""", group="Glow")
fb("black_mist", "Black Mist", """
vec3 fx(vec2 uv) {
    vec3 c = tex(uv); vec3 b = bigBlur(uv, 16.0);
    vec3 o = mix(c, b, 0.25) + max(b - 0.6, 0.0) * 0.6;
    o = mix(vec3(luma(o)), o, 0.92);
    return mix(c, o, uK);
}""", group="Glow")
fb("orton_glow", "Orton Glow", """
vec3 fx(vec2 uv) {
    vec3 c = tex(uv); vec3 b = bigBlur(uv, 14.0);
    vec3 o = screenB(c, b * b * 1.1);
    o = mix(vec3(luma(o)), o, 1.15);
    return mix(c, clamp(o, 0.0, 1.0), uK);
}""", group="Glow")
fb("dream_haze", "Dream Haze", """
vec3 fx(vec2 uv) {
    vec3 c = tex(uv); vec3 b = bigBlur(uv, 20.0);
    vec3 o = mix(c, b, 0.35) + vec3(0.06, 0.03, 0.08);
    return mix(c, o, uK);
}""", group="Dreamy")

# ---------------- Trending (CapCut-style edit looks)
ft("heavy_hd", "Heavy HD", """
vec3 fx(vec2 uv) {
    vec3 c = unsharp(uv, 1.4 * uK);
    c = (c - 0.5) * (1.0 + 0.18 * uK) + 0.5;
    c = mix(vec3(luma(c)), c, 1.0 + 0.2 * uK);
    return c;
}""")
ft("hd_4k_clarity", "4K Clarity", """
vec3 fx(vec2 uv) {
    vec3 c = tex(uv);
    vec3 d = c - blur(uv, 1.5); vec3 m = blur(uv, 1.5) - bigBlur(uv, 8.0);
    c += d * 1.2 * uK + m * 0.6 * uK;
    return mix(vec3(luma(c)), c, 1.0 + 0.12 * uK);
}""")
ft("slowmo_glow", "SlowMo Glow", """
vec3 fx(vec2 uv) {
    vec3 c = tex(uv); vec3 b = bigBlur(uv, 12.0);
    vec3 o = screenB(c, max(b - 0.5, 0.0) * 1.5);
    o = mix(o, dirBlur(uv, vec2(1.0, 0.0), 10.0), 0.25);
    return mix(c, o, uK);
}""")
ft("velocity_blur", "Velocity Blur", """
vec3 fx(vec2 uv) {
    float b = pow(abs(sin(uTime * PI * 0.8)), 8.0);
    vec2 z = zoomUv(uv, 1.0 + 0.1 * b * uK);
    return mix(tex(z), dirBlur(z, vec2(1.0, 0.0), 70.0 * b), clamp(b * uK * 1.4, 0.0, 1.0));
}""")
ft("beat_zoom_blur", "Beat Zoom Blur", """
vec3 fx(vec2 uv) {
    float b = pow(max(0.0, 1.0 - fract(uTime * 2.0) * 2.5), 2.0);
    vec2 z = zoomUv(uv, 1.0 + 0.12 * b * uK);
    return zoomBlurC(z, 0.1 * b * uK);
}""")
ft("rgb_beat_shake", "RGB Beat Shake", """
vec3 fx(vec2 uv) {
    float b = pow(max(0.0, 1.0 - fract(uTime * 2.0) * 3.0), 2.0);
    vec2 o = vec2(noise(vec2(uTime * 20.0, 1.0)) - 0.5, noise(vec2(2.0, uTime * 20.0)) - 0.5) * 0.04 * b * uK;
    return vec3(tex(uv + o).r, tex(uv).g, tex(uv - o).b);
}""")
ft("freeze_flash", "Freeze Flash", """
vec3 fx(vec2 uv) {
    float b = pow(max(0.0, 1.0 - fract(uTime * 0.8) * 4.0), 1.5);
    vec3 c = tex(zoomUv(uv, 1.0 + 0.05 * b * uK));
    c = mix(c, vec3(luma(c)), b * uK);
    return mix(c, vec3(1.0), b * 0.7 * uK);
}""")
ft("strobe_bw", "Strobe B&W", """
vec3 fx(vec2 uv) {
    vec3 c = tex(uv);
    float on = step(0.5, fract(uTime * 3.0));
    vec3 g = vec3(luma(c)); g = (g - 0.5) * 1.3 + 0.5;
    return mix(c, g, on * uK);
}""")
ft("handheld_cam", "Handheld Camera", """
vec3 fx(vec2 uv) {
    vec2 o = vec2(fbm(vec2(uTime * 0.7, 1.0)) - 0.5, fbm(vec2(3.0, uTime * 0.7)) - 0.5) * 0.03 * uK;
    float a = (fbm(vec2(uTime * 0.5, 9.0)) - 0.5) * 0.03 * uK;
    return tex(zoomUv(fromC(rot2(toC(uv), a)) + o, 1.05));
}""", 4000)
ft("earthquake_blur", "Earthquake Blur", """
vec3 fx(vec2 uv) {
    vec2 o = vec2(noise(vec2(uTime * 30.0, 1.0)) - 0.5, noise(vec2(4.0, uTime * 30.0)) - 0.5) * 0.06 * uK;
    return dirBlur(zoomUv(uv + o, 1.08), normalize(o + 1e-4), 18.0 * uK);
}""")
ft("zoom_lens_3x", "Zoom Lens", """
vec3 fx(vec2 uv) {
    float t = fract(uTime * 0.5);
    float z = 1.0 + 0.3 * uK * smoothstep(0.1, 0.4, t) * (1.0 - smoothstep(0.7, 0.95, t));
    float mv = smoothstep(0.1, 0.4, t) * (1.0 - smoothstep(0.1, 0.4, t)) * 4.0 + smoothstep(0.7, 0.95, t) * (1.0 - smoothstep(0.7, 0.95, t)) * 4.0;
    vec2 u = zoomUv(uv, z);
    return mix(tex(u), zoomBlurC(u, 0.08 * uK), mv);
}""", 4000)
ft("flash_zoom_out", "Flash Zoom Out", """
vec3 fx(vec2 uv) {
    float b = 1.0 - smoothstep(0.0, 0.5, uProg);
    vec2 u = zoomUv(uv, 1.0 + 0.25 * b * uK);
    return mix(zoomBlurC(u, 0.1 * b * uK), vec3(1.0), b * b * 0.8 * uK);
}""", 1500)
ft("glow_flicker", "Glow Flicker", """
vec3 fx(vec2 uv) {
    vec3 c = tex(uv); vec3 b = bigBlur(uv, 14.0);
    float f = 0.5 + 0.5 * step(0.4, noise(vec2(uTime * 14.0, 0.0)));
    return mix(c, screenB(c, b * 0.6), f * uK);
}""")
ft("vignette_pulse", "Vignette Pulse", """
vec3 fx(vec2 uv) {
    float b = 0.5 + 0.5 * sin(uTime * PI * 2.0);
    float v = smoothstep(0.85, 0.25 + 0.1 * b, length(toC(uv)));
    return tex(uv) * mix(1.0, v, uK);
}""")
ft("sad_vibe", "Sad Vibe", """
vec3 fx(vec2 uv) {
    vec3 c = tex(uv);
    vec3 g = mix(vec3(luma(c)), c, 0.35) * vec3(0.88, 0.95, 1.1);
    float m = smoothstep(0.3, 0.75, length(toC(uv)));
    g = mix(g, bigBlur(uv, 12.0) * vec3(0.85, 0.92, 1.05), m * 0.7);
    return mix(c, g * (1.0 - m * 0.35), uK);
}""")
ft("gangster_vibe", "Gangster Vibe", """
vec3 fx(vec2 uv) {
    vec3 c = tex(uv);
    vec3 o = (c - 0.5) * 1.35 + 0.47;
    float l = luma(o);
    o = mix(o, o * vec3(0.8, 1.0, 1.1), smoothstep(0.5, 0.0, l));
    o = mix(vec3(l), o, 0.75);
    o += (hash(uv * uRes + uTime) - 0.5) * 0.06;
    o *= smoothstep(0.95, 0.35, length(toC(uv)));
    return mix(c, clamp(o, 0.0, 1.0), uK);
}""")
ft("the_end", "The End", """
vec3 fx(vec2 uv) {
    vec3 c = tex(uv);
    float p = smoothstep(0.0, 1.0, uProg);
    vec3 g = mix(c, vec3(luma(c)), p);
    float r = mix(1.2, 0.0, p);
    return g * smoothstep(r, r - 0.25, length(toC(uv))) * mix(1.0, 0.0, 0.0) * uK + c * (1.0 - uK);
}""", 2500)
ft("live_photo", "Live Photo", """
vec3 fx(vec2 uv) {
    float p = smoothstep(0.0, 0.5, uProg);
    vec2 u = zoomUv(uv, 1.0 + 0.08 * (1.0 - p) * uK);
    vec3 c = mix(bigBlur(u, 10.0), tex(u), p);
    return mix(c, vec3(1.0), (1.0 - p) * 0.25 * uK);
}""", 2000)
ft("stop_motion", "Stop Motion", """
vec3 fx(vec2 uv) {
    float t = floor(uTime * 8.0);
    vec2 o = (vec2(hash1(t), hash1(t + 3.0)) - 0.5) * 0.012 * uK;
    float a = (hash1(t + 7.0) - 0.5) * 0.02 * uK;
    vec3 c = tex(zoomUv(fromC(rot2(toC(uv), a)) + o, 1.03));
    return c * (0.96 + 0.08 * hash1(t + 11.0) * uK);
}""")
ft("sun_flare_sweep", "Sun Flare Sweep", """
vec3 fx(vec2 uv) {
    vec3 c = tex(uv);
    vec2 s = vec2(fract(uTime * 0.3) * 1.6 - 0.3, 0.25);
    vec2 p = toC(uv) - toC(s);
    float g = 0.06 / (length(p) + 0.06);
    float streak = exp(-abs(p.y) * 60.0) * exp(-abs(p.x) * 2.0);
    vec3 f = vec3(1.0, 0.75, 0.45) * (g * g * 0.8 + streak * 0.7);
    return screenB(c, f * uK);
}""", 4000)
ft("film_flash", "Film Flash", """
vec3 fx(vec2 uv) {
    float b = pow(max(0.0, 1.0 - fract(uTime * 1.2) * 3.0), 2.0);
    vec3 burn = vec3(1.0, 0.55, 0.2) * smoothstep(1.2, 0.0, length(toC(uv) - vec2(0.3, -0.2)));
    return screenB(tex(uv), burn * b * 1.3 * uK);
}""")
ft("shine_sweep", "Shine Sweep", """
vec3 fx(vec2 uv) {
    float x = fract(uTime * 0.6) * 2.0 - 0.5;
    float d = abs((uv.x + uv.y * 0.5) - x * 1.5);
    float s = smoothstep(0.12, 0.0, d);
    return tex(uv) + vec3(1.0, 0.97, 0.9) * s * 0.45 * uK;
}""")
ft("edge_neon_beat", "Neon Edge Beat", """
vec3 fx(vec2 uv) {
    float b = pow(abs(sin(uTime * PI)), 4.0);
    float e = smoothstep(0.15, 0.6, edges(uv, 1.5));
    vec3 col = hue(uTime * 0.2 + uv.y * 0.3);
    return tex(uv) * (1.0 - 0.3 * b * uK) + col * e * b * uK;
}""")
ft("love_bokeh", "Love Bokeh", """
vec3 fx(vec2 uv) {
    vec3 c = tex(uv);
    vec2 p = toC(uv); vec3 acc = vec3(0.0);
    for (int i = 0; i < 14; i++) {
        float fi = float(i);
        vec2 pos = vec2((hash1(fi * 1.7) - 0.5) * asp(), fract(hash1(fi + 2.0) + uTime * 0.04 * (1.0 + hash1(fi))) - 0.5);
        float s = 0.05 + 0.05 * hash1(fi + 5.0);
        float h = sdHeart((p - pos) / s * vec2(1.0, -1.0) + vec2(0.0, 0.5));
        acc += vec3(1.0, 0.45, 0.7) * smoothstep(0.1, -0.1, h) * 0.35;
    }
    return screenB(c, acc * uK);
}""", 4000)
ft("gold_bokeh_rain", "Gold Bokeh Rain", """
vec3 fx(vec2 uv) {
    vec3 c = tex(uv);
    vec2 p = toC(uv); vec3 acc = vec3(0.0);
    for (int i = 0; i < 24; i++) {
        float fi = float(i);
        vec2 pos = vec2((hash1(fi * 2.3) - 0.5) * asp(), 0.5 - fract(hash1(fi + 9.0) + uTime * 0.06 * (0.6 + hash1(fi))));
        float r = 0.015 + 0.035 * hash1(fi + 1.0);
        acc += vec3(1.0, 0.8, 0.4) * smoothstep(r, r * 0.5, length(p - pos)) * (0.25 + 0.2 * hash1(fi + 4.0));
    }
    return screenB(c, acc * uK);
}""", 4000)
ft("pixel_shake", "Pixel Shake", """
vec3 fx(vec2 uv) {
    float b = pow(max(0.0, 1.0 - fract(uTime * 1.5) * 3.0), 2.0);
    float s = mix(1.0, 40.0, b * uK);
    vec2 q = floor(uv * uRes / s) * s / uRes;
    return tex(mix(uv, q, step(0.01, b * uK)));
}""")
ft("cinematic_teal", "Cinematic Teal Orange", """
vec3 fx(vec2 uv) {
    vec3 c = tex(uv); float l = luma(c);
    vec3 o = mix(vec3(0.0, 0.32, 0.38), vec3(1.0, 0.62, 0.32), smoothstep(0.1, 0.9, l));
    o = mix(c, overlayB(c, o), 0.6);
    o *= smoothstep(1.0, 0.35, length(toC(uv)) * 0.95);
    return mix(c, o, uK);
}""")
ft("glow_portrait", "Glow Portrait", """
vec3 fx(vec2 uv) {
    vec3 c = tex(uv); vec3 b = bigBlur(uv, 10.0);
    vec3 o = screenB(c, b * 0.35) * vec3(1.03, 1.0, 0.98);
    return mix(c, o, uK);
}""")

# ---------------- DSLR with a real person mask (Body tab: subject stays sharp)
LBB = LB
def bb(id, name, code):
    bx(id, name, "DSLR", LBB + code)
bb("body_dslr", "DSLR Background Blur", """
vec3 fx(vec2 uv) { float b = body(uv); return mix(lensBlur(uv, 24.0 * uK, 10.0), tex(uv), b); }""")
bb("body_dslr_bokeh", "DSLR Bokeh Lights", """
vec3 fx(vec2 uv) { float b = body(uv); return mix(lensBlur(uv, 34.0 * uK, 24.0) * 1.08, tex(uv), b); }""")
bb("body_dslr_bw", "DSLR B&W Background", """
vec3 fx(vec2 uv) { float b = body(uv); vec3 g = lensBlur(uv, 20.0 * uK, 6.0); return mix(vec3(luma(g)), tex(uv), b); }""")
bb("body_focus_pull", "Focus Pull Subject", """
vec3 fx(vec2 uv) { float b = body(uv); float f = 0.5 + 0.5 * sin(uTime * 1.4); return mix(lensBlur(uv, 28.0 * uK * f, 10.0), tex(uv), b); }""")
bb("body_spot_blur", "Spotlight Subject", """
vec3 fx(vec2 uv) { float b = body(uv); return mix(lensBlur(uv, 20.0 * uK, 6.0) * 0.45, tex(uv) * 1.05, b); }""")
bb("body_tilt_bokeh", "Creamy Portrait", """
vec3 fx(vec2 uv) { float b = body(uv); vec3 bg = lensBlurOval(uv, 30.0 * uK, 14.0, vec2(0.7, 1.0)); return mix(bg * vec3(1.04, 1.0, 0.96), tex(uv), b); }""")
