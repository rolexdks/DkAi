float safeS(float a, float b, float x) { float d = b - a; d = abs(d) < 1e-5 ? (d < 0.0 ? -1e-5 : 1e-5) : d; float t = clamp((x - a) / d, 0.0, 1.0); return t * t * (3.0 - 2.0 * t); }

vec3 fx(vec2 uv) {
    vec3 c = tex(uv);
    vec3 k = vec3(pow(c.r, 0.92) * 1.04, pow(c.g, 0.98) * 1.0, pow(c.b, 1.08) * 0.9);
    k = mix(vec3(luma(k)), k, 1.12) + vec3(0.03, 0.015, -0.01);
    return mix(c, k, uK);
}
