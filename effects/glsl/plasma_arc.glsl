float safeS(float a, float b, float x) { float d = b - a; d = abs(d) < 1e-5 ? (d < 0.0 ? -1e-5 : 1e-5) : d; float t = clamp((x - a) / d, 0.0, 1.0); return t * t * (3.0 - 2.0 * t); }

vec3 fx(vec2 uv) {
    vec2 p = toC(uv); float a = asp();
    float y = sin(p.x * 9.0 + uTime * 7.0) * 0.06 + (noise(vec2(p.x * 14.0, uTime * 9.0)) - 0.5) * 0.12;
    float d = abs(p.y - y + 0.25);
    float arc = safeS(0.012, 0.0, d) * 1.5 + exp(-d * 40.0) * 0.6;
    float y2 = sin(p.x * 7.0 - uTime * 6.0) * 0.08 + (noise(vec2(p.x * 11.0, uTime * 8.0 + 9.0)) - 0.5) * 0.12;
    float d2 = abs(p.y - y2 - 0.22);
    arc += safeS(0.01, 0.0, d2) * 1.2 + exp(-d2 * 40.0) * 0.5;
    return tex(uv) * (1.0 - 0.3 * uK) + vec3(0.55, 0.35, 1.0) * arc * uK;
}
