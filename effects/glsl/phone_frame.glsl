float safeS(float a, float b, float x) { float d = b - a; d = abs(d) < 1e-5 ? (d < 0.0 ? -1e-5 : 1e-5) : d; float t = clamp((x - a) / d, 0.0, 1.0); return t * t * (3.0 - 2.0 * t); }

vec3 fx(vec2 uv) {
    vec2 p = (uv - 0.5) * vec2(asp(), 1.0);
    vec2 hs = vec2(0.42 * min(asp(), 0.62), 0.44);
    vec2 d = abs(p) - hs + 0.05; float sd = length(max(d, 0.0)) + min(max(d.x, d.y), 0.0) - 0.05;
    vec2 inner = (p / hs) * 0.5 + 0.5;
    vec3 bg = bigBlur(uv, 26.0) * 0.5;
    vec3 scr = tex(inner);
    vec3 body2 = vec3(0.08);
    float notch = step(abs(p.x), 0.06) * step(abs(p.y - hs.y + 0.02), 0.012);
    vec3 o = sd < 0.0 ? mix(scr, vec3(0.02), notch) : (sd < 0.018 ? body2 : bg);
    return mix(tex(uv), o, uK);
}
