vec3 fx(vec2 uv) { float b = body(uv); float n = mix(160.0, 30.0, uK); vec2 q = (floor(uv * vec2(n * asp(), n)) + 0.5) / vec2(n * asp(), n); return mix(tex(q), tex(uv), b); }
