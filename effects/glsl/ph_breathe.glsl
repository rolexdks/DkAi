vec3 fx(vec2 uv) { return tex(zoomUv(uv, 1.05 + 0.04 * sin(uTime * 2.0) * uK)); }
