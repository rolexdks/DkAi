float safeS(float a, float b, float x) { float d = b - a; d = abs(d) < 1e-5 ? (d < 0.0 ? -1e-5 : 1e-5) : d; float t = clamp((x - a) / d, 0.0, 1.0); return t * t * (3.0 - 2.0 * t); }

vec3 fx(vec2 uv) {
    float l = 1.0 - luma(tex(uv));
    float e = edges(uv, 1.5);
    vec3 x = vec3(0.55, 0.8, 1.0) * pow(l, 1.4) + vec3(0.7, 0.9, 1.0) * e * 0.8;
    return mix(tex(uv), x, uK);
}
