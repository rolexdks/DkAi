float safeS(float a, float b, float x) { float d = b - a; d = abs(d) < 1e-5 ? (d < 0.0 ? -1e-5 : 1e-5) : d; float t = clamp((x - a) / d, 0.0, 1.0); return t * t * (3.0 - 2.0 * t); }

vec3 filmBase(vec2 uv, float grain, float jitter, float vig) {
    float t = floor(uTime * 18.0);
    vec2 q = uv + vec2(0.0, (hash1(t) - 0.5) * jitter);
    vec3 c = tex(q);
    c += (hash(uv * uRes + t) - 0.5) * grain;
    c *= mix(1.0, safeS(0.95, 0.25, length(toC(uv))), vig);
    c *= 0.94 + 0.06 * hash1(t + 5.0);
    return c;
}
float scratches(vec2 uv) {
    float t = floor(uTime * 18.0);
    float x = hash1(t * 1.3); float s = safeS(0.0025, 0.0, abs(uv.x - x)) * step(0.6, hash1(t + 2.0));
    vec2 d = uv * vec2(asp(), 1.0) * 30.0; float dust = step(0.995, hash(floor(d) + t));
    return s * 0.6 + dust;
}

vec3 fx(vec2 uv) {
    vec3 c = filmBase(uv, 0.22, 0.008, 0.9);
    c = mix(c, vec3(luma(c)) * vec3(1.1, 0.95, 0.7), 0.45);
    vec2 p = abs(toC(uv)) * vec2(1.0 / asp(), 1.0) * 2.0; float frame = safeS(0.92, 0.98, max(p.x * 1.02, p.y));
    return mix(tex(uv), mix(c + scratches(uv) * 0.5, vec3(0.03), frame), uK);
}
