float safeS(float a, float b, float x) { float d = b - a; d = abs(d) < 1e-5 ? (d < 0.0 ? -1e-5 : 1e-5) : d; float t = clamp((x - a) / d, 0.0, 1.0); return t * t * (3.0 - 2.0 * t); }

vec3 fx(vec2 uv) {
    vec3 bg = vec3(0.96, 0.94, 0.9);
    vec3 o = bg;
    for (int i = 0; i < 3; i++) {
        float fi = float(i);
        vec2 ctr = vec2(0.3 + 0.2 * fi, 0.72 - 0.22 * fi);
        float a = (fi - 1.0) * 0.12;
        vec2 p = rot2((uv - ctr) * vec2(asp(), 1.0), a);
        vec2 hs = vec2(0.26, 0.2);
        vec2 l = p / hs * 0.5 + 0.5;
        if (abs(p.x) < hs.x + 0.015 && abs(p.y) < hs.y + 0.015) o = vec3(1.0);
        if (abs(p.x) < hs.x && abs(p.y) < hs.y) o = tex(mix(vec2(0.5) - hs * 1.3, vec2(0.5) + hs * 1.3, l));
    }
    return mix(tex(uv), o, uK);
}
