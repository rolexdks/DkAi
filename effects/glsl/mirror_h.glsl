vec3 fx(vec2 uv) { vec2 m = vec2(uv.x < 0.5 ? uv.x : 1.0 - uv.x, uv.y); return mix(tex(uv), tex(m), step(0.5, uK)); }
