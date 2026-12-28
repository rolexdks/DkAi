vec3 fx(vec2 uv) { float b = body(uv); return mix(tex(uv), vec3(0.01), b * uK); }
