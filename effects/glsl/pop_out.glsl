vec3 bg2(vec2 uv) { return bigBlur(uv, 26.0) * 0.35; }
bool in01(vec2 u) { return u.x >= 0.0 && u.x <= 1.0 && u.y >= 0.0 && u.y <= 1.0; }
float backOut(float t) { float s = 1.70158; t -= 1.0; return t * t * ((s + 1.0) * t + s) + 1.0; }
float elasticOut(float t) { return t <= 0.0 ? 0.0 : (t >= 1.0 ? 1.0 : pow(2.0, -10.0 * t) * sin((t * 10.0 - 0.75) * TAU / 3.0) + 1.0); }
float bounceO(float t) {
    if (t < 1.0 / 2.75) return 7.5625 * t * t;
    if (t < 2.0 / 2.75) { t -= 1.5 / 2.75; return 7.5625 * t * t + 0.75; }
    if (t < 2.5 / 2.75) { t -= 2.25 / 2.75; return 7.5625 * t * t + 0.9375; }
    t -= 2.625 / 2.75; return 7.5625 * t * t + 0.984375;
}

vec3 fx(vec2 uv) {
    float t = clamp((uProg - 0.7) / 0.3, 0.0, 1.0); float s = max(0.001, 1.0 - backOut(t) * 1.0 + 0.0);
    s = t <= 0.0 ? 1.0 : max(0.001, 1.0 + 0.15 * sin(t * PI) - t);
    vec2 u = (uv - 0.5) / s + 0.5;
    return in01(u) ? tex(u) : bg2(uv) * (1.0 - t);
}
