vec3 fx(vec2 uv) { float k = exp(-uProg * 6.0) * uK; vec2 o = vec2(sin(uTime * 60.0), cos(uTime * 53.0)) * 0.03 * k; return tex(zoomUv(uv, 1.05 + 0.2 * k) + o); }
