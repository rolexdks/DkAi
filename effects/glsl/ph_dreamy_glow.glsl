vec3 fx(vec2 uv) { vec3 c = tex(uv); vec3 b = bigBlur(uv, 8.0); vec3 g = screenB(c, b * 0.35) * vec3(1.03, 1.0, 0.98); return mix(c, g, uK); }
