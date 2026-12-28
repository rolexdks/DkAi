float safeS(float a, float b, float x) { float d = b - a; d = abs(d) < 1e-5 ? (d < 0.0 ? -1e-5 : 1e-5) : d; float t = clamp((x - a) / d, 0.0, 1.0); return t * t * (3.0 - 2.0 * t); }

vec3 fx(vec2 uv) { vec3 c = tex(uv); vec3 s = mix(c, 1.0 - c, step(0.5, c)) * 2.0; return mix(c, clamp(s, 0.0, 1.0), uK); }
