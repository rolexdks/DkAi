vec3 fx(vec2 uv) { vec3 c = tex(uv); float b = body(uv); vec3 g = mix(c, vec3(0.8, 0.95, 1.0) * luma(c) * 1.3, 0.6); return mix(c, mix(c, g, b * (0.6 + 0.4 * sin(uTime * 4.0))), uK); }
