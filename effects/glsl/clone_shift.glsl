vec3 fx(vec2 uv) { vec3 a = tex(uv); vec3 b = tex(uv + vec2(0.25, 0.0)); vec3 d = tex(uv - vec2(0.25, 0.0)); return mix(a, max(a, max(b, d) * 0.6), uK); }
