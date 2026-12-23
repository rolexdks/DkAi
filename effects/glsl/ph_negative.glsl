vec3 fx(vec2 uv) { return mix(tex(uv), 1.0 - tex(uv), uK); }
