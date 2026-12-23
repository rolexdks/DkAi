vec3 fx(vec2 uv) { vec3 c = tex(uv); return mix(c, vec3(luma(c)), uK * smoothstep(0.0, 0.5, uProg)); }
