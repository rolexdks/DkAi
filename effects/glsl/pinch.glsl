vec3 fx(vec2 uv) { vec2 p = toC(uv); float r = length(p); float k = 1.0 + 0.6 * uK * smoothstep(0.6, 0.0, r); return tex(fromC(p * k)); }
