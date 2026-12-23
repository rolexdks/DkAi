vec3 fx(vec2 uv) { float r = (0.5 + 0.5 * sin(uTime * 2.0)) * 20.0 * uK; return bigBlur(uv, r); }
