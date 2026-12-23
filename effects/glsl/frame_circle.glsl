vec3 fx(vec2 uv) { float d = length(toC(uv)) - 0.42; vec3 c = tex(uv); return mix(c, bigBlur(uv, 20.0) * 0.5, smoothstep(0.0, 0.01, d) * uK) + smoothstep(0.008, 0.0, abs(d)) * uK; }
