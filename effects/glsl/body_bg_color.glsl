vec3 fx(vec2 uv) { vec3 c = tex(uv); float b = body(uv); vec3 bg = hue(floor(uTime * 2.0) * 0.17) * 0.9; return mix(mix(c, bg, uK), c, b); }
