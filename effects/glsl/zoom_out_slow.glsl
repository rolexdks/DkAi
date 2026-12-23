vec3 fx(vec2 uv) { return tex(zoomUv(uv, 1.0 + 0.3 * (1.0 - uProg) * uK)); }
