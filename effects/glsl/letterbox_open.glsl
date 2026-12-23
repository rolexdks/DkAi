vec3 fx(vec2 uv) { float h = 0.5 * (1.0 - smoothstep(0.0, 0.5, uProg)) * uK; float bar = step(uv.y, h) + step(1.0 - h, uv.y); return tex(uv) * (1.0 - min(bar, 1.0)); }
