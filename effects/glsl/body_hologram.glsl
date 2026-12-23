vec3 fx(vec2 uv) { vec3 c = tex(uv); float b = body(uv); vec3 h = vec3(0.2, 0.9, 1.0) * luma(c) * (0.8 + 0.2 * sin(uv.y * uRes.y * 0.8 + uTime * 20.0)); return mix(c, mix(c, h, b), uK); }
