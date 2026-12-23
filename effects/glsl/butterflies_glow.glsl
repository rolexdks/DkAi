vec3 fx(vec2 uv) { vec3 c = tex(uv); vec3 b = bigBlur(uv, 16.0); vec3 g = c + max(b - 0.5, 0.0) * 1.5; return mix(c, g, uK); }
