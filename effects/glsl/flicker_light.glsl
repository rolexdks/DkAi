vec3 fx(vec2 uv) { float f = 0.6 + 0.4 * step(0.25, noise(vec2(uTime * 12.0, 0.0))); return tex(uv) * mix(1.0, f, uK); }
