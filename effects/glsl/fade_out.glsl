vec3 fx(vec2 uv) { return tex(uv) * mix(1.0, 1.0 - smoothstep(0.4, 1.0, uProg), uK); }
