float safeS(float a, float b, float x) { float d = b - a; d = abs(d) < 1e-5 ? (d < 0.0 ? -1e-5 : 1e-5) : d; float t = clamp((x - a) / d, 0.0, 1.0); return t * t * (3.0 - 2.0 * t); }

vec3 fx(vec2 uv) {
    float ph = fract(uTime); float k = exp(-ph * 6.0) * uK;
    vec2 o = vec2(sin(uTime * 70.0), cos(uTime * 53.0)) * 0.03 * k;
    vec2 q = zoomUv(uv, 1.0 + 0.1 * k) + o;
    return vec3(tex(q + vec2(0.01 * k, 0.0)).r, tex(q).g, tex(q - vec2(0.01 * k, 0.0)).b);
}
