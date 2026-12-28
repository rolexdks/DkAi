float safeS(float a, float b, float x) { float d = b - a; d = abs(d) < 1e-5 ? (d < 0.0 ? -1e-5 : 1e-5) : d; float t = clamp((x - a) / d, 0.0, 1.0); return t * t * (3.0 - 2.0 * t); }

vec3 fx(vec2 uv) {
    float r = 22.0 * uK; vec3 acc = vec3(0.0); float ws = 0.0;
    for (int y = -3; y <= 3; y++) for (int x = -3; x <= 3; x++) {
        vec2 o = vec2(float(x), float(y)); float w = exp(-dot(o, o) / 4.5);
        acc += tex(uv + o / 3.0 * r / uRes) * w; ws += w;
    }
    return acc / ws;
}
