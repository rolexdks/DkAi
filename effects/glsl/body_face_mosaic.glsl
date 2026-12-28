float safeS(float a, float b, float x) { float d = b - a; d = abs(d) < 1e-5 ? 1e-5 : d; float t = clamp((x - a) / d, 0.0, 1.0); return t * t * (3.0 - 2.0 * t); }
// horizontal centre + width of the person on row y (16 taps)
vec2 bodyRow(float y) { float s = 0.0; float n = 0.0; for (int i = 0; i < 16; i++) { float x = (float(i) + 0.5) / 16.0; float b = body(vec2(x, y)); s += x * b; n += b; } return vec2(n > 0.01 ? s / n : 0.5, n / 16.0); }
// top of the head: highest row (of 12) that has any body pixels
float bodyTop() { float t = 0.0; for (int i = 0; i < 12; i++) { float y = 0.97 - float(i) * 0.06; float b = bodyRow(y).y; t = (t < 0.01 && b > 0.02) ? y : t; } return t < 0.01 ? 0.9 : t; }

vec3 fx(vec2 uv) {
    float top = bodyTop();
    float cx = bodyRow(top - 0.1).x;
    // head = person pixels near the top, close to the head centre line
    float headBand = safeS(top - 0.33, top - 0.29, uv.y) * safeS(top - 0.02, top - 0.06, uv.y);
    float nearCx = safeS(0.13, 0.09, abs(uv.x - cx) * asp());
    float m = body(uv) * headBand * nearCx;
    vec2 cell = vec2(10.0 + 14.0 * uK) / uRes;
    vec3 px = tex((floor(uv / cell) + 0.5) * cell);
    return mix(tex(uv), px, step(0.5, m) * step(0.05, uK));
}
