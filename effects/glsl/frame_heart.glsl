vec3 fx(vec2 uv) { vec2 p = toC(uv) * 2.2; p.y += 0.6; float d = sdHeart(p); vec3 c = tex(uv); return mix(c, mix(vec3(1.0, 0.75, 0.85), c * 0.3, 0.3), smoothstep(0.0, 0.02, d) * uK); }
