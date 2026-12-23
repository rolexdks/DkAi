vec3 fx(vec2 uv) { vec3 c = tex(uv); vec3 b = bigBlur(uv, 10.0); return mix(c, screenB(c, b * 0.6), uK); }
