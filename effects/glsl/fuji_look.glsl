float safeS(float a, float b, float x) { float d = b - a; d = abs(d) < 1e-5 ? (d < 0.0 ? -1e-5 : 1e-5) : d; float t = clamp((x - a) / d, 0.0, 1.0); return t * t * (3.0 - 2.0 * t); }

vec3 fx(vec2 uv) {
    vec3 c = tex(uv);
    vec3 f = vec3(c.r * 0.97, pow(c.g, 0.95) * 1.03, pow(c.b, 0.95) * 1.02);
    f = mix(vec3(luma(f)), f, 1.15); f = f * 0.96 + vec3(0.0, 0.02, 0.025);
    return mix(c, f, uK);
}
