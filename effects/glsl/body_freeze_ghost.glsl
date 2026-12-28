vec3 fx(vec2 uv) { vec2 off = vec2(0.05 * sin(uTime * 1.5), 0.0) * uK; float m = body(uv + off) * (1.0 - body(uv)); return mix(tex(uv), vec3(0.75, 0.9, 1.0) * luma(tex(uv + off)) + 0.15, m * 0.6); }
