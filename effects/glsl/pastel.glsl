vec3 fx(vec2 uv) { vec3 c = tex(uv); vec3 p = mix(c, vec3(1.0), 0.18) * vec3(1.02, 0.97, 1.04); p = mix(vec3(luma(p)), p, 0.8); return mix(c, p, uK); }
