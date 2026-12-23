vec3 fx(vec2 uv) { float z = 1.0 + 0.2 * uK; return tex(zoomUv(uv, z) + vec2(mix(-0.08, 0.08, uProg) * uK, 0.0)); }
