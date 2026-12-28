float safeS(float a, float b, float x) { float d = b - a; d = abs(d) < 1e-5 ? (d < 0.0 ? -1e-5 : 1e-5) : d; float t = clamp((x - a) / d, 0.0, 1.0); return t * t * (3.0 - 2.0 * t); }

vec3 fx(vec2 uv) {
    vec2 p = (uv - 0.5) * 2.0; vec2 hs = vec2(0.82, 0.62);
    vec2 d = abs(p) - hs + 0.1; float sd = length(max(d, 0.0)) + min(max(d.x, d.y), 0.0) - 0.1;
    vec2 q = p / hs; q *= 1.0 + 0.06 * dot(q, q); vec2 inner = q * 0.5 + 0.5;
    vec3 scr = tex(inner) * (0.9 + 0.1 * sin(uv.y * uRes.y * 1.8)) * safeS(1.4, 0.5, length(q));
    vec3 wood = vec3(0.32, 0.18, 0.08) * (0.8 + 0.2 * sin(uv.x * 80.0 + noise(uv * 20.0) * 4.0));
    vec3 o = sd < 0.0 ? scr : (sd < 0.12 ? vec3(0.06) : wood);
    return mix(tex(uv), o, uK);
}
