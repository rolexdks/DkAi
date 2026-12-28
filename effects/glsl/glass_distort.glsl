float safeS(float a, float b, float x) { float d = b - a; d = abs(d) < 1e-5 ? (d < 0.0 ? -1e-5 : 1e-5) : d; float t = clamp((x - a) / d, 0.0, 1.0); return t * t * (3.0 - 2.0 * t); }

vec3 fx(vec2 uv) {
    vec2 g = uv * vec2(asp(), 1.0) * 7.0;
    vec2 n = vec2(noise(g + 1.7), noise(g + 9.1)) - 0.5;
    vec2 q = uv + n * 0.05 * uK;
    return tex(q) + pow(max(0.0, n.x + n.y), 3.0) * 0.6 * uK;
}
