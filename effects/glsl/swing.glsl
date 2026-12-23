vec3 fx(vec2 uv) { float a = sin(uTime * 2.5) * 0.08 * uK; return tex(fromC(rot2(toC(zoomUv(uv, 1.12)), a))); }
