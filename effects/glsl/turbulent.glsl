float safeS(float a, float b, float x) { float d = b - a; d = abs(d) < 1e-5 ? (d < 0.0 ? -1e-5 : 1e-5) : d; float t = clamp((x - a) / d, 0.0, 1.0); return t * t * (3.0 - 2.0 * t); }

vec3 fx(vec2 uv) {
    vec2 o = vec2(fbm(uv * 4.0 + uTime * 0.4), fbm(uv * 4.0 + 7.3 - uTime * 0.3)) - 0.5;
    return texMir(uv + o * 0.07 * uK);
}
