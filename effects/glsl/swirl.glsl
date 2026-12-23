vec3 fx(vec2 uv) { vec2 p = toC(uv); float r = length(p); float a = (1.0 - smoothstep(0.0, 0.6, r)) * 3.0 * uK * sin(uTime * 0.8); return tex(fromC(rot2(p, a))); }
