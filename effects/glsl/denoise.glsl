float safeS(float a, float b, float x) { float d = b - a; d = abs(d) < 1e-5 ? (d < 0.0 ? -1e-5 : 1e-5) : d; float t = clamp((x - a) / d, 0.0, 1.0); return t * t * (3.0 - 2.0 * t); }

vec3 fx(vec2 uv) {
    vec3 c = tex(uv); vec3 acc = vec3(0.0); float ws = 0.0;
    for (int y = -2; y <= 2; y++) for (int x = -2; x <= 2; x++) {
        vec3 s = tex(uv + vec2(float(x), float(y)) * 1.2 / uRes);
        float w = exp(-dot(s - c, s - c) * 60.0) * exp(-float(x * x + y * y) / 6.0);
        acc += s * w; ws += w;
    }
    return mix(c, acc / ws, uK);
}
