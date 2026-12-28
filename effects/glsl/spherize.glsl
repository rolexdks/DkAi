float safeS(float a, float b, float x) { float d = b - a; d = abs(d) < 1e-5 ? (d < 0.0 ? -1e-5 : 1e-5) : d; float t = clamp((x - a) / d, 0.0, 1.0); return t * t * (3.0 - 2.0 * t); }

vec3 fx(vec2 uv) {
    vec2 p = toC(uv); float r = length(p); float R = 0.5;
    if (r > R) return tex(uv) * (1.0 - 0.2 * uK);
    float z = sqrt(R * R - r * r) / R;
    vec2 q = mix(p, p * (1.0 - z * 0.5), uK);
    return tex(fromC(q)) * (0.85 + 0.15 * z);
}
