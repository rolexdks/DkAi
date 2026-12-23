vec3 fx(vec2 uv) { float v = smoothstep(0.25, 0.95, length(toC(uv)) * 1.2); return tex(uv) * (1.0 - v * uK); }
