float safeS(float a, float b, float x) { float d = b - a; d = abs(d) < 1e-5 ? (d < 0.0 ? -1e-5 : 1e-5) : d; float t = clamp((x - a) / d, 0.0, 1.0); return t * t * (3.0 - 2.0 * t); }

vec3 fx(vec2 uv) {
    vec2 src = vec2(0.78, 0.82); vec2 d = (uv - src) * vec2(asp(), 1.0);
    float r = length(d); float a = atan(d.y, d.x);
    float rays = pow(0.5 + 0.5 * sin(a * 14.0 + uTime * 0.5), 8.0) * exp(-r * 3.0);
    vec3 f = vec3(1.0, 0.85, 0.55) * (exp(-r * 6.0) * 1.2 + rays * 0.5);
    vec2 axis = (vec2(0.5) - src);
    for (int i = 1; i < 4; i++) { float fi = float(i); vec2 gp = src + axis * fi * 0.7; f += hue(0.08 * fi) * safeS(0.05, 0.0, length((uv - gp) * vec2(asp(), 1.0)) - 0.02 * fi) * 0.18; }
    return screenB(tex(uv), f * uK);
}
