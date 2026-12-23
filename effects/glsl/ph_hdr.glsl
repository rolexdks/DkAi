vec3 fx(vec2 uv) { vec3 c = tex(uv); vec3 b = bigBlur(uv, 12.0); vec3 h = c + (c - b) * 1.5; h = mix(vec3(luma(h)), h, 1.25); return mix(c, clamp(h, 0.0, 1.0), uK); }
