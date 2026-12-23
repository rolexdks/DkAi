vec3 fx(vec2 uv) { float b = abs(sin(uTime * 4.0)) * 0.06 * uK; return tex(zoomUv(uv - vec2(0.0, b), 1.08)); }
