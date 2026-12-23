vec3 fx(vec2 uv) { vec2 o = vec2(sin(uTime * 1.3), cos(uTime * 1.1)) * 0.02 * uK; vec3 a = tex(fromC(rot2(toC(uv), sin(uTime) * 0.05 * uK)) + o); vec3 b = tex(uv - o); return mix(a, b, 0.35); }
