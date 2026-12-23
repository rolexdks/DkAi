vec3 fx(vec2 uv) { float e = smoothstep(0.05, 0.4, edges(uv, 1.0)); vec3 c = mix(tex(uv), vec3(1.0), 0.55); return mix(tex(uv), c * (1.0 - e), uK); }
