float safeS(float a, float b, float x) { float d = b - a; d = abs(d) < 1e-5 ? (d < 0.0 ? -1e-5 : 1e-5) : d; float t = clamp((x - a) / d, 0.0, 1.0); return t * t * (3.0 - 2.0 * t); }

vec3 fx(vec2 uv) { float o = sin(uTime * 38.0) * 0.02 * uK * (0.6 + 0.4 * sin(uTime * 3.0)); return tex(zoomUv(uv + vec2(o, 0.0), 1.05)); }
