vec3 fx(vec2 uv) { vec3 c = tex(uv); vec3 v = c * vec3(1.08, 1.02, 0.88); v = (v - 0.5) * 1.08 + 0.5; v += (hash(uv * uRes) - 0.5) * 0.05; return mix(c, v, uK); }
