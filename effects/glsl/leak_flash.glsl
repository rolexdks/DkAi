float safeS(float a, float b, float x) { float d = b - a; d = abs(d) < 1e-5 ? (d < 0.0 ? -1e-5 : 1e-5) : d; float t = clamp((x - a) / d, 0.0, 1.0); return t * t * (3.0 - 2.0 * t); }

vec3 fx(vec2 uv) {
    float ph = fract(uTime * 0.6); float k = exp(-ph * 6.0);
    vec2 p = toC(uv);
    vec3 l = mix(vec3(1.0, 0.6, 0.2), vec3(1.0, 0.95, 0.8), k) * exp(-length(p - vec2(-0.3 + ph, 0.2)) * (2.0 - k));
    return screenB(tex(uv), l * (0.4 + k) * uK);
}
