vec3 fx(vec2 uv) { float e = bodyEdge(uv, 9.0); vec3 n = hue(atan(uv.y - 0.5, uv.x - 0.5) / TAU + uTime * 0.5); return mix(tex(uv), n, e * uK); }
