vec3 fx(vec2 uv) { vec2 m = vec2(uv.x, uv.y > 0.5 ? uv.y : 1.0 - uv.y); return mix(tex(uv), tex(m), step(0.5, uK)); }
