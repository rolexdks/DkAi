# (id, name, group, code)  -- category "video"
E = []
def fx(id, name, group, code, ms=3000): E.append(dict(id=id, name=name, group=group, code=code, ms=ms))

# ---------------- Trending
fx("velocity_flash", "Velocity Flash", "Trending", """
vec3 fx(vec2 uv) {
    float b = pow(abs(sin(uTime * PI * 1.0)), 6.0);
    float z = 1.0 + 0.08 * uK * b;
    vec2 c = zoomUv(uv, z);
    vec3 col = vec3(0.0);
    for (int i = 0; i < 6; i++) { float f = float(i) / 6.0; col += tex(mix(c, vec2(0.5), f * 0.06 * b * uK)); }
    col /= 6.0;
    col += vec3(1.0) * b * 0.35 * uK;
    return col;
}""")
fx("shake_zoom", "Zoom Shake", "Trending", """
vec3 fx(vec2 uv) {
    float b = pow(abs(sin(uTime * PI * 2.0)), 4.0);
    vec2 o = vec2(noise(vec2(uTime * 18.0, 1.0)) - 0.5, noise(vec2(3.0, uTime * 18.0)) - 0.5) * 0.05 * uK * b;
    return tex(zoomUv(uv + o, 1.0 + 0.12 * uK * b));
}""")
fx("flash_white", "Flash", "Trending", """
vec3 fx(vec2 uv) {
    float b = pow(max(0.0, 1.0 - fract(uTime * 1.5) * 3.0), 2.0);
    return mix(tex(uv), vec3(1.0), b * uK);
}""")
fx("black_flash", "Black Flash", "Trending", """
vec3 fx(vec2 uv) {
    float b = step(0.85, fract(uTime * 2.0));
    vec3 c = tex(uv);
    return mix(c, vec3(1.0) - c * 0.2, 0.0) * (1.0 - b * uK);
}""")
fx("rgb_shake", "RGB Shake", "Trending", """
vec3 fx(vec2 uv) {
    float b = pow(abs(sin(uTime * PI * 2.0)), 3.0) * uK;
    vec2 o = vec2(noise(vec2(uTime * 20.0, 0.0)) - 0.5, noise(vec2(0.0, uTime * 20.0)) - 0.5) * 0.04 * b;
    vec2 s = vec2(0.012 * b, 0.0);
    return vec3(tex(uv + o + s).r, tex(uv + o).g, tex(uv + o - s).b);
}""")
fx("beat_pulse", "Beat Pulse", "Trending", """
vec3 fx(vec2 uv) {
    float b = exp(-fract(uTime * 2.0) * 6.0);
    vec3 c = tex(zoomUv(uv, 1.0 + 0.1 * b * uK));
    return c * (1.0 + 0.25 * b * uK);
}""")
fx("slowmo_blur", "Slowmo Blur", "Trending", """
vec3 fx(vec2 uv) {
    vec2 d = (uv - 0.5);
    vec3 c = vec3(0.0);
    for (int i = 0; i < 10; i++) c += tex(uv - d * float(i) * 0.012 * uK);
    c /= 10.0;
    return mix(tex(uv), c * vec3(1.03, 1.0, 0.97), 0.9);
}""")
fx("strobe", "Strobe", "Trending", """
vec3 fx(vec2 uv) {
    float s = step(0.5, fract(uTime * 8.0));
    vec3 c = tex(uv);
    return mix(c, mix(c * 0.15, vec3(1.0) - c, 0.0), s * uK);
}""")
fx("zoom_punch", "Zoom Punch", "Trending", """
vec3 fx(vec2 uv) {
    float p = fract(uTime * 1.0);
    float z = 1.0 + 0.35 * uK * exp(-p * 7.0);
    return tex(zoomUv(uv, z));
}""")
fx("cinematic_bars", "Cinema Bars", "Trending", """
vec3 fx(vec2 uv) {
    float h = 0.12 * uK * smoothstep(0.0, 0.15, uProg);
    float bar = step(uv.y, h) + step(1.0 - h, uv.y);
    return tex(uv) * (1.0 - bar);
}""")
fx("edge_neon", "Neon Edges", "Trending", """
vec3 fx(vec2 uv) {
    float e = edges(uv, 1.5);
    vec3 n = hue(uv.y * 0.5 + uTime * 0.3) * smoothstep(0.15, 0.6, e) * 1.6;
    return mix(tex(uv), n + tex(uv) * 0.15, uK);
}""")
fx("love_hearts", "Love Hearts", "Trending", """
vec3 fx(vec2 uv) {
    vec3 c = tex(uv);
    vec2 p = toC(uv) * 5.0;
    vec3 acc = vec3(0.0);
    for (int i = 0; i < 14; i++) {
        float fi = float(i);
        vec2 pos = vec2((hash1(fi) - 0.5) * 5.0 * asp(), mod(hash1(fi + 7.0) * 6.0 + uTime * (0.6 + hash1(fi + 3.0)), 6.0) - 3.0);
        float s = 0.25 + hash1(fi + 11.0) * 0.3;
        float d = sdHeart((p - pos) / s + vec2(0.0, 0.5));
        acc += vec3(1.0, 0.25, 0.45) * smoothstep(0.05, -0.05, d);
    }
    return mix(c, max(c, acc), uK);
}""")
fx("sparkle_stars", "Sparkles", "Trending", """
vec3 fx(vec2 uv) {
    vec3 c = tex(uv);
    vec2 p = toC(uv);
    float acc = 0.0;
    for (int i = 0; i < 24; i++) {
        float fi = float(i);
        vec2 pos = vec2((hash1(fi) - 0.5) * asp(), hash1(fi + 5.0) - 0.5);
        float tw = 0.5 + 0.5 * sin(uTime * (3.0 + hash1(fi + 2.0) * 4.0) + fi);
        acc += sparkle(p - pos, 0.03 + 0.03 * tw) * tw;
    }
    return c + vec3(1.0, 0.95, 0.8) * acc * uK * 1.5;
}""")
fx("glow_up", "Glow Up", "Trending", """
vec3 fx(vec2 uv) {
    vec3 c = tex(uv);
    vec3 b = bigBlur(uv, 14.0);
    vec3 g = screenB(c, max(b - 0.45, 0.0) * 1.8);
    g = mix(vec3(luma(g)), g, 1.15) * 1.04;
    return mix(c, g, uK);
}""")

# ---------------- Basic
fx("fade_in", "Fade In", "Basic", """
vec3 fx(vec2 uv) { return tex(uv) * mix(1.0, smoothstep(0.0, 0.6, uProg), uK); }""")
fx("fade_out", "Fade Out", "Basic", """
vec3 fx(vec2 uv) { return tex(uv) * mix(1.0, 1.0 - smoothstep(0.4, 1.0, uProg), uK); }""")
fx("open_blur", "Blur Open", "Basic", """
vec3 fx(vec2 uv) { float r = (1.0 - smoothstep(0.0, 0.5, uProg)) * 30.0 * uK; return bigBlur(uv, r); }""")
fx("defocus", "Defocus", "Basic", """
vec3 fx(vec2 uv) { float r = (0.5 + 0.5 * sin(uTime * 2.0)) * 20.0 * uK; return bigBlur(uv, r); }""")
fx("vignette_dark", "Dark Vignette", "Basic", """
vec3 fx(vec2 uv) { float v = smoothstep(0.25, 0.95, length(toC(uv)) * 1.2); return tex(uv) * (1.0 - v * uK); }""")
fx("open_iris", "Iris Open", "Basic", """
vec3 fx(vec2 uv) { float r = smoothstep(0.0, 0.6, uProg) * 1.2; float m = smoothstep(r, r - 0.02, length(toC(uv))); return tex(uv) * mix(1.0, m, uK); }""")
fx("close_iris", "Iris Close", "Basic", """
vec3 fx(vec2 uv) { float r = (1.0 - smoothstep(0.4, 1.0, uProg)) * 1.2; float m = smoothstep(r, r - 0.02, length(toC(uv))); return tex(uv) * mix(1.0, m, uK); }""")
fx("mono_fade", "B&W Fade", "Basic", """
vec3 fx(vec2 uv) { vec3 c = tex(uv); return mix(c, vec3(luma(c)), uK * smoothstep(0.0, 0.5, uProg)); }""")
fx("color_pop", "Color Pop", "Basic", """
vec3 fx(vec2 uv) { vec3 c = tex(uv); vec3 h = rgb2hsv(c); float keep = smoothstep(0.08, 0.02, min(abs(h.x - 0.0), abs(h.x - 1.0))) * step(0.25, h.y); return mix(c, mix(vec3(luma(c)), c * 1.1, keep), uK); }""")
fx("sharp_hd", "HD Sharp", "Basic", """
vec3 fx(vec2 uv) { vec3 c = tex(uv); vec3 b = blur(uv, 1.5); return c + (c - b) * 1.6 * uK; }""")
fx("mirror_h", "Mirror", "Basic", """
vec3 fx(vec2 uv) { vec2 m = vec2(uv.x < 0.5 ? uv.x : 1.0 - uv.x, uv.y); return mix(tex(uv), tex(m), step(0.5, uK)); }""")
fx("mirror_v", "Mirror Up", "Basic", """
vec3 fx(vec2 uv) { vec2 m = vec2(uv.x, uv.y > 0.5 ? uv.y : 1.0 - uv.y); return mix(tex(uv), tex(m), step(0.5, uK)); }""")

# ---------------- Party
fx("disco_lights", "Disco", "Party", """
vec3 fx(vec2 uv) {
    vec3 c = tex(uv);
    vec2 p = toC(uv);
    vec3 l = vec3(0.0);
    for (int i = 0; i < 5; i++) {
        float fi = float(i);
        vec2 pos = vec2(sin(uTime * (0.7 + fi * 0.3) + fi * 2.0) * 0.6 * asp(), cos(uTime * (0.9 + fi * 0.2) + fi) * 0.4);
        l += hue(fi / 5.0 + uTime * 0.1) * exp(-length(p - pos) * 5.0);
    }
    return mix(c, c * 0.55 + c * l * 1.6 + l * 0.25, uK);
}""")
fx("party_rgb", "Party RGB", "Party", """
vec3 fx(vec2 uv) { vec3 c = tex(uv); vec3 t = hue(floor(uTime * 3.0) / 6.0); return mix(c, overlayB(c, t), uK * 0.8); }""")
fx("laser_show", "Laser Show", "Party", """
vec3 fx(vec2 uv) {
    vec3 c = tex(uv) * mix(1.0, 0.6, uK);
    vec2 o = vec2(0.5, 1.05);
    vec2 d = uv - o; float a = atan(d.x, -d.y);
    float beams = pow(abs(sin(a * 9.0 + uTime * 2.0)), 80.0);
    vec3 col = hue(a * 0.3 + uTime * 0.2) * beams * (1.2 - length(d));
    return c + col * uK * 1.4;
}""")
fx("club_strobe", "Club Light", "Party", """
vec3 fx(vec2 uv) {
    vec3 c = tex(uv);
    float s = step(0.7, hash(vec2(floor(uTime * 10.0), 1.0)));
    vec3 col = hue(hash(vec2(floor(uTime * 5.0), 3.0)));
    return mix(c, c * col * 1.5 + s * 0.4, uK);
}""")
fx("confetti", "Confetti", "Party", """
vec3 fx(vec2 uv) {
    vec3 c = tex(uv);
    vec2 p = uv * vec2(asp(), 1.0) * 12.0;
    p.y += uTime * 3.0;
    vec2 id = floor(p); vec2 f = fract(p) - 0.5;
    float r = hash(id);
    f = rot2(f + (vec2(hash(id + 1.0), hash(id + 2.0)) - 0.5) * 0.6, uTime * 3.0 + r * 6.0);
    float m = step(0.75, r) * step(abs(f.x), 0.12) * step(abs(f.y), 0.06);
    return mix(c, hue(r * 5.0), m * uK);
}""")
fx("bokeh_party", "Party Bokeh", "Party", """
vec3 fx(vec2 uv) {
    vec3 c = tex(uv);
    vec2 p = toC(uv);
    vec3 acc = vec3(0.0);
    for (int i = 0; i < 18; i++) {
        float fi = float(i);
        vec2 pos = vec2((hash1(fi) - 0.5) * asp() + sin(uTime * 0.3 + fi) * 0.05, hash1(fi + 9.0) - 0.5 + cos(uTime * 0.4 + fi) * 0.05);
        float r = 0.03 + hash1(fi + 4.0) * 0.06;
        acc += hue(hash1(fi + 2.0)) * smoothstep(r, r * 0.7, length(p - pos)) * 0.35;
    }
    return c + acc * uK;
}""")
fx("music_wave", "Sound Wave", "Party", """
vec3 fx(vec2 uv) {
    vec3 c = tex(uv);
    float x = floor(uv.x * 40.0) / 40.0;
    float h = 0.05 + 0.18 * noise(vec2(x * 20.0, uTime * 4.0));
    float bar = step(uv.y, h) * step(0.2, fract(uv.x * 40.0));
    return mix(c, hue(x + uTime * 0.2), bar * uK);
}""")
fx("spotlight_sweep", "Spotlight", "Party", """
vec3 fx(vec2 uv) {
    vec3 c = tex(uv);
    vec2 p = toC(uv);
    vec2 s = vec2(sin(uTime * 1.2) * 0.4 * asp(), sin(uTime * 0.8) * 0.2);
    float l = smoothstep(0.45, 0.1, length(p - s));
    return mix(c, c * (0.25 + 1.2 * l), uK);
}""")

# ---------------- Glitch
fx("glitch_digital", "Digital Glitch", "Glitch", """
vec3 fx(vec2 uv) {
    float t = floor(uTime * 15.0);
    float line = floor(uv.y * 30.0);
    float n = hash(vec2(line, t));
    vec2 u = uv;
    if (n > 0.8 - 0.2 * uK) u.x += (hash(vec2(t, line)) - 0.5) * 0.2 * uK;
    float s = 0.01 * uK * step(0.6, hash(vec2(t, 5.0)));
    return vec3(tex(u + vec2(s, 0.0)).r, tex(u).g, tex(u - vec2(s, 0.0)).b);
}""")
fx("glitch_blocks", "Block Glitch", "Glitch", """
vec3 fx(vec2 uv) {
    float t = floor(uTime * 10.0);
    vec2 b = floor(uv * vec2(8.0, 14.0));
    float n = hash(b + t);
    vec2 u = uv;
    if (n > 1.0 - 0.25 * uK) u += (vec2(hash(b * 2.0 + t), hash(b * 3.0 + t)) - 0.5) * 0.15;
    vec3 c = tex(u);
    if (n > 1.0 - 0.08 * uK) c = c.gbr;
    return c;
}""")
fx("chromatic", "Chromatic", "Glitch", """
vec3 fx(vec2 uv) {
    vec2 d = (uv - 0.5) * 0.025 * uK;
    return vec3(tex(uv + d).r, tex(uv).g, tex(uv - d).b);
}""")
fx("rgb_split_anim", "RGB Split", "Glitch", """
vec3 fx(vec2 uv) {
    vec2 o = vec2(sin(uTime * 7.0), cos(uTime * 5.0)) * 0.012 * uK;
    return vec3(tex(uv + o).r, tex(uv).g, tex(uv - o).b);
}""")
fx("scan_glitch", "Scan Glitch", "Glitch", """
vec3 fx(vec2 uv) {
    float y = fract(uTime * 0.7);
    float band = smoothstep(0.06, 0.0, abs(uv.y - y));
    vec2 u = uv + vec2((hash(vec2(floor(uv.y * 200.0), uTime)) - 0.5) * 0.08 * band * uK, 0.0);
    vec3 c = tex(u);
    return c + band * 0.15 * uK;
}""")
fx("data_mosh", "Datamosh", "Glitch", """
vec3 fx(vec2 uv) {
    vec2 b = floor(uv * 24.0) / 24.0;
    float n = noise(b * 6.0 + floor(uTime * 6.0));
    vec2 off = (vec2(noise(b * 9.0 + uTime), noise(b * 7.0 - uTime)) - 0.5) * 0.08 * uK * step(0.55, n);
    vec3 c = tex(uv + off);
    return mix(c, tex(b + off), 0.4 * uK * step(0.55, n));
}""")
fx("pixel_glitch", "Pixel Sort", "Glitch", """
vec3 fx(vec2 uv) {
    float l = luma(tex(uv));
    float th = 0.6 - 0.3 * uK;
    vec2 u = uv;
    if (l > th) u.y -= (l - th) * 0.25 * uK * (0.6 + 0.4 * sin(uTime * 3.0 + uv.x * 40.0));
    return tex(u);
}""")
fx("glitch_noise", "Noise Glitch", "Glitch", """
vec3 fx(vec2 uv) {
    float t = floor(uTime * 20.0);
    vec3 c = tex(uv + vec2((noise(vec2(uv.y * 80.0, t)) - 0.5) * 0.02 * uK, 0.0));
    float n = hash(uv * uRes + t);
    float burst = step(0.85, hash(vec2(t, 2.0)));
    return mix(c, vec3(n), burst * 0.5 * uK);
}""")
fx("hologram", "Hologram", "Glitch", """
vec3 fx(vec2 uv) {
    vec3 c = tex(uv + vec2(sin(uv.y * 60.0 + uTime * 10.0) * 0.002, 0.0));
    float l = luma(c);
    vec3 h = vec3(0.2, 0.9, 1.0) * l * 1.3;
    h *= 0.8 + 0.2 * sin(uv.y * uRes.y * 0.8 + uTime * 20.0);
    h += vec3(0.0, 0.3, 0.4) * step(0.97, fract(uv.y * 3.0 - uTime));
    return mix(c, h, uK);
}""")
fx("cyber_glitch", "Cyberpunk", "Glitch", """
vec3 fx(vec2 uv) {
    vec3 c = tex(uv);
    vec3 g = vec3(c.r * 1.2 + c.b * 0.3, c.g * 0.6, c.b * 1.3 + c.r * 0.2);
    float s = step(0.92, hash(vec2(floor(uv.y * 40.0), floor(uTime * 8.0))));
    g = mix(g, vec3(1.0, 0.1, 0.8), s * 0.5);
    return mix(c, g, uK);
}""")

# ---------------- Retro
fx("vhs_tape", "VHS", "Retro", """
vec3 fx(vec2 uv) {
    vec2 u = uv;
    u.x += (noise(vec2(uv.y * 8.0, uTime * 3.0)) - 0.5) * 0.006 * uK;
    float tr = smoothstep(0.03, 0.0, abs(fract(uv.y - uTime * 0.15) - 0.5) - 0.45);
    u.x += tr * 0.02 * uK;
    vec3 c = vec3(tex(u + vec2(0.003 * uK, 0.0)).r, tex(u).g, tex(u - vec2(0.003 * uK, 0.0)).b);
    c *= 0.92 + 0.08 * sin(uv.y * uRes.y * 1.4);
    c += (hash(uv * uRes + uTime) - 0.5) * 0.1 * uK;
    c = mix(c, c * vec3(1.05, 0.98, 0.9), uK);
    return mix(tex(uv), c, uK);
}""")
fx("old_film", "Old Film", "Retro", """
vec3 fx(vec2 uv) {
    float j = (hash1(floor(uTime * 12.0)) - 0.5) * 0.004;
    vec3 c = tex(uv + vec2(0.0, j));
    float l = luma(c);
    vec3 s = vec3(l * 1.07, l * 0.9, l * 0.7);
    float flick = 0.9 + 0.1 * hash1(floor(uTime * 18.0));
    float scratch = step(0.995, hash(vec2(floor(uv.x * 300.0), floor(uTime * 10.0)))) * 0.6;
    float dust = step(0.9985, hash(floor(uv * uRes / 3.0) + floor(uTime * 12.0)));
    s = s * flick + scratch - dust * 0.6;
    s *= 1.0 - smoothstep(0.4, 1.0, length(toC(uv))) * 0.6;
    return mix(c, s, uK);
}""")
fx("film_grain", "Film Grain", "Retro", """
vec3 fx(vec2 uv) { vec3 c = tex(uv); float n = hash(uv * uRes + fract(uTime * 7.0) * 100.0) - 0.5; return c + n * 0.22 * uK; }""")
fx("retro_80s", "80s Retro", "Retro", """
vec3 fx(vec2 uv) {
    vec3 c = tex(uv);
    vec3 r = vec3(c.r * 1.1 + 0.05, c.g * 0.85 + 0.03, c.b * 1.2 + 0.08);
    r = mix(vec3(luma(r)), r, 1.3);
    r *= 0.95 + 0.05 * sin(uv.y * uRes.y);
    return mix(c, r, uK);
}""")
fx("polaroid_90s", "90s Camera", "Retro", """
vec3 fx(vec2 uv) {
    vec3 c = tex(uv);
    vec3 r = c * vec3(1.05, 1.0, 0.85) + vec3(0.04, 0.03, 0.0);
    r = (r - 0.5) * 0.9 + 0.52;
    r *= 1.0 - smoothstep(0.5, 1.1, length(toC(uv))) * 0.4;
    return mix(c, r, uK);
}""")
fx("crt_tv", "CRT TV", "Retro", """
vec3 fx(vec2 uv) {
    vec2 p = uv * 2.0 - 1.0;
    p *= 1.0 + dot(p, p) * 0.06 * uK;
    vec2 u = p * 0.5 + 0.5;
    if (u.x < 0.0 || u.x > 1.0 || u.y < 0.0 || u.y > 1.0) return vec3(0.0);
    vec3 c = tex(u);
    float m = mod(gl_FragCoord.x, 3.0);
    vec3 mask = vec3(step(m, 1.0), step(1.0, m) * step(m, 2.0), step(2.0, m)) * 0.5 + 0.6;
    c *= mix(vec3(1.0), mask, uK * 0.6);
    c *= 0.85 + 0.15 * sin(u.y * uRes.y * PI * 0.5);
    return c * (1.0 - smoothstep(0.7, 1.4, length(p)) * uK);
}""")
fx("pixel_8bit", "8-Bit", "Retro", """
vec3 fx(vec2 uv) {
    float n = mix(220.0, 60.0, uK);
    vec2 cell = vec2(n * asp(), n);
    vec2 u = (floor(uv * cell) + 0.5) / cell;
    vec3 c = tex(u);
    c = floor(c * 5.0 + 0.5) / 5.0;
    return c;
}""")
fx("sepia_tone", "Sepia", "Retro", """
vec3 fx(vec2 uv) { vec3 c = tex(uv); float l = luma(c); return mix(c, vec3(l * 1.07, l * 0.74, l * 0.43) + vec3(0.08, 0.05, 0.0), uK); }""")
fx("dv_cam", "DV Cam", "Retro", """
vec3 fx(vec2 uv) {
    vec3 c = blur(uv, 0.8) * 0.6 + tex(uv) * 0.4;
    c = mix(vec3(luma(c)), c, 0.85) * vec3(1.0, 1.02, 1.05);
    float rec = step(length((uv - vec2(0.08, 0.92)) * vec2(asp(), 1.0)), 0.018) * step(0.5, fract(uTime));
    c = mix(c, vec3(1.0, 0.1, 0.1), rec * uK);
    float frame = step(abs(uv.x - 0.5), 0.45) * step(abs(uv.y - 0.5), 0.44);
    float corner = (1.0 - frame) * step(abs(uv.x - 0.5), 0.46) * step(abs(uv.y - 0.5), 0.45) * (step(0.4, abs(uv.x - 0.5)) * step(0.39, abs(uv.y - 0.5)));
    c = mix(c, vec3(1.0), corner * uK);
    return mix(tex(uv), c, uK);
}""")
fx("lofi", "Lo-Fi", "Retro", """
vec3 fx(vec2 uv) {
    vec3 c = blur(uv, 1.2);
    c = floor(c * 12.0) / 12.0;
    c = mix(c, c * vec3(0.95, 0.9, 1.05) + 0.05, 0.8);
    c += (hash(uv * uRes + uTime) - 0.5) * 0.08;
    return mix(tex(uv), c, uK);
}""")
fx("film_burn", "Film Burn", "Retro", """
vec3 fx(vec2 uv) {
    vec3 c = tex(uv);
    float n = fbm(uv * 3.0 + vec2(uTime * 0.4, -uTime * 0.2));
    float burn = smoothstep(0.55, 0.85, n + uv.x * 0.3 - 0.1);
    vec3 col = mix(vec3(1.0, 0.4, 0.05), vec3(1.0, 0.95, 0.7), burn);
    return mix(c, screenB(c, col * burn), uK);
}""")
