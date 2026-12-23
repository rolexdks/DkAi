vec3 fx(vec2 uv) { float s = sin(uTime * 8.0) * 0.04 * uK; vec2 u = (uv - 0.5) * vec2(1.0 + s, 1.0 - s) + 0.5; u.x += sin(uv.y * 6.0 + uTime * 8.0) * 0.01 * uK; return tex(u); }
