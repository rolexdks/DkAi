float safeS(float a, float b, float x) { float d = b - a; d = abs(d) < 1e-5 ? (d < 0.0 ? -1e-5 : 1e-5) : d; float t = clamp((x - a) / d, 0.0, 1.0); return t * t * (3.0 - 2.0 * t); }

vec3 fx(vec2 uv) {
    float s = 0.5 + 0.5 * sin(uv.y * uRes.y * 1.6);
    float roll = 0.06 * safeS(0.02, 0.0, abs(fract(uv.y - uTime * 0.2) - 0.5));
    return tex(uv) * mix(1.0, 0.65 + 0.35 * s, uK) + roll * uK;
}
