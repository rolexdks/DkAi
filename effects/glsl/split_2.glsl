vec3 fx(vec2 uv) { vec2 u = vec2(uv.x, fract(uv.y * 2.0) * 0.5 + 0.25); return mix(tex(uv), tex(u), step(0.5, uK)); }
