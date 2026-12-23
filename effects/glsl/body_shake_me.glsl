vec3 fx(vec2 uv) { vec2 o = (vec2(noise(vec2(uTime * 25.0, 0.0)), noise(vec2(0.0, uTime * 25.0))) - 0.5) * 0.03 * uK; float b = body(uv - o); return mix(tex(uv), tex(uv - o), b); }
