vec3 fx(vec2 uv) { float d = smoothstep(0.2, 0.7, length(toC(uv))); return bigBlur(uv, d * 18.0 * uK); }
