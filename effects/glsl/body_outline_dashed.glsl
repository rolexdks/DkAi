vec3 fx(vec2 uv) { float e = bodyEdge(uv, 6.0); float dash = step(0.5, fract((uv.x + uv.y) * 30.0 - uTime * 2.0)); return mix(tex(uv), vec3(1.0), e * dash * uK); }
