vec3 fx(vec2 uv) { vec3 c = tex(uv); float b = body(uv); return mix(mix(c, vec3(luma(c)), uK), c * 1.05, b); }
