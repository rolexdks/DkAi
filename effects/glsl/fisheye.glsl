vec3 fx(vec2 uv) { vec2 p = uv * 2.0 - 1.0; float r = length(p); vec2 q = p * mix(1.0, 0.65 + 0.35 * r * r, uK); return tex(q * 0.5 + 0.5); }
