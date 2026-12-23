vec3 fx(vec2 uv) { float l = luma(tex(uv)); vec3 d = mix(vec3(0.15, 0.05, 0.4), vec3(1.0, 0.55, 0.3), l); return mix(tex(uv), d, uK); }
