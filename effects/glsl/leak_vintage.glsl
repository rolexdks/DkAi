float safeS(float a, float b, float x) { float d = b - a; d = abs(d) < 1e-5 ? (d < 0.0 ? -1e-5 : 1e-5) : d; float t = clamp((x - a) / d, 0.0, 1.0); return t * t * (3.0 - 2.0 * t); }

vec3 fx(vec2 uv) {
    vec2 p = toC(uv);
    float m1 = exp(-length(p - vec2(-0.45 + 0.25 * sin(uTime * 0.7), 0.3)) * 2.6);
    float m2 = exp(-length(p - vec2(0.4, -0.25 + 0.2 * cos(uTime * 0.5))) * 3.2);
    vec3 l = vec3(1.0, 0.75, 0.4) * m1 * (0.8 + 0.2 * sin(uTime * 2.0)) + vec3(0.85, 0.35, 0.45) * m2 * 0.7;
    return screenB(tex(uv), l * uK);
}
