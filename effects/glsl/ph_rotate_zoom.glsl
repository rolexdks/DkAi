vec3 fx(vec2 uv) { float a = uProg * 0.15 * uK; return tex(fromC(rot2(toC(zoomUv(uv, 1.15 + 0.15 * uProg * uK)), a))); }
