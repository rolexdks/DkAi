float safeS(float a, float b, float x) { float d = b - a; d = abs(d) < 1e-5 ? 1e-5 : d; float t = clamp((x - a) / d, 0.0, 1.0); return t * t * (3.0 - 2.0 * t); }
// horizontal centre + width of the person on row y (16 taps)
vec2 bodyRow(float y) { float s = 0.0; float n = 0.0; for (int i = 0; i < 16; i++) { float x = (float(i) + 0.5) / 16.0; float b = body(vec2(x, y)); s += x * b; n += b; } return vec2(n > 0.01 ? s / n : 0.5, n / 16.0); }
// top of the head: highest row (of 12) that has any body pixels
float bodyTop() { float t = 0.0; for (int i = 0; i < 12; i++) { float y = 0.97 - float(i) * 0.06; float b = bodyRow(y).y; t = (t < 0.01 && b > 0.02) ? y : t; } return t < 0.01 ? 0.9 : t; }

vec3 fx(vec2 uv) {
    float n = fbm(vec2(uv.x * 16.0, uv.y * 5.0 - uTime * 5.0));
    vec2 u = uv + vec2((n - 0.5) * 0.02, -n * 0.05);
    float g = clamp(bodyDil(u, 24.0) - body(uv), 0.0, 1.0) * (0.55 + 0.45 * n);
    float spikes = safeS(0.35, 0.75, n) * g;
    vec3 aura = mix(vec3(1.0, 0.7, 0.05), vec3(1.0, 1.0, 0.7), n) * (g * g * 0.35 + spikes * 0.9);
    float zap = step(0.93, noise(vec2(uTime * 12.0, uv.y * 30.0))) * g;
    vec3 c = tex(uv) * (1.0 - 0.25 * uK * (1.0 - body(uv)));
    return screenB(c, (aura + vec3(0.8, 0.9, 1.0) * zap) * 1.3 * uK) + vec3(1.0, 0.85, 0.3) * body(uv) * 0.08 * uK;
}
