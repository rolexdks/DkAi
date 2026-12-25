from fx_video1 import fx, E

# ---------------- 3D (real perspective maths, no models: tiny GLSL downloaded on demand)
# plane3d(uv, yaw, pitch, roll, dist): screen uv -> uv on a picture plane rotated in 3D.
# Returns (-1,-1) when the ray misses the plane. Shared by the effects below.
P3 = """
vec2 plane3d(vec2 uv, float yaw, float pitch, float roll, float dist) {
    vec2 p = toC(uv);
    vec3 d = vec3(p, 1.6);
    float cy = cos(yaw); float sy = sin(yaw); float cp = cos(pitch); float sp = sin(pitch);
    vec3 n = vec3(sy * cp, -sp, cy * cp);
    vec3 ax = vec3(cy, 0.0, -sy);
    vec3 ay = cross(n, ax);
    vec3 c0 = vec3(0.0, 0.0, 1.6 * dist);
    float den = dot(n, d);
    if (abs(den) < 1e-4) return vec2(-1.0);
    float t = dot(n, c0) / den;
    if (t <= 0.0) return vec2(-1.0);
    vec3 h = d * t - c0;
    vec2 q = rot2(vec2(dot(h, ax), dot(h, ay)), roll);
    return fromC(q);
}
bool inside(vec2 u) { return u.x >= 0.0 && u.x <= 1.0 && u.y >= 0.0 && u.y <= 1.0; }
vec3 back3d(vec2 uv) { return bigBlur(uv, 28.0) * 0.28; }
"""

def fx3(id, name, code, ms=3000):
    fx(id, name, "3D", P3 + code, ms)

fx3("d3_swing", "3D Swing", """
vec3 fx(vec2 uv) {
    float a = sin(uTime * 1.3) * 0.55 * uK;
    vec2 u = plane3d(uv, a, 0.0, 0.0, 1.12);
    if (!inside(u)) return back3d(uv);
    return tex(u) * (1.0 - abs(a) * 0.35 * (u.x - 0.5) * sign(a) - 0.05);
}""")
fx3("d3_tilt", "3D Tilt", """
vec3 fx(vec2 uv) {
    float a = sin(uTime * 1.1) * 0.45 * uK;
    vec2 u = plane3d(uv, 0.0, a, 0.0, 1.12);
    if (!inside(u)) return back3d(uv);
    return tex(u) * (1.0 - 0.25 * abs(a));
}""")
fx3("d3_float", "3D Float", """
vec3 fx(vec2 uv) {
    float y = sin(uTime * 1.2) * 0.25 * uK; float x = cos(uTime * 0.9) * 0.3 * uK;
    vec2 u = plane3d(uv, x, y, sin(uTime * 0.7) * 0.05 * uK, 1.18);
    if (!inside(u)) return back3d(uv);
    vec3 c = tex(u);
    float light = 0.9 + 0.2 * dot(normalize(vec2(x, y) + 1e-4), u - 0.5);
    return c * light;
}""")
fx3("d3_spin", "3D Spin", """
vec3 fx(vec2 uv) {
    float a = uTime * 2.2 * (0.4 + uK);
    vec2 u = plane3d(uv, a, 0.0, 0.0, 1.1);
    float facing = cos(a);
    if (!inside(u)) return back3d(uv);
    vec3 c = tex(vec2(facing < 0.0 ? 1.0 - u.x : u.x, u.y));
    return c * (0.45 + 0.55 * abs(facing));
}""")
fx3("d3_flip_card", "3D Card Flip", """
vec3 fx(vec2 uv) {
    float ph = fract(uTime * 0.45);
    float a = smoothstep(0.35, 0.65, ph) * PI * uK;
    vec2 u = plane3d(uv, 0.0, a, 0.0, 1.1);
    if (!inside(u)) return back3d(uv);
    vec3 c = tex(vec2(u.x, cos(a) < 0.0 ? 1.0 - u.y : u.y));
    return c * (0.5 + 0.5 * abs(cos(a)));
}""")
fx3("d3_cube", "3D Cube", """
vec3 fx(vec2 uv) {
    float a = mod(uTime * 0.9, 1.5708 * 2.0) * uK;
    a = mod(a, 1.5708);
    float ca = cos(a); float sa = sin(a);
    float tot = ca + sa;
    float X = uv.x * tot;
    float y0 = (uv.y - 0.5) * 1.15;
    if (X < ca) {
        float fx2 = X / max(ca, 1e-3); float hs = mix(1.0 - 0.3 * sa, 1.0, fx2);
        vec2 s = vec2(fx2, y0 / hs + 0.5);
        return inside(s) ? tex(s) * (1.0 - 0.5 * sa) : back3d(uv);
    }
    float tx = (X - ca) / max(sa, 1e-3); float hs = mix(1.0, 1.0 - 0.3 * ca, tx);
    vec2 s = vec2(tx, y0 / hs + 0.5);
    return inside(s) ? tex(s) * (1.0 - 0.5 * ca) : back3d(uv);
}""")
fx3("d3_parallax", "3D Parallax", """
vec3 fx(vec2 uv) {
    vec2 m = vec2(sin(uTime * 0.9), cos(uTime * 0.7)) * 0.025 * uK;
    float depth = luma(blur(uv, 6.0));
    vec2 u = zoomUv(uv, 1.08) + m * (depth - 0.5) * 2.0;
    return tex(u);
}""")
fx3("d3_dolly", "Dolly Zoom (Vertigo)", """
vec3 fx(vec2 uv) {
    float k = 0.5 + 0.5 * sin(uTime * 1.2);
    float depth = 1.0 - smoothstep(0.0, 0.55, length(toC(uv)));
    float z = 1.0 + 0.25 * uK * k * (1.0 - depth * 1.6);
    return tex(zoomUv(uv, max(z, 0.6)));
}""")
fx3("d3_anaglyph", "3D Glasses (Red/Cyan)", """
vec3 fx(vec2 uv) {
    float o = 0.012 * uK * (1.0 + 0.3 * sin(uTime * 2.0));
    float r = luma(tex(uv + vec2(o, 0.0)));
    vec3 cy = tex(uv - vec2(o, 0.0));
    return mix(tex(uv), vec3(r, cy.g, cy.b), uK);
}""")
fx3("d3_tunnel", "3D Tunnel", """
vec3 fx(vec2 uv) {
    vec2 p = toC(uv);
    float r = length(p); float a = atan(p.y, p.x);
    vec2 t = vec2(a / TAU + 0.5, 0.25 / max(r, 0.05) + uTime * 0.4);
    vec3 tun = texMir(t) * smoothstep(0.0, 0.35, r);
    float center = 1.0 - smoothstep(0.18, 0.32, r);
    vec3 col = mix(tun, tex(zoomUv(uv, 1.8)), center);
    return mix(tex(uv), col, uK);
}""")
fx3("d3_globe", "3D Globe", """
vec3 fx(vec2 uv) {
    vec2 p = toC(uv) / 0.46;
    float r2 = dot(p, p);
    if (r2 > 1.0) return mix(tex(uv), back3d(uv), uK);
    float z = sqrt(1.0 - r2);
    vec2 s = vec2(atan(p.x, z) / PI + 0.5 + uTime * 0.08, asin(clamp(p.y, -1.0, 1.0)) / PI + 0.5);
    vec3 c = texMir(s);
    float light = 0.35 + 0.75 * max(0.0, dot(normalize(vec3(p, z)), normalize(vec3(-0.5, 0.5, 0.8))));
    float spec = pow(max(0.0, dot(normalize(vec3(p, z)), normalize(vec3(-0.35, 0.45, 0.82)))), 40.0) * 0.6;
    return mix(tex(uv), c * light + spec, uK);
}""")
fx3("d3_emboss_light", "3D Relief Light", """
vec3 fx(vec2 uv) {
    vec2 d = 1.5 / uRes;
    float hx = luma(tex(uv + vec2(d.x, 0.0))) - luma(tex(uv - vec2(d.x, 0.0)));
    float hy = luma(tex(uv + vec2(0.0, d.y))) - luma(tex(uv - vec2(0.0, d.y)));
    vec3 n = normalize(vec3(-hx * 6.0, -hy * 6.0, 1.0));
    vec3 L = normalize(vec3(cos(uTime), sin(uTime), 0.8));
    float sh = 0.55 + 0.6 * dot(n, L);
    return mix(tex(uv), tex(uv) * sh + pow(max(dot(reflect(-L, n), vec3(0, 0, 1)), 0.0), 20.0) * 0.4, uK);
}""")
fx3("d3_mirror_floor", "3D Mirror Floor", """
vec3 fx(vec2 uv) {
    float horizon = 0.34;
    if (uv.y >= horizon) {
        vec2 u = vec2((uv.x - 0.5) / 0.86 + 0.5, (uv.y - horizon) / (1.0 - horizon));
        return inside(u) ? mix(tex(uv), tex(u), uK) : mix(tex(uv), back3d(uv), uK);
    }
    float k = (horizon - uv.y) / horizon;
    float wob = sin(k * 40.0 - uTime * 3.0) * 0.004 * k;
    vec2 u = vec2((uv.x - 0.5) / (0.86 + 0.25 * k) + 0.5 + wob, k * 0.9);
    vec3 refl = inside(u) ? tex(u) * (0.55 - 0.45 * k) : vec3(0.0);
    return mix(tex(uv), refl, uK);
}""")
fx3("d3_split_panels", "3D Panels", """
vec3 fx(vec2 uv) {
    float i = floor(uv.x * 3.0);
    float a = sin(uTime * 1.6 - i * 0.9) * 0.6 * uK;
    vec2 loc = vec2(fract(uv.x * 3.0), uv.y);
    vec2 u = plane3d(loc, a, 0.0, 0.0, 1.15);
    if (!inside(u)) return back3d(uv);
    vec2 g = vec2((i + u.x) / 3.0, u.y);
    return tex(g) * (0.75 + 0.25 * cos(a));
}""")
fx3("d3_camera_shake", "3D Camera Shake", """
vec3 fx(vec2 uv) {
    float t = uTime * 7.0;
    float y = (noise(vec2(t, 1.0)) - 0.5) * 0.16 * uK; float p = (noise(vec2(t, 5.0)) - 0.5) * 0.12 * uK;
    vec2 u = plane3d(uv, y, p, (noise(vec2(t, 9.0)) - 0.5) * 0.05 * uK, 1.2);
    return inside(u) ? tex(u) : tex(clamp(u, 0.0, 1.0));
}""")
fx3("d3_zoom_through", "3D Zoom Through", """
vec3 fx(vec2 uv) {
    float ph = fract(uTime * 0.5);
    float z = 1.0 + pow(ph, 3.0) * 6.0 * uK;
    vec3 c = vec3(0.0);
    for (int i = 0; i < 8; i++) { float f = float(i) / 8.0; c += tex(zoomUv(uv, z * (1.0 + f * 0.06 * ph * uK))); }
    c /= 8.0;
    return mix(c, vec3(1.0), smoothstep(0.85, 1.0, ph) * 0.6 * uK);
}""")
