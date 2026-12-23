vec3 fx(vec2 uv) { vec2 p = toC(uv); float r = length(p); vec2 u = uv + normalize(p + 1e-4) * sin(r * 40.0 - uTime * 6.0) * 0.006 * uK; return tex(u); }
