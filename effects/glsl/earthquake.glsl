vec3 fx(vec2 uv) { vec2 o = vec2(hash1(floor(uTime * 30.0)) - 0.5, hash1(floor(uTime * 30.0) + 3.0) - 0.5) * 0.04 * uK; return tex(zoomUv(uv, 1.05) + o); }
