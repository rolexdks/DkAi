vec3 fx(vec2 uv) { return tex(uv) * mix(1.0, smoothstep(0.0, 0.6, uProg), uK); }
