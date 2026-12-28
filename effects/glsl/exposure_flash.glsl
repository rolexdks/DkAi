float safeS(float a, float b, float x) { float d = b - a; d = abs(d) < 1e-5 ? (d < 0.0 ? -1e-5 : 1e-5) : d; float t = clamp((x - a) / d, 0.0, 1.0); return t * t * (3.0 - 2.0 * t); }

vec3 fx(vec2 uv) {
    float ph = fract(uTime * 0.8); float k = exp(-ph * 5.0) * uK;
    vec3 c = tex(uv);
    return min(c * (1.0 + k * 2.5) + k * 0.25, vec3(1.0));
}
