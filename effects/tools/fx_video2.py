from fx_video1 import fx, E

# ---------------- Light
fx("light_leak", "Light Leak", "Light", """
vec3 fx(vec2 uv) {
    vec3 c = tex(uv);
    vec2 p = uv + vec2(sin(uTime * 0.5) * 0.3, cos(uTime * 0.4) * 0.2);
    vec3 l = vec3(1.0, 0.45, 0.1) * smoothstep(0.9, 0.0, length(p - vec2(0.0, 1.0))) + vec3(1.0, 0.2, 0.4) * smoothstep(0.8, 0.0, length(p - vec2(1.1, 0.2))) * 0.7;
    return mix(c, screenB(c, l), uK);
}""")
fx("lens_flare", "Lens Flare", "Light", """
vec3 fx(vec2 uv) {
    vec3 c = tex(uv);
    vec2 p = toC(uv);
    vec2 s = vec2(0.6 * asp() * cos(uTime * 0.3), 0.35);
    float d = length(p - s);
    vec3 f = vec3(1.0, 0.9, 0.7) * (0.04 / (d + 0.02));
    f += vec3(1.0, 0.6, 0.3) * pow(max(0.0, 1.0 - abs((p - s).y) * 40.0), 3.0) * 0.4;
    for (int i = 1; i < 5; i++) { vec2 g = s * (1.0 - float(i) * 0.5); f += hue(float(i) * 0.2) * smoothstep(0.06, 0.04, length(p - g)) * 0.15; }
    return c + f * uK;
}""")
fx("god_rays", "Sun Rays", "Light", """
vec3 fx(vec2 uv) {
    vec3 c = tex(uv);
    vec2 s = vec2(0.75, 1.0);
    vec2 d = (uv - s) / 24.0;
    vec2 u = uv; float acc = 0.0; float w = 1.0;
    for (int i = 0; i < 24; i++) { u -= d; acc += smoothstep(0.6, 0.95, luma(tex(u))) * w; w *= 0.95; }
    float rays = acc / 12.0 * (0.8 + 0.2 * sin(atan(uv.x - s.x, uv.y - s.y) * 30.0 + uTime));
    return c + vec3(1.0, 0.9, 0.7) * rays * uK;
}""")
fx("glow_soft", "Soft Glow", "Light", """
vec3 fx(vec2 uv) { vec3 c = tex(uv); vec3 b = bigBlur(uv, 10.0); return mix(c, screenB(c, b * 0.6), uK); }""")
fx("rainbow_light", "Rainbow Light", "Light", """
vec3 fx(vec2 uv) {
    vec3 c = tex(uv);
    float band = smoothstep(0.2, 0.0, abs(uv.x + uv.y * 0.6 - fract(uTime * 0.3) * 2.2 + 0.3));
    return mix(c, screenB(c, hue(uv.x * 2.0 + uTime * 0.2) * band * 0.7), uK);
}""")
fx("flicker_light", "Flicker", "Light", """
vec3 fx(vec2 uv) { float f = 0.6 + 0.4 * step(0.25, noise(vec2(uTime * 12.0, 0.0))); return tex(uv) * mix(1.0, f, uK); }""")
fx("neon_glow", "Neon Glow", "Light", """
vec3 fx(vec2 uv) {
    vec3 c = tex(uv);
    vec3 b = bigBlur(uv, 12.0);
    vec3 n = pow(b, vec3(1.5)) * vec3(1.0, 0.3, 1.2) * 1.6;
    return mix(c, screenB(c * 0.8, n), uK);
}""")
fx("star_filter", "Star Filter", "Light", """
vec3 fx(vec2 uv) {
    vec3 c = tex(uv);
    vec3 acc = vec3(0.0);
    for (int i = 1; i < 9; i++) {
        float f = float(i) * 4.0 / uRes.x;
        acc += max(tex(uv + vec2(f, f)) - 0.75, 0.0) + max(tex(uv - vec2(f, f)) - 0.75, 0.0);
        acc += max(tex(uv + vec2(f, -f)) - 0.75, 0.0) + max(tex(uv - vec2(f, -f)) - 0.75, 0.0);
    }
    return c + acc * 0.6 * uK;
}""")
fx("golden_hour", "Golden Hour", "Light", """
vec3 fx(vec2 uv) {
    vec3 c = tex(uv);
    vec3 g = c * vec3(1.12, 1.0, 0.8) + vec3(0.06, 0.03, 0.0);
    g = screenB(g, vec3(1.0, 0.6, 0.2) * smoothstep(1.0, 0.0, length(uv - vec2(0.9, 1.0))) * 0.5);
    return mix(c, g, uK);
}""")
fx("bokeh_lights", "Bokeh", "Light", """
vec3 fx(vec2 uv) {
    vec3 c = tex(uv);
    vec2 p = toC(uv);
    vec3 acc = vec3(0.0);
    for (int i = 0; i < 20; i++) {
        float fi = float(i);
        vec2 pos = vec2((hash1(fi * 1.3) - 0.5) * asp(), fract(hash1(fi + 4.0) + uTime * 0.03 * (1.0 + hash1(fi))) - 0.5);
        float r = 0.02 + hash1(fi + 8.0) * 0.05;
        acc += vec3(1.0, 0.85, 0.6) * smoothstep(r, r * 0.6, length(p - pos)) * 0.3;
    }
    return c + acc * uK;
}""")

# ---------------- Lens / Blur
fx("fisheye", "Fisheye", "Lens", """
vec3 fx(vec2 uv) { vec2 p = uv * 2.0 - 1.0; float r = length(p); vec2 q = p * mix(1.0, 0.65 + 0.35 * r * r, uK); return tex(q * 0.5 + 0.5); }""")
fx("zoom_blur", "Zoom Blur", "Lens", """
vec3 fx(vec2 uv) { vec3 c = vec3(0.0); vec2 d = uv - 0.5; for (int i = 0; i < 12; i++) c += tex(uv - d * float(i) * 0.015 * uK); return c / 12.0; }""")
fx("motion_blur", "Motion Blur", "Lens", """
vec3 fx(vec2 uv) { vec3 c = vec3(0.0); for (int i = -6; i <= 6; i++) c += tex(uv + vec2(float(i) * 0.004 * uK, 0.0)); return c / 13.0; }""")
fx("tilt_shift", "Tilt Shift", "Lens", """
vec3 fx(vec2 uv) { float d = smoothstep(0.1, 0.4, abs(uv.y - 0.5)); vec3 c = bigBlur(uv, 12.0 * d * uK); return mix(vec3(luma(c)), c, 1.0 + 0.3 * uK); }""")
fx("radial_blur", "Spin Blur", "Lens", """
vec3 fx(vec2 uv) { vec2 p = toC(uv); vec3 c = vec3(0.0); for (int i = -5; i <= 5; i++) c += tex(fromC(rot2(p, float(i) * 0.006 * uK))); return c / 11.0; }""")
fx("lens_focus", "Focus Pull", "Lens", """
vec3 fx(vec2 uv) { float f = abs(sin(uTime * 1.2)); return bigBlur(uv, f * 16.0 * uK); }""")
fx("magnify", "Magnifier", "Lens", """
vec3 fx(vec2 uv) {
    vec2 p = toC(uv);
    vec2 cpos = vec2(sin(uTime * 0.8) * 0.3 * asp(), cos(uTime * 0.6) * 0.2);
    float r = 0.22;
    float d = length(p - cpos);
    if (d < r) { vec2 q = cpos + (p - cpos) * mix(1.0, 0.55, uK); return tex(fromC(q)) + smoothstep(r - 0.01, r, d) * 0.6; }
    return tex(uv);
}""")
fx("kaleidoscope", "Kaleidoscope", "Lens", """
vec3 fx(vec2 uv) {
    vec2 p = toC(uv);
    float a = atan(p.y, p.x) + uTime * 0.2; float r = length(p);
    float n = 6.0; float s = TAU / n;
    a = mod(a, s); a = abs(a - s * 0.5);
    vec2 q = vec2(cos(a), sin(a)) * r;
    return mix(tex(uv), tex(fromC(q)), uK);
}""")
fx("prism", "Prism", "Lens", """
vec3 fx(vec2 uv) {
    vec2 d = vec2(0.02, 0.0) * uK;
    vec3 a = tex(uv); vec3 b = tex(uv + d); vec3 c2 = tex(uv - d);
    return vec3(b.r, a.g, c2.b) * 0.7 + max(a - 0.6, 0.0) * hue(uv.x + uv.y) * 0.8 * uK + a * 0.3;
}""")
fx("bg_blur_edges", "Edge Blur", "Lens", """
vec3 fx(vec2 uv) { float d = smoothstep(0.2, 0.7, length(toC(uv))); return bigBlur(uv, d * 18.0 * uK); }""")

# ---------------- Distort
fx("wave_distort", "Wave", "Distort", """
vec3 fx(vec2 uv) { vec2 u = uv + vec2(sin(uv.y * 20.0 + uTime * 4.0), cos(uv.x * 20.0 + uTime * 3.0)) * 0.01 * uK; return tex(u); }""")
fx("swirl", "Swirl", "Distort", """
vec3 fx(vec2 uv) { vec2 p = toC(uv); float r = length(p); float a = (1.0 - smoothstep(0.0, 0.6, r)) * 3.0 * uK * sin(uTime * 0.8); return tex(fromC(rot2(p, a))); }""")
fx("ripple_water", "Ripple", "Distort", """
vec3 fx(vec2 uv) { vec2 p = toC(uv); float r = length(p); vec2 u = uv + normalize(p + 1e-4) * sin(r * 40.0 - uTime * 6.0) * 0.006 * uK; return tex(u); }""")
fx("heat_haze", "Heat Haze", "Distort", """
vec3 fx(vec2 uv) { vec2 u = uv + (vec2(fbm(uv * 8.0 + vec2(0.0, uTime)), fbm(uv * 8.0 - uTime)) - 0.5) * 0.02 * uK; return tex(u); }""")
fx("bulge", "Bulge", "Distort", """
vec3 fx(vec2 uv) { vec2 p = toC(uv); float r = length(p); float k = 1.0 - 0.5 * uK * smoothstep(0.6, 0.0, r) * (0.7 + 0.3 * sin(uTime * 3.0)); return tex(fromC(p * k)); }""")
fx("pinch", "Pinch", "Distort", """
vec3 fx(vec2 uv) { vec2 p = toC(uv); float r = length(p); float k = 1.0 + 0.6 * uK * smoothstep(0.6, 0.0, r); return tex(fromC(p * k)); }""")
fx("jelly", "Jelly", "Distort", """
vec3 fx(vec2 uv) { float s = sin(uTime * 8.0) * 0.04 * uK; vec2 u = (uv - 0.5) * vec2(1.0 + s, 1.0 - s) + 0.5; u.x += sin(uv.y * 6.0 + uTime * 8.0) * 0.01 * uK; return tex(u); }""")
fx("stretch_pulse", "Stretch", "Distort", """
vec3 fx(vec2 uv) { float s = abs(sin(uTime * 2.5)) * 0.2 * uK; return tex(vec2(uv.x, (uv.y - 0.5) / (1.0 + s) + 0.5)); }""")
fx("shatter", "Shatter", "Distort", """
vec3 fx(vec2 uv) {
    vec2 g = uv * vec2(6.0 * asp(), 6.0);
    vec2 id = floor(g + vec2(noise(g * 0.7) * 0.8, 0.0));
    vec2 off = (vec2(hash(id), hash(id + 3.0)) - 0.5) * 0.06 * uK * (0.5 + 0.5 * sin(uTime * 2.0));
    vec3 c = tex(uv + off);
    float crack = smoothstep(0.03, 0.0, abs(fract(g.x + noise(g * 0.7) * 0.8) - 0.0)) + smoothstep(0.03, 0.0, abs(fract(g.y)));
    return c + crack * 0.25 * uK;
}""")
fx("liquid", "Liquid", "Distort", """
vec3 fx(vec2 uv) { vec2 q = vec2(fbm(uv * 3.0 + uTime * 0.3), fbm(uv * 3.0 + 5.0 - uTime * 0.3)); return tex(uv + (q - 0.5) * 0.12 * uK); }""")
fx("tunnel", "Tunnel", "Distort", """
vec3 fx(vec2 uv) { vec2 p = toC(uv); float r = length(p); float a = atan(p.y, p.x); vec2 t = vec2(a / TAU + 0.5, fract(0.3 / (r + 0.05) + uTime * 0.3)); return mix(tex(uv), texMir(t), uK * smoothstep(0.5, 0.0, r) ); }""")

# ---------------- Dreamy
fx("dreamy_haze", "Dreamy", "Dreamy", """
vec3 fx(vec2 uv) { vec3 c = tex(uv); vec3 b = bigBlur(uv, 9.0); vec3 d = screenB(c, b * 0.5) * vec3(1.03, 0.98, 1.05); d = mix(d, vec3(1.0, 0.92, 0.95), 0.08); return mix(c, d, uK); }""")
fx("pastel", "Pastel", "Dreamy", """
vec3 fx(vec2 uv) { vec3 c = tex(uv); vec3 p = mix(c, vec3(1.0), 0.18) * vec3(1.02, 0.97, 1.04); p = mix(vec3(luma(p)), p, 0.8); return mix(c, p, uK); }""")
fx("fairy_dust", "Fairy Dust", "Dreamy", """
vec3 fx(vec2 uv) {
    vec3 c = tex(uv);
    vec2 p = uv * vec2(asp(), 1.0) * 30.0;
    p.y -= uTime * 1.5; p.x += sin(p.y * 0.2 + uTime) * 0.5;
    vec2 id = floor(p); vec2 f = fract(p) - 0.5;
    float r = hash(id);
    float s = step(0.92, r) * smoothstep(0.25, 0.0, length(f)) * (0.5 + 0.5 * sin(uTime * 6.0 + r * 30.0));
    return c + vec3(1.0, 0.9, 0.6) * s * 1.3 * uK;
}""")
fx("butterflies_glow", "Soft Bloom", "Dreamy", """
vec3 fx(vec2 uv) { vec3 c = tex(uv); vec3 b = bigBlur(uv, 16.0); vec3 g = c + max(b - 0.5, 0.0) * 1.5; return mix(c, g, uK); }""")
fx("cloud_dream", "Cloud Dream", "Dreamy", """
vec3 fx(vec2 uv) { vec3 c = tex(uv); float n = fbm(uv * 3.0 + vec2(uTime * 0.1, 0.0)); float edge = smoothstep(0.25, 0.75, length(toC(uv))); return mix(c, mix(c, vec3(1.0), smoothstep(0.4, 0.8, n) * edge), uK); }""")
fx("double_vision", "Double Vision", "Dreamy", """
vec3 fx(vec2 uv) { vec2 o = vec2(sin(uTime * 1.5), cos(uTime)) * 0.02 * uK; return (tex(uv) + tex(uv + o)) * 0.5 + tex(uv) * 0.05; }""")
fx("love_pink", "Pink Love", "Dreamy", """
vec3 fx(vec2 uv) { vec3 c = tex(uv); vec3 p = overlayB(c, vec3(1.0, 0.6, 0.75)); p = screenB(p, vec3(1.0, 0.4, 0.6) * smoothstep(0.3, 1.0, length(toC(uv))) * 0.5); return mix(c, p, uK); }""")
fx("aurora", "Aurora", "Dreamy", """
vec3 fx(vec2 uv) {
    vec3 c = tex(uv);
    float n = fbm(vec2(uv.x * 3.0 + uTime * 0.2, uTime * 0.1));
    float band = smoothstep(0.15, 0.0, abs(uv.y - 0.7 - (n - 0.5) * 0.4));
    vec3 a = mix(vec3(0.1, 1.0, 0.6), vec3(0.6, 0.2, 1.0), uv.x) * band;
    return mix(c, screenB(c, a), uK);
}""")

# ---------------- Cinematic
fx("teal_orange", "Teal & Orange", "Cinematic", """
vec3 fx(vec2 uv) { vec3 c = tex(uv); float l = luma(c); vec3 t = mix(vec3(0.0, 0.45, 0.55), vec3(1.0, 0.6, 0.3), smoothstep(0.2, 0.8, l)); vec3 g = overlayB(c, t); return mix(c, g, uK * 0.8); }""")
fx("film_look", "Film Look", "Cinematic", """
vec3 fx(vec2 uv) {
    vec3 c = tex(uv);
    vec3 f = (c - 0.5) * 1.12 + 0.5; f = f * vec3(1.02, 1.0, 0.95) + vec3(0.02, 0.01, 0.03);
    f = mix(vec3(luma(f)), f, 0.85);
    f += (hash(uv * uRes + uTime) - 0.5) * 0.04;
    float h = 0.1 * uK; float bar = step(uv.y, h) + step(1.0 - h, uv.y);
    return mix(c, f, uK) * (1.0 - bar);
}""")
fx("noir", "Noir", "Cinematic", """
vec3 fx(vec2 uv) { vec3 c = tex(uv); float l = luma(c); l = smoothstep(0.1, 0.9, l); l *= 1.0 - smoothstep(0.3, 1.0, length(toC(uv))) * 0.7; return mix(c, vec3(l), uK); }""")
fx("blockbuster", "Blockbuster", "Cinematic", """
vec3 fx(vec2 uv) { vec3 c = tex(uv); vec3 g = (c - 0.5) * 1.25 + 0.5; g = mix(vec3(luma(g)), g, 1.2) * vec3(1.05, 1.0, 0.92); g *= 1.0 - smoothstep(0.4, 1.1, length(toC(uv))) * 0.5; return mix(c, g, uK); }""")
fx("cold_blue", "Cold Blue", "Cinematic", """
vec3 fx(vec2 uv) { vec3 c = tex(uv); vec3 g = c * vec3(0.85, 0.98, 1.15) + vec3(0.0, 0.02, 0.05); return mix(c, g, uK); }""")
fx("horror_red", "Horror", "Cinematic", """
vec3 fx(vec2 uv) {
    vec3 c = tex(uv + vec2((noise(vec2(uTime * 30.0, 0.0)) - 0.5) * 0.004 * uK, 0.0));
    float l = luma(c);
    vec3 h = vec3(l * 1.3, l * 0.35, l * 0.35);
    h *= 1.0 - smoothstep(0.2, 0.9, length(toC(uv))) * 0.8;
    h *= 0.8 + 0.2 * step(0.2, noise(vec2(uTime * 10.0, 3.0)));
    return mix(c, h, uK);
}""")
fx("dramatic_zoom", "Dramatic Zoom", "Cinematic", """
vec3 fx(vec2 uv) { float z = 1.0 + 0.25 * uK * smoothstep(0.0, 1.0, uProg); vec3 c = tex(zoomUv(uv, z)); return c * (1.0 - smoothstep(0.4, 1.0, length(toC(uv))) * 0.5 * uK); }""")
fx("letterbox_open", "Letterbox Open", "Cinematic", """
vec3 fx(vec2 uv) { float h = 0.5 * (1.0 - smoothstep(0.0, 0.5, uProg)) * uK; float bar = step(uv.y, h) + step(1.0 - h, uv.y); return tex(uv) * (1.0 - min(bar, 1.0)); }""")
fx("bleach", "Bleach Bypass", "Cinematic", """
vec3 fx(vec2 uv) { vec3 c = tex(uv); float l = luma(c); vec3 b = mix(c, vec3(l), 0.5); b = overlayB(b, vec3(l)); return mix(c, b, uK); }""")
