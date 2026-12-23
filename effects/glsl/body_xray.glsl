vec3 fx(vec2 uv) { vec3 c = tex(uv); float b = body(uv); vec3 x = vec3(1.0 - luma(c)) * vec3(0.6, 0.9, 1.0); return mix(c, mix(c * 0.3, x, b), uK); }
