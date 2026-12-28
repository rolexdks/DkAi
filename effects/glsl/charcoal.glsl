float safeS(float a, float b, float x) { float d = b - a; d = abs(d) < 1e-5 ? (d < 0.0 ? -1e-5 : 1e-5) : d; float t = clamp((x - a) / d, 0.0, 1.0); return t * t * (3.0 - 2.0 * t); }

vec3 fx(vec2 uv) {
    float e = edges(uv, 1.2); float l = luma(tex(uv));
    float hatch = 0.5 + 0.5 * sin((uv.x + uv.y) * uRes.y * 0.9);
    float dark = safeS(0.6, 0.1, l) * hatch * 0.5;
    float v = 1.0 - clamp(e * 2.2 + dark, 0.0, 1.0);
    vec3 o = vec3(v) * vec3(0.97, 0.95, 0.9) * (0.92 + 0.08 * noise(uv * uRes * 0.3));
    return mix(tex(uv), o, uK);
}
