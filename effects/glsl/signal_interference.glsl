float safeS(float a, float b, float x) { float d = b - a; d = abs(d) < 1e-5 ? (d < 0.0 ? -1e-5 : 1e-5) : d; float t = clamp((x - a) / d, 0.0, 1.0); return t * t * (3.0 - 2.0 * t); }

vec3 fx(vec2 uv) {
    float band = safeS(0.08, 0.0, abs(fract(uv.y * 0.7 - uTime * 0.35) - 0.5));
    float off = (hash(vec2(floor(uv.y * 120.0), floor(uTime * 20.0))) - 0.5) * 0.06 * band * uK;
    vec3 c = tex(uv + vec2(off, 0.0));
    float n = hash(uv * uRes + uTime) * band;
    return mix(c, vec3(n), 0.45 * band * uK) * (1.0 - 0.15 * band * uK);
}
