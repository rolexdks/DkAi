vec3 fx(vec2 uv) { vec2 m = vec2(1.0 - uv.x, uv.y); float b = body(uv); float bm = body(m) * (1.0 - b); return mix(tex(uv), tex(m), bm * uK); }
