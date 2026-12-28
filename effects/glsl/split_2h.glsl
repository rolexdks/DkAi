float safeS(float a, float b, float x) { float d = b - a; d = abs(d) < 1e-5 ? (d < 0.0 ? -1e-5 : 1e-5) : d; float t = clamp((x - a) / d, 0.0, 1.0); return t * t * (3.0 - 2.0 * t); }

vec3 fx(vec2 uv) { vec2 q = vec2(uv.x, fract(uv.y * 2.0) * 0.5 + 0.25); float line = safeS(0.004, 0.0, abs(uv.y - 0.5)); return mix(tex(uv), tex(q), uK) + line * uK; }
