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
