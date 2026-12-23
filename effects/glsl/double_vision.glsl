vec3 fx(vec2 uv) { vec2 o = vec2(sin(uTime * 1.5), cos(uTime)) * 0.02 * uK; return (tex(uv) + tex(uv + o)) * 0.5 + tex(uv) * 0.05; }
