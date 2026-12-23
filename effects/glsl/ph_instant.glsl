vec3 fx(vec2 uv) { vec3 c = tex(uv); vec3 v = (c - 0.5) * 0.9 + 0.5; v = v * vec3(1.03, 1.0, 0.92) + vec3(0.03, 0.03, 0.06); v = mix(vec3(luma(v)), v, 0.85); return mix(c, v, uK); }
