vec3 fx(vec2 uv) { vec2 u = uv + (vec2(fbm(uv * 8.0 + vec2(0.0, uTime)), fbm(uv * 8.0 - uTime)) - 0.5) * 0.02 * uK; return tex(u); }
