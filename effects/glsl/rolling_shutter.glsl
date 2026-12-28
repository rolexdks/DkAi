float safeS(float a, float b, float x) { float d = b - a; d = abs(d) < 1e-5 ? (d < 0.0 ? -1e-5 : 1e-5) : d; float t = clamp((x - a) / d, 0.0, 1.0); return t * t * (3.0 - 2.0 * t); }

vec3 fx(vec2 uv) { float s = sin(uTime * 9.0) * 0.04 * uK; return texMir(vec2(uv.x + (uv.y - 0.5) * s, uv.y)); }
