vec3 fx(vec2 uv) { vec2 u = uv + vec2(sin(uv.y * 20.0 + uTime * 4.0), cos(uv.x * 20.0 + uTime * 3.0)) * 0.01 * uK; return tex(u); }
