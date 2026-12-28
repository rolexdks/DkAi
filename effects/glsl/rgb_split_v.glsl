float safeS(float a, float b, float x) { float d = b - a; d = abs(d) < 1e-5 ? (d < 0.0 ? -1e-5 : 1e-5) : d; float t = clamp((x - a) / d, 0.0, 1.0); return t * t * (3.0 - 2.0 * t); }

vec3 fx(vec2 uv) {
    float o = (0.006 + 0.012 * abs(sin(uTime * 3.0))) * uK;
    return vec3(tex(uv + vec2(0.0, o)).r, tex(uv).g, tex(uv - vec2(0.0, o)).b);
}
