vec3 fx(vec2 uv) { float r = (1.0 - smoothstep(0.0, 0.5, uProg)) * 30.0 * uK; return bigBlur(uv, r); }
