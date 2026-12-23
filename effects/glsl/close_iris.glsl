vec3 fx(vec2 uv) { float r = (1.0 - smoothstep(0.4, 1.0, uProg)) * 1.2; float m = smoothstep(r, r - 0.02, length(toC(uv))); return tex(uv) * mix(1.0, m, uK); }
