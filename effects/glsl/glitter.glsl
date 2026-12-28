float safeS(float a, float b, float x) { float d = b - a; d = abs(d) < 1e-5 ? (d < 0.0 ? -1e-5 : 1e-5) : d; float t = clamp((x - a) / d, 0.0, 1.0); return t * t * (3.0 - 2.0 * t); }

vec3 fx(vec2 uv) {
    vec3 c = tex(uv); float l = luma(c);
    vec2 p = uv * vec2(asp(), 1.0) * 46.0; vec2 id = floor(p); vec2 f = fract(p) - 0.5;
    float h = hash(id);
    float tw = pow(max(0.0, sin(uTime * 5.0 + h * 40.0)), 8.0);
    float s = sparkle(f, 0.55 * tw) * step(0.55, h) * safeS(0.35, 0.8, l);
    return c + vec3(1.0, 0.97, 0.9) * s * 2.2 * uK;
}
