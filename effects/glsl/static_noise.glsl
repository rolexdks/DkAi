float safeS(float a, float b, float x) { float d = b - a; d = abs(d) < 1e-5 ? (d < 0.0 ? -1e-5 : 1e-5) : d; float t = clamp((x - a) / d, 0.0, 1.0); return t * t * (3.0 - 2.0 * t); }

vec3 fx(vec2 uv) {
    float n = hash(floor(uv * uRes * 0.5) + floor(uTime * 30.0) * 13.0);
    return mix(tex(uv), vec3(n), 0.55 * uK);
}
