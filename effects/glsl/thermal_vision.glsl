float safeS(float a, float b, float x) { float d = b - a; d = abs(d) < 1e-5 ? (d < 0.0 ? -1e-5 : 1e-5) : d; float t = clamp((x - a) / d, 0.0, 1.0); return t * t * (3.0 - 2.0 * t); }

vec3 fx(vec2 uv) {
    float l = luma(blur(uv, 2.0));
    vec3 t = l < 0.33 ? mix(vec3(0.05, 0.0, 0.35), vec3(0.75, 0.0, 0.6), l * 3.0)
          : (l < 0.66 ? mix(vec3(0.75, 0.0, 0.6), vec3(1.0, 0.55, 0.0), l * 3.0 - 1.0) : mix(vec3(1.0, 0.55, 0.0), vec3(1.0, 1.0, 0.75), l * 3.0 - 2.0));
    return mix(tex(uv), t, uK);
}
