vec3 fx(vec2 uv) { vec3 c = tex(uv); vec3 b = blur(uv, 1.5); return c + (c - b) * 1.6 * uK; }
