float safeS(float a, float b, float x) { float d = b - a; d = abs(d) < 1e-5 ? (d < 0.0 ? -1e-5 : 1e-5) : d; float t = clamp((x - a) / d, 0.0, 1.0); return t * t * (3.0 - 2.0 * t); }

vec3 fx(vec2 uv) {
    vec2 w = uv + vec2(sin(uv.y * 12.0 + uTime * 2.0), cos(uv.x * 10.0 + uTime * 1.6)) * 0.006 * uK;
    vec3 c = mix(tex(w), tex(w) * vec3(0.4, 0.8, 1.0) + vec3(0.0, 0.08, 0.15), 0.65 * uK);
    vec2 p = uv * vec2(asp(), 1.0) * 7.0; p.y -= uTime * 1.2; p.x += sin(p.y * 2.0 + uTime) * 0.15;
    vec2 id = floor(p); vec2 f = fract(p) - 0.5;
    float r = 0.08 + 0.12 * hash(id + 4.0);
    float d = length(f - (vec2(hash(id), 0.5) - 0.5) * 0.5);
    float b = (safeS(r, r - 0.03, d) - safeS(r - 0.03, r - 0.06, d)) * step(0.55, hash(id + 1.0));
    float caust = pow(abs(sin(uv.x * 30.0 + sin(uv.y * 20.0 + uTime) * 2.0 + uTime)), 12.0) * 0.15;
    return c + (vec3(0.8, 0.95, 1.0) * b * 0.9 + caust) * uK;
}
