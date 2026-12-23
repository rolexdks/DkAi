vec3 fx(vec2 uv) { vec3 c = tex(uv); float l = luma(c); vec3 t = mix(vec3(0.0, 0.45, 0.55), vec3(1.0, 0.6, 0.3), smoothstep(0.2, 0.8, l)); vec3 g = overlayB(c, t); return mix(c, g, uK * 0.8); }
