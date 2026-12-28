float safeS(float a, float b, float x) { float d = b - a; d = abs(d) < 1e-5 ? (d < 0.0 ? -1e-5 : 1e-5) : d; float t = clamp((x - a) / d, 0.0, 1.0); return t * t * (3.0 - 2.0 * t); }

vec3 fx(vec2 uv) { vec2 p = (uv - 0.5) * vec2(1.0, 0.85); float d = length(p) * 1.9; return tex(uv) * mix(1.0, safeS(1.0, 0.55, d), uK); }
