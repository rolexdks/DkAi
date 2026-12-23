vec3 fx(vec2 uv) { vec3 c = tex(uv); float l = luma(c); l = smoothstep(0.1, 0.9, l); l *= 1.0 - smoothstep(0.3, 1.0, length(toC(uv))) * 0.7; return mix(c, vec3(l), uK); }
