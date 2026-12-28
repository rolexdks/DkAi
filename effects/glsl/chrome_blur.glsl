float safeS(float a, float b, float x) { float d = b - a; d = abs(d) < 1e-5 ? (d < 0.0 ? -1e-5 : 1e-5) : d; float t = clamp((x - a) / d, 0.0, 1.0); return t * t * (3.0 - 2.0 * t); }

vec3 fx(vec2 uv) {
    vec3 b = bigBlur(uv, 14.0 * uK);
    float l = luma(b);
    vec3 chrome = vec3(0.55 + 0.45 * sin(l * 9.0 + 0.6)) * vec3(0.92, 0.97, 1.05);
    return mix(tex(uv), chrome, 0.85 * uK);
}
