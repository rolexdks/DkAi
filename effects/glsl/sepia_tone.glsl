vec3 fx(vec2 uv) { vec3 c = tex(uv); float l = luma(c); return mix(c, vec3(l * 1.07, l * 0.74, l * 0.43) + vec3(0.08, 0.05, 0.0), uK); }
