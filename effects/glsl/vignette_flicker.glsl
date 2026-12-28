float safeS(float a, float b, float x) { float d = b - a; d = abs(d) < 1e-5 ? (d < 0.0 ? -1e-5 : 1e-5) : d; float t = clamp((x - a) / d, 0.0, 1.0); return t * t * (3.0 - 2.0 * t); }

vec3 fx(vec2 uv) {
    float f = 0.7 + 0.3 * hash1(floor(uTime * 14.0));
    return tex(uv) * mix(1.0, safeS(0.95 * f + 0.1, 0.2, length(toC(uv))), 0.8 * uK) * (0.92 + 0.08 * f);
}
