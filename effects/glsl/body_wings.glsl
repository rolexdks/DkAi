float safeS(float a, float b, float x) { float d = b - a; d = abs(d) < 1e-5 ? 1e-5 : d; float t = clamp((x - a) / d, 0.0, 1.0); return t * t * (3.0 - 2.0 * t); }
// horizontal centre + width of the person on row y (16 taps)
vec2 bodyRow(float y) { float s = 0.0; float n = 0.0; for (int i = 0; i < 16; i++) { float x = (float(i) + 0.5) / 16.0; float b = body(vec2(x, y)); s += x * b; n += b; } return vec2(n > 0.01 ? s / n : 0.5, n / 16.0); }
// top of the head: highest row (of 12) that has any body pixels
float bodyTop() { float t = 0.0; for (int i = 0; i < 12; i++) { float y = 0.97 - float(i) * 0.06; float b = bodyRow(y).y; t = (t < 0.01 && b > 0.02) ? y : t; } return t < 0.01 ? 0.9 : t; }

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
            wing = max(wing, safeS(1.0, 0.85, e) * step(0.0, q.x));
        }
    }
    wing *= (1.0 - body(uv)) * safeS(0.05, 0.1, abs(uv.x - cx) * asp()) * step(uv.y, top + 0.02);
    vec3 wc = mix(vec3(1.0), vec3(1.0, 0.95, 0.8), uv.y);
    float glow = bodyEdge(uv, 20.0) * 0.3;
    return mix(c, wc, wing * 0.9 * uK) + vec3(1.0, 0.95, 0.8) * glow * uK;
}
