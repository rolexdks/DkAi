vec3 fx(vec2 uv) { float e = bodyEdge(uv, 6.0 + 6.0 * uK); return mix(tex(uv), vec3(1.0), e); }
