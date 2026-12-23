vec3 fx(vec2 uv) { float s = abs(sin(uTime * 2.5)) * 0.2 * uK; return tex(vec2(uv.x, (uv.y - 0.5) / (1.0 + s) + 0.5)); }
