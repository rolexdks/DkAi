float safeS(float a, float b, float x) { float d = b - a; d = abs(d) < 1e-5 ? (d < 0.0 ? -1e-5 : 1e-5) : d; float t = clamp((x - a) / d, 0.0, 1.0); return t * t * (3.0 - 2.0 * t); }

vec3 fx(vec2 uv) { vec3 c = tex(uv); float lim = (c.r + c.b) * 0.5; vec3 o = vec3(c.r, min(c.g, lim + 0.02), c.b); return mix(c, o, uK); }
