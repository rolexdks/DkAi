vec3 fx(vec2 uv) { vec3 c = tex(uv); vec3 t = hue(floor(uTime * 3.0) / 6.0); return mix(c, overlayB(c, t), uK * 0.8); }
