float safeS(float a, float b, float x) { float d = b - a; d = abs(d) < 1e-5 ? (d < 0.0 ? -1e-5 : 1e-5) : d; float t = clamp((x - a) / d, 0.0, 1.0); return t * t * (3.0 - 2.0 * t); }

vec3 fx(vec2 uv) {
    float l = luma(tex(uv));
    vec2 p = rot2(uv * uRes, 0.785) / 5.0; vec2 f = fract(p) - 0.5;
    float dot1 = step(length(f), sqrt(1.0 - l) * 0.62);
    vec3 paper = vec3(0.93, 0.9, 0.82) - hash(uv * uRes) * 0.05;
    return mix(tex(uv), mix(paper, vec3(0.12), dot1), uK);
}
