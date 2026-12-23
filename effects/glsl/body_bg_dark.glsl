vec3 fx(vec2 uv) { vec3 c = tex(uv); float b = bodyDil(uv, 8.0); return mix(c * (1.0 - 0.8 * uK), c * 1.08, b); }
