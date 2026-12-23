vec3 fx(vec2 uv) { vec3 c = tex(uv); float l = luma(c); vec3 b = mix(c, vec3(l), 0.5); b = overlayB(b, vec3(l)); return mix(c, b, uK); }
