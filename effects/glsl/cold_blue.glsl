vec3 fx(vec2 uv) { vec3 c = tex(uv); vec3 g = c * vec3(0.85, 0.98, 1.15) + vec3(0.0, 0.02, 0.05); return mix(c, g, uK); }
