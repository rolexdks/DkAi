float safeS(float a, float b, float x) { float d = b - a; d = abs(d) < 1e-5 ? 1e-5 : d; float t = clamp((x - a) / d, 0.0, 1.0); return t * t * (3.0 - 2.0 * t); }
// horizontal centre + width of the person on row y (16 taps)
vec2 bodyRow(float y) { float s = 0.0; float n = 0.0; for (int i = 0; i < 16; i++) { float x = (float(i) + 0.5) / 16.0; float b = body(vec2(x, y)); s += x * b; n += b; } return vec2(n > 0.01 ? s / n : 0.5, n / 16.0); }
// top of the head: highest row (of 12) that has any body pixels
float bodyTop() { float t = 0.0; for (int i = 0; i < 12; i++) { float y = 0.97 - float(i) * 0.06; float b = bodyRow(y).y; t = (t < 0.01 && b > 0.02) ? y : t; } return t < 0.01 ? 0.9 : t; }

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
}
