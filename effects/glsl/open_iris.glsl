vec3 fx(vec2 uv) { float r = smoothstep(0.0, 0.6, uProg) * 1.2; float m = smoothstep(r, r - 0.02, length(toC(uv))); return tex(uv) * mix(1.0, m, uK); }
