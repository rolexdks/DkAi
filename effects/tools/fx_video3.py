from fx_video1 import fx, E

# ---------------- Cartoon / Comic
fx("cartoon", "Cartoon", "Cartoon", """
vec3 fx(vec2 uv) {
    vec3 c = blur(uv, 1.5);
    vec3 h = rgb2hsv(c); h.y = min(1.0, h.y * 1.4); h.z = floor(h.z * 6.0 + 0.5) / 6.0;
    vec3 t = hsv2rgb(h);
    float e = smoothstep(0.25, 0.6, edges(uv, 1.2));
    return mix(tex(uv), t * (1.0 - e), uK);
}""")
fx("comic_halftone", "Comic Dots", "Cartoon", """
vec3 fx(vec2 uv) {
    vec3 c = tex(uv);
    vec2 p = rot2(uv * uRes, 0.785) / 7.0;
    float l = luma(c);
    float d = length(fract(p) - 0.5);
    float dd = smoothstep(0.02, -0.02, d - (1.0 - l) * 0.55);
    vec3 col = mix(floor(c * 3.0 + 0.5) / 3.0 * 1.1, vec3(0.05), dd * 0.8);
    float e = smoothstep(0.3, 0.6, edges(uv, 1.0));
    return mix(c, col * (1.0 - e), uK);
}""")
fx("comic_burst_fx", "Comic Boom", "Cartoon", """
vec3 fx(vec2 uv) {
    vec3 c = tex(uv);
    vec2 p = toC(uv);
    float a = atan(p.y, p.x);
    float rays = step(0.5, fract(a * 8.0 / PI + uTime * 0.5));
    float r = length(p);
    float pulse = exp(-fract(uTime) * 4.0);
    vec3 bg = mix(vec3(1.0, 0.85, 0.1), vec3(1.0, 0.3, 0.1), rays);
    float m = smoothstep(0.25, 0.8, r) * pulse;
    return mix(c, bg, m * uK);
}""")
fx("sketch_pencil", "Pencil Sketch", "Cartoon", """
vec3 fx(vec2 uv) {
    float e = edges(uv, 1.0);
    float l = luma(tex(uv));
    float hatch = step(0.5, fract((uv.x + uv.y) * uRes.y / 6.0)) * step(l, 0.45) * 0.25;
    vec3 s = vec3(1.0 - smoothstep(0.05, 0.5, e) - hatch) * vec3(0.98, 0.96, 0.92);
    return mix(tex(uv), s, uK);
}""")
fx("anime_look", "Anime", "Cartoon", """
vec3 fx(vec2 uv) {
    vec3 c = blur(uv, 1.0);
    vec3 h = rgb2hsv(c); h.y = min(1.0, h.y * 1.35); h.z = mix(h.z, floor(h.z * 4.0 + 0.5) / 4.0, 0.7); h.z = min(1.0, h.z * 1.1);
    vec3 t = hsv2rgb(h) * vec3(1.0, 1.0, 1.06);
    float e = smoothstep(0.35, 0.7, edges(uv, 1.0));
    return mix(tex(uv), t * (1.0 - e * 0.85), uK);
}""")
fx("speed_lines", "Speed Lines", "Cartoon", """
vec3 fx(vec2 uv) {
    vec3 c = tex(uv);
    vec2 p = toC(uv);
    float a = atan(p.y, p.x);
    float n = hash(vec2(floor(a * 60.0), floor(uTime * 12.0)));
    float line = step(0.6, n) * smoothstep(0.25, 0.7, length(p));
    return mix(c, vec3(1.0), line * uK * 0.9);
}""")
fx("manga_bw", "Manga", "Cartoon", """
vec3 fx(vec2 uv) {
    float l = luma(tex(uv));
    float e = smoothstep(0.2, 0.5, edges(uv, 1.0));
    float s = step(0.55, l) + step(0.3, l) * step(l, 0.55) * step(0.5, fract((uv.x - uv.y) * uRes.y / 5.0));
    return mix(tex(uv), vec3(clamp(s, 0.0, 1.0) * (1.0 - e)), uK);
}""")
fx("cel_shade", "Cel Shade", "Cartoon", """
vec3 fx(vec2 uv) { vec3 c = tex(uv); vec3 q = floor(c * 4.0 + 0.5) / 4.0; float e = smoothstep(0.3, 0.6, edges(uv, 1.5)); return mix(c, q * (1.0 - e), uK); }""")
fx("story_book", "Storybook", "Cartoon", """
vec3 fx(vec2 uv) {
    vec3 c = blur(uv, 2.0);
    float paper = 0.9 + 0.1 * fbm(uv * 40.0);
    vec3 t = mix(c, vec3(1.0, 0.95, 0.85), 0.15) * paper;
    float e = smoothstep(0.3, 0.7, edges(uv, 1.5));
    t *= 1.0 - e * 0.6;
    t *= 1.0 - smoothstep(0.5, 1.1, length(toC(uv))) * 0.35;
    return mix(tex(uv), t, uK);
}""")
fx("toon_pop", "Pop Art", "Cartoon", """
vec3 fx(vec2 uv) {
    vec2 q = floor(uv * 2.0);
    vec2 u = fract(uv * 2.0);
    float l = luma(tex(u));
    float id = q.x + q.y * 2.0;
    vec3 a = hue(id * 0.25 + 0.05); vec3 b = hue(id * 0.25 + 0.55);
    vec3 p = mix(a, b, step(0.5, l));
    return mix(tex(uv), p, uK);
}""")
fx("emoji_rain", "Star Rain", "Cartoon", """
vec3 fx(vec2 uv) {
    vec3 c = tex(uv);
    vec2 p = uv * vec2(asp(), 1.0) * 6.0; p.y += uTime * 1.5;
    vec2 id = floor(p); vec2 f = fract(p) - 0.5;
    float r = hash(id);
    f = rot2(f, uTime * 2.0 + r * 6.0);
    float d = sdStar(f, 0.22);
    float m = step(0.6, r) * smoothstep(0.02, -0.02, d);
    return mix(c, vec3(1.0, 0.85, 0.1), m * uK);
}""")

# ---------------- Nature / Weather
fx("rain", "Rain", "Nature", """
vec3 fx(vec2 uv) {
    vec3 c = tex(uv) * mix(1.0, 0.8, uK);
    vec2 p = uv * vec2(80.0, 3.0); p.y += uTime * 6.0; p.x += p.y * 0.1;
    vec2 id = floor(p); float r = hash(id.xx + id.y * 0.1);
    float drop = step(0.92, r) * smoothstep(0.5, 0.0, abs(fract(p.x) - 0.5)) * fract(p.y + r);
    return c + drop * 0.5 * uK;
}""")
fx("snow", "Snow", "Nature", """
vec3 fx(vec2 uv) {
    vec3 c = tex(uv);
    float s = 0.0;
    for (int i = 0; i < 3; i++) {
        float fi = float(i); float sc = 10.0 + fi * 8.0;
        vec2 p = uv * vec2(asp(), 1.0) * sc; p.y += uTime * (1.0 + fi * 0.5); p.x += sin(p.y * 0.5 + uTime + fi) * 0.4;
        vec2 id = floor(p); vec2 f = fract(p) - 0.5;
        s += step(0.8, hash(id + fi)) * smoothstep(0.15, 0.0, length(f));
    }
    return mix(c, vec3(1.0), clamp(s, 0.0, 1.0) * uK);
}""")
fx("lightning", "Lightning", "Nature", """
vec3 fx(vec2 uv) {
    vec3 c = tex(uv);
    float t = floor(uTime * 3.0);
    float on = step(0.6, hash1(t)) * step(fract(uTime * 3.0), 0.3);
    float x = 0.3 + 0.4 * hash1(t + 1.0) + (fbm(vec2(uv.y * 8.0, t)) - 0.5) * 0.25;
    float bolt = smoothstep(0.008, 0.0, abs(uv.x - x)) * step(0.3, uv.y);
    vec3 col = c * (1.0 + on * 0.8) + vec3(0.8, 0.85, 1.0) * bolt * on * 2.0;
    return mix(c, col, uK);
}""")
fx("fireflies", "Fireflies", "Nature", """
vec3 fx(vec2 uv) {
    vec3 c = tex(uv);
    vec2 p = toC(uv); vec3 acc = vec3(0.0);
    for (int i = 0; i < 16; i++) {
        float fi = float(i);
        vec2 pos = vec2(sin(uTime * 0.3 * (1.0 + hash1(fi)) + fi * 3.0) * 0.5 * asp(), cos(uTime * 0.25 * (1.0 + hash1(fi + 1.0)) + fi) * 0.45);
        acc += vec3(0.8, 1.0, 0.3) * 0.004 / (dot(p - pos, p - pos) + 0.0015) * (0.5 + 0.5 * sin(uTime * 3.0 + fi));
    }
    return c + acc * 0.05 * uK;
}""")
fx("fog", "Fog", "Nature", """
vec3 fx(vec2 uv) { vec3 c = tex(uv); float f = fbm(uv * 3.0 + vec2(uTime * 0.15, 0.0)); return mix(c, vec3(0.85, 0.88, 0.9), f * 0.8 * uK); }""")
fx("fire_edge", "Fire", "Nature", """
vec3 fx(vec2 uv) {
    vec3 c = tex(uv);
    float n = fbm(vec2(uv.x * 6.0, uv.y * 3.0 - uTime * 2.0));
    float f = smoothstep(0.35, 0.0, uv.y - n * 0.35);
    vec3 fire = mix(vec3(1.0, 0.2, 0.0), vec3(1.0, 0.9, 0.3), f);
    return mix(c, screenB(c, fire * f), uK);
}""")
fx("sakura", "Sakura Petals", "Nature", """
vec3 fx(vec2 uv) {
    vec3 c = tex(uv);
    vec2 p = uv * vec2(asp(), 1.0) * 8.0; p.y += uTime * 0.8; p.x += uTime * 0.4 + sin(p.y + uTime) * 0.3;
    vec2 id = floor(p); vec2 f = fract(p) - 0.5;
    float r = hash(id);
    f = rot2(f, uTime + r * 6.0);
    float m = step(0.75, r) * smoothstep(0.02, 0.0, length(f * vec2(1.0, 1.8)) - 0.14);
    return mix(c, vec3(1.0, 0.7, 0.8), m * uK);
}""")
fx("underwater", "Underwater", "Nature", """
vec3 fx(vec2 uv) {
    vec2 u = uv + vec2(sin(uv.y * 15.0 + uTime * 2.0), cos(uv.x * 12.0 + uTime * 1.7)) * 0.006 * uK;
    vec3 c = tex(u) * vec3(0.6, 0.9, 1.1) + vec3(0.0, 0.05, 0.1);
    float caust = pow(abs(sin(fbm(uv * 6.0 + uTime * 0.5) * 12.0)), 8.0) * 0.3;
    return mix(tex(uv), c + caust, uK);
}""")
fx("sunset", "Sunset Glow", "Nature", """
vec3 fx(vec2 uv) { vec3 c = tex(uv); vec3 g = mix(vec3(1.0, 0.45, 0.2), vec3(0.5, 0.2, 0.6), uv.y); return mix(c, overlayB(c, g), uK * 0.8); }""")
fx("bubbles", "Bubbles", "Nature", """
vec3 fx(vec2 uv) {
    vec3 c = tex(uv);
    vec2 p = uv * vec2(asp(), 1.0) * 7.0; p.y -= uTime * 0.8; p.x += sin(p.y * 0.8) * 0.2;
    vec2 id = floor(p); vec2 f = fract(p) - 0.5;
    float r = hash(id); float s = 0.15 + r * 0.2;
    float ring = smoothstep(0.03, 0.0, abs(length(f) - s)) * step(0.6, r);
    float hl = smoothstep(0.05, 0.0, length(f - vec2(-s * 0.4, s * 0.4))) * step(0.6, r);
    return c + (ring * 0.6 + hl) * uK;
}""")

# ---------------- Frame
fx("frame_white", "White Frame", "Frame", """
vec3 fx(vec2 uv) { vec2 d = min(uv, 1.0 - uv) * uRes; float b = step(min(d.x, d.y), 0.04 * uRes.y * uK); return mix(tex(uv), vec3(1.0), b); }""")
fx("frame_film", "Film Strip", "Frame", """
vec3 fx(vec2 uv) {
    vec3 c = tex(uv);
    float w = 0.09 * uK;
    float side = step(uv.x, w) + step(1.0 - w, uv.x);
    float hole = step(0.4, fract(uv.y * 10.0 + uTime)) * step(fract(uv.y * 10.0 + uTime), 0.8) * step(abs(fract(uv.x / max(w, 0.001)) - 0.5), 0.25);
    vec3 s = mix(vec3(0.05), vec3(0.95), hole * side);
    return mix(c, s, min(side, 1.0));
}""")
fx("frame_rounded", "Rounded", "Frame", """
vec3 fx(vec2 uv) {
    vec2 p = abs(uv - 0.5) * uRes; vec2 h = uRes * (0.5 - 0.04 * uK);
    float r = 0.08 * uRes.y * uK; vec2 q = p - h + r;
    float d = length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - r;
    return mix(tex(uv), vec3(0.0), smoothstep(-1.0, 1.0, d));
}""")
fx("frame_neon", "Neon Frame", "Frame", """
vec3 fx(vec2 uv) {
    vec2 p = abs(uv - 0.5) * uRes; vec2 h = uRes * 0.44;
    float d = abs(max(p.x - h.x, p.y - h.y));
    vec3 n = hue(uTime * 0.3 + uv.x) * (0.004 * uRes.y / (d + 1.0)) * 4.0;
    return tex(uv) + n * uK;
}""")
fx("frame_heart", "Heart Frame", "Frame", """
vec3 fx(vec2 uv) { vec2 p = toC(uv) * 2.2; p.y += 0.6; float d = sdHeart(p); vec3 c = tex(uv); return mix(c, mix(vec3(1.0, 0.75, 0.85), c * 0.3, 0.3), smoothstep(0.0, 0.02, d) * uK); }""")
fx("frame_circle", "Circle Frame", "Frame", """
vec3 fx(vec2 uv) { float d = length(toC(uv)) - 0.42; vec3 c = tex(uv); return mix(c, bigBlur(uv, 20.0) * 0.5, smoothstep(0.0, 0.01, d) * uK) + smoothstep(0.008, 0.0, abs(d)) * uK; }""")
fx("frame_polaroid", "Polaroid", "Frame", """
vec3 fx(vec2 uv) {
    vec2 m = vec2(0.06, 0.05) * uK; float bottom = 0.18 * uK;
    float inside = step(m.x, uv.x) * step(uv.x, 1.0 - m.x) * step(bottom, uv.y) * step(uv.y, 1.0 - m.y);
    vec2 u = vec2((uv.x - m.x) / (1.0 - 2.0 * m.x), (uv.y - bottom) / (1.0 - bottom - m.y));
    return mix(vec3(0.97, 0.96, 0.93), tex(u), inside);
}""")
fx("frame_blur_bg", "Blur Frame", "Frame", """
vec3 fx(vec2 uv) { float s = mix(1.0, 0.8, uK); vec2 u = (uv - 0.5) / s + 0.5; float inside = step(0.0, u.x) * step(u.x, 1.0) * step(0.0, u.y) * step(u.y, 1.0); return mix(bigBlur(zoomUv(uv, 1.2), 22.0) * 0.8, tex(u), inside); }""")
fx("frame_rec", "Camera REC", "Frame", """
vec3 fx(vec2 uv) {
    vec3 c = tex(uv);
    vec2 p = uv * uRes; float m = 0.06 * uRes.y; float L = 0.12 * uRes.y; float w = 0.006 * uRes.y;
    vec2 a = min(p, uRes - p);
    float corner = step(a.x, m + w) * step(m, a.x) * step(a.y, m + L) * step(m, a.y) + step(a.y, m + w) * step(m, a.y) * step(a.x, m + L) * step(m, a.x);
    float dd = step(length(p - vec2(m * 1.8, uRes.y - m * 1.8)), 0.012 * uRes.y) * step(0.5, fract(uTime));
    c = mix(c, vec3(1.0), min(corner, 1.0) * uK);
    return mix(c, vec3(1.0, 0.1, 0.1), dd * uK);
}""")

# ---------------- Split
fx("split_2", "Split 2", "Split", """
vec3 fx(vec2 uv) { vec2 u = vec2(uv.x, fract(uv.y * 2.0) * 0.5 + 0.25); return mix(tex(uv), tex(u), step(0.5, uK)); }""")
fx("split_3", "Split 3", "Split", """
vec3 fx(vec2 uv) { vec2 u = vec2(uv.x, fract(uv.y * 3.0) / 3.0 + 1.0 / 3.0); return mix(tex(uv), tex(u), step(0.5, uK)); }""")
fx("split_4", "Split 4", "Split", """
vec3 fx(vec2 uv) { return mix(tex(uv), tex(fract(uv * 2.0)), step(0.5, uK)); }""")
fx("split_9", "Split 9", "Split", """
vec3 fx(vec2 uv) { return mix(tex(uv), tex(fract(uv * 3.0)), step(0.5, uK)); }""")
fx("split_color4", "Color Grid", "Split", """
vec3 fx(vec2 uv) { vec2 q = floor(uv * 2.0); vec3 c = tex(fract(uv * 2.0)); vec3 t = hue((q.x + q.y * 2.0) * 0.25); return mix(tex(uv), overlayB(c, t), step(0.5, uK)); }""")
fx("split_mirror4", "Mirror Quad", "Split", """
vec3 fx(vec2 uv) { vec2 u = abs(uv - 0.5) * 2.0; return mix(tex(uv), tex(u * 0.5 + 0.25), step(0.5, uK)); }""")
fx("multi_screen", "Multi Screen", "Split", """
vec3 fx(vec2 uv) { float n = floor(mod(uTime * 2.0, 3.0)) + 1.0; return mix(tex(uv), tex(fract(uv * n)), step(0.5, uK)); }""")
fx("clone_shift", "Clone Shift", "Split", """
vec3 fx(vec2 uv) { vec3 a = tex(uv); vec3 b = tex(uv + vec2(0.25, 0.0)); vec3 d = tex(uv - vec2(0.25, 0.0)); return mix(a, max(a, max(b, d) * 0.6), uK); }""")

# ---------------- Motion
fx("handheld", "Handheld", "Motion", """
vec3 fx(vec2 uv) { vec2 o = (vec2(fbm(vec2(uTime * 0.8, 0.0)), fbm(vec2(0.0, uTime * 0.8))) - 0.5) * 0.04 * uK; float a = (fbm(vec2(uTime * 0.6, 5.0)) - 0.5) * 0.03 * uK; return tex(fromC(rot2(toC(zoomUv(uv, 1.06)), a)) + o); }""")
fx("earthquake", "Earthquake", "Motion", """
vec3 fx(vec2 uv) { vec2 o = vec2(hash1(floor(uTime * 30.0)) - 0.5, hash1(floor(uTime * 30.0) + 3.0) - 0.5) * 0.04 * uK; return tex(zoomUv(uv, 1.05) + o); }""")
fx("swing", "Swing", "Motion", """
vec3 fx(vec2 uv) { float a = sin(uTime * 2.5) * 0.08 * uK; return tex(fromC(rot2(toC(zoomUv(uv, 1.12)), a))); }""")
fx("rotate_360", "Rotate 360", "Motion", """
vec3 fx(vec2 uv) { float a = uProg * TAU * uK; vec2 u = fromC(rot2(toC(uv), a)); return (u.x < 0.0 || u.x > 1.0 || u.y < 0.0 || u.y > 1.0) ? vec3(0.0) : tex(u); }""")
fx("bounce", "Bounce", "Motion", """
vec3 fx(vec2 uv) { float b = abs(sin(uTime * 4.0)) * 0.06 * uK; return tex(zoomUv(uv - vec2(0.0, b), 1.08)); }""")
fx("slide_loop", "Infinite Slide", "Motion", """
vec3 fx(vec2 uv) { return mix(tex(uv), texMir(uv + vec2(uTime * 0.25, 0.0)), uK); }""")
fx("zoom_in_slow", "Slow Zoom In", "Motion", """
vec3 fx(vec2 uv) { return tex(zoomUv(uv, 1.0 + 0.3 * uProg * uK)); }""")
fx("zoom_out_slow", "Slow Zoom Out", "Motion", """
vec3 fx(vec2 uv) { return tex(zoomUv(uv, 1.0 + 0.3 * (1.0 - uProg) * uK)); }""")
fx("heartbeat", "Heartbeat", "Motion", """
vec3 fx(vec2 uv) { float t = fract(uTime * 1.2); float b = exp(-t * 10.0) + exp(-abs(t - 0.25) * 14.0) * 0.6; vec3 c = tex(zoomUv(uv, 1.0 + 0.08 * b * uK)); return mix(c, c * vec3(1.2, 0.8, 0.8), b * 0.4 * uK); }""")
fx("drunk", "Dizzy", "Motion", """
vec3 fx(vec2 uv) { vec2 o = vec2(sin(uTime * 1.3), cos(uTime * 1.1)) * 0.02 * uK; vec3 a = tex(fromC(rot2(toC(uv), sin(uTime) * 0.05 * uK)) + o); vec3 b = tex(uv - o); return mix(a, b, 0.35); }""")
