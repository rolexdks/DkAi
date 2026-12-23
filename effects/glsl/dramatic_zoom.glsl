vec3 fx(vec2 uv) { float z = 1.0 + 0.25 * uK * smoothstep(0.0, 1.0, uProg); vec3 c = tex(zoomUv(uv, z)); return c * (1.0 - smoothstep(0.4, 1.0, length(toC(uv))) * 0.5 * uK); }
