vec3 fx(vec2 uv) { vec3 c = tex(uv); vec3 b = bigBlur(uv, 9.0); vec3 d = screenB(c, b * 0.5) * vec3(1.03, 0.98, 1.05); d = mix(d, vec3(1.0, 0.92, 0.95), 0.08); return mix(c, d, uK); }
