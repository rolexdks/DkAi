float safeS(float a, float b, float x) { float d = b - a; d = abs(d) < 1e-5 ? (d < 0.0 ? -1e-5 : 1e-5) : d; float t = clamp((x - a) / d, 0.0, 1.0); return t * t * (3.0 - 2.0 * t); }

vec3 fx(vec2 uv) {
    float ph = fract(uTime * 0.5); vec2 p = toC(uv) - vec2(0.0, -0.1);
    float R = ph * 1.2; float d = length(p);
    float n = fbm(p * 6.0 - ph * 3.0);
    float fire = safeS(R, R * 0.4, d + (n - 0.5) * 0.25) * (1.0 - ph);
    vec3 fc = mix(vec3(1.0, 0.95, 0.6), vec3(1.0, 0.3, 0.02), safeS(0.0, R + 0.01, d));
    float flash = exp(-ph * 12.0);
    vec3 c = tex(uv + p * 0.03 * exp(-ph * 6.0)) ;
    return c + fc * fire * 1.6 * uK + vec3(1.0, 0.9, 0.7) * flash * 0.8 * uK;
}
