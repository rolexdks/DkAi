vec3 fx(vec2 uv) { float e = smoothstep(0.1, 0.5, edges(uv, 1.5)); vec3 n = hue(uv.x + uv.y + uTime * 0.1) * e * 1.5; return mix(tex(uv), n, uK); }
