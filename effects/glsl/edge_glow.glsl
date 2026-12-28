float safeS(float a, float b, float x) { float d = b - a; d = abs(d) < 1e-5 ? (d < 0.0 ? -1e-5 : 1e-5) : d; float t = clamp((x - a) / d, 0.0, 1.0); return t * t * (3.0 - 2.0 * t); }

vec3 fx(vec2 uv) {
    float e = safeS(0.15, 0.7, edges(uv, 1.5)) + safeS(0.2, 0.8, edges(uv, 4.0)) * 0.5;
    vec3 gc = hue(uv.y * 0.3 + uTime * 0.1 + 0.5);
    return tex(uv) * (1.0 - 0.3 * uK) + gc * e * uK;
}
