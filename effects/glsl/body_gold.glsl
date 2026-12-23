vec3 fx(vec2 uv) { vec3 c = tex(uv); float b = body(uv); float l = luma(c); vec3 g = mix(vec3(0.4, 0.25, 0.05), vec3(1.0, 0.9, 0.5), l) + pow(l, 6.0); return mix(c, mix(c, g, b), uK); }
