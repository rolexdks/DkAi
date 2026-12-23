vec3 fx(vec2 uv) { float w = 4.0 + 10.0 * abs(sin(uTime * 3.0)); float e = bodyEdge(uv, w); return mix(tex(uv), vec3(1.0, 0.9, 0.2), e * uK); }
