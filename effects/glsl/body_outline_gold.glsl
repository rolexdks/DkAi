vec3 fx(vec2 uv) { float e = bodyEdge(uv, 7.0); float sh = 0.6 + 0.4 * sin(uv.y * 40.0 + uTime * 4.0); return mix(tex(uv), vec3(1.0, 0.78, 0.3) * sh, e * uK); }
