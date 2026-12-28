vec3 fx(vec2 uv) { float e = bodyEdge(uv, 4.0 + 5.0 * uK); vec3 c = tex(uv); float b = body(uv); vec3 toon = floor(c * 4.0 + 0.5) / 4.0; return mix(mix(c, toon, b * uK), vec3(0.02), e); }
