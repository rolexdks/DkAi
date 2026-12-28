vec3 fx(vec2 uv) { float b = body(uv); vec3 h = rgb2hsv(tex(uv)); h.x = fract(h.x + uTime * 0.15); return mix(tex(uv), hsv2rgb(h), b * uK); }
