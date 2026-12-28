float safeS(float a, float b, float x) { float d = b - a; d = abs(d) < 1e-5 ? 1e-5 : d; float t = clamp((x - a) / d, 0.0, 1.0); return t * t * (3.0 - 2.0 * t); }
// horizontal centre + width of the person on row y (16 taps)
vec2 bodyRow(float y) { float s = 0.0; float n = 0.0; for (int i = 0; i < 16; i++) { float x = (float(i) + 0.5) / 16.0; float b = body(vec2(x, y)); s += x * b; n += b; } return vec2(n > 0.01 ? s / n : 0.5, n / 16.0); }
// top of the head: highest row (of 12) that has any body pixels
float bodyTop() { float t = 0.0; for (int i = 0; i < 12; i++) { float y = 0.97 - float(i) * 0.06; float b = bodyRow(y).y; t = (t < 0.01 && b > 0.02) ? y : t; } return t < 0.01 ? 0.9 : t; }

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
}
