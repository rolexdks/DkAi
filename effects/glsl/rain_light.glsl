float safeS(float a, float b, float x) { float d = b - a; d = abs(d) < 1e-5 ? (d < 0.0 ? -1e-5 : 1e-5) : d; float t = clamp((x - a) / d, 0.0, 1.0); return t * t * (3.0 - 2.0 * t); }

float rainL(vec2 uv, float sc, float sp, float len, float seed) {
    vec2 p = uv * vec2(asp(), 1.0) * sc; p.x += p.y * 0.12; p.y += uTime * sp;
    vec2 id = floor(p); vec2 f = fract(p);
    float h = hash(vec2(id.x, seed)); float y = fract(h * 13.0 + id.y * 0.0);
    float x = safeS(0.06, 0.0, abs(f.x - h));
    float l = safeS(len, 0.0, abs(f.y - fract(h * 7.0)));
    return x * l * step(0.55, hash(id + seed));
}

vec3 fx(vec2 uv) { float r = rainL(uv, 18.0, 6.0, 0.3, 5.0) + rainL(uv, 30.0, 8.0, 0.3, 6.0) * 0.6; return tex(uv) + vec3(0.85, 0.9, 1.0) * r * 0.45 * uK; }
