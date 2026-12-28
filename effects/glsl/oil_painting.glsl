float safeS(float a, float b, float x) { float d = b - a; d = abs(d) < 1e-5 ? (d < 0.0 ? -1e-5 : 1e-5) : d; float t = clamp((x - a) / d, 0.0, 1.0); return t * t * (3.0 - 2.0 * t); }

vec3 fx(vec2 uv) {
    vec3 m0 = vec3(0.0); vec3 m1 = vec3(0.0); vec3 s0 = vec3(0.0); vec3 s1 = vec3(0.0);
    for (int y = -3; y <= 0; y++) for (int x = -3; x <= 3; x++) {
        vec3 c = tex(uv + vec2(float(x), float(y)) * 1.5 / uRes); m0 += c; s0 += c * c;
        vec3 d = tex(uv + vec2(float(x), float(-y)) * 1.5 / uRes); m1 += d; s1 += d * d;
    }
    m0 /= 28.0; m1 /= 28.0; s0 = abs(s0 / 28.0 - m0 * m0); s1 = abs(s1 / 28.0 - m1 * m1);
    vec3 o = (s0.r + s0.g + s0.b) < (s1.r + s1.g + s1.b) ? m0 : m1;
    o = mix(vec3(luma(o)), o, 1.2);
    return mix(tex(uv), o, uK);
}
