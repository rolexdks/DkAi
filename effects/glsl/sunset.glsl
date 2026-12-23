vec3 fx(vec2 uv) { vec3 c = tex(uv); vec3 g = mix(vec3(1.0, 0.45, 0.2), vec3(0.5, 0.2, 0.6), uv.y); return mix(c, overlayB(c, g), uK * 0.8); }
