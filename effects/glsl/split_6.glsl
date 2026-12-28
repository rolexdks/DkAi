float safeS(float a, float b, float x) { float d = b - a; d = abs(d) < 1e-5 ? (d < 0.0 ? -1e-5 : 1e-5) : d; float t = clamp((x - a) / d, 0.0, 1.0); return t * t * (3.0 - 2.0 * t); }

vec3 fx(vec2 uv) { vec2 g = vec2(2.0, 3.0); vec2 f = fract(uv * g); vec2 q = (f - 0.5) * 0.85 + 0.5;
    vec2 e = abs(f - 0.5); float line = step(0.485, max(e.x * 1.0, e.y)); return mix(tex(uv), mix(tex(q), vec3(1.0), line), uK); }
