vec3 fx(vec2 uv) { vec2 u = abs(uv - 0.5) * 2.0; return mix(tex(uv), tex(u * 0.5 + 0.25), step(0.5, uK)); }
