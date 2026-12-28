float safeS(float a, float b, float x) { float d = b - a; d = abs(d) < 1e-5 ? 1e-5 : d; float t = clamp((x - a) / d, 0.0, 1.0); return t * t * (3.0 - 2.0 * t); }
// horizontal centre + width of the person on row y (16 taps)
vec2 bodyRow(float y) { float s = 0.0; float n = 0.0; for (int i = 0; i < 16; i++) { float x = (float(i) + 0.5) / 16.0; float b = body(vec2(x, y)); s += x * b; n += b; } return vec2(n > 0.01 ? s / n : 0.5, n / 16.0); }
// top of the head: highest row (of 12) that has any body pixels
float bodyTop() { float t = 0.0; for (int i = 0; i < 12; i++) { float y = 0.97 - float(i) * 0.06; float b = bodyRow(y).y; t = (t < 0.01 && b > 0.02) ? y : t; } return t < 0.01 ? 0.9 : t; }

vec3 fx(vec2 uv) {
    float cx = bodyRow(0.1).x;
    vec3 c = tex(uv);
    float floorZone = safeS(0.42, 0.0, uv.y);
    vec2 p = vec2((uv.x - cx) * asp(), (uv.y - 0.04) * 3.0);
    float a = atan(p.y, p.x); float rr = length(p);
    float grow = clamp(uTime * 0.8, 0.0, 1.0) * 0.6 + 0.4;
    float cr = 0.0;
    for (int i = 0; i < 9; i++) { float fi = float(i); float ang = fi * 0.7 + hash1(fi) * 0.5; float w = abs(sin((a - ang) * 1.0 + fbm(vec2(rr * 6.0, fi)) * 1.2)); cr = max(cr, safeS(0.035, 0.0, w) * step(rr, grow * (0.5 + 0.5 * hash1(fi + 3.0)))); }
    float glow = cr * floorZone * (1.0 - body(uv));
    c = c * (1.0 - glow * 0.8 * uK) + vec3(1.0, 0.45, 0.05) * glow * 1.4 * uK;
    float dust = safeS(0.3, 0.0, uv.y) * fbm(uv * 8.0 + uTime) * 0.25 * (1.0 - body(uv));
    return c + vec3(0.6, 0.5, 0.4) * dust * uK;
}
