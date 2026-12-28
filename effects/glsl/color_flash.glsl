float safeS(float a, float b, float x) { float d = b - a; d = abs(d) < 1e-5 ? (d < 0.0 ? -1e-5 : 1e-5) : d; float t = clamp((x - a) / d, 0.0, 1.0); return t * t * (3.0 - 2.0 * t); }

vec3 fx(vec2 uv) {
    float t = floor(uTime * 2.0); float ph = fract(uTime * 2.0);
    float k = exp(-ph * 7.0) * uK;
    return mix(tex(uv), hue(hash1(t) * 0.9), k * 0.75);
}
