vec3 fx(vec2 uv) { vec2 d = min(uv, 1.0 - uv) * uRes; float b = step(min(d.x, d.y), 0.04 * uRes.y * uK); return mix(tex(uv), vec3(1.0), b); }
