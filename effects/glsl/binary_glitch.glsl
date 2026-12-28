float safeS(float a, float b, float x) { float d = b - a; d = abs(d) < 1e-5 ? (d < 0.0 ? -1e-5 : 1e-5) : d; float t = clamp((x - a) / d, 0.0, 1.0); return t * t * (3.0 - 2.0 * t); }

float digit(vec2 f, float one) {
    vec2 p = f - 0.5;
    float zero = abs(length(p * vec2(1.6, 1.0)) - 0.32) < 0.07 ? 1.0 : 0.0;
    float on = abs(p.x) < 0.07 && abs(p.y) < 0.36 ? 1.0 : 0.0;
    return mix(zero, on, one);
}
vec3 fx(vec2 uv) {
    vec2 g = uv * vec2(asp(), 1.0) * 34.0; vec2 id = floor(g);
    float one = step(0.5, hash(id + floor(uTime * 8.0 + hash(id) * 4.0)));
    float d = digit(fract(g), one);
    vec3 c = tex(uv); float l = luma(c);
    vec3 code = vec3(0.1, 1.0, 0.45) * d * (0.3 + l);
    return mix(c, c * 0.25 + code, 0.8 * uK);
}
