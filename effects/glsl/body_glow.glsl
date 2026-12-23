vec3 fx(vec2 uv) { float g = bodyEdge(uv, 26.0); vec3 c = tex(uv); return c + vec3(1.0, 0.85, 0.5) * g * g * 1.2 * uK; }
