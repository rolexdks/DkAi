float safeS(float a, float b, float x) { float d = b - a; d = abs(d) < 1e-5 ? 1e-5 : d; float t = clamp((x - a) / d, 0.0, 1.0); return t * t * (3.0 - 2.0 * t); }
// horizontal centre + width of the person on row y (16 taps)
vec2 bodyRow(float y) { float s = 0.0; float n = 0.0; for (int i = 0; i < 16; i++) { float x = (float(i) + 0.5) / 16.0; float b = body(vec2(x, y)); s += x * b; n += b; } return vec2(n > 0.01 ? s / n : 0.5, n / 16.0); }
// top of the head: highest row (of 12) that has any body pixels
float bodyTop() { float t = 0.0; for (int i = 0; i < 12; i++) { float y = 0.97 - float(i) * 0.06; float b = bodyRow(y).y; t = (t < 0.01 && b > 0.02) ? y : t; } return t < 0.01 ? 0.9 : t; }

vec3 fx(vec2 uv) {
    vec2 j = (vec2(noise(uv * 60.0 + floor(uTime * 8.0)), noise(uv * 60.0 - floor(uTime * 8.0) + 3.0)) - 0.5) * 0.006;
    float e1 = bodyEdge(uv + j, 3.0);
    float e2 = bodyEdge(uv - j * 1.5, 2.0);
    float line = clamp(e1 + e2 * 0.7, 0.0, 1.0);
    float inner = safeS(0.15, 0.5, edges(uv, 1.0)) * body(uv) * 0.6;
    vec3 paper = mix(tex(uv), vec3(0.96, 0.95, 0.92), 0.35 * uK);
    return mix(paper, vec3(0.08), clamp(line + inner, 0.0, 1.0) * uK);
}
