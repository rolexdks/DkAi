vec3 fx(vec2 uv) { vec2 u = vec2(uv.x, fract(uv.y * 3.0) / 3.0 + 1.0 / 3.0); return mix(tex(uv), tex(u), step(0.5, uK)); }
