vec3 fx(vec2 uv) { float z = 1.0 + 0.25 * uK * smoothstep(0.0, 1.0, uProg); return tex(zoomUv(uv, z) + vec2(0.04, 0.02) * uProg * uK); }
