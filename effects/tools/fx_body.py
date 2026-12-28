B = []
def bx(id, name, group, code, ms=4000): B.append(dict(id=id, name=name, group=group, code=code, ms=ms))

# ---------------- Outline / Stroke
bx("body_outline_white", "White Outline", "Outline", """
vec3 fx(vec2 uv) { float e = bodyEdge(uv, 6.0 + 6.0 * uK); return mix(tex(uv), vec3(1.0), e); }""")
bx("body_outline_neon", "Neon Outline", "Outline", """
vec3 fx(vec2 uv) {
    float e = bodyEdge(uv, 5.0); float g = bodyEdge(uv, 18.0) * 0.6;
    vec3 n = hue(uv.y * 0.6 + uTime * 0.4);
    return tex(uv) * (1.0 - e * 0.5) + n * (e * 1.5 + g) * uK;
}""")
bx("body_outline_rainbow", "Rainbow Stroke", "Outline", """
vec3 fx(vec2 uv) { float e = bodyEdge(uv, 9.0); vec3 n = hue(atan(uv.y - 0.5, uv.x - 0.5) / TAU + uTime * 0.5); return mix(tex(uv), n, e * uK); }""")
bx("body_outline_double", "Double Stroke", "Outline", """
vec3 fx(vec2 uv) { float a = bodyEdge(uv, 6.0); float b = clamp(bodyDil(uv, 14.0) - bodyDil(uv, 9.0), 0.0, 1.0); vec3 c = mix(tex(uv), vec3(1.0), a * uK); return mix(c, vec3(1.0, 0.3, 0.6), b * uK); }""")
bx("body_outline_pulse", "Pulse Stroke", "Outline", """
vec3 fx(vec2 uv) { float w = 4.0 + 10.0 * abs(sin(uTime * 3.0)); float e = bodyEdge(uv, w); return mix(tex(uv), vec3(1.0, 0.9, 0.2), e * uK); }""")
bx("body_outline_dashed", "Dashed Line", "Outline", """
vec3 fx(vec2 uv) { float e = bodyEdge(uv, 6.0); float dash = step(0.5, fract((uv.x + uv.y) * 30.0 - uTime * 2.0)); return mix(tex(uv), vec3(1.0), e * dash * uK); }""")
bx("body_sticker", "Sticker Cutout", "Outline", """
vec3 fx(vec2 uv) {
    float b = body(uv); float d = bodyDil(uv, 14.0);
    float sh = bodyDil(uv + vec2(-0.012, 0.012), 14.0);
    vec3 bg = tex(uv) * (1.0 - sh * 0.4 * uK);
    vec3 c = mix(bg, vec3(1.0), clamp(d - b, 0.0, 1.0) * uK);
    return mix(c, tex(uv), b);
}""")

# ---------------- Glow / Aura
bx("body_glow", "Body Glow", "Glow", """
vec3 fx(vec2 uv) { float g = bodyEdge(uv, 26.0); vec3 c = tex(uv); return c + vec3(1.0, 0.85, 0.5) * g * g * 1.2 * uK; }""")
bx("body_aura_fire", "Fire Aura", "Glow", """
vec3 fx(vec2 uv) {
    vec2 u = uv + vec2(0.0, -(fbm(vec2(uv.x * 10.0, uv.y * 6.0 - uTime * 3.0)) - 0.3) * 0.05);
    float g = clamp(bodyDil(u, 26.0) - body(uv), 0.0, 1.0);
    float n = fbm(vec2(uv.x * 12.0, uv.y * 8.0 - uTime * 4.0));
    vec3 fire = mix(vec3(1.0, 0.15, 0.0), vec3(1.0, 0.85, 0.2), n) * g * (0.6 + n);
    return screenB(tex(uv), fire * uK);
}""")
bx("body_aura_blue", "Power Aura", "Glow", """
vec3 fx(vec2 uv) {
    float n = fbm(vec2(uv.x * 14.0, uv.y * 7.0 - uTime * 3.0));
    float g = clamp(bodyDil(uv + vec2(0.0, -n * 0.03), 30.0) - body(uv), 0.0, 1.0);
    vec3 a = mix(vec3(0.1, 0.5, 1.0), vec3(0.7, 0.95, 1.0), n) * g * (0.5 + n);
    return screenB(tex(uv), a * 1.3 * uK);
}""")
bx("body_aura_gold", "Golden Aura", "Glow", """
vec3 fx(vec2 uv) { float g = clamp(bodyDil(uv, 22.0 + 6.0 * sin(uTime * 3.0)) - body(uv), 0.0, 1.0); return screenB(tex(uv), vec3(1.0, 0.8, 0.3) * g * uK); }""")
bx("body_lightning", "Electric Body", "Glow", """
vec3 fx(vec2 uv) {
    float e = bodyEdge(uv + (vec2(noise(uv * 40.0 + uTime * 10.0), noise(uv * 40.0 - uTime * 10.0)) - 0.5) * 0.02, 5.0);
    float flick = step(0.3, noise(vec2(uTime * 15.0, 1.0)));
    return tex(uv) + vec3(0.6, 0.8, 1.0) * e * 2.0 * flick * uK;
}""")
bx("body_hearts", "Heart Aura", "Glow", """
vec3 fx(vec2 uv) {
    vec3 c = tex(uv);
    float zone = clamp(bodyDil(uv, 40.0) - body(uv), 0.0, 1.0);
    vec2 p = uv * vec2(asp(), 1.0) * 14.0; p.y -= uTime * 1.2;
    vec2 id = floor(p); vec2 f = fract(p) - 0.5;
    float m = step(0.65, hash(id)) * smoothstep(0.05, -0.05, sdHeart(f * 3.2 + vec2(0.0, 0.5)));
    return mix(c, vec3(1.0, 0.3, 0.5), m * zone * uK);
}""")
bx("body_sparkle", "Sparkle Body", "Glow", """
vec3 fx(vec2 uv) {
    vec3 c = tex(uv);
    float zone = bodyDil(uv, 20.0);
    vec2 p = uv * vec2(asp(), 1.0) * 25.0;
    vec2 id = floor(p); vec2 f = fract(p) - 0.5;
    float tw = 0.5 + 0.5 * sin(uTime * 6.0 + hash(id) * 30.0);
    float s = step(0.85, hash(id)) * sparkle(f, 0.25 * tw);
    return c + vec3(1.0, 0.95, 0.8) * s * zone * 1.5 * uK;
}""")

# ---------------- Clone / Shadow
bx("body_shadow_clone", "Shadow Clone", "Clone", """
vec3 fx(vec2 uv) {
    vec3 c = tex(uv);
    float b = body(uv);
    vec3 o = c;
    for (int i = 1; i < 4; i++) {
        vec2 off = vec2(float(i) * 0.06 * sin(uTime * 2.0), 0.0) * uK;
        float m = body(uv - off) * (1.0 - b);
        o = mix(o, tex(uv - off) * vec3(0.6, 0.7, 1.0), m * (0.6 - float(i) * 0.15));
    }
    return o;
}""")
bx("body_afterimage", "Afterimage", "Clone", """
vec3 fx(vec2 uv) {
    vec3 c = tex(uv); float b = body(uv); vec3 o = c;
    for (int i = 1; i < 5; i++) {
        vec2 off = vec2(-float(i) * 0.03, 0.0) * uK;
        float m = body(uv - off) * (1.0 - b);
        o = mix(o, hue(float(i) * 0.2 + uTime * 0.3) * luma(tex(uv - off)) * 1.4, m * 0.5);
    }
    return o;
}""")
bx("body_drop_shadow", "Drop Shadow", "Clone", """
vec3 fx(vec2 uv) { float s = body(uv + vec2(-0.03, 0.03) * uK) * (1.0 - body(uv)); return tex(uv) * (1.0 - s * 0.6); }""")
bx("body_trio", "Triple Me", "Clone", """
vec3 fx(vec2 uv) {
    vec3 c = tex(uv); float b = body(uv);
    float l = body(uv + vec2(0.3, 0.0)) * (1.0 - b); float r = body(uv - vec2(0.3, 0.0)) * (1.0 - b);
    c = mix(c, tex(uv + vec2(0.3, 0.0)), l * uK);
    return mix(c, tex(uv - vec2(0.3, 0.0)), r * (1.0 - l) * uK);
}""")

# ---------------- Background
bx("body_bg_blur", "Background Blur", "Background", """
vec3 fx(vec2 uv) { float b = body(uv); return mix(bigBlur(uv, 18.0 * uK), tex(uv), b); }""")
bx("body_bg_bw", "B&W Background", "Background", """
vec3 fx(vec2 uv) { vec3 c = tex(uv); float b = body(uv); return mix(mix(c, vec3(luma(c)), uK), c * 1.05, b); }""")
bx("body_bg_color", "Color Pop BG", "Background", """
vec3 fx(vec2 uv) { vec3 c = tex(uv); float b = body(uv); vec3 bg = hue(floor(uTime * 2.0) * 0.17) * 0.9; return mix(mix(c, bg, uK), c, b); }""")
bx("body_bg_dark", "Spotlight Me", "Background", """
vec3 fx(vec2 uv) { vec3 c = tex(uv); float b = bodyDil(uv, 8.0); return mix(c * (1.0 - 0.8 * uK), c * 1.08, b); }""")
bx("body_bg_glitch", "Glitch BG", "Background", """
vec3 fx(vec2 uv) {
    float t = floor(uTime * 12.0); float line = floor(uv.y * 30.0);
    vec2 u = uv; if (hash(vec2(line, t)) > 0.7) u.x += (hash(vec2(t, line)) - 0.5) * 0.15 * uK;
    vec3 g = vec3(tex(u + vec2(0.01, 0.0)).r, tex(u).g, tex(u - vec2(0.01, 0.0)).b);
    return mix(g, tex(uv), body(uv));
}""")
bx("body_bg_neon_grid", "Neon Grid BG", "Background", """
vec3 fx(vec2 uv) {
    vec3 c = tex(uv); float b = body(uv);
    vec2 g = uv * vec2(asp(), 1.0); g.y += uTime * 0.2;
    vec3 bg = vec3(0.05, 0.0, 0.12) + vec3(1.0, 0.2, 0.9) * grid(g, 10.0, 0.04);
    return mix(mix(c, bg, uK), c, b);
}""")
bx("body_bg_comic", "Comic BG", "Background", """
vec3 fx(vec2 uv) {
    vec3 c = tex(uv); float b = body(uv);
    vec2 p = toC(uv); float a = atan(p.y, p.x);
    vec3 bg = mix(vec3(1.0, 0.85, 0.1), vec3(1.0, 0.4, 0.1), step(0.5, fract(a * 6.0 / PI + uTime * 0.3)));
    return mix(mix(c, bg, uK), c, b);
}""")

# ---------------- Body style
bx("body_xray", "X-Ray", "Style", """
vec3 fx(vec2 uv) { vec3 c = tex(uv); float b = body(uv); vec3 x = vec3(1.0 - luma(c)) * vec3(0.6, 0.9, 1.0); return mix(c, mix(c * 0.3, x, b), uK); }""")
bx("body_thermal", "Thermal", "Style", """
vec3 fx(vec2 uv) { vec3 c = tex(uv); float b = body(uv); float l = luma(c) * 0.5 + b * 0.5; vec3 h = mix(mix(vec3(0.0, 0.0, 0.5), vec3(1.0, 0.0, 0.0), smoothstep(0.2, 0.6, l)), vec3(1.0, 1.0, 0.2), smoothstep(0.6, 1.0, l)); return mix(c, h, uK); }""")
bx("body_ghost", "Ghost", "Style", """
vec3 fx(vec2 uv) { vec3 c = tex(uv); float b = body(uv); vec3 g = mix(c, vec3(0.8, 0.95, 1.0) * luma(c) * 1.3, 0.6); return mix(c, mix(c, g, b * (0.6 + 0.4 * sin(uTime * 4.0))), uK); }""")
bx("body_hologram", "Hologram Me", "Style", """
vec3 fx(vec2 uv) { vec3 c = tex(uv); float b = body(uv); vec3 h = vec3(0.2, 0.9, 1.0) * luma(c) * (0.8 + 0.2 * sin(uv.y * uRes.y * 0.8 + uTime * 20.0)); return mix(c, mix(c, h, b), uK); }""")
bx("body_gold", "Golden Statue", "Style", """
vec3 fx(vec2 uv) { vec3 c = tex(uv); float b = body(uv); float l = luma(c); vec3 g = mix(vec3(0.4, 0.25, 0.05), vec3(1.0, 0.9, 0.5), l) + pow(l, 6.0); return mix(c, mix(c, g, b), uK); }""")
bx("body_shake_me", "Shake Me", "Style", """
vec3 fx(vec2 uv) { vec2 o = (vec2(noise(vec2(uTime * 25.0, 0.0)), noise(vec2(0.0, uTime * 25.0))) - 0.5) * 0.03 * uK; float b = body(uv - o); return mix(tex(uv), tex(uv - o), b); }""")
bx("body_cartoon", "Toon Me", "Style", """
vec3 fx(vec2 uv) { vec3 c = tex(uv); vec3 q = floor(c * 4.0 + 0.5) / 4.0; float e = smoothstep(0.3, 0.6, edges(uv, 1.5)); float b = bodyDil(uv, 3.0); return mix(c, mix(c, q * (1.0 - e), b), uK); }""")

# ================= more body effects (Phase 2b) =================
# ---------------- Outline
bx("body_outline_comic", "Comic Ink Outline", "Outline", """
vec3 fx(vec2 uv) { float e = bodyEdge(uv, 4.0 + 5.0 * uK); vec3 c = tex(uv); float b = body(uv); vec3 toon = floor(c * 4.0 + 0.5) / 4.0; return mix(mix(c, toon, b * uK), vec3(0.02), e); }""")
bx("body_outline_fire", "Fire Outline", "Outline", """
vec3 fx(vec2 uv) {
    float n = fbm(vec2(uv.x * 18.0, uv.y * 10.0 - uTime * 5.0));
    float e = bodyEdge(uv + vec2(0.0, -n * 0.012), 7.0 + 5.0 * n);
    vec3 f = mix(vec3(1.0, 0.2, 0.0), vec3(1.0, 0.9, 0.3), n);
    return mix(tex(uv), f, clamp(e * 1.4, 0.0, 1.0) * uK);
}""")
bx("body_outline_ice", "Ice Outline", "Outline", """
vec3 fx(vec2 uv) { float e = bodyEdge(uv, 6.0); float g = bodyEdge(uv, 20.0) * 0.5; float sp = step(0.92, hash(floor(uv * 90.0) + floor(uTime * 6.0))); return screenB(tex(uv), vec3(0.55, 0.85, 1.0) * (e + g + sp * e * 2.0) * uK); }""")
bx("body_outline_glitch", "Glitch Outline", "Outline", """
vec3 fx(vec2 uv) {
    float j = (step(0.8, hash(vec2(floor(uv.y * 30.0), floor(uTime * 12.0)))) - 0.5) * 0.02;
    float r = bodyEdge(uv + vec2(j + 0.006, 0.0), 5.0); float b = bodyEdge(uv - vec2(j + 0.006, 0.0), 5.0);
    return tex(uv) + vec3(r, 0.0, b) * 1.3 * uK;
}""")
bx("body_outline_gold", "Golden Outline", "Outline", """
vec3 fx(vec2 uv) { float e = bodyEdge(uv, 7.0); float sh = 0.6 + 0.4 * sin(uv.y * 40.0 + uTime * 4.0); return mix(tex(uv), vec3(1.0, 0.78, 0.3) * sh, e * uK); }""")

# ---------------- Glow / light on the body
bx("body_rim_light", "Rim Light", "Glow", """
vec3 fx(vec2 uv) { float e = clamp(bodyDil(uv, 3.0) - bodyDil(uv + vec2(0.012, -0.006), 3.0), 0.0, 1.0); float inner = body(uv) * (1.0 - body(uv + vec2(0.02, -0.01))); return tex(uv) + vec3(1.0, 0.9, 0.75) * (inner * 0.8 + e * 0.4) * uK; }""")
bx("body_neon_silhouette", "Neon Silhouette", "Glow", """
vec3 fx(vec2 uv) { float b = body(uv); float e = bodyEdge(uv, 6.0); float g = bodyEdge(uv, 24.0); vec3 n = hue(uTime * 0.2 + uv.y * 0.3); vec3 bg = tex(uv) * mix(1.0, 0.35, uK); return mix(bg, vec3(0.02), b * uK) + n * (e * 1.6 + g * 0.6) * uK; }""")
bx("body_stars_around", "Stars Around", "Glow", """
vec3 fx(vec2 uv) {
    vec3 c = tex(uv); float zone = clamp(bodyDil(uv, 50.0) - body(uv), 0.0, 1.0);
    vec2 p = uv * vec2(asp(), 1.0) * 10.0; p = rot2(p - 5.0, uTime * 0.3) + 5.0;
    vec2 id = floor(p); vec2 f = fract(p) - 0.5;
    float tw = 0.5 + 0.5 * sin(uTime * 5.0 + hash(id) * 20.0);
    float s = step(0.6, hash(id)) * smoothstep(0.03, -0.03, sdStar(f * 2.6, 0.5)) * tw;
    return c + vec3(1.0, 0.9, 0.5) * s * zone * uK;
}""")
bx("body_energy_charge", "Energy Charge", "Glow", """
vec3 fx(vec2 uv) {
    float n = noise(uv * 30.0 + vec2(0.0, -uTime * 8.0));
    float zone = clamp(bodyDil(uv, 30.0) - body(uv), 0.0, 1.0);
    float bolt = smoothstep(0.08, 0.0, abs(n - 0.5)) * step(0.4, noise(vec2(uTime * 9.0, 2.0)));
    return tex(uv) + vec3(0.5, 0.7, 1.0) * (bolt * zone * 2.0 + bodyEdge(uv, 6.0)) * uK;
}""")

# ---------------- Clone
bx("body_mirror_clone", "Mirror Clone", "Clone", """
vec3 fx(vec2 uv) { vec2 m = vec2(1.0 - uv.x, uv.y); float b = body(uv); float bm = body(m) * (1.0 - b); return mix(tex(uv), tex(m), bm * uK); }""")
bx("body_rainbow_trail", "Rainbow Trail", "Clone", """
vec3 fx(vec2 uv) {
    vec3 o = tex(uv); float b = body(uv);
    for (int i = 6; i >= 1; i--) {
        vec2 off = vec2(float(i) * 0.025 * uK, float(i) * 0.004 * sin(uTime * 3.0));
        float m = body(uv - off) * (1.0 - b);
        o = mix(o, hue(float(i) / 6.0 + uTime * 0.2), m * 0.55);
    }
    return o;
}""")
bx("body_freeze_ghost", "Freeze Ghost", "Clone", """
vec3 fx(vec2 uv) { vec2 off = vec2(0.05 * sin(uTime * 1.5), 0.0) * uK; float m = body(uv + off) * (1.0 - body(uv)); return mix(tex(uv), vec3(0.75, 0.9, 1.0) * luma(tex(uv + off)) + 0.15, m * 0.6); }""")

# ---------------- Background (person stays clean)
bx("body_bg_bokeh", "Bokeh Background", "Background", """
vec3 fx(vec2 uv) {
    float b = body(uv); vec3 bg = bigBlur(uv, 16.0 * uK + 4.0);
    vec2 p = uv * vec2(asp(), 1.0) * 7.0; p.y += uTime * 0.05; vec2 id = floor(p); vec2 f = fract(p) - 0.5;
    float d = smoothstep(0.3, 0.25, length(f + (vec2(hash(id), hash(id + 3.0)) - 0.5) * 0.4)) * step(0.75, hash(id + 7.0));
    bg += hue(hash(id) * 0.2 + 0.05) * d * 0.35 * uK;
    return mix(bg, tex(uv), b);
}""")
bx("body_bg_zoom_blur", "Zoom Blur Background", "Background", """
vec3 fx(vec2 uv) {
    float b = body(uv); vec2 d = (uv - 0.5); vec3 s = vec3(0.0);
    for (int i = 0; i < 12; i++) s += tex(uv - d * float(i) * 0.012 * uK);
    return mix(s / 12.0, tex(uv), b);
}""")
bx("body_bg_motion", "Motion Blur Background", "Background", """
vec3 fx(vec2 uv) { float b = body(uv); vec3 s = vec3(0.0); for (int i = -6; i <= 6; i++) s += tex(uv + vec2(float(i) * 0.006 * uK, 0.0)); return mix(s / 13.0, tex(uv), b); }""")
bx("body_bg_warm_cine", "Cinematic BG", "Background", """
vec3 fx(vec2 uv) { float b = body(uv); vec3 c = tex(uv); vec3 g = mix(c, vec3(luma(c)) * vec3(0.55, 0.75, 0.85), 0.6 * uK) * (1.0 - 0.35 * uK * length(uv - 0.5)); return mix(g, c * (1.0 + 0.08 * uK) + vec3(0.03, 0.015, 0.0) * uK, b); }""")
bx("body_bg_pixel", "Pixel Background", "Background", """
vec3 fx(vec2 uv) { float b = body(uv); float n = mix(160.0, 30.0, uK); vec2 q = (floor(uv * vec2(n * asp(), n)) + 0.5) / vec2(n * asp(), n); return mix(tex(q), tex(uv), b); }""")
bx("body_bg_sketch", "Sketch Background", "Background", """
vec3 fx(vec2 uv) { float b = body(uv); float pl = clamp(luma(tex(uv)) / max(luma(blur(uv, 5.0)), 0.03), 0.0, 1.0); pl = pow(pl, 4.0); vec3 sk = vec3(pl) * vec3(0.98, 0.96, 0.9); return mix(mix(tex(uv), sk, uK), tex(uv), b); }""")
bx("body_bg_rain", "Rain Background", "Background", """
vec3 fx(vec2 uv) {
    float b = body(uv); vec3 bg = tex(uv) * vec3(0.75, 0.82, 0.95);
    vec2 p = vec2(uv.x * 80.0, uv.y * 6.0 + uTime * 6.0 + hash(vec2(floor(uv.x * 80.0), 1.0)) * 10.0);
    float drop = step(0.75, hash(vec2(floor(p.x), 2.0))) * smoothstep(0.0, 0.2, fract(p.y)) * (1.0 - smoothstep(0.2, 0.5, fract(p.y)));
    bg += vec3(0.7, 0.8, 0.95) * drop * 0.9;
    return mix(mix(tex(uv), bg, uK), tex(uv), b);
}""")

# ---------------- Style on the body
bx("body_silhouette", "Black Silhouette", "Style", """
vec3 fx(vec2 uv) { float b = body(uv); return mix(tex(uv), vec3(0.01), b * uK); }""")
bx("body_pop_art", "Pop Art Me", "Style", """
vec3 fx(vec2 uv) { float b = body(uv); vec3 c = tex(uv); float l = luma(c); vec3 pa = l > 0.6 ? vec3(1.0, 0.9, 0.2) : (l > 0.35 ? vec3(1.0, 0.25, 0.5) : vec3(0.1, 0.2, 0.6)); vec2 g = fract(uv * vec2(asp(), 1.0) * 90.0) - 0.5; pa *= 0.8 + 0.2 * step(length(g), 0.3); return mix(c, pa, b * uK); }""")
bx("body_sketch_me", "Sketch Me", "Style", """
vec3 fx(vec2 uv) { float b = body(uv); float pl = clamp(luma(tex(uv)) / max(luma(blur(uv, 5.0)), 0.03), 0.0, 1.0); pl = pow(pl, 4.0); vec3 sk = vec3(pl); return mix(tex(uv), sk, b * uK); }""")
bx("body_invisible", "Invisible Me", "Style", """
vec3 fx(vec2 uv) { float b = body(uv); vec2 w = vec2(sin(uv.y * 40.0 + uTime * 3.0), cos(uv.x * 40.0 + uTime * 2.0)) * 0.008; float e = bodyEdge(uv, 3.0); return mix(tex(uv), tex(uv + w * 1.5) * 1.05 + e * 0.25, b * uK); }""")
bx("body_chrome", "Chrome Me", "Style", """
vec3 fx(vec2 uv) { float b = body(uv); float l = luma(tex(uv)); float s = 0.5 + 0.5 * sin(l * 12.0 + uv.y * 6.0 + uTime); vec3 ch = mix(vec3(0.15, 0.17, 0.2), vec3(0.95, 0.97, 1.0), s); return mix(tex(uv), ch, b * uK); }""")
bx("body_color_shift", "Color Shift Me", "Style", """
vec3 fx(vec2 uv) { float b = body(uv); vec3 h = rgb2hsv(tex(uv)); h.x = fract(h.x + uTime * 0.15); return mix(tex(uv), hsv2rgb(h), b * uK); }""")

# ---------------- Wedding (शादी)
bx("body_petals", "Rose Petals Around", "Wedding", """
vec3 fx(vec2 uv) {
    vec3 c = tex(uv); float zone = 1.0 - body(uv);
    vec2 p = uv * vec2(asp(), 1.0) * 8.0; p.y += uTime * 0.7; p.x += sin(p.y * 1.3 + uTime) * 0.3;
    vec2 id = floor(p); vec2 f = rot2(fract(p) - 0.5, hash(id) * 6.0 + uTime);
    float m = step(0.6, hash(id)) * smoothstep(0.02, -0.02, length(f * vec2(1.0, 1.8)) - 0.16);
    return mix(c, vec3(0.9, 0.15, 0.3) * (0.8 + 0.3 * f.y), m * zone * uK);
}""", ms=5000)
bx("body_bridal_glow", "Bridal Glow", "Wedding", """
vec3 fx(vec2 uv) { float b = body(uv); vec3 c = tex(uv); vec3 soft = mix(c, blur(uv, 3.0), 0.5) * 1.08 + vec3(0.04, 0.02, 0.0); float g = bodyEdge(uv, 16.0); return mix(c, soft, b * uK) + vec3(1.0, 0.85, 0.6) * g * g * 0.3 * uK; }""", ms=5000)
bx("body_gold_dust", "Gold Dust Couple", "Wedding", """
vec3 fx(vec2 uv) {
    vec3 c = tex(uv); float zone = clamp(bodyDil(uv, 40.0) - body(uv) * 0.7, 0.0, 1.0);
    vec2 p = uv * vec2(asp(), 1.0) * 30.0; p.y -= uTime * 1.5;
    vec2 id = floor(p); vec2 f = fract(p) - 0.5;
    float tw = 0.5 + 0.5 * sin(uTime * 7.0 + hash(id) * 40.0);
    float s = step(0.88, hash(id)) * sparkle(f, 0.22 * tw);
    return c + vec3(1.0, 0.8, 0.35) * s * zone * 1.6 * uK;
}""", ms=5000)

# ================= Phase 3: body effects still missing from the big list
# Safe smoothstep (works in both directions on every GPU) + a cheap "where is the person" helper.
BH = """float safeS(float a, float b, float x) { float d = b - a; d = abs(d) < 1e-5 ? 1e-5 : d; float t = clamp((x - a) / d, 0.0, 1.0); return t * t * (3.0 - 2.0 * t); }
// horizontal centre + width of the person on row y (16 taps)
vec2 bodyRow(float y) { float s = 0.0; float n = 0.0; for (int i = 0; i < 16; i++) { float x = (float(i) + 0.5) / 16.0; float b = body(vec2(x, y)); s += x * b; n += b; } return vec2(n > 0.01 ? s / n : 0.5, n / 16.0); }
// top of the head: highest row (of 12) that has any body pixels
float bodyTop() { float t = 0.0; for (int i = 0; i < 12; i++) { float y = 0.97 - float(i) * 0.06; float b = bodyRow(y).y; t = (t < 0.01 && b > 0.02) ? y : t; } return t < 0.01 ? 0.9 : t; }
"""
def bx2(id, name, group, code, ms=4000): bx(id, name, group, BH + code.replace("smoothstep(", "safeS("), ms)

bx2("body_super_saiyan", "Super Saiyan", "Glow", """
vec3 fx(vec2 uv) {
    float n = fbm(vec2(uv.x * 16.0, uv.y * 5.0 - uTime * 5.0));
    vec2 u = uv + vec2((n - 0.5) * 0.02, -n * 0.05);
    float g = clamp(bodyDil(u, 24.0) - body(uv), 0.0, 1.0) * (0.55 + 0.45 * n);
    float spikes = smoothstep(0.35, 0.75, n) * g;
    vec3 aura = mix(vec3(1.0, 0.7, 0.05), vec3(1.0, 1.0, 0.7), n) * (g * g * 0.35 + spikes * 0.9);
    float zap = step(0.93, noise(vec2(uTime * 12.0, uv.y * 30.0))) * g;
    vec3 c = tex(uv) * (1.0 - 0.25 * uK * (1.0 - body(uv)));
    return screenB(c, (aura + vec3(0.8, 0.9, 1.0) * zap) * 1.3 * uK) + vec3(1.0, 0.85, 0.3) * body(uv) * 0.08 * uK;
}""", ms=5000)
bx2("body_energy_ring", "Energy Ring", "Glow", """
vec3 fx(vec2 uv) {
    vec2 r = bodyRow(0.12); float cx = r.x;
    vec3 c = tex(uv);
    float t = fract(uTime * 0.6);
    float ringY = 0.05 + t * 0.85;
    vec2 p = vec2((uv.x - cx) * asp() / 0.32, (uv.y - ringY) / 0.05);
    float d = abs(length(p) - 1.0);
    float ring = exp(-d * 14.0) * (1.0 - t * 0.6);
    float front = step(0.0, -p.y);                       // lower half of the ellipse is in front of the body
    float behind = 1.0 - body(uv);
    vec3 col = mix(vec3(0.2, 0.7, 1.0), vec3(0.9, 0.4, 1.0), t);
    return c + col * ring * mix(behind, 1.0, front) * 1.6 * uK;
}""", ms=4000)
bx2("body_ground_crack", "Ground Crack", "Background", """
vec3 fx(vec2 uv) {
    float cx = bodyRow(0.1).x;
    vec3 c = tex(uv);
    float floorZone = smoothstep(0.42, 0.0, uv.y);
    vec2 p = vec2((uv.x - cx) * asp(), (uv.y - 0.04) * 3.0);
    float a = atan(p.y, p.x); float rr = length(p);
    float grow = clamp(uTime * 0.8, 0.0, 1.0) * 0.6 + 0.4;
    float cr = 0.0;
    for (int i = 0; i < 9; i++) { float fi = float(i); float ang = fi * 0.7 + hash1(fi) * 0.5; float w = abs(sin((a - ang) * 1.0 + fbm(vec2(rr * 6.0, fi)) * 1.2)); cr = max(cr, smoothstep(0.035, 0.0, w) * step(rr, grow * (0.5 + 0.5 * hash1(fi + 3.0)))); }
    float glow = cr * floorZone * (1.0 - body(uv));
    c = c * (1.0 - glow * 0.8 * uK) + vec3(1.0, 0.45, 0.05) * glow * 1.4 * uK;
    float dust = smoothstep(0.3, 0.0, uv.y) * fbm(uv * 8.0 + uTime) * 0.25 * (1.0 - body(uv));
    return c + vec3(0.6, 0.5, 0.4) * dust * uK;
}""", ms=4000)
bx2("body_wings", "Angel Wings", "Glow", """
vec3 fx(vec2 uv) {
    float top = bodyTop(); float sy = top - 0.26;
    vec2 r = bodyRow(sy); float cx = r.x;
    vec3 c = tex(uv);
    float flap = 0.08 * sin(uTime * 2.5);
    float wing = 0.0;
    for (int s = 0; s < 2; s++) {
        float side = s == 0 ? -1.0 : 1.0;
        vec2 p = vec2((uv.x - cx) * side * asp(), uv.y - sy);
        p = rot2(p, -0.5 - flap);
        for (int f = 0; f < 6; f++) {
            float ff = float(f);
            vec2 q = rot2(p, ff * 0.18) - vec2(0.06 + ff * 0.01, 0.0);
            float len = 0.34 - ff * 0.035;
            float e = length(vec2(max(q.x, 0.0) / len, q.y / (0.035 + 0.01 * ff))) ;
            wing = max(wing, smoothstep(1.0, 0.85, e) * step(0.0, q.x));
        }
    }
    wing *= (1.0 - body(uv)) * smoothstep(0.05, 0.1, abs(uv.x - cx) * asp()) * step(uv.y, top + 0.02);
    vec3 wc = mix(vec3(1.0), vec3(1.0, 0.95, 0.8), uv.y);
    float glow = bodyEdge(uv, 20.0) * 0.3;
    return mix(c, wc, wing * 0.9 * uK) + vec3(1.0, 0.95, 0.8) * glow * uK;
}""", ms=5000)
bx2("body_clone_five", "5 Clones", "Clone", """
vec3 fx(vec2 uv) {
    vec3 c = tex(uv);
    float off[4]; off[0] = -0.36; off[1] = -0.18; off[2] = 0.18; off[3] = 0.36;
    vec3 o = c;
    for (int i = 0; i < 4; i++) {
        vec2 q = uv - vec2(off[i], 0.0);
        float m = body(q) * (1.0 - body(uv)) * step(0.0, q.x) * step(q.x, 1.0);
        float fade = 1.0 - abs(off[i]) * 1.2;
        o = mix(o, tex(q), m * fade * uK);
    }
    return o;
}""")
bx2("body_delay_echo", "Delayed Echo", "Clone", """
vec3 fx(vec2 uv) {
    vec3 o = tex(uv);
    for (int i = 3; i >= 1; i--) {
        float fi = float(i);
        vec2 d = vec2(sin(uTime * 2.0 - fi * 0.5), cos(uTime * 1.6 - fi * 0.5) * 0.4) * 0.035 * fi;
        vec2 q = uv - d;
        float m = body(q) * (1.0 - body(uv));
        vec3 tint = hue(0.55 + fi * 0.1);
        o = mix(o, tex(q) * 0.6 + tint * 0.4, m * (0.65 - fi * 0.15) * uK);
    }
    return o;
}""")
bx2("body_sketch_outline", "Sketch Outline", "Outline", """
vec3 fx(vec2 uv) {
    vec2 j = (vec2(noise(uv * 60.0 + floor(uTime * 8.0)), noise(uv * 60.0 - floor(uTime * 8.0) + 3.0)) - 0.5) * 0.006;
    float e1 = bodyEdge(uv + j, 3.0);
    float e2 = bodyEdge(uv - j * 1.5, 2.0);
    float line = clamp(e1 + e2 * 0.7, 0.0, 1.0);
    float inner = smoothstep(0.15, 0.5, edges(uv, 1.0)) * body(uv) * 0.6;
    vec3 paper = mix(tex(uv), vec3(0.96, 0.95, 0.92), 0.35 * uK);
    return mix(paper, vec3(0.08), clamp(line + inner, 0.0, 1.0) * uK);
}""")
bx2("body_glow_trace", "Glowing Trace", "Outline", """
vec3 fx(vec2 uv) {
    float e = bodyEdge(uv, 5.0);
    float halo = bodyEdge(uv, 16.0) * 0.5;
    float ang = atan(uv.y - 0.5, (uv.x - 0.5) * asp());
    float run = fract(ang / TAU - uTime * 0.5);
    float head = smoothstep(0.75, 1.0, run);
    vec3 col = hue(run * 0.4 + 0.5);
    vec3 c = tex(uv) * (1.0 - 0.35 * uK * (1.0 - body(uv)));
    return c + col * (e * (0.35 + 1.6 * head) + halo * head) * 1.4 * uK;
}""", ms=3000)
bx2("body_bg_replace", "Background Color Replace", "Background", """
vec3 fx(vec2 uv) {
    float b = body(uv);
    vec3 grad = mix(vec3(0.98, 0.35, 0.45), vec3(0.35, 0.4, 1.0), uv.y + 0.15 * sin(uTime * 0.8 + uv.x * 3.0));
    float soft = bodyEdge(uv, 8.0) * 0.25;
    vec3 bg = grad + vec3(0.15) * soft;
    return mix(tex(uv), mix(bg, tex(uv), b), uK);
}""")
bx2("body_subject_highlight", "Subject Highlight", "Background", """
vec3 fx(vec2 uv) {
    float b = body(uv);
    vec3 c = tex(uv);
    vec3 bg = c * 0.35 + vec3(luma(c)) * 0.1;
    vec3 subj = min(c * 1.12 + 0.03, vec3(1.0));
    float rim = bodyEdge(uv, 4.0);
    return mix(c, mix(bg, subj, b) + vec3(1.0, 0.97, 0.9) * rim * 0.18, uK);
}""")
bx2("body_face_mosaic", "Face Mosaic (Auto)", "Style", """
vec3 fx(vec2 uv) {
    float top = bodyTop();
    float cx = bodyRow(top - 0.1).x;
    // head = person pixels near the top, close to the head centre line
    float headBand = smoothstep(top - 0.33, top - 0.29, uv.y) * smoothstep(top - 0.02, top - 0.06, uv.y);
    float nearCx = smoothstep(0.13, 0.09, abs(uv.x - cx) * asp());
    float m = body(uv) * headBand * nearCx;
    vec2 cell = vec2(10.0 + 14.0 * uK) / uRes;
    vec3 px = tex((floor(uv / cell) + 0.5) * cell);
    return mix(tex(uv), px, step(0.5, m) * step(0.05, uK));
}""")
