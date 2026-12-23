P = []
def px(id, name, group, code, ms=5000): P.append(dict(id=id, name=name, group=group, code=code, ms=ms))

# ---------------- Photo motion (make a still photo move)
px("ph_kenburns_in", "Ken Burns In", "Motion", """
vec3 fx(vec2 uv) { float z = 1.0 + 0.25 * uK * smoothstep(0.0, 1.0, uProg); return tex(zoomUv(uv, z) + vec2(0.04, 0.02) * uProg * uK); }""")
px("ph_kenburns_out", "Ken Burns Out", "Motion", """
vec3 fx(vec2 uv) { float z = 1.0 + 0.25 * uK * (1.0 - smoothstep(0.0, 1.0, uProg)); return tex(zoomUv(uv, z)); }""")
px("ph_pan_left", "Pan Left", "Motion", """
vec3 fx(vec2 uv) { float z = 1.0 + 0.2 * uK; return tex(zoomUv(uv, z) + vec2(mix(0.08, -0.08, uProg) * uK, 0.0)); }""")
px("ph_pan_right", "Pan Right", "Motion", """
vec3 fx(vec2 uv) { float z = 1.0 + 0.2 * uK; return tex(zoomUv(uv, z) + vec2(mix(-0.08, 0.08, uProg) * uK, 0.0)); }""")
px("ph_pan_up", "Pan Up", "Motion", """
vec3 fx(vec2 uv) { float z = 1.0 + 0.2 * uK; return tex(zoomUv(uv, z) + vec2(0.0, mix(-0.08, 0.08, uProg) * uK)); }""")
px("ph_3d_zoom", "3D Zoom", "Motion", """
vec3 fx(vec2 uv) {
    vec2 p = toC(uv);
    float z = 1.0 + 0.2 * uK * uProg;
    float tilt = sin(uProg * PI) * 0.05 * uK;
    p.x *= 1.0 + p.y * tilt; p.y *= 1.0 - p.x * tilt * 0.5;
    return tex(fromC(p / z));
}""")
px("ph_parallax", "Parallax", "Motion", """
vec3 fx(vec2 uv) {
    vec2 p = toC(uv);
    float depth = smoothstep(0.7, 0.0, length(p));
    vec2 off = vec2(sin(uTime * 0.8), cos(uTime * 0.6) * 0.5) * 0.03 * uK * depth;
    return tex(zoomUv(uv, 1.08) + off);
}""")
px("ph_breathe", "Breathe", "Motion", """
vec3 fx(vec2 uv) { return tex(zoomUv(uv, 1.05 + 0.04 * sin(uTime * 2.0) * uK)); }""")
px("ph_rotate_zoom", "Spin Zoom", "Motion", """
vec3 fx(vec2 uv) { float a = uProg * 0.15 * uK; return tex(fromC(rot2(toC(zoomUv(uv, 1.15 + 0.15 * uProg * uK)), a))); }""")
px("ph_shake_in", "Shake In", "Motion", """
vec3 fx(vec2 uv) { float k = exp(-uProg * 6.0) * uK; vec2 o = vec2(sin(uTime * 60.0), cos(uTime * 53.0)) * 0.03 * k; return tex(zoomUv(uv, 1.05 + 0.2 * k) + o); }""")
px("ph_flip_card", "Card Flip", "Motion", """
vec3 fx(vec2 uv) {
    float a = (1.0 - smoothstep(0.0, 0.4, uProg)) * PI * 0.5 * uK;
    float s = cos(a);
    vec2 p = uv - 0.5; p.x /= max(s, 0.01); p.y *= 1.0 + p.x * sin(a) * 0.3;
    vec2 u = p + 0.5;
    return (u.x < 0.0 || u.x > 1.0 || u.y < 0.0 || u.y > 1.0) ? vec3(0.0) : tex(u);
}""")
px("ph_drop_in", "Drop In", "Motion", """
vec3 fx(vec2 uv) {
    float t = smoothstep(0.0, 0.35, uProg);
    float y = (1.0 - t) * 1.2 - sin(t * PI) * 0.05;
    vec2 u = uv - vec2(0.0, y * uK);
    return (u.y < 0.0 || u.y > 1.0) ? vec3(0.0) : tex(u);
}""")

# ---------------- Photo art
px("ph_oil", "Oil Paint", "Art", """
vec3 fx(vec2 uv) {
    vec3 m0 = vec3(0.0); vec3 m1 = vec3(0.0); vec3 s0 = vec3(0.0); vec3 s1 = vec3(0.0);
    vec2 d = 1.5 / uRes;
    for (int j = -3; j <= 0; j++) for (int i = -3; i <= 0; i++) { vec3 c = tex(uv + vec2(float(i), float(j)) * d); m0 += c; s0 += c * c; }
    for (int j = 0; j <= 3; j++) for (int i = 0; i <= 3; i++) { vec3 c = tex(uv + vec2(float(i), float(j)) * d); m1 += c; s1 += c * c; }
    m0 /= 16.0; m1 /= 16.0; s0 = abs(s0 / 16.0 - m0 * m0); s1 = abs(s1 / 16.0 - m1 * m1);
    vec3 o = (s0.r + s0.g + s0.b < s1.r + s1.g + s1.b) ? m0 : m1;
    return mix(tex(uv), o, uK);
}""")
px("ph_watercolor", "Watercolor", "Art", """
vec3 fx(vec2 uv) {
    vec2 w = (vec2(fbm(uv * 10.0), fbm(uv * 10.0 + 3.0)) - 0.5) * 0.01;
    vec3 c = blur(uv + w, 3.0);
    c = floor(c * 6.0 + 0.5) / 6.0;
    c = mix(c, vec3(1.0), 0.12) * (0.92 + 0.08 * fbm(uv * 60.0));
    float e = smoothstep(0.3, 0.7, edges(uv, 2.0));
    return mix(tex(uv), c * (1.0 - e * 0.3), uK);
}""")
px("ph_sketch_color", "Color Sketch", "Art", """
vec3 fx(vec2 uv) { float e = smoothstep(0.05, 0.4, edges(uv, 1.0)); vec3 c = mix(tex(uv), vec3(1.0), 0.55); return mix(tex(uv), c * (1.0 - e), uK); }""")
px("ph_charcoal", "Charcoal", "Art", """
vec3 fx(vec2 uv) { float e = edges(uv, 1.5); float l = luma(tex(uv)); float s = clamp(1.0 - e * 1.5 - (1.0 - l) * 0.4, 0.0, 1.0) * (0.85 + 0.15 * noise(uv * uRes * 0.5)); return mix(tex(uv), vec3(s), uK); }""")
px("ph_mosaic", "Mosaic", "Art", """
vec3 fx(vec2 uv) {
    vec2 g = uv * vec2(asp(), 1.0) * mix(80.0, 25.0, uK);
    vec2 id = floor(g); vec2 f = fract(g);
    vec3 c = tex((id + 0.5) / (vec2(asp(), 1.0) * mix(80.0, 25.0, uK)));
    float b = smoothstep(0.0, 0.08, min(min(f.x, f.y), min(1.0 - f.x, 1.0 - f.y)));
    return c * mix(0.6, 1.0, b);
}""")
px("ph_crystal", "Crystal", "Art", """
vec3 fx(vec2 uv) {
    vec2 g = uv * vec2(asp(), 1.0) * 12.0; vec2 id = floor(g); vec2 f = fract(g);
    float md = 9.0; vec2 mc = vec2(0.0);
    for (int j = -1; j <= 1; j++) for (int i = -1; i <= 1; i++) { vec2 o = vec2(float(i), float(j)); vec2 r = o + vec2(hash(id + o), hash(id + o + 7.0)) - f; float d = dot(r, r); if (d < md) { md = d; mc = id + o + vec2(hash(id + o), hash(id + o + 7.0)); } }
    vec3 c = tex(mc / (vec2(asp(), 1.0) * 12.0));
    return mix(tex(uv), c, uK);
}""")
px("ph_duotone", "Duotone", "Art", """
vec3 fx(vec2 uv) { float l = luma(tex(uv)); vec3 d = mix(vec3(0.15, 0.05, 0.4), vec3(1.0, 0.55, 0.3), l); return mix(tex(uv), d, uK); }""")
px("ph_neon_art", "Neon Art", "Art", """
vec3 fx(vec2 uv) { float e = smoothstep(0.1, 0.5, edges(uv, 1.5)); vec3 n = hue(uv.x + uv.y + uTime * 0.1) * e * 1.5; return mix(tex(uv), n, uK); }""")
px("ph_emboss", "Emboss", "Art", """
vec3 fx(vec2 uv) { vec2 d = 1.5 / uRes; float l = luma(tex(uv - d)) - luma(tex(uv + d)); return mix(tex(uv), vec3(0.5 + l * 2.0), uK); }""")
px("ph_thermal", "Thermal Cam", "Art", """
vec3 fx(vec2 uv) { float l = luma(tex(uv)); vec3 h = mix(mix(vec3(0.0, 0.0, 0.4), vec3(0.9, 0.0, 0.5), smoothstep(0.0, 0.4, l)), mix(vec3(1.0, 0.5, 0.0), vec3(1.0, 1.0, 0.6), smoothstep(0.6, 1.0, l)), smoothstep(0.35, 0.65, l)); return mix(tex(uv), h, uK); }""")
px("ph_negative", "Negative", "Art", """
vec3 fx(vec2 uv) { return mix(tex(uv), 1.0 - tex(uv), uK); }""")

# ---------------- Photo vintage / look
px("ph_vintage", "Vintage Photo", "Vintage", """
vec3 fx(vec2 uv) { vec3 c = tex(uv); vec3 v = c * vec3(1.0, 0.92, 0.75) + vec3(0.08, 0.05, 0.0); v = (v - 0.5) * 0.85 + 0.5; v *= 1.0 - smoothstep(0.4, 1.0, length(toC(uv))) * 0.5; v += (hash(uv * uRes) - 0.5) * 0.06; return mix(c, v, uK); }""")
px("ph_old_paper", "Old Paper", "Vintage", """
vec3 fx(vec2 uv) { vec3 c = tex(uv); float l = luma(c); vec3 paper = vec3(0.93, 0.85, 0.68) * (0.85 + 0.15 * fbm(uv * 8.0)); vec3 o = paper * mix(0.35, 1.0, l); o *= 1.0 - smoothstep(0.45, 1.0, length(toC(uv))) * 0.4; return mix(c, o, uK); }""")
px("ph_instant", "Instant Film", "Vintage", """
vec3 fx(vec2 uv) { vec3 c = tex(uv); vec3 v = (c - 0.5) * 0.9 + 0.5; v = v * vec3(1.03, 1.0, 0.92) + vec3(0.03, 0.03, 0.06); v = mix(vec3(luma(v)), v, 0.85); return mix(c, v, uK); }""")
px("ph_kodak", "Warm Film", "Vintage", """
vec3 fx(vec2 uv) { vec3 c = tex(uv); vec3 v = c * vec3(1.08, 1.02, 0.88); v = (v - 0.5) * 1.08 + 0.5; v += (hash(uv * uRes) - 0.5) * 0.05; return mix(c, v, uK); }""")
px("ph_hdr", "HDR", "Vintage", """
vec3 fx(vec2 uv) { vec3 c = tex(uv); vec3 b = bigBlur(uv, 12.0); vec3 h = c + (c - b) * 1.5; h = mix(vec3(luma(h)), h, 1.25); return mix(c, clamp(h, 0.0, 1.0), uK); }""")
px("ph_dreamy_glow", "Portrait Glow", "Vintage", """
vec3 fx(vec2 uv) { vec3 c = tex(uv); vec3 b = bigBlur(uv, 8.0); vec3 g = screenB(c, b * 0.35) * vec3(1.03, 1.0, 0.98); return mix(c, g, uK); }""")
px("ph_light_rays", "Window Light", "Vintage", """
vec3 fx(vec2 uv) { vec3 c = tex(uv); float r = step(0.5, fract((uv.x * 0.7 + uv.y) * 6.0)) * smoothstep(1.2, 0.2, length(uv - vec2(1.0, 1.0))); return mix(c, screenB(c, vec3(1.0, 0.85, 0.6) * r * 0.5), uK); }""")
