vec3 fx(vec2 uv) { vec3 c = tex(uv); vec3 q = floor(c * 4.0 + 0.5) / 4.0; float e = smoothstep(0.3, 0.6, edges(uv, 1.5)); return mix(c, q * (1.0 - e), uK); }
