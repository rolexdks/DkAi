vec3 fx(vec2 uv) { vec3 c = tex(uv); float f = fbm(uv * 3.0 + vec2(uTime * 0.15, 0.0)); return mix(c, vec3(0.85, 0.88, 0.9), f * 0.8 * uK); }
