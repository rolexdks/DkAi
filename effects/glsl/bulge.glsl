vec3 fx(vec2 uv) { vec2 p = toC(uv); float r = length(p); float k = 1.0 - 0.5 * uK * smoothstep(0.6, 0.0, r) * (0.7 + 0.3 * sin(uTime * 3.0)); return tex(fromC(p * k)); }
