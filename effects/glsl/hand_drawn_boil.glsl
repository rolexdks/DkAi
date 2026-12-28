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
    float t = floor(uTime * 8.0);
    vec2 o = (vec2(noise(uv * 12.0 + t * 7.3), noise(uv * 12.0 + t * 3.1 + 5.0)) - 0.5) * 0.008 * uK;
    vec3 c = tex(uv + o);
    float e = smoothstep(0.3, 0.6, edges(uv + o, 1.3));
    return c * (1.0 - e * 0.6 * uK);
}
