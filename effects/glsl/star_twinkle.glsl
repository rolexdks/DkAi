float safeS(float a, float b, float x) { float d = b - a; d = abs(d) < 1e-5 ? (d < 0.0 ? -1e-5 : 1e-5) : d; float t = clamp((x - a) / d, 0.0, 1.0); return t * t * (3.0 - 2.0 * t); }

vec3 fx(vec2 uv) {
    vec3 c = tex(uv);
    vec2 p = uv * vec2(asp(), 1.0) * 9.0; vec2 id = floor(p); vec2 f = fract(p) - 0.5;
    float h = hash(id); vec2 o = (vec2(hash(id + 2.0), hash(id + 5.0)) - 0.5) * 0.6;
    float tw = pow(0.5 + 0.5 * sin(uTime * 3.0 + h * 30.0), 3.0);
    float s = sparkle(f - o, 0.5 * tw) * step(0.45, h);
    return c + vec3(1.0, 0.95, 0.8) * s * 2.0 * uK;
}
