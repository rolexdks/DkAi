vec3 fx(vec2 uv) { float d = smoothstep(0.1, 0.4, abs(uv.y - 0.5)); vec3 c = bigBlur(uv, 12.0 * d * uK); return mix(vec3(luma(c)), c, 1.0 + 0.3 * uK); }
