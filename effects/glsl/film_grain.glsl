vec3 fx(vec2 uv) { vec3 c = tex(uv); float n = hash(uv * uRes + fract(uTime * 7.0) * 100.0) - 0.5; return c + n * 0.22 * uK; }
