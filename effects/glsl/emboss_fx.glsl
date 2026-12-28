float safeS(float a, float b, float x) { float d = b - a; d = abs(d) < 1e-5 ? (d < 0.0 ? -1e-5 : 1e-5) : d; float t = clamp((x - a) / d, 0.0, 1.0); return t * t * (3.0 - 2.0 * t); }

vec3 fx(vec2 uv) {
    vec2 d = 1.5 / uRes;
    float e = luma(tex(uv - d)) - luma(tex(uv + d));
    vec3 o = vec3(0.5 + e * 2.5);
    return mix(tex(uv), o, uK);
}
