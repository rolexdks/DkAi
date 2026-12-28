float safeS(float a, float b, float x) { float d = b - a; d = abs(d) < 1e-5 ? (d < 0.0 ? -1e-5 : 1e-5) : d; float t = clamp((x - a) / d, 0.0, 1.0); return t * t * (3.0 - 2.0 * t); }

vec3 fx(vec2 uv) {
    float s = uv.x + uv.y - 1.0;
    vec2 q = s < 0.0 ? uv + vec2(0.18, 0.0) : uv - vec2(0.18, 0.0);
    vec3 o = s < 0.0 ? tex(q) : vec3(luma(tex(q))) * vec3(1.0, 0.9, 0.8);
    float line = safeS(0.006, 0.0, abs(s) / 1.414);
    return mix(tex(uv), o + line, uK);
}
