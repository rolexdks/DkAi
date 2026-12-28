float safeS(float a, float b, float x) { float d = b - a; d = abs(d) < 1e-5 ? (d < 0.0 ? -1e-5 : 1e-5) : d; float t = clamp((x - a) / d, 0.0, 1.0); return t * t * (3.0 - 2.0 * t); }

vec3 fx(vec2 uv) {
    vec3 c = tex(uv); vec3 acc = vec3(0.0);
    for (int i = 1; i < 9; i++) {
        float fi = float(i) * 3.0 / uRes.x * 2.5;
        acc += pow(max(tex(uv + vec2(fi, fi)) - 0.7, 0.0), vec3(1.0)) + pow(max(tex(uv - vec2(fi, fi)) - 0.7, 0.0), vec3(1.0));
        acc += pow(max(tex(uv + vec2(fi, -fi)) - 0.7, 0.0), vec3(1.0)) + pow(max(tex(uv - vec2(fi, -fi)) - 0.7, 0.0), vec3(1.0));
    }
    return c + acc * 0.9 * uK * (0.8 + 0.2 * sin(uTime * 3.0));
}
