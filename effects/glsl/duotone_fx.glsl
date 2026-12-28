float safeS(float a, float b, float x) { float d = b - a; d = abs(d) < 1e-5 ? (d < 0.0 ? -1e-5 : 1e-5) : d; float t = clamp((x - a) / d, 0.0, 1.0); return t * t * (3.0 - 2.0 * t); }

vec3 fx(vec2 uv) { float l = luma(tex(uv)); return mix(tex(uv), mix(vec3(0.12, 0.05, 0.45), vec3(1.0, 0.55, 0.3), safeS(0.05, 0.95, l)), uK); }
