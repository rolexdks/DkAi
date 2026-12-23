vec3 fx(vec2 uv) { float z = 1.0 + 0.25 * uK * (1.0 - smoothstep(0.0, 1.0, uProg)); return tex(zoomUv(uv, z)); }
