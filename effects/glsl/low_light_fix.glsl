float safeS(float a, float b, float x) { float d = b - a; d = abs(d) < 1e-5 ? (d < 0.0 ? -1e-5 : 1e-5) : d; float t = clamp((x - a) / d, 0.0, 1.0); return t * t * (3.0 - 2.0 * t); }

vec3 fx(vec2 uv) {
    vec3 c = tex(uv); vec3 acc = vec3(0.0); float ws = 0.0;
    for (int y = -1; y <= 1; y++) for (int x = -1; x <= 1; x++) { vec3 s = tex(uv + vec2(float(x), float(y)) / uRes); float w = exp(-dot(s - c, s - c) * 80.0); acc += s * w; ws += w; }
    vec3 d = acc / ws; vec3 o = 1.0 - exp(-d * 2.2); o = o / (1.0 - exp(-2.2));
    return mix(c, o, uK);
}
