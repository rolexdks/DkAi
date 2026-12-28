float safeS(float a, float b, float x) { float d = b - a; d = abs(d) < 1e-5 ? (d < 0.0 ? -1e-5 : 1e-5) : d; float t = clamp((x - a) / d, 0.0, 1.0); return t * t * (3.0 - 2.0 * t); }

float skinMask(vec3 c) {
    float y = dot(c, vec3(0.299, 0.587, 0.114));
    float cb = 0.5 + dot(c, vec3(-0.1687, -0.3313, 0.5));
    float cr = 0.5 + dot(c, vec3(0.5, -0.4187, -0.0813));
    float m = safeS(0.035, 0.0, abs(cb - 0.43) - 0.045) * safeS(0.035, 0.0, abs(cr - 0.6) - 0.055);
    return m * safeS(0.12, 0.25, y) * safeS(0.98, 0.88, y);
}
vec3 fx(vec2 uv) {
    vec3 c = tex(uv);
    float m = skinMask(c);
    if (m < 0.01) return c;
    vec3 acc = c; float ws = 1.0;
    for (int y = -2; y <= 2; y++) for (int x = -2; x <= 2; x++) {
        if (x == 0 && y == 0) continue;
        vec2 o = vec2(float(x), float(y));
        vec3 s = tex(uv + o * 1.6 / uRes);
        float d = length(s - c);
        float w = exp(-dot(o, o) / 5.0) * exp(-d * d / 0.012);
        acc += s * w; ws += w;
    }
    vec3 sm = acc / ws;
    vec3 r = mix(c, sm, m * clamp(uK, 0.0, 1.0) * 0.95);
    r += m * uK * 0.08;
    return clamp(r, 0.0, 1.0);
}
