float safeS(float a, float b, float x) { float d = b - a; d = abs(d) < 1e-5 ? (d < 0.0 ? -1e-5 : 1e-5) : d; float t = clamp((x - a) / d, 0.0, 1.0); return t * t * (3.0 - 2.0 * t); }

vec3 fx(vec2 uv) {
    float k = 0.3 * uK * (0.5 + 0.5 * sin(uTime * 0.8));
    float w = 1.0 - k * uv.y;
    vec2 q = vec2(0.5 + (uv.x - 0.5) / w, uv.y);
    if (q.x < 0.0 || q.x > 1.0) return vec3(0.05);
    return tex(q);
}
